package mensageria.rabbitmq;

import com.rabbitmq.client.BuiltinExchangeType;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.ConnectionFactory;
import com.rabbitmq.client.MessageProperties;
import com.rabbitmq.client.Return;
import mensageria.config.MensageriaConfig;
import mensageria.rabbitmq.TopologiaRabbitMQ.FilaBinding;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Publicador RabbitMQ confiável com:
 * <ul>
 *   <li>Exchange principal ({@code ajudanois.events}) e filas duráveis de saída pré-declaradas;</li>
 *   <li>Mensagens persistentes ({@code deliveryMode = 2});</li>
 *   <li>Publisher Confirms ({@code confirmSelect} + {@code waitForConfirmsOrDie}) e
 *       {@code ReturnListener} para detectar mensagens não roteáveis ({@code mandatory = true})
 *       antes da marcação do outbox como publicado.</li>
 * </ul>
 */
public class RabbitMQEventPublisher implements EventPublisher {

    private static final long CONFIRM_TIMEOUT_MS = 5_000L;

    private final String serviceId;
    private final ConnectionFactory factory;
    private final List<FilaBinding> filasSaidaGarantidas;
    private final boolean mandatory;
    private final AtomicReference<Return> mensagemRetornada = new AtomicReference<>();
    private Connection connection;
    private Channel channel;

    public RabbitMQEventPublisher(
            String serviceId,
            MensageriaConfig config,
            List<FilaBinding> filasSaidaGarantidas
    ) {
        this(serviceId, config, filasSaidaGarantidas, true);
    }

    public RabbitMQEventPublisher(
            String serviceId,
            MensageriaConfig config,
            List<FilaBinding> filasSaidaGarantidas,
            boolean mandatory
    ) {
        this.serviceId = TopologiaRabbitMQ.normalizarServiceId(serviceId);
        Objects.requireNonNull(config, "config é obrigatória");
        this.filasSaidaGarantidas = filasSaidaGarantidas != null ? List.copyOf(filasSaidaGarantidas) : List.of();
        this.mandatory = mandatory;

        this.factory = new ConnectionFactory();
        this.factory.setHost(config.rabbitHost());
        this.factory.setPort(config.rabbitPort());
        this.factory.setUsername(config.rabbitUser());
        this.factory.setPassword(config.rabbitPassword());
        this.factory.setAutomaticRecoveryEnabled(true);
        this.factory.setNetworkRecoveryInterval(3_000);
        this.factory.setConnectionTimeout(5_000);
    }

    @Override
    public synchronized void publicar(String exchange, String routingKey, String payloadJson)
            throws IOException, TimeoutException, InterruptedException {
        garantirCanalConectado();
        mensagemRetornada.set(null);

        channel.basicPublish(
                exchange,
                routingKey,
                mandatory,
                MessageProperties.PERSISTENT_TEXT_PLAIN,
                payloadJson.getBytes(StandardCharsets.UTF_8)
        );
        channel.waitForConfirmsOrDie(CONFIRM_TIMEOUT_MS);

        if (mandatory) {
            // No RabbitMQ, basic.return chega antes de basic.ack quando mandatory=true falha no roteamento
            Return retorno = mensagemRetornada.getAndSet(null);
            validarRetornoRoteamento(retorno, exchange, routingKey);
        }
    }

    static void validarRetornoRoteamento(Return retorno, String exchange, String routingKey) throws IOException {
        if (retorno != null) {
            throw new IOException(String.format(
                    "Mensagem não roteável (mandatory=true): code=%d (%s), exchange='%s', routingKey='%s'",
                    retorno.getReplyCode(),
                    retorno.getReplyText(),
                    exchange,
                    routingKey
            ));
        }
    }

    private void garantirCanalConectado() throws IOException, TimeoutException {
        if (connection != null && connection.isOpen() && channel != null && channel.isOpen()) {
            return;
        }
        fecharSilenciosamente();

        connection = factory.newConnection(serviceId + "-publisher");
        channel = connection.createChannel();
        channel.confirmSelect();
        channel.addReturnListener(retorno -> mensagemRetornada.compareAndSet(null, retorno));

        channel.exchangeDeclare(TopologiaRabbitMQ.EXCHANGE_EVENTOS, BuiltinExchangeType.TOPIC, true);

        Set<String> dlqsDeclaradas = new HashSet<>();
        Set<String> filasDeclaradas = new HashSet<>();
        for (FilaBinding binding : filasSaidaGarantidas) {
            Map<String, Object> args = null;
            if (binding.dlqServiceId() != null) {
                if (dlqsDeclaradas.add(binding.dlqServiceId())) {
                    channel.exchangeDeclare(TopologiaRabbitMQ.EXCHANGE_DLX, BuiltinExchangeType.DIRECT, true);
                    channel.queueDeclare(TopologiaRabbitMQ.dlqQueue(binding.dlqServiceId()), true, false, false, null);
                    channel.queueBind(
                            TopologiaRabbitMQ.dlqQueue(binding.dlqServiceId()),
                            TopologiaRabbitMQ.EXCHANGE_DLX,
                            TopologiaRabbitMQ.dlqRoutingKey(binding.dlqServiceId())
                    );
                }
                args = TopologiaRabbitMQ.dlqArguments(binding.dlqServiceId());
            }

            if (filasDeclaradas.add(binding.fila())) {
                channel.queueDeclare(binding.fila(), true, false, false, args);
            }
            channel.queueBind(binding.fila(), TopologiaRabbitMQ.EXCHANGE_EVENTOS, binding.bindingKey());
        }
    }

    private void fecharSilenciosamente() {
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
        channel = null;
        connection = null;
    }

    @Override
    public synchronized void close() {
        fecharSilenciosamente();
    }
}
