package mensageria.contratos;

import com.fasterxml.jackson.databind.ObjectMapper;
import mensageria.contratos.EventosDominio.*;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class EventosDominioTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void deveDesserializarAlunoSemLoginESemSenhaIgnorandoCamposExtras() throws Exception {
        String alunoMs1 = """
                {"id": 11, "nome": "Ana Paula", "campo_futuro": true}
                """;
        AlunoEvent aluno = mapper.readValue(alunoMs1, AlunoEvent.class);
        assertEquals(11, aluno.id());
        assertEquals("Ana Paula", aluno.nome());
        assertNull(aluno.login());

        RemocaoEvent remocao = mapper.readValue("{\"id\": 11}", RemocaoEvent.class);
        assertEquals(11, remocao.id());
    }

    @Test
    void deveSerializarEDesserializarContratosMs5EMs6EmSnakeCase() throws Exception {
        AtividadeCriadaEvent atividade = new AtividadeCriadaEvent(
                1, 10, 5, "2026-11-28T23:00:00Z",
                List.of(new QuestaoPublicaEvent(7, "Explique BFS", new BigDecimal("2.00")))
        );
        String atividadeJson = mapper.writeValueAsString(atividade);
        assertTrue(atividadeJson.contains("\"sala_id\":10"));
        assertTrue(atividadeJson.contains("\"monitor_id\":5"));
        assertTrue(atividadeJson.contains("\"data_envio\""));
        assertEquals(atividade, mapper.readValue(atividadeJson, AtividadeCriadaEvent.class));

        String respostaExemploPdf = """
                {
                  "resposta_id": "1b499b5d-6627-45fd-980b-1410b87561bb",
                  "atividade_id": 1,
                  "aluno_id": 11,
                  "enviada_em": "2026-11-28T23:00:00.120Z",
                  "respostas": {"7": "Busca em largura"}
                }
                """;
        RespostaEnviadaEvent resposta = mapper.readValue(respostaExemploPdf, RespostaEnviadaEvent.class);
        assertEquals("1b499b5d-6627-45fd-980b-1410b87561bb", resposta.respostaId());
        assertEquals(1, resposta.atividadeId());
        assertEquals(11, resposta.alunoId());
        assertEquals(Map.of("7", "Busca em largura"), resposta.respostas());

        CorrecaoRealizadaEvent correcao = new CorrecaoRealizadaEvent(
                1, 10, 5, 11, "1b499b5d-6627-45fd-980b-1410b87561bb",
                "2026-11-28T23:00:00.120Z", true, 1, new BigDecimal("2.00")
        );
        String correcaoJson = mapper.writeValueAsString(correcao);
        assertTrue(correcaoJson.contains("\"atividade_id\":1"));
        assertTrue(correcaoJson.contains("\"resposta_id\""));
        assertEquals(correcao, mapper.readValue(correcaoJson, CorrecaoRealizadaEvent.class));

        AtividadeFinalizadaEvent finalizada = new AtividadeFinalizadaEvent(1, 10, 5, 3);
        String finalizadaJson = mapper.writeValueAsString(finalizada);
        assertTrue(finalizadaJson.contains("\"total_correcoes\":3"));
        assertEquals(finalizada, mapper.readValue(finalizadaJson, AtividadeFinalizadaEvent.class));
    }

    @Test
    void deveAceitarSnakeCaseECamelCaseNosEventosDeSalaProcessoEInscricao() throws Exception {
        SalaEvent salaMinima = mapper.readValue("{\"id\": 10, \"nome\": \"FCCPD\"}", SalaEvent.class);
        assertEquals(10, salaMinima.id());
        assertNull(salaMinima.professorId());

        SalaEvent salaCamel = mapper.readValue(
                "{\"id\": 10, \"nome\": \"FCCPD\", \"professorId\": 100, \"professorNome\": \"Prof. Ricardo\"}",
                SalaEvent.class
        );
        assertEquals(100, salaCamel.professorId());
        assertEquals("Prof. Ricardo", salaCamel.professorNome());

        ProcessoSeletivoEvent psSnake = mapper.readValue(
                "{\"id\": 1001, \"sala_id\": 10, \"professor_id\": 100, \"titulo\": \"Monitoria\", \"status\": \"ABERTO\", \"max_vagas\": 2}",
                ProcessoSeletivoEvent.class
        );
        assertEquals(1001, psSnake.id());
        assertEquals(10, psSnake.salaId());
        assertEquals(2, psSnake.maxVagas());

        InscricaoCriadaEvent inscricao = new InscricaoCriadaEvent(
                1L, 11, "Ana", 1001, 10, "FCCPD", "INSCRITO", "2026-11-28T23:00:00Z"
        );
        String inscricaoJson = mapper.writeValueAsString(inscricao);
        assertTrue(inscricaoJson.contains("\"inscricao_id\":1"));
        assertTrue(inscricaoJson.contains("\"processo_seletivo_id\":1001"));
        assertEquals(inscricao, mapper.readValue(inscricaoJson, InscricaoCriadaEvent.class));
    }
}
