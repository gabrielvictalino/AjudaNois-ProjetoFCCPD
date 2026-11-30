package inscricao.messaging;

import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import inscricao.config.AppConfig;
import mensageria.ConexaoRabbitMQ;
import mensageria.Publicador;

import java.io.IOException;
import java.util.Objects;
import java.util.concurrent.TimeoutException;

/**
 * Publicador RabbitMQ do Microsserviço 4 integrado à biblioteca compartilhada
 * {@code atividade:mensageria:1.0} ({@code mensageria-simplificada}).
 *
 * <p>Delega a publicação para {@link Publicador} ({@code confirmSelect()}, {@code ReturnListener},
 * {@code mandatory = true}, {@code messageId}, {@code contentType = application/json},
 * {@code deliveryMode = 2} e {@code waitForConfirmsOrDie(5000)}). A topologia de exchanges,
 * filas e DLQs é provisionada centralmente em {@code rabbitmq/definitions.json}.
 */
public class RabbitMQEventPublisher implements EventPublisher {

    @FunctionalInterface
    interface ConnectionSupplier {
        Connection conectar() throws IOException, TimeoutException;
    }

    private final ConnectionSupplier connectionSupplier;
    private Connection connection;
    private Channel channel;
    private Publicador publicador;

    public RabbitMQEventPublisher(AppConfig config) {
        this(ConexaoRabbitMQ::conectar);
    }

    RabbitMQEventPublisher(ConnectionSupplier connectionSupplier) {
        this.connectionSupplier = Objects.requireNonNull(connectionSupplier, "connectionSupplier é obrigatório");
    }

    @Override
    public synchronized void publicar(String messageId, String exchange, String routingKey, String payloadJson)
            throws IOException, TimeoutException, InterruptedException {
        garantirPublicadorConectado();
        try {
            publicador.publicar(messageId, exchange, routingKey, payloadJson);
        } catch (IOException | TimeoutException e) {
            fecharSilenciosamente();
            throw e;
        }
    }

    private void garantirPublicadorConectado() throws IOException, TimeoutException {
        if (connection != null && connection.isOpen()
                && channel != null && channel.isOpen()
                && publicador != null) {
            return;
        }
        fecharSilenciosamente();

        connection = connectionSupplier.conectar();
        channel = connection.createChannel();
        publicador = new Publicador(channel);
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
        publicador = null;
        channel = null;
        connection = null;
    }

    @Override
    public synchronized void close() {
        fecharSilenciosamente();
    }
}
