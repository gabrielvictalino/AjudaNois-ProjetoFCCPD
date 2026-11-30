package inscricao.messaging;

/**
 * Abstração do publicador de eventos do MS4 (permite injeção de stub nos testes unitários).
 */
@FunctionalInterface
public interface EventPublisher extends AutoCloseable {

    void publicar(String messageId, String exchange, String routingKey, String payloadJson) throws Exception;

    @Override
    default void close() {
    }
}
