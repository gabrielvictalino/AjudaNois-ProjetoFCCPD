package salas;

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
            // O status vem da routing key: não depende de o produtor preencher o campo.
            case "processo_seletivo.publicado" ->
                copias.processoSeletivoAtualizado(messageId, routingKey, inteiro(dados, "id"),
                    inteiro(dados, "sala_id"), "ABERTO");
            case "processo_seletivo.encerrado" ->
                copias.processoSeletivoAtualizado(messageId, routingKey, inteiro(dados, "id"),
                    inteiro(dados, "sala_id"), "ENCERRADO");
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

    private static String texto(JsonNode dados, String campo, int max) {
        JsonNode valor = dados.get(campo);
        if (valor == null || !valor.isTextual() || valor.textValue().isBlank() || valor.textValue().length() > max) {
            throw new IllegalArgumentException(campo + " deve ser um texto de 1 a " + max + " caracteres.");
        }
        return valor.textValue();
    }
}
