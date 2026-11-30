package salas;

import java.util.LinkedHashMap;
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

    /** Usado em {@code sala.removida}. */
    public static Map<String, Object> salaRemovida(int id) {
        Map<String, Object> dados = new LinkedHashMap<>();
        dados.put("id", id);
        return dados;
    }
}
