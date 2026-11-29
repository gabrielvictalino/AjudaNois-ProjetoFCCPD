package mensageria;

/**
 * Representação imutável de uma mensagem recebida do RabbitMQ para processamento
 * com deduplicação por {@code messageId} e confirmação manual ({@code basicAck}/{@code basicNack}).
 */
public record MensagemRecebida(
        String messageId,
        String routingKey,
        String payload,
        long deliveryTag,
        boolean redelivered
) {
}
