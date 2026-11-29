package mensageria.rabbitmq;

import java.util.Map;
import java.util.Objects;

/**
 * Convenções compartilhadas de exchanges, filas, routing keys e DLQs
 * do projeto AjudaNois no RabbitMQ, alinhadas a {@code rabbitmq/definitions.json}.
 */
public final class TopologiaRabbitMQ {

    private TopologiaRabbitMQ() {
    }

    /** Exchange principal de eventos de domínio (topic, durável). */
    public static final String EXCHANGE_EVENTOS = "ajudanois.eventos";

    /** Dead Letter Exchange compartilhada (direct, durável). */
    public static final String EXCHANGE_DLX = "ajudanois.dlx";

    public static final int RETRY_DELAY_PADRAO_MS = 2_000;
    public static final int MAX_RETRIES_PADRAO = 3;
    public static final int PREFETCH_PADRAO = 10;

    // Filas oficiais declaradas em rabbitmq/definitions.json
    public static final String QUEUE_MONITOR_EVENTOS = "monitor.eventos";
    public static final String QUEUE_MONITOR_DLQ = "monitor.eventos.erros";
    public static final String QUEUE_ALUNO_RESPOSTAS_EVENTOS = "aluno.respostas.eventos";
    public static final String QUEUE_ALUNO_RESPOSTAS_DLQ = "aluno.respostas.eventos.erros";
    public static final String QUEUE_INSCRICAO_EVENTOS = "inscricao.eventos";
    public static final String QUEUE_INSCRICAO_DLQ = "inscricao.eventos.erros";
    public static final String QUEUE_PROCESSO_SELETIVO_EVENTOS = "processo_seletivo.eventos";
    public static final String QUEUE_PROCESSO_SELETIVO_DLQ = "processo_seletivo.eventos.erros";

    // Bindings padrão em ajudanois.eventos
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
    public static final String BINDING_CORRECAO = "correcao.*";

    // Routing keys oficiais
    public static final String RK_COORDENADOR_CRIADO = "coordenador.criado";
    public static final String RK_COORDENADOR_ATUALIZADO = "coordenador.atualizado";
    public static final String RK_PROFESSOR_CRIADO = "professor.criado";
    public static final String RK_PROFESSOR_ATUALIZADO = "professor.atualizado";
    public static final String RK_PROFESSOR_REMOVIDO = "professor.removido";
    public static final String RK_ALUNO_CRIADO = "aluno.criado";
    public static final String RK_ALUNO_ATUALIZADO = "aluno.atualizado";
    public static final String RK_ALUNO_REMOVIDO = "aluno.removido";
    public static final String RK_SALA_CRIADA = "sala.criada";
    public static final String RK_SALA_ATUALIZADA = "sala.atualizada";
    public static final String RK_SALA_REMOVIDA = "sala.removida";
    public static final String RK_MATRICULA_CRIADA = "matricula.criada";
    public static final String RK_MATRICULA_REMOVIDA = "matricula.removida";
    public static final String RK_PROCESSO_PUBLICADO = "processo_seletivo.publicado";
    public static final String RK_PROCESSO_ENCERRADO = "processo_seletivo.encerrado";
    public static final String RK_INSCRICAO_CRIADA = "inscricao.criada";
    public static final String RK_INSCRICAO_CANCELADA = "inscricao.cancelada";
    public static final String RK_MONITOR_DESIGNADO = "monitor.designado";
    public static final String RK_MONITOR_REMOVIDO = "monitor.removido";
    public static final String RK_ATIVIDADE_CRIADA = "atividade.criada";
    public static final String RK_ATIVIDADE_FINALIZADA = "atividade.finalizada";
    public static final String RK_RESPOSTA_ENVIADA = "resposta.enviada";
    public static final String RK_CORRECAO_REALIZADA = "correcao.realizada";

    public static String normalizarServiceId(String serviceId) {
        if (serviceId == null || serviceId.isBlank()) {
            throw new IllegalArgumentException("serviceId não pode ser vazio.");
        }
        return serviceId.trim().toLowerCase();
    }

    public static String dlqQueue(String serviceId) {
        return normalizarServiceId(serviceId) + ".eventos.erros";
    }

    public static String dlqRoutingKey(String serviceId) {
        return normalizarServiceId(serviceId) + ".eventos.erros";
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
     * @param fila         nome da fila durável (ex.: {@code inscricao.eventos})
     * @param bindingKey   padrão topic (ex.: {@code aluno.*})
     * @param dlqServiceId opcional; se informado, a fila é declarada com DLQ do serviço indicado
     */
    public record FilaBinding(String fila, String bindingKey, String dlqServiceId) {

        public FilaBinding {
            if (fila == null || fila.isBlank()) {
                throw new IllegalArgumentException("fila não pode ser vazia.");
            }
            if (bindingKey == null || bindingKey.isBlank()) {
                throw new IllegalArgumentException("bindingKey não pode ser vazia.");
            }
            fila = fila.trim();
            bindingKey = bindingKey.trim();
            dlqServiceId = (dlqServiceId == null || dlqServiceId.isBlank())
                    ? null
                    : normalizarServiceId(dlqServiceId);
        }

        public FilaBinding(String fila, String bindingKey) {
            this(fila, bindingKey, null);
        }

        public static FilaBinding comDlq(String fila, String bindingKey, String dlqServiceId) {
            return new FilaBinding(fila, bindingKey, Objects.requireNonNull(dlqServiceId, "dlqServiceId é obrigatório"));
        }
    }
}
