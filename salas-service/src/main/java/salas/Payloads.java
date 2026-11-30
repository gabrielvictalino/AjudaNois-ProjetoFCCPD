package salas;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Corpo JSON (snake_case) dos eventos publicados pelo MS2. Os campos {@code id}, {@code nome},
 * {@code professor_id} e {@code professor_nome} seguem o contrato lido por MS3, MS4, MS5, MS6 e MS8;
 * {@code versao} é extra e permite ao consumidor descartar uma atualização que chegou atrasada.
 */
public final class Payloads {
    private Payloads() {
    }

    /** Usado em {@code sala.criada} e {@code sala.atualizada}. */
    public static Map<String, Object> sala(int id, String nome, int professorId, String professorNome, int versao) {
        Map<String, Object> dados = new LinkedHashMap<>();
        dados.put("id", id);
        dados.put("nome", nome);
        dados.put("professor_id", professorId);
        dados.put("professor_nome", professorNome);
        dados.put("versao", versao);
        return dados;
    }

    /**
     * Usado em {@code sala.criada} quando a sala já nasce com alunos: mesmo contrato de
     * {@link #sala} mais a lista {@code alunos_ids}.
     */
    public static Map<String, Object> salaComAlunos(int id, String nome, int professorId, String professorNome,
                                                    int versao, List<Integer> alunosIds) {
        Map<String, Object> dados = sala(id, nome, professorId, professorNome, versao);
        dados.put("alunos_ids", List.copyOf(alunosIds));
        return dados;
    }

    /** Usado em {@code matricula.criada}: contrato lido pelo MS6 (aluno_id, sala_id). */
    public static Map<String, Object> matricula(int alunoId, int salaId) {
        Map<String, Object> dados = new LinkedHashMap<>();
        dados.put("aluno_id", alunoId);
        dados.put("sala_id", salaId);
        return dados;
    }

    /** Usado em {@code sala.removida}. */
    public static Map<String, Object> salaRemovida(int id) {
        Map<String, Object> dados = new LinkedHashMap<>();
        dados.put("id", id);
        return dados;
    }
}
