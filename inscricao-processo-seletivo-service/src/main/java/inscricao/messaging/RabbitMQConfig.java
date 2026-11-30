package inscricao.messaging;

import java.util.Map;

/**
 * Topologia de exchanges, filas e routing keys do Microsserviço 4 no RabbitMQ,
 * alinhada ao provisionamento centralizado em {@code rabbitmq/definitions.json}.
 */
public final class RabbitMQConfig {

    private RabbitMQConfig() {
    }

    /** Exchange principal de eventos de domínio (topic, durável). */
    public static final String EXCHANGE_EVENTOS = "ajudanois.eventos";

    /** Dead Letter Exchange e fila de erros dedicadas do MS4 (alinhadas ao definitions.json). */
    public static final String EXCHANGE_DLX = "ajudanois.inscricao.dlx";
    public static final String QUEUE_DLQ = "inscricao.eventos.erros";
    public static final String ROUTING_KEY_DLQ = "inscricao.erro";

    /** Fila durável única do MS4 com múltiplos bindings. */
    public static final String QUEUE_EVENTOS = "inscricao.eventos";

    // Routing keys publicadas pelo Microsserviço 4 (consumidas pelo MS3 em processo_seletivo.eventos)
    public static final String RK_INSCRICAO_CRIADA = "inscricao.criada";
    public static final String RK_INSCRICAO_CANCELADA = "inscricao.cancelada";

    // Routing keys de remoção consumidas pelo Microsserviço 4
    public static final String RK_ALUNO_REMOVIDO = "aluno.removido";
    public static final String RK_SALA_REMOVIDA = "sala.removida";

    public static Map<String, Object> dlqArguments() {
        return Map.of(
                "x-dead-letter-exchange", EXCHANGE_DLX,
                "x-dead-letter-routing-key", ROUTING_KEY_DLQ
        );
    }
}
