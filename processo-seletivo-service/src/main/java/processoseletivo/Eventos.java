package processoseletivo;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Valida um evento recebido e o encaminha para a atualização da cópia certa.
 *
 * <p>Erro de conteúdo (JSON inválido, campo ausente, evento desconhecido) lança
 * {@link IllegalArgumentException} ou {@code JsonProcessingException}: o {@link Mensageria} manda a
 * mensagem para a fila de erros. Qualquer outra exceção (ex.: banco fora do ar) é temporária e a
 * mensagem volta para a fila para ser repetida. Campos que não interessam (ex.: login e senha que o
 * MS1 envia) são ignorados.
 */
public class Eventos {
    private static final ObjectMapper JSON = new ObjectMapper();
    private final Copias copias;

    public Eventos(Copias copias) {
        this.copias = copias;
    }

    public void processar(String messageId, String routingKey, String payload) throws Exception {
        if (messageId == null || messageId.isBlank() || messageId.length() > 191) {
            throw new IllegalArgumentException("messageId obrigatório, com até 191 caracteres.");
        }
        if (routingKey == null || routingKey.isBlank()) {
            throw new IllegalArgumentException("Routing key ausente.");
        }
        JsonNode dados = JSON.readTree(payload);
        if (dados == null || !dados.isObject()) {
            throw new IllegalArgumentException("O corpo do evento deve ser um objeto JSON.");
        }
        switch (routingKey) {
            case "professor.criado", "professor.atualizado" ->
                copias.professorSalvo(messageId, routingKey, inteiro(dados, "id"), texto(dados, "nome", 150));
            case "professor.removido" ->
                copias.professorRemovido(messageId, routingKey, inteiro(dados, "id"));
            case "aluno.criado", "aluno.atualizado" ->
                copias.alunoSalvo(messageId, routingKey, inteiro(dados, "id"), texto(dados, "nome", 150));
            case "aluno.removido" ->
                copias.alunoRemovido(messageId, routingKey, inteiro(dados, "id"));
            case "sala.criada", "sala.atualizada" ->
                copias.salaSalva(messageId, routingKey, inteiro(dados, "id"), texto(dados, "nome", 150),
                    inteiroOpcional(dados, "professor_id"), textoOpcional(dados, "professor_nome", 150),
                    inteiroOpcional(dados, "versao"));
            case "sala.removida" ->
                copias.salaRemovida(messageId, routingKey, inteiro(dados, "id"));
            case "inscricao.criada" ->
                copias.inscricaoCriada(messageId, routingKey, longo(dados, "inscricao_id"),
                    inteiro(dados, "aluno_id"), inteiro(dados, "processo_seletivo_id"));
            case "inscricao.cancelada" ->
                copias.inscricaoCancelada(messageId, routingKey, longo(dados, "inscricao_id"),
                    inteiro(dados, "aluno_id"), inteiro(dados, "processo_seletivo_id"));
            default -> throw new IllegalArgumentException("Evento não suportado: " + routingKey);
        }
    }

    private static int inteiro(JsonNode dados, String campo) {
        JsonNode valor = dados.get(campo);
        if (valor == null || !valor.isIntegralNumber() || !valor.canConvertToInt() || valor.intValue() <= 0) {
            throw new IllegalArgumentException(campo + " deve ser um inteiro positivo.");
        }
        return valor.intValue();
    }

    private static long longo(JsonNode dados, String campo) {
        JsonNode valor = dados.get(campo);
        if (valor == null || !valor.isIntegralNumber() || !valor.canConvertToLong() || valor.longValue() <= 0) {
            throw new IllegalArgumentException(campo + " deve ser um inteiro positivo.");
        }
        return valor.longValue();
    }

    /** Ausente ou {@code null} vale {@code null}; presente e inválido é erro. */
    private static Integer inteiroOpcional(JsonNode dados, String campo) {
        JsonNode valor = dados.get(campo);
        if (valor == null || valor.isNull()) {
            return null;
        }
        return inteiro(dados, campo);
    }

    private static String texto(JsonNode dados, String campo, int max) {
        JsonNode valor = dados.get(campo);
        if (valor == null || !valor.isTextual() || valor.textValue().isBlank() || valor.textValue().length() > max) {
            throw new IllegalArgumentException(campo + " deve ser um texto de 1 a " + max + " caracteres.");
        }
        return valor.textValue();
    }

    private static String textoOpcional(JsonNode dados, String campo, int max) {
        JsonNode valor = dados.get(campo);
        if (valor == null || valor.isNull()) {
            return null;
        }
        return texto(dados, campo, max);
    }
}
