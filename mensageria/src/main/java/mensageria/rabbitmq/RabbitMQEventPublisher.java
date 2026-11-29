package mensageria.rabbitmq;

import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.BuiltinExchangeType;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.Return;
import mensageria.ConexaoRabbitMQ;
import mensageria.Publicador;
import mensageria.config.MensageriaConfig;
import mensageria.rabbitmq.TopologiaRabbitMQ.FilaBinding;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Publicador RabbitMQ confiável com reconexão sob demanda, {@code messageId} único,
 * {@code contentType = application/json}, {@code deliveryMode = 2} (persistente),
 * {@code Publisher Confirms} ({@code waitForConfirmsOrDie(5000)}) e {@code mandatory = true}.
 */
public class RabbitMQEventPublisher implements EventPublisher {

    private static final long CONFIRM_TIMEOUT_MS = Publicador.CONFIRM_TIMEOUT_MS;

    private final String serviceId;
    private final ConexaoRabbitMQ conexaoRabbitMQ;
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
        this.conexaoRabbitMQ = new ConexaoRabbitMQ(config);
        this.filasSaidaGarantidas = filasSaidaGarantidas != null ? List.copyOf(filasSaidaGarantidas) : List.of();
        this.mandatory = mandatory;
    }

    @Override
    public synchronized void publicar(String messageId, String exchange, String routingKey, String payloadJson)
            throws IOException, TimeoutException, InterruptedException {
        garantirCanalConectado();
        mensagemRetornada.set(null);

        String idEfetivo = (messageId == null || messageId.isBlank())
                ? UUID.randomUUID().toString()
                : messageId.trim();
        AMQP.BasicProperties props = Publicador.construirPropriedades(idEfetivo);

        channel.basicPublish(
                exchange,
                routingKey,
                mandatory,
                props,
                payloadJson.getBytes(StandardCharsets.UTF_8)
        );
        channel.waitForConfirmsOrDie(CONFIRM_TIMEOUT_MS);

        if (mandatory) {
            Return retorno = mensagemRetornada.getAndSet(null);
            validarRetornoRoteamento(retorno, exchange, routingKey);
        }
    }

    static void validarRetornoRoteamento(Return retorno, String exchange, String routingKey) throws IOException {
        Publicador.validarRetornoRoteamento(retorno, exchange, routingKey);
    }

    private void garantirCanalConectado() throws IOException, TimeoutException {
        if (connection != null && connection.isOpen() && channel != null && channel.isOpen()) {
            return;
        }
        fecharSilenciosamente();

        connection = conexaoRabbitMQ.criarConexao(serviceId + "-publisher");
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
