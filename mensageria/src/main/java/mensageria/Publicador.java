package mensageria;

import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.Return;
import mensageria.config.MensageriaConfig;
import mensageria.rabbitmq.EventPublisher;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Publicador confiável de eventos JSON da biblioteca {@code atividade:mensageria:1.0}.
 *
 * <p>No construtor habilita {@code confirmSelect()} e registra {@code ReturnListener}.
 * Cada publicação envia {@code mandatory = true}, {@code messageId},
 * {@code contentType = application/json} e {@code deliveryMode = 2} (persistente),
 * aguardando confirmação do broker via {@code waitForConfirmsOrDie(5000)}.
 */
public class Publicador implements EventPublisher {

    public static final long CONFIRM_TIMEOUT_MS = 5_000L;

    private final Connection connection;
    private final boolean possuiConexao;
    private final Channel channel;
    private final AtomicReference<Return> mensagemRetornada = new AtomicReference<>();

    public Publicador(Connection connection) throws IOException {
        this(connection, false);
    }

    public Publicador(ConexaoRabbitMQ conexao) throws IOException, TimeoutException {
        this(Objects.requireNonNull(conexao, "conexao é obrigatória").criarConexao(), true);
    }

    public Publicador(MensageriaConfig config) throws IOException, TimeoutException {
        this(new ConexaoRabbitMQ(config));
    }

    private Publicador(Connection connection, boolean possuiConexao) throws IOException {
        this.connection = Objects.requireNonNull(connection, "connection é obrigatória");
        this.possuiConexao = possuiConexao;
        this.channel = this.connection.createChannel();
        this.channel.confirmSelect();
        this.channel.addReturnListener(retorno -> mensagemRetornada.compareAndSet(null, retorno));
    }

    /**
     * Publica um payload JSON já serializado com {@code messageId} numérico (ex.: ID da outbox).
     */
    public synchronized void publicar(long id, String exchange, String routingKey, String payloadJson)
            throws IOException, TimeoutException, InterruptedException {
        publicar(String.valueOf(id), exchange, routingKey, payloadJson);
    }

    /**
     * Publica um payload JSON já serializado com {@code messageId} único e Publisher Confirms.
     */
    @Override
    public synchronized void publicar(String messageId, String exchange, String routingKey, String payloadJson)
            throws IOException, TimeoutException, InterruptedException {
        if (exchange == null || exchange.isBlank()) {
            throw new IllegalArgumentException("exchange é obrigatória.");
        }
        if (routingKey == null || routingKey.isBlank()) {
            throw new IllegalArgumentException("routingKey é obrigatória.");
        }
        Objects.requireNonNull(payloadJson, "payloadJson é obrigatório.");

        String idEfetivo = (messageId == null || messageId.isBlank())
                ? UUID.randomUUID().toString()
                : messageId.trim();

        AMQP.BasicProperties props = construirPropriedades(idEfetivo);
        mensagemRetornada.set(null);

        channel.basicPublish(
                exchange,
                routingKey,
                true,
                props,
                payloadJson.getBytes(StandardCharsets.UTF_8)
        );
        channel.waitForConfirmsOrDie(CONFIRM_TIMEOUT_MS);

        Return retorno = mensagemRetornada.getAndSet(null);
        validarRetornoRoteamento(retorno, exchange, routingKey);
    }

    public static AMQP.BasicProperties construirPropriedades(String messageId) {
        return new AMQP.BasicProperties.Builder()
                .messageId(messageId)
                .contentType("application/json")
                .contentEncoding(StandardCharsets.UTF_8.name())
                .deliveryMode(2)
                .build();
    }

    public static void validarRetornoRoteamento(Return retorno, String exchange, String routingKey) throws IOException {
        if (retorno != null) {
            throw new IOException(String.format(
                    "Mensagem devolvida sem rota (mandatory=true): code=%d (%s), exchange='%s', routingKey='%s'",
                    retorno.getReplyCode(),
                    retorno.getReplyText(),
                    exchange,
                    routingKey
            ));
        }
    }

    @Override
    public synchronized void close() {
        try {
            if (channel != null && channel.isOpen()) {
                channel.close();
            }
        } catch (Exception ignored) {
        }
        if (possuiConexao) {
            try {
                if (connection != null && connection.isOpen()) {
                    connection.close();
                }
            } catch (Exception ignored) {
            }
        }
    }
}
