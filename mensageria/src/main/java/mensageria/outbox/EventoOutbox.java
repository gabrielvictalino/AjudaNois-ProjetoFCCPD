package mensageria.outbox;

import java.time.Instant;

/**
 * Registro na tabela {@code eventos_outbox} presente em todos os 8 bancos do AjudaNois,
 * garantindo entrega at-least-once de eventos ao RabbitMQ.
 */
public record EventoOutbox(
        long id,
        String exchangeName,
        String routingKey,
        String payload,
        String status,
        int tentativas,
        String ultimoErro,
        Instant criadoEm,
        Instant publicadoEm
) {
}
