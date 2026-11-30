package processoseletivo;

import java.util.LinkedHashMap;
import java.util.Map;

/** Corpo JSON (snake_case) dos eventos publicados pelo MS3, conforme o contrato lido por MS2, MS4 e MS5. */
public final class Payloads {
    private Payloads() {
    }

    /** {@code processo_seletivo.publicado} e {@code processo_seletivo.encerrado}. */
    public static Map<String, Object> processo(int id, int salaId, int professorId, String titulo, String status,
                                               int maxVagas) {
        Map<String, Object> dados = new LinkedHashMap<>();
        dados.put("id", id);
        dados.put("sala_id", salaId);
        dados.put("professor_id", professorId);
        dados.put("titulo", titulo);
        dados.put("status", status);
        dados.put("max_vagas", maxVagas);
        return dados;
    }

    /** {@code monitor.designado} e {@code monitor.removido}. */
    public static Map<String, Object> monitor(int alunoId, int salaId) {
        Map<String, Object> dados = new LinkedHashMap<>();
        dados.put("aluno_id", alunoId);
        dados.put("sala_id", salaId);
        return dados;
    }
}
