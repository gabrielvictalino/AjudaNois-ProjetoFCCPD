package mensageria;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.DeliverCallback;
import com.rabbitmq.client.GetResponse;
import mensageria.config.MensageriaConfig;
import mensageria.rabbitmq.DadosInvalidosException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.concurrent.TimeoutException;

/**
 * Consumidor RabbitMQ com ACK manual ({@code autoAck = false}) da biblioteca {@code atividade:mensageria:1.0}.
 *
 * <p>Oferece tanto o modo orientado a eventos ({@link #consumir(String, MensagemHandler)} com
 * {@code basicConsume}) quanto o modo por polling controlado ({@link #receberUm(String, MensagemHandler)} e
 * {@link #consumirLote(String, int, MensagemHandler)} com {@code basicGet(fila, false)}), diferenciando:
 * <ul>
 *   <li>Payload inválido ({@code JsonProcessingException}, {@code IllegalArgumentException},
 *       {@link DadosInvalidosException}) → {@code basicNack(tag, false, false)} (encaminha para DLQ);</li>
 *   <li>Falha temporária (banco indisponível, erro transitório) → {@code basicNack(tag, false, true)} (requeue).</li>
 * </ul>
 */
public class Consumidor implements AutoCloseable {

    private final Connection connection;
    private final boolean possuiConexao;
    private final Channel channel;

    public Consumidor(Connection connection) throws IOException {
        this(connection, false);
    }

    public Consumidor(ConexaoRabbitMQ conexao) throws IOException, TimeoutException {
        this(Objects.requireNonNull(conexao, "conexao é obrigatória").criarConexao(), true);
    }

    public Consumidor(MensageriaConfig config) throws IOException, TimeoutException {
        this(new ConexaoRabbitMQ(config));
    }

    private Consumidor(Connection connection, boolean possuiConexao) throws IOException {
        this.connection = Objects.requireNonNull(connection, "connection é obrigatória");
        this.possuiConexao = possuiConexao;
        this.channel = this.connection.createChannel();
        this.channel.basicQos(10);
    }

    /**
     * Inicia consumo contínuo com {@code basicConsume(fila, false, ...)} e ACK manual.
     */
    public String consumir(String fila, MensagemHandler handler) throws IOException {
        validarFilaEHandler(fila, handler);
        DeliverCallback callback = (consumerTag, delivery) -> {
            long tag = delivery.getEnvelope().getDeliveryTag();
            String routingKey = delivery.getEnvelope().getRoutingKey();
            String messageId = delivery.getProperties() != null ? delivery.getProperties().getMessageId() : null;
            String payload = new String(delivery.getBody(), StandardCharsets.UTF_8);
            MensagemRecebida msg = new MensagemRecebida(
                    messageId, routingKey, payload, tag, delivery.getEnvelope().isRedeliver()
            );
            executarComAckManual(msg, handler);
        };
        return channel.basicConsume(fila, false, callback, tag -> {
        });
    }

    /**
     * Tenta buscar e processar uma única mensagem via {@code basicGet(fila, false)}.
     *
     * @return {@code true} se havia uma mensagem na fila (processada ou rejeitada), {@code false} se a fila estava vazia.
     */
    public boolean receberUm(String fila, MensagemHandler handler) throws IOException {
        validarFilaEHandler(fila, handler);
        GetResponse response = channel.basicGet(fila, false);
        if (response == null) {
            return false;
        }
        long tag = response.getEnvelope().getDeliveryTag();
        String routingKey = response.getEnvelope().getRoutingKey();
        String messageId = response.getProps() != null ? response.getProps().getMessageId() : null;
        String payload = new String(response.getBody(), StandardCharsets.UTF_8);
        MensagemRecebida msg = new MensagemRecebida(
                messageId, routingKey, payload, tag, response.getEnvelope().isRedeliver()
        );
        executarComAckManual(msg, handler);
        return true;
    }

    /**
     * Processa até {@code limite} mensagens disponíveis na fila via {@code basicGet(fila, false)}.
     * Interrompe o ciclo imediatamente se ocorrer falha temporária com requeue.
     *
     * @return quantidade de mensagens processadas com ACK neste ciclo.
     */
    public int consumirLote(String fila, int limite, MensagemHandler handler) throws IOException {
        validarFilaEHandler(fila, handler);
        int max = Math.max(1, limite);
        int confirmadas = 0;
        for (int i = 0; i < max; i++) {
            GetResponse response = channel.basicGet(fila, false);
            if (response == null) {
                break;
            }
            long tag = response.getEnvelope().getDeliveryTag();
            String routingKey = response.getEnvelope().getRoutingKey();
            String messageId = response.getProps() != null ? response.getProps().getMessageId() : null;
            String payload = new String(response.getBody(), StandardCharsets.UTF_8);
            MensagemRecebida msg = new MensagemRecebida(
                    messageId, routingKey, payload, tag, response.getEnvelope().isRedeliver()
            );
            boolean confirmada = executarComAckManual(msg, handler);
            if (confirmada) {
                confirmadas++;
            } else if (ultimaAcaoFoiRequeue) {
                break;
            }
        }
        return confirmadas;
    }

    private volatile boolean ultimaAcaoFoiRequeue = false;

    private boolean executarComAckManual(MensagemRecebida msg, MensagemHandler handler) throws IOException {
        ultimaAcaoFoiRequeue = false;
        try {
            handler.processar(msg);
            channel.basicAck(msg.deliveryTag(), false);
            return true;
        } catch (Exception erro) {
            boolean requeue = deveReenfileirar(erro);
            ultimaAcaoFoiRequeue = requeue;
            channel.basicNack(msg.deliveryTag(), false, requeue);
            return false;
        }
    }

    /**
     * Distingue payloads inválidos (descarta para DLQ, {@code requeue=false}) de falhas temporárias
     * ({@code requeue=true}).
     */
    public static boolean deveReenfileirar(Throwable erro) {
        if (erro instanceof JsonProcessingException
                || erro instanceof IllegalArgumentException
                || erro instanceof DadosInvalidosException) {
            return false;
        }
        return true;
    }

    private static void validarFilaEHandler(String fila, MensagemHandler handler) {
        if (fila == null || fila.isBlank()) {
            throw new IllegalArgumentException("fila é obrigatória.");
        }
        Objects.requireNonNull(handler, "handler é obrigatório.");
    }

    @Override
    public void close() {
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
