package mensageria.contratos;

import com.fasterxml.jackson.databind.ObjectMapper;
import mensageria.contratos.EventosDominio.*;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class EventosDominioTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void deveDesserializarIgnorandoCamposExtrasComoSenhaHash() throws Exception {
        String alunoJsonComExtra = """
                {"id": 1, "nome": "Ana Paula", "login": "ana.paula", "senhaHash": "$2a$10$abc", "campoFuturo": true}
                """;
        AlunoEvent aluno = mapper.readValue(alunoJsonComExtra, AlunoEvent.class);
        assertEquals(1, aluno.id());
        assertEquals("Ana Paula", aluno.nome());
        assertEquals("ana.paula", aluno.login());
        assertEquals("$2a$10$abc", aluno.senhaHash());
    }

    @Test
    void deveSerializarEDesserializarContratosDeAtividadeRespostaEResultado() throws Exception {
        AtividadeCriadaEvent atividade = new AtividadeCriadaEvent(
                50, 10, 1, "2026-11-28T12:10:00Z",
                List.of(new QuestaoPublicaEvent(101, "Questao 1", new BigDecimal("1.00")))
        );
        AtividadeCriadaEvent atividadeLida = mapper.readValue(
                mapper.writeValueAsString(atividade), AtividadeCriadaEvent.class
        );
        assertEquals(atividade, atividadeLida);

        RespostaEnviadaEvent resposta = new RespostaEnviadaEvent(
                "550e8400-e29b-41d4-a716-446655440000", 50, 2, "2026-11-28T12:15:00.123Z",
                List.of(new ItemRespostaEvent(101, "A"))
        );
        RespostaEnviadaEvent respostaLida = mapper.readValue(
                mapper.writeValueAsString(resposta), RespostaEnviadaEvent.class
        );
        assertEquals(resposta, respostaLida);

        ResultadoCalculadoEvent resultado = new ResultadoCalculadoEvent(
                "550e8400-e29b-41d4-a716-446655440000", 50, 2, true, 1, new BigDecimal("1.00")
        );
        ResultadoCalculadoEvent resultadoLido = mapper.readValue(
                mapper.writeValueAsString(resultado), ResultadoCalculadoEvent.class
        );
        assertEquals(resultado, resultadoLido);
    }

    @Test
    void deveManterCompatibilidadeComPayloadsDoMs4() throws Exception {
        String salaMs4Json = """
                {"id": 10, "nome": "Sistemas Distribuídos", "professorId": 100, "professorNome": "Prof. Ricardo"}
                """;
        SalaEvent sala = mapper.readValue(salaMs4Json, SalaEvent.class);
        assertEquals(10, sala.id());
        assertEquals("Prof. Ricardo", sala.professorNome());

        String psMs4Json = """
                {"id": 1001, "salaId": 10, "professorId": 100, "titulo": "Monitoria FCCPD", "status": "ABERTO", "maxVagas": 2}
                """;
        ProcessoSeletivoEvent ps = mapper.readValue(psMs4Json, ProcessoSeletivoEvent.class);
        assertEquals(1001, ps.id());
        assertEquals(2, ps.maxVagas());
    }
}
