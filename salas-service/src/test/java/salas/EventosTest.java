package salas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.core.JsonProcessingException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class EventosTest {

    /** Cópias de mentira: só anota o que o Eventos pediu, sem banco. */
    static class CopiasFalsas implements Copias {
        final List<String> chamadas = new ArrayList<>();

        @Override
        public void professorSalvo(String messageId, String routingKey, int id, String nome) {
            chamadas.add("professorSalvo:" + messageId + ":" + routingKey + ":" + id + ":" + nome);
        }

        @Override
        public void professorRemovido(String messageId, String routingKey, int id) {
            chamadas.add("professorRemovido:" + messageId + ":" + routingKey + ":" + id);
        }

        @Override
        public void alunoSalvo(String messageId, String routingKey, int id, String nome) {
            chamadas.add("alunoSalvo:" + messageId + ":" + routingKey + ":" + id + ":" + nome);
        }

        @Override
        public void alunoRemovido(String messageId, String routingKey, int id) {
            chamadas.add("alunoRemovido:" + messageId + ":" + routingKey + ":" + id);
        }

        @Override
        public void processoSeletivoAtualizado(String messageId, String routingKey, int id, int salaId,
                                               String status) {
            chamadas.add("processo:" + messageId + ":" + routingKey + ":" + id + ":" + salaId + ":" + status);
        }
    }

    private final CopiasFalsas copias = new CopiasFalsas();
    private final Eventos eventos = new Eventos(copias);

    @Test
    void professorCriadoIgnoraLoginESenhaEnviadosPeloMs1() throws Exception {
        eventos.processar("coordenador-1", "professor.criado",
            "{\"id\":5,\"nome\":\"Ana\",\"login\":\"ana\",\"senha\":\"123\"}");
        assertEquals(List.of("professorSalvo:coordenador-1:professor.criado:5:Ana"), copias.chamadas);
    }

    @Test
    void professorAtualizadoERemovido() throws Exception {
        eventos.processar("c-2", "professor.atualizado", "{\"id\":5,\"nome\":\"Ana Maria\"}");
        eventos.processar("c-3", "professor.removido", "{\"id\":5}");
        assertEquals(List.of("professorSalvo:c-2:professor.atualizado:5:Ana Maria",
            "professorRemovido:c-3:professor.removido:5"), copias.chamadas);
    }

    @Test
    void statusDoProcessoVemDaRoutingKeyEIgnoraOCampoStatus() throws Exception {
        eventos.processar("ps-1", "processo_seletivo.publicado",
            "{\"id\":1001,\"sala_id\":10,\"professor_id\":5,\"titulo\":\"x\",\"status\":\"QUALQUER\",\"max_vagas\":2}");
        eventos.processar("ps-2", "processo_seletivo.encerrado", "{\"id\":1001,\"sala_id\":10}");
        assertEquals(List.of("processo:ps-1:processo_seletivo.publicado:1001:10:ABERTO",
            "processo:ps-2:processo_seletivo.encerrado:1001:10:ENCERRADO"), copias.chamadas);
    }

    @Test
    void semMessageIdOuComMessageIdGigantePedeDescarte() {
        assertThrows(IllegalArgumentException.class,
            () -> eventos.processar(null, "professor.removido", "{\"id\":5}"));
        assertThrows(IllegalArgumentException.class,
            () -> eventos.processar(" ", "professor.removido", "{\"id\":5}"));
        assertThrows(IllegalArgumentException.class,
            () -> eventos.processar("x".repeat(192), "professor.removido", "{\"id\":5}"));
        assertTrue(copias.chamadas.isEmpty());
    }

    @Test
    void jsonInvalidoOuNaoObjetoPedeDescarte() {
        assertThrows(JsonProcessingException.class,
            () -> eventos.processar("m-1", "professor.removido", "{isto nao e json"));
        assertThrows(IllegalArgumentException.class,
            () -> eventos.processar("m-2", "professor.removido", "[1,2]"));
        assertTrue(copias.chamadas.isEmpty());
    }

    @Test
    void camposInvalidosPedemDescarte() {
        assertThrows(IllegalArgumentException.class,
            () -> eventos.processar("m-3", "professor.removido", "{}"));
        assertThrows(IllegalArgumentException.class,
            () -> eventos.processar("m-4", "professor.removido", "{\"id\":-1}"));
        assertThrows(IllegalArgumentException.class,
            () -> eventos.processar("m-5", "professor.removido", "{\"id\":\"5\"}"));
        assertThrows(IllegalArgumentException.class,
            () -> eventos.processar("m-6", "professor.criado", "{\"id\":5}"));
        assertThrows(IllegalArgumentException.class,
            () -> eventos.processar("m-7", "professor.criado", "{\"id\":5,\"nome\":\"  \"}"));
        assertThrows(IllegalArgumentException.class,
            () -> eventos.processar("m-8", "processo_seletivo.publicado", "{\"id\":1}"));
        assertTrue(copias.chamadas.isEmpty());
    }

    @Test
    void alunoCriadoAtualizadoERemovidoAtualizamACopia() throws Exception {
        eventos.processar("c-10", "aluno.criado", "{\"id\":11,\"nome\":\"Bruno\",\"login\":\"b\",\"senha\":\"x\"}");
        eventos.processar("c-11", "aluno.atualizado", "{\"id\":11,\"nome\":\"Bruno Lima\"}");
        eventos.processar("c-12", "aluno.removido", "{\"id\":11}");
        assertEquals(List.of("alunoSalvo:c-10:aluno.criado:11:Bruno",
            "alunoSalvo:c-11:aluno.atualizado:11:Bruno Lima",
            "alunoRemovido:c-12:aluno.removido:11"), copias.chamadas);
    }

    @Test
    void alunoSemNomePedeDescarte() {
        assertThrows(IllegalArgumentException.class,
            () -> eventos.processar("c-13", "aluno.criado", "{\"id\":11}"));
        assertTrue(copias.chamadas.isEmpty());
    }

    @Test
    void eventoDesconhecidoPedeDescarte() {
        IllegalArgumentException erro = assertThrows(IllegalArgumentException.class,
            () -> eventos.processar("m-9", "monitor.designado", "{\"id\":5}"));
        assertTrue(erro.getMessage().contains("monitor.designado"));
    }
}
