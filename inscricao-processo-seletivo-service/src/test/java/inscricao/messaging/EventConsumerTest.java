package inscricao.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import inscricao.config.AppConfig;
import inscricao.database.Conexao;
import inscricao.database.DatabaseInitializer;
import inscricao.database.InscricaoRepository;
import inscricao.exception.RegraDeNegocioException;
import inscricao.exception.RegraDeNegocioException.TipoErro;
import inscricao.messaging.EventConsumer.AcaoFalha;
import inscricao.model.ProcessoSeletivoResumo;
import inscricao.model.StatusProcessoSeletivo;
import inscricao.service.InscricaoService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.SQLException;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class EventConsumerTest {

    private InscricaoService service;
    private EventConsumer consumer;

    @BeforeEach
    void setUp() throws Exception {
        String dbName = "ms4_consumer_" + UUID.randomUUID().toString().replace("-", "");
        Conexao conexao = new Conexao(
                "jdbc:h2:mem:" + dbName + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
                "sa",
                ""
        );
        DatabaseInitializer.inicializar(conexao);

        ObjectMapper mapper = new ObjectMapper();
        InscricaoRepository repository = new InscricaoRepository(conexao);
        OutboxRelay relay = new OutboxRelay(repository, (msgId, ex, rk, body) -> {}, 60_000);
        service = new InscricaoService(repository, relay, mapper);
        AppConfig dummyConfig = new AppConfig("", "", "", "localhost", 5672, "admin", "admin", 2_000);
        consumer = new EventConsumer(dummyConfig, service, mapper);
    }

    @Test
    void deveSincronizarEventosSnakeCaseSemLoginEDeduplicarPorMessageId() throws Exception {
        // MS1 publica aluno apenas com id e nome (sem login e sem senha)
        String alunoJson = """
                {"id": 42, "nome": "Lucas Silva"}
                """;
        // MS2 pode publicar sala apenas com id e nome (ou com professor_id / professor_nome)
        String salaJson = """
                {"id": 7, "nome": "Compiladores"}
                """;
        String processoAbertoJson = """
                {"id": 500, "sala_id": 7, "professor_id": 300, "titulo": "Monitoria Compiladores", "status": "ABERTO", "max_vagas": 3}
                """;

        assertTrue(consumer.processarMensagem("ms1-outbox-1", "aluno.criado", alunoJson));
        // Reentrega duplicada com mesmo messageId -> deduplicada em eventos_recebidos
        assertFalse(consumer.processarMensagem("ms1-outbox-1", "aluno.criado", alunoJson));
        assertTrue(consumer.processarMensagem("ms2-outbox-1", "sala.criada", salaJson));
        assertTrue(consumer.processarMensagem("ms3-outbox-1", "processo_seletivo.publicado", processoAbertoJson));

        assertEquals(3, service.contarEventosRecebidos());
        assertEquals(1, service.listarAlunos().size());
        assertEquals("Lucas Silva", service.listarAlunos().get(0).nome);
        assertEquals(1, service.listarSalas().size());
        assertEquals(1, service.listarProcessosAbertos().size());

        // Atualização de encerramento do processo seletivo (com camelCase também aceito via @JsonAlias)
        String processoEncerradoJson = """
                {"id": 500, "salaId": 7, "professorId": 300, "titulo": "Monitoria Compiladores", "status": "ENCERRADO", "maxVagas": 3}
                """;
        assertTrue(consumer.processarMensagem("ms3-outbox-2", "processo_seletivo.encerrado", processoEncerradoJson));

        assertTrue(service.listarProcessosAbertos().isEmpty());
        ProcessoSeletivoResumo resumo = service.listarTodosProcessos().get(0);
        assertEquals(StatusProcessoSeletivo.ENCERRADO, resumo.status());
    }

    @Test
    void deveAplicarRemocaoLogicaParaAlunoESalaPreservandoHistorico() throws Exception {
        consumer.processarMensagem("m-1", "aluno.criado", "{\"id\": 10, \"nome\": \"Maria\"}");
        consumer.processarMensagem("m-2", "sala.criada", "{\"id\": 20, \"nome\": \"Grafos\"}");
        consumer.processarMensagem(
                "m-3",
                "processo_seletivo.publicado",
                "{\"id\": 300, \"sala_id\": 20, \"professor_id\": 1, \"titulo\": \"Monitoria Grafos\", \"status\": \"ABERTO\", \"max_vagas\": 2}"
        );

        // Aluno se inscreve antes da remoção lógica
        service.inscreverAluno(10, 300);
        assertEquals(1, service.listarInscricoesPorAluno(10).size());

        // MS1 publica aluno.removido -> remoção lógica preserva FK da inscrição histórica
        assertTrue(consumer.processarMensagem("m-4", "aluno.removido", "{\"id\": 10}"));
        assertTrue(service.listarAlunos().isEmpty());
        assertEquals(1, service.listarInscricoesPorAluno(10).size());

        // Aluno removido logicamente não pode fazer novas inscrições
        consumer.processarMensagem(
                "m-5",
                "processo_seletivo.publicado",
                "{\"id\": 301, \"sala_id\": 20, \"professor_id\": 1, \"titulo\": \"Monitoria Grafos 2\", \"status\": \"ABERTO\", \"max_vagas\": 2}"
        );
        RegraDeNegocioException exAlunoRemovido = assertThrows(
                RegraDeNegocioException.class,
                () -> service.inscreverAluno(10, 301)
        );
        assertEquals(TipoErro.ALUNO_NAO_ENCONTRADO, exAlunoRemovido.getTipoErro());

        // MS2 publica sala.removida -> oculta sala e processos abertos dela sem quebrar FKs
        assertTrue(consumer.processarMensagem("m-6", "sala.removida", "{\"id\": 20}"));
        assertTrue(service.listarSalas().isEmpty());
        assertTrue(service.listarProcessosAbertos().isEmpty());
    }

    @Test
    void deveLancarExcecaoParaPayloadMalformadoOuRoutingKeyInvalida() {
        JsonProcessingException jsonErr = assertThrows(
                JsonProcessingException.class,
                () -> consumer.processarMensagem("m-bad-1", "aluno.criado", "{json-quebrado")
        );
        assertEquals(AcaoFalha.ENVIAR_PARA_DLQ, EventConsumer.classificarFalha(jsonErr));

        IllegalArgumentException rkErr = assertThrows(
                IllegalArgumentException.class,
                () -> consumer.processarMensagem("m-bad-2", "desconhecido.evento", "{}")
        );
        assertEquals(AcaoFalha.ENVIAR_PARA_DLQ, EventConsumer.classificarFalha(rkErr));
    }

    @Test
    void deveEnviarDadosInvalidosDiretoParaDlqSemRequeue() {
        String alunoInvalidoJson = """
                {"id": 0, "nome": ""}
                """;

        RegraDeNegocioException ex = assertThrows(
                RegraDeNegocioException.class,
                () -> consumer.processarMensagem("m-inv-1", "aluno.criado", alunoInvalidoJson)
        );
        assertEquals(TipoErro.DADOS_INVALIDOS, ex.getTipoErro());
        assertEquals(AcaoFalha.ENVIAR_PARA_DLQ, EventConsumer.classificarFalha(ex));
    }

    @Test
    void deveReenfileirarEventoForaDeOrdemEErroDeBancoSemGravarDeduplicacao() throws Exception {
        String processoAntesDaSalaJson = """
                {"id": 501, "sala_id": 77, "professor_id": 300, "titulo": "Monitoria SO", "status": "ABERTO", "max_vagas": 2}
                """;
        String salaJson = """
                {"id": 77, "nome": "Sistemas Operacionais", "professor_id": 300, "professor_nome": "Prof. Carlos"}
                """;

        // Chegada fora de ordem: processo_seletivo antes de sala -> rollback inclui eventos_recebidos
        RegraDeNegocioException exSala = assertThrows(
                RegraDeNegocioException.class,
                () -> consumer.processarMensagem("m-ps-501", "processo_seletivo.publicado", processoAntesDaSalaJson)
        );
        assertEquals(TipoErro.SALA_NAO_ENCONTRADA, exSala.getTipoErro());
        assertEquals(AcaoFalha.REENFILEIRAR, EventConsumer.classificarFalha(exSala));
        assertEquals(0, service.contarEventosRecebidos());

        SQLException sqlErr = new SQLException("Lock wait timeout");
        assertEquals(AcaoFalha.REENFILEIRAR, EventConsumer.classificarFalha(sqlErr));

        // Quando a sala chega, o mesmo messageId do processo seletivo pode ser reprocessado com sucesso
        assertTrue(consumer.processarMensagem("m-sala-77", "sala.criada", salaJson));
        assertTrue(consumer.processarMensagem("m-ps-501", "processo_seletivo.publicado", processoAntesDaSalaJson));
        assertEquals(2, service.contarEventosRecebidos());
        assertEquals(1, service.listarProcessosAbertos().size());
        assertEquals(501, service.listarProcessosAbertos().get(0).id());
    }
}
