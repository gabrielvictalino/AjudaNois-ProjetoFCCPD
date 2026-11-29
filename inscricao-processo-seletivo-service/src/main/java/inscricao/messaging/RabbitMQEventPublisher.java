package inscricao.messaging;

import com.rabbitmq.client.BuiltinExchangeType;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.Return;
import inscricao.config.AppConfig;
import mensageria.ConexaoRabbitMQ;
import mensageria.Publicador;

import java.io.IOException;
import java.util.concurrent.TimeoutException;

/**
 * Publicador RabbitMQ do Microsserviço 4 integrado à biblioteca {@code atividade:mensageria:1.0}.
 *
 * <p>Delega a publicação para {@link Publicador} ({@code confirmSelect()}, {@code ReturnListener},
 * {@code mandatory = true}, {@code messageId}, {@code contentType = application/json},
 * {@code deliveryMode = 2} e {@code waitForConfirmsOrDie(5000)}).
 */
public class RabbitMQEventPublisher implements EventPublisher {

    private final ConexaoRabbitMQ conexaoRabbitMQ;
    private Connection connection;
    private Publicador publicador;

    public RabbitMQEventPublisher(AppConfig config) {
        this.conexaoRabbitMQ = new ConexaoRabbitMQ(config.toMensageriaConfig());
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

    static void validarRetornoRoteamento(Return retorno, String exchange, String routingKey) throws IOException {
        Publicador.validarRetornoRoteamento(retorno, exchange, routingKey);
    }

    private void garantirPublicadorConectado() throws IOException, TimeoutException {
        if (connection != null && connection.isOpen() && publicador != null) {
            return;
        }
        fecharSilenciosamente();

        connection = conexaoRabbitMQ.criarConexao("ms4-inscricao-publisher");
        garantirTopologiaSaida(connection);
        publicador = new Publicador(connection);
    }

    private void garantirTopologiaSaida(Connection conn) throws IOException {
        try (Channel setupChannel = conn.createChannel()) {
            setupChannel.exchangeDeclare(RabbitMQConfig.EXCHANGE_EVENTOS, BuiltinExchangeType.TOPIC, true);
            setupChannel.exchangeDeclare(RabbitMQConfig.EXCHANGE_DLX, BuiltinExchangeType.DIRECT, true);

            setupChannel.queueDeclare(RabbitMQConfig.QUEUE_INSCRICOES_SAIDA_DLQ, true, false, false, null);
            setupChannel.queueBind(
                    RabbitMQConfig.QUEUE_INSCRICOES_SAIDA_DLQ,
                    RabbitMQConfig.EXCHANGE_DLX,
                    RabbitMQConfig.QUEUE_INSCRICOES_SAIDA_DLQ
            );

            setupChannel.queueDeclare(
                    RabbitMQConfig.QUEUE_INSCRICOES_SAIDA,
                    true,
                    false,
                    false,
                    RabbitMQConfig.dlqArgumentsSaida()
            );
            setupChannel.queueBind(
                    RabbitMQConfig.QUEUE_INSCRICOES_SAIDA,
                    RabbitMQConfig.EXCHANGE_EVENTOS,
                    RabbitMQConfig.BINDING_INSCRICAO
            );
        } catch (TimeoutException e) {
            throw new IOException("Timeout ao fechar canal de setup da topologia de saída.", e);
        }
    }

    private void fecharSilenciosamente() {
        try {
            if (publicador != null) {
                publicador.close();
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
        connection = null;
    }

    @Override
    public synchronized void close() {
        fecharSilenciosamente();
    }
}
