package mensageria.rabbitmq;

import java.util.UUID;

/**
 * Abstração para publicação de eventos no broker de mensageria com {@code messageId} único,
 * permitindo substituição determinística em testes unitários e simulações de falha.
 */
public interface EventPublisher extends AutoCloseable {

    void publicar(String messageId, String exchange, String routingKey, String payloadJson) throws Exception;

    default void publicar(String exchange, String routingKey, String payloadJson) throws Exception {
        publicar(UUID.randomUUID().toString(), exchange, routingKey, payloadJson);
    }

    @Override
    default void close() {
    }
}
