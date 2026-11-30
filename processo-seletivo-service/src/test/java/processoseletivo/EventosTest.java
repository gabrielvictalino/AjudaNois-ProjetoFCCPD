package processoseletivo;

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
        public void professorSalvo(String m, String rk, int id, String nome) {
            chamadas.add("professorSalvo:" + m + ":" + id + ":" + nome);
        }

        @Override
        public void professorRemovido(String m, String rk, int id) {
            chamadas.add("professorRemovido:" + m + ":" + id);
        }

        @Override
        public void alunoSalvo(String m, String rk, int id, String nome) {
            chamadas.add("alunoSalvo:" + m + ":" + id + ":" + nome);
        }

        @Override
        public void alunoRemovido(String m, String rk, int id) {
            chamadas.add("alunoRemovido:" + m + ":" + id);
        }

        @Override
        public void salaSalva(String m, String rk, int id, String nome, Integer professorId, String professorNome,
                              Integer versao) {
            chamadas.add("salaSalva:" + m + ":" + id + ":" + nome + ":" + professorId + ":" + professorNome + ":"
                + versao);
        }

        @Override
        public void salaRemovida(String m, String rk, int id) {
            chamadas.add("salaRemovida:" + m + ":" + id);
        }

        @Override
        public void inscricaoCriada(String m, String rk, long inscricaoId, int alunoId, int processoId) {
            chamadas.add("inscricaoCriada:" + m + ":" + inscricaoId + ":" + alunoId + ":" + processoId);
        }

        @Override
        public void inscricaoCancelada(String m, String rk, long inscricaoId, int alunoId, int processoId) {
            chamadas.add("inscricaoCancelada:" + m + ":" + inscricaoId + ":" + alunoId + ":" + processoId);
        }
    }

    private final CopiasFalsas copias = new CopiasFalsas();
    private final Eventos eventos = new Eventos(copias);

    @Test
    void alunoEProfessorIgnoramLoginESenhaEnviadosPeloMs1() throws Exception {
        eventos.processar("c-1", "aluno.criado", "{\"id\":11,\"nome\":\"Ana\",\"login\":\"ana\",\"senha\":\"x\"}");
        eventos.processar("c-2", "professor.atualizado", "{\"id\":5,\"nome\":\"Bia\",\"login\":\"b\",\"senha\":\"y\"}");
        eventos.processar("c-3", "aluno.removido", "{\"id\":11}");
        eventos.processar("c-4", "professor.removido", "{\"id\":5}");
        assertEquals(List.of("alunoSalvo:c-1:11:Ana", "professorSalvo:c-2:5:Bia", "alunoRemovido:c-3:11",
            "professorRemovido:c-4:5"), copias.chamadas);
    }

    @Test
    void salaCompletaDoMs2() throws Exception {
        eventos.processar("s-1", "sala.criada",
            "{\"id\":10,\"nome\":\"FCCPD\",\"professor_id\":5,\"professor_nome\":\"Bia\",\"versao\":3}");
        assertEquals(List.of("salaSalva:s-1:10:FCCPD:5:Bia:3"), copias.chamadas);
    }

    @Test
    void salaSoComIdENomeAceitaCamposOpcionaisAusentesOuNulos() throws Exception {
        eventos.processar("s-2", "sala.atualizada", "{\"id\":10,\"nome\":\"FCCPD\"}");
        eventos.processar("s-3", "sala.atualizada",
            "{\"id\":10,\"nome\":\"FCCPD\",\"professor_id\":null,\"professor_nome\":null,\"versao\":null}");
        assertEquals(List.of("salaSalva:s-2:10:FCCPD:null:null:null", "salaSalva:s-3:10:FCCPD:null:null:null"),
            copias.chamadas);
    }

    @Test
    void salaComCampoOpcionalPresenteMasInvalidoPedeDescarte() {
        assertThrows(IllegalArgumentException.class,
            () -> eventos.processar("s-4", "sala.criada", "{\"id\":10,\"nome\":\"F\",\"professor_id\":\"cinco\"}"));
        assertThrows(IllegalArgumentException.class,
            () -> eventos.processar("s-5", "sala.criada", "{\"id\":10,\"nome\":\"F\",\"versao\":0}"));
        assertTrue(copias.chamadas.isEmpty());
    }

    @Test
    void salaRemovida() throws Exception {
        eventos.processar("s-6", "sala.removida", "{\"id\":10}");
        assertEquals(List.of("salaRemovida:s-6:10"), copias.chamadas);
    }

    @Test
    void inscricoesDoMs4() throws Exception {
        eventos.processar("i-1", "inscricao.criada",
            "{\"inscricao_id\":3000000000,\"aluno_id\":11,\"aluno_nome\":\"Ana\",\"processo_seletivo_id\":1001,"
                + "\"sala_id\":10,\"sala_nome\":\"X\",\"status\":\"INSCRITO\",\"data_inscricao\":\"2026-11-28T23:00:00Z\"}");
        eventos.processar("i-2", "inscricao.cancelada",
            "{\"inscricao_id\":7,\"aluno_id\":11,\"processo_seletivo_id\":1001,\"sala_id\":10,\"cancelado_em\":\"x\"}");
        assertEquals(List.of("inscricaoCriada:i-1:3000000000:11:1001", "inscricaoCancelada:i-2:7:11:1001"),
            copias.chamadas);
    }

    @Test
    void inscricaoSemCamposObrigatoriosPedeDescarte() {
        assertThrows(IllegalArgumentException.class,
            () -> eventos.processar("i-3", "inscricao.criada", "{\"aluno_id\":11,\"processo_seletivo_id\":1}"));
        assertThrows(IllegalArgumentException.class,
            () -> eventos.processar("i-4", "inscricao.cancelada", "{\"inscricao_id\":1,\"aluno_id\":11}"));
        assertTrue(copias.chamadas.isEmpty());
    }

    @Test
    void entradaInvalidaPedeDescarte() {
        assertThrows(IllegalArgumentException.class, () -> eventos.processar(null, "sala.removida", "{\"id\":1}"));
        assertThrows(JsonProcessingException.class, () -> eventos.processar("x-1", "sala.removida", "{quebrado"));
        assertThrows(IllegalArgumentException.class, () -> eventos.processar("x-2", "sala.removida", "\"texto\""));
        assertThrows(IllegalArgumentException.class, () -> eventos.processar("x-3", "sala.removida", "{\"id\":0}"));
        assertThrows(IllegalArgumentException.class, () -> eventos.processar("x-4", "aluno.criado", "{\"id\":1}"));
        assertTrue(copias.chamadas.isEmpty());
    }

    @Test
    void eventoDesconhecidoPedeDescarte() {
        IllegalArgumentException erro = assertThrows(IllegalArgumentException.class,
            () -> eventos.processar("x-5", "monitor.designado", "{\"aluno_id\":1,\"sala_id\":2}"));
        assertTrue(erro.getMessage().contains("monitor.designado"));
    }
}
