package login;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.GetResponse;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import mensageria.ConexaoRabbitMQ;

public class Mensageria implements AutoCloseable {
    public static final String FILA = "login.eventos";
    private final Eventos eventos;
    private final ScheduledExecutorService recepcao;
    private Connection conexao;
    private Channel canal;

    public Mensageria() {
        this(new Eventos(), Executors.newSingleThreadScheduledExecutor());
    }

    Mensageria(Eventos eventos, ScheduledExecutorService recepcao) {
        this.eventos = eventos;
        this.recepcao = recepcao;
    }

    public void iniciar() {
        recepcao.scheduleWithFixedDelay(this::receber, 0, 2, TimeUnit.SECONDS);
    }

    private void conectar() throws Exception {
        if (conexao != null && conexao.isOpen() && canal != null && canal.isOpen()) {
            return;
        }
        desconectar();
        conexao = ConexaoRabbitMQ.conectar();
        canal = conexao.createChannel();
    }

    private void receber() {
        try {
            conectar();
            for (int i = 0; i < 50 && !Thread.currentThread().isInterrupted(); i++) {
                GetResponse entrega = canal.basicGet(FILA, false);
                if (entrega == null) {
                    break;
                }
                long tag = entrega.getEnvelope().getDeliveryTag();
                String evento = entrega.getEnvelope().getRoutingKey();
                String id = entrega.getProps().getMessageId();
                try {
                    eventos.processar(id, evento, new String(entrega.getBody(), StandardCharsets.UTF_8));
                } catch (IllegalArgumentException | JsonProcessingException erro) {
                    canal.basicReject(tag, false);
                    System.err.println("Evento inválido encaminhado à fila de erros: " + evento + " | " + id);
                    continue;
                } catch (Exception erro) {
                    canal.basicNack(tag, false, true);
                    System.err.println("Evento será repetido: " + evento + " | " + id);
                    break;
                }
                canal.basicAck(tag, false);
                System.out.println("Evento persistido: " + evento + " | " + id);
            }
        } catch (Exception erro) {
            System.err.println("Recepção indisponível; nova tentativa em 2s.");
            desconectar();
        }
    }

    private void desconectar() {
        if (canal != null) {
            try {
                canal.abort();
            } catch (Exception erro) {
                System.err.println("Canal de consumo já indisponível.");
            }
        }
        if (conexao != null) {
            conexao.abort();
        }
        canal = null;
        conexao = null;
    }

    @Override
    public void close() {
        recepcao.shutdownNow();
        try {
            if (recepcao.awaitTermination(15, TimeUnit.SECONDS)) {
                desconectar();
            }
        } catch (InterruptedException erro) {
            Thread.currentThread().interrupt();
        }
    }
}
