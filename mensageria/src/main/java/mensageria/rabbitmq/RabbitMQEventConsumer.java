package mensageria.rabbitmq;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.BuiltinExchangeType;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.ConnectionFactory;
import com.rabbitmq.client.DeliverCallback;
import mensageria.ConexaoRabbitMQ;
import mensageria.MensagemHandler;
import mensageria.MensagemRecebida;
import mensageria.config.MensageriaConfig;
import mensageria.rabbitmq.TopologiaRabbitMQ.FilaBinding;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Consumidor assíncrono RabbitMQ reutilizável para todos os microsserviços do AjudaNois.
 *
 * <p>Fornece automaticamente:
 * <ul>
 *   <li>Filas duráveis ligadas a {@code ajudanois.events};</li>
 *   <li>ACK manual ({@code autoAck = false}) e {@code basicQos};</li>
 *   <li>Malha de retry com TTL isolada por microsserviço ({@code <ms>.retry} → {@code <ms>.sync.retry}
 *       → {@code <ms>.retry.return}) para evitar vazamento entre serviços;</li>
 *   <li>Dead Letter Queue dedicada ({@code <ms>.dlq}) em {@code ajudanois.dlx};</li>
 *   <li>Reconexão automática caso o broker fique indisponível no startup.</li>
 * </ul>
 */
public class RabbitMQEventConsumer implements AutoCloseable {

    private static final long RECONNECT_DELAY_MS = 5_000L;

    public enum AcaoFalha {
        AGENDAR_RETRY,
        ENVIAR_PARA_DLQ
    }

    private final String serviceId;
    private final MensageriaConfig config;
    private final List<FilaBinding> bindings;
    private final MensagemHandler handler;
    private final int prefetch;
    private final int retryDelayMs;
    private final int maxRetries;
    private final AtomicBoolean rodando = new AtomicBoolean(false);

    private Thread workerThread;
    private volatile Connection connection;
    private volatile Channel channel;

    public RabbitMQEventConsumer(
            String serviceId,
            MensageriaConfig config,
            List<FilaBinding> bindings,
            MessageHandler handler
    ) {
        this(
                serviceId,
                config,
                bindings,
                handler,
                TopologiaRabbitMQ.PREFETCH_PADRAO,
                TopologiaRabbitMQ.RETRY_DELAY_PADRAO_MS,
                TopologiaRabbitMQ.MAX_RETRIES_PADRAO
        );
    }

    public RabbitMQEventConsumer(
            String serviceId,
            MensageriaConfig config,
            List<FilaBinding> bindings,
            MensagemHandler handler
    ) {
        this(
                serviceId,
                config,
                bindings,
                handler,
                TopologiaRabbitMQ.PREFETCH_PADRAO,
                TopologiaRabbitMQ.RETRY_DELAY_PADRAO_MS,
                TopologiaRabbitMQ.MAX_RETRIES_PADRAO
        );
    }

    public RabbitMQEventConsumer(
            String serviceId,
            MensageriaConfig config,
            List<FilaBinding> bindings,
            MessageHandler handler,
            int prefetch,
            int retryDelayMs,
            int maxRetries
    ) {
        this(
                serviceId,
                config,
                bindings,
                msg -> Objects.requireNonNull(handler, "handler é obrigatório").processar(msg.routingKey(), msg.payload()),
                prefetch,
                retryDelayMs,
                maxRetries
        );
    }

    public RabbitMQEventConsumer(
            String serviceId,
            MensageriaConfig config,
            List<FilaBinding> bindings,
            MensagemHandler handler,
            int prefetch,
            int retryDelayMs,
            int maxRetries
    ) {
        this.serviceId = TopologiaRabbitMQ.normalizarServiceId(serviceId);
        this.config = Objects.requireNonNull(config, "config é obrigatória");
        this.bindings = List.copyOf(Objects.requireNonNull(bindings, "bindings é obrigatório"));
        if (this.bindings.isEmpty()) {
            throw new IllegalArgumentException("Ao menos um FilaBinding deve ser informado.");
        }
        this.handler = Objects.requireNonNull(handler, "handler é obrigatório");
        this.prefetch = Math.max(1, prefetch);
        this.retryDelayMs = Math.max(100, retryDelayMs);
        this.maxRetries = Math.max(0, maxRetries);
    }

