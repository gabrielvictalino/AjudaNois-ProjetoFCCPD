package mensageria.rabbitmq;

import java.util.Map;
import java.util.Objects;

/**
 * Convenções compartilhadas de exchanges, filas, routing keys, retry isolado e DLQ
 * para os 8 microsserviços do AjudaNois no RabbitMQ.
 */
public final class TopologiaRabbitMQ {

    private TopologiaRabbitMQ() {
    }

    /** Exchange principal de eventos de domínio (topic, durável). */
    public static final String EXCHANGE_EVENTOS = "ajudanois.events";

    /** Dead Letter Exchange compartilhada (direct, durável). */
    public static final String EXCHANGE_DLX = "ajudanois.dlx";

    public static final int RETRY_DELAY_PADRAO_MS = 2_000;
    public static final int MAX_RETRIES_PADRAO = 3;
    public static final int PREFETCH_PADRAO = 10;

    // Bindings padrão em ajudanois.events
    public static final String BINDING_COORDENADOR = "coordenador.*";
    public static final String BINDING_PROFESSOR = "professor.*";
    public static final String BINDING_ALUNO = "aluno.*";
    public static final String BINDING_SALA = "sala.*";
    public static final String BINDING_MATRICULA = "matricula.*";
    public static final String BINDING_PROCESSO_SELETIVO = "processo_seletivo.*";
    public static final String BINDING_INSCRICAO = "inscricao.*";
    public static final String BINDING_MONITOR = "monitor.*";
    public static final String BINDING_ATIVIDADE = "atividade.*";
    public static final String BINDING_RESPOSTA = "resposta.*";
    public static final String BINDING_RESULTADO = "resultado.*";

    // Routing keys oficiais
    public static final String RK_COORDENADOR_CRIADO = "coordenador.criado";
    public static final String RK_COORDENADOR_ATUALIZADO = "coordenador.atualizado";
    public static final String RK_PROFESSOR_CRIADO = "professor.criado";
    public static final String RK_PROFESSOR_ATUALIZADO = "professor.atualizado";
    public static final String RK_ALUNO_CRIADO = "aluno.criado";
    public static final String RK_ALUNO_ATUALIZADO = "aluno.atualizado";
    public static final String RK_SALA_CRIADA = "sala.criada";
    public static final String RK_SALA_ATUALIZADA = "sala.atualizada";
    public static final String RK_MATRICULA_CRIADA = "matricula.criada";
    public static final String RK_PROCESSO_PUBLICADO = "processo_seletivo.publicado";
    public static final String RK_PROCESSO_ENCERRADO = "processo_seletivo.encerrado";
    public static final String RK_INSCRICAO_CRIADA = "inscricao.criada";
    public static final String RK_INSCRICAO_CANCELADA = "inscricao.cancelada";
    public static final String RK_MONITOR_ACEITO = "monitor.aceito";
    public static final String RK_ATIVIDADE_CRIADA = "atividade.criada";
    public static final String RK_RESPOSTA_ENVIADA = "resposta.enviada";
    public static final String RK_RESULTADO_CALCULADO = "resultado.calculado";

    public static String normalizarServiceId(String serviceId) {
        if (serviceId == null || serviceId.isBlank()) {
            throw new IllegalArgumentException("serviceId não pode ser vazio.");
        }
        return serviceId.trim().toLowerCase();
    }

    public static String dlqQueue(String serviceId) {
        return normalizarServiceId(serviceId) + ".dlq";
    }

    public static String dlqRoutingKey(String serviceId) {
        return normalizarServiceId(serviceId) + ".dlq";
    }

    /** Exchange de retry isolado por microsserviço para evitar vazamento de mensagens entre serviços. */
    public static String retryExchange(String serviceId) {
        return normalizarServiceId(serviceId) + ".retry";
    }

    /** Exchange de retorno do retry TTL dedicado ao microsserviço. */
    public static String retryReturnExchange(String serviceId) {
        return normalizarServiceId(serviceId) + ".retry.return";
    }

    public static String retryQueue(String serviceId) {
        return normalizarServiceId(serviceId) + ".sync.retry";
    }

    public static String retryHeader(String serviceId) {
        return "x-" + normalizarServiceId(serviceId) + "-retry-count";
    }

    public static Map<String, Object> dlqArguments(String serviceId) {
        return Map.of(
                "x-dead-letter-exchange", EXCHANGE_DLX,
                "x-dead-letter-routing-key", dlqRoutingKey(serviceId)
        );
    }

    public static Map<String, Object> retryQueueArguments(String serviceId, int retryDelayMs) {
        return Map.of(
                "x-message-ttl", Math.max(100, retryDelayMs),
                "x-dead-letter-exchange", retryReturnExchange(serviceId)
        );
    }

    /**
     * Associação entre uma fila durável e sua binding key em {@link #EXCHANGE_EVENTOS}.
     *
     * @param fila         nome da fila durável (ex.: {@code ms8.alunos.sync})
     * @param bindingKey   padrão topic (ex.: {@code aluno.*})
     * @param dlqServiceId opcional: identificador do serviço dono da DLQ da fila (ex.: {@code ms6})
     *                     para que produtor e consumidor declarem exatamente os mesmos argumentos.
     */
    public record FilaBinding(String fila, String bindingKey, String dlqServiceId) {

        public FilaBinding {
            Objects.requireNonNull(fila, "fila é obrigatória");
            Objects.requireNonNull(bindingKey, "bindingKey é obrigatória");
            if (fila.isBlank() || bindingKey.isBlank()) {
                throw new IllegalArgumentException("fila e bindingKey não podem ser vazios.");
            }
        }

        public FilaBinding(String fila, String bindingKey) {
            this(fila, bindingKey, null);
        }

        public static FilaBinding comDlq(String fila, String bindingKey, String dlqServiceId) {
            return new FilaBinding(fila, bindingKey, normalizarServiceId(dlqServiceId));
        }
    }
}
