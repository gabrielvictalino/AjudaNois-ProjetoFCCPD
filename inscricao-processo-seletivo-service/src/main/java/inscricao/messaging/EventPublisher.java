package inscricao.messaging;

/**
 * Abstração do publicador de eventos do MS4, estendendo {@link mensageria.rabbitmq.EventPublisher}
 * da biblioteca compartilhada {@code atividade:mensageria:1.0}.
 */
public interface EventPublisher extends mensageria.rabbitmq.EventPublisher {
}