    public void iniciar() {
        if (!rodando.compareAndSet(false, true)) {
            return;
        }
        workerThread = new Thread(this::conectarEConsumirLoop, serviceId + "-rabbitmq-consumer");
        workerThread.setDaemon(true);
        workerThread.start();
    }

    /**
     * Executa diretamente o handler (útil para testes unitários sem broker).
     */
    public void processarMensagem(String routingKey, String payloadJson) throws Exception {
        processarMensagem(new MensagemRecebida(null, routingKey, payloadJson, 0L, false));
    }

    public void processarMensagem(MensagemRecebida mensagem) throws Exception {
        Objects.requireNonNull(mensagem, "mensagem é obrigatória");
        if (mensagem.routingKey() == null || mensagem.routingKey().isBlank()) {
            throw new IllegalArgumentException("Routing key vazia.");
        }
        handler.processar(mensagem);
    }

    public AcaoFalha classificarFalha(Throwable erro, int tentativasRetryAtuais) {
        return classificarFalha(erro, tentativasRetryAtuais, maxRetries);
    }

    public static AcaoFalha classificarFalha(Throwable erro, int tentativasRetryAtuais, int maxRetries) {
        if (erro instanceof JsonProcessingException
                || erro instanceof IllegalArgumentException
                || erro instanceof DadosInvalidosException) {
            return AcaoFalha.ENVIAR_PARA_DLQ;
        }
        if (erro instanceof SQLException || erro instanceof FalhaTransitoriaException) {
            return tentativasRetryAtuais < maxRetries
                    ? AcaoFalha.AGENDAR_RETRY
                    : AcaoFalha.ENVIAR_PARA_DLQ;
        }
        return AcaoFalha.ENVIAR_PARA_DLQ;
    }

    int extrairTentativasRetry(AMQP.BasicProperties properties) {
        if (properties == null || properties.getHeaders() == null) {
            return 0;
        }
        Object valor = properties.getHeaders().get(TopologiaRabbitMQ.retryHeader(serviceId));
        if (valor instanceof Number numero) {
            return Math.max(0, numero.intValue());
        }
        return 0;
    }

    AMQP.BasicProperties construirPropriedadesRetry(
            AMQP.BasicProperties originais,
            int proximaTentativa
    ) {
        Map<String, Object> headers = new HashMap<>();
        if (originais != null && originais.getHeaders() != null) {
            headers.putAll(originais.getHeaders());
        }
        headers.put(TopologiaRabbitMQ.retryHeader(serviceId), proximaTentativa);

        AMQP.BasicProperties.Builder builder = originais != null
                ? originais.builder()
                : new AMQP.BasicProperties.Builder();
        return builder
                .deliveryMode(2)
                .headers(headers)
                .build();
    }

