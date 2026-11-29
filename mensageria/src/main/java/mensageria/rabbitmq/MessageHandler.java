package mensageria.rabbitmq;

/**
 * Handler implementado por cada microsserviço para aplicar um evento recebido do RabbitMQ.
 *
 * <p>Convenções de tratamento de erro pelo {@link RabbitMQEventConsumer}:
 * <ul>
 *   <li>{@code JsonProcessingException}, {@code IllegalArgumentException} ou
 *       {@link DadosInvalidosException} → mensagem vai direto para a DLQ sem retry;</li>
 *   <li>{@code SQLException} ou {@link FalhaTransitoriaException} → mensagem vai para
 *       a fila de retry com TTL (até o limite configurado) antes da DLQ.</li>
 * </ul>
 */
@FunctionalInterface
public interface MessageHandler {

    void processar(String routingKey, String payloadJson) throws Exception;
}
