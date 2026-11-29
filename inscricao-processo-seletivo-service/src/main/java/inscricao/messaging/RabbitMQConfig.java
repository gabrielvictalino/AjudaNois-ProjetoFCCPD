package inscricao.messaging;

import mensageria.rabbitmq.TopologiaRabbitMQ;

import java.util.Map;

/**
 * Topologia de exchanges, filas e routing keys do Microsserviço 4 no RabbitMQ,
 * alinhada à biblioteca {@code atividade:mensageria:1.0} e a {@code rabbitmq/definitions.json}.
 */
public final class RabbitMQConfig {

    private RabbitMQConfig() {
    }

    /** Exchange principal de eventos de domínio (topic, durável). */
    public static final String EXCHANGE_EVENTOS = TopologiaRabbitMQ.EXCHANGE_EVENTOS;

    /** Dead Letter Exchange para mensagens malformadas ou rejeitadas sem requeue. */
    public static final String EXCHANGE_DLX = TopologiaRabbitMQ.EXCHANGE_DLX;
    public static final String QUEUE_DLQ = TopologiaRabbitMQ.QUEUE_INSCRICAO_DLQ;
    public static final String ROUTING_KEY_DLQ = TopologiaRabbitMQ.QUEUE_INSCRICAO_DLQ;

    /** Fila durável única do MS4 com múltiplos bindings (alinhada ao padrão de MS5 e MS6). */
    public static final String QUEUE_EVENTOS = TopologiaRabbitMQ.QUEUE_INSCRICAO_EVENTOS;

    // Bindings de entrada do Microsserviço 4
    public static final String BINDING_ALUNO = TopologiaRabbitMQ.BINDING_ALUNO;
    public static final String BINDING_SALA = TopologiaRabbitMQ.BINDING_SALA;
    public static final String BINDING_PROCESSO_SELETIVO = TopologiaRabbitMQ.BINDING_PROCESSO_SELETIVO;

    // Fila durável de saída para que eventos de inscrição tenham rota garantida mesmo se MS3 estiver offline
    public static final String QUEUE_INSCRICOES_SAIDA = TopologiaRabbitMQ.QUEUE_PROCESSO_SELETIVO_EVENTOS;
    public static final String QUEUE_INSCRICOES_SAIDA_DLQ = TopologiaRabbitMQ.QUEUE_PROCESSO_SELETIVO_DLQ;
    public static final String BINDING_INSCRICAO = TopologiaRabbitMQ.BINDING_INSCRICAO;

    // Routing keys publicadas pelo Microsserviço 4
    public static final String RK_INSCRICAO_CRIADA = TopologiaRabbitMQ.RK_INSCRICAO_CRIADA;
    public static final String RK_INSCRICAO_CANCELADA = TopologiaRabbitMQ.RK_INSCRICAO_CANCELADA;

    // Routing keys de remoção consumidas pelo Microsserviço 4
    public static final String RK_ALUNO_REMOVIDO = TopologiaRabbitMQ.RK_ALUNO_REMOVIDO;
    public static final String RK_SALA_REMOVIDA = TopologiaRabbitMQ.RK_SALA_REMOVIDA;

    public static Map<String, Object> dlqArguments() {
        return Map.of(
                "x-dead-letter-exchange", EXCHANGE_DLX,
                "x-dead-letter-routing-key", ROUTING_KEY_DLQ
        );
    }

    public static Map<String, Object> dlqArgumentsSaida() {
        return Map.of(
                "x-dead-letter-exchange", EXCHANGE_DLX,
                "x-dead-letter-routing-key", QUEUE_INSCRICOES_SAIDA_DLQ
        );
    }
}