    private void conectarEConsumirLoop() {
        while (rodando.get()) {
            try {
                ConnectionFactory factory = ConexaoRabbitMQ.criarFactory(config);

                connection = factory.newConnection(serviceId + "-consumer");
                channel = connection.createChannel();
                channel.basicQos(prefetch);

                Set<String> filasUnicas = declararTopologia(channel);
                registrarConsumidores(channel, filasUnicas);

                System.out.printf("[%s-CONSUMER] Conectado e escutando filas: %s%n",
                        serviceId.toUpperCase(), filasUnicas);
                return;
            } catch (Exception e) {
                if (!rodando.get()) {
                    return;
                }
                System.out.printf(
                        "[%s-CONSUMER] Broker indisponível (%s). Nova tentativa em %ds...%n",
                        serviceId.toUpperCase(), e.getMessage(), RECONNECT_DELAY_MS / 1000
                );
                try {
                    Thread.sleep(RECONNECT_DELAY_MS);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }

    private Set<String> declararTopologia(Channel ch) throws IOException {
        String dlqQueue = TopologiaRabbitMQ.dlqQueue(serviceId);
        String dlqRk = TopologiaRabbitMQ.dlqRoutingKey(serviceId);
        String retryEx = TopologiaRabbitMQ.retryExchange(serviceId);
        String retryReturnEx = TopologiaRabbitMQ.retryReturnExchange(serviceId);
        String retryQueue = TopologiaRabbitMQ.retryQueue(serviceId);

        ch.exchangeDeclare(TopologiaRabbitMQ.EXCHANGE_EVENTOS, BuiltinExchangeType.TOPIC, true);
        ch.exchangeDeclare(TopologiaRabbitMQ.EXCHANGE_DLX, BuiltinExchangeType.DIRECT, true);
        ch.exchangeDeclare(retryEx, BuiltinExchangeType.TOPIC, true);
        ch.exchangeDeclare(retryReturnEx, BuiltinExchangeType.TOPIC, true);

        ch.queueDeclare(dlqQueue, true, false, false, null);
        ch.queueBind(dlqQueue, TopologiaRabbitMQ.EXCHANGE_DLX, dlqRk);

        ch.queueDeclare(retryQueue, true, false, false,
                TopologiaRabbitMQ.retryQueueArguments(serviceId, retryDelayMs));
        ch.queueBind(retryQueue, retryEx, "#");

        Set<String> filasDeclaradas = new LinkedHashSet<>();
        for (FilaBinding binding : bindings) {
            if (filasDeclaradas.add(binding.fila())) {
                String dlqOwner = binding.dlqServiceId() != null ? binding.dlqServiceId() : serviceId;
                Map<String, Object> args = dlqOwner.isEmpty()
                        ? null
                        : TopologiaRabbitMQ.dlqArguments(dlqOwner);
                ch.queueDeclare(binding.fila(), true, false, false, args);
            }
            ch.queueBind(binding.fila(), TopologiaRabbitMQ.EXCHANGE_EVENTOS, binding.bindingKey());
            ch.queueBind(binding.fila(), retryReturnEx, binding.bindingKey());
        }
        return filasDeclaradas;
    }

    private void registrarConsumidores(Channel ch, Set<String> filasUnicas) throws IOException {
        String retryEx = TopologiaRabbitMQ.retryExchange(serviceId);

        DeliverCallback callback = (consumerTag, delivery) -> {
            long tag = delivery.getEnvelope().getDeliveryTag();
            String routingKey = delivery.getEnvelope().getRoutingKey();
            String messageId = delivery.getProperties() != null ? delivery.getProperties().getMessageId() : null;
            String body = new String(delivery.getBody(), StandardCharsets.UTF_8);
            int tentativasAtuais = extrairTentativasRetry(delivery.getProperties());
            MensagemRecebida mensagem = new MensagemRecebida(
                    messageId, routingKey, body, tag, delivery.getEnvelope().isRedeliver()
            );

            try {
                processarMensagem(mensagem);
                ch.basicAck(tag, false);
                System.out.printf("[%s-CONSUMER] Evento '%s' processado e confirmado (ACK).%n",
                        serviceId.toUpperCase(), routingKey);
            } catch (Exception erro) {
                AcaoFalha acao = classificarFalha(erro, tentativasAtuais);
                if (acao == AcaoFalha.AGENDAR_RETRY) {
                    int proximaTentativa = tentativasAtuais + 1;
                    AMQP.BasicProperties retryProps = construirPropriedadesRetry(
                            delivery.getProperties(),
                            proximaTentativa
                    );
                    try {
                        ch.basicPublish(retryEx, routingKey, retryProps, delivery.getBody());
                        ch.basicAck(tag, false);
                        System.out.printf(
                                "[%s-CONSUMER] Falha transitória em '%s' (tentativa %d/%d). Reagendado (%dms): %s%n",
                                serviceId.toUpperCase(), routingKey, proximaTentativa, maxRetries,
                                retryDelayMs, erro.getMessage()
                        );
                    } catch (IOException publishErr) {
                        boolean requeue = !delivery.getEnvelope().isRedeliver();
                        ch.basicNack(tag, false, requeue);
                    }
                } else {
                    System.out.printf(
                            "[%s-CONSUMER] Mensagem rejeitada em '%s' (tentativas=%d) enviada para DLQ: %s%n",
                            serviceId.toUpperCase(), routingKey, tentativasAtuais, erro.getMessage()
                    );
                    ch.basicNack(tag, false, false);
                }
            }
        };

        for (String fila : filasUnicas) {
            ch.basicConsume(fila, false, callback, tag -> {
            });
        }
    }

    @Override
    public void close() {
        rodando.set(false);
        if (workerThread != null) {
            workerThread.interrupt();
        }
        try {
            if (channel != null && channel.isOpen()) {
                channel.close();
            }
        } catch (Exception ignored) {
        }
        try {
            if (connection != null && connection.isOpen()) {
                connection.close();
            }
        } catch (Exception ignored) {
        }
    }
}
