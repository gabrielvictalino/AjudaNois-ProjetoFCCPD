package login;

import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.GetResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import mensageria.ConexaoRabbitMQ;

public class Mensageria implements AutoCloseable {
    public static final String FILA = "login.eventos";
    private static final int TAMANHO_LOTE = 50;
    private final Eventos eventos;
    private final ScheduledExecutorService recepcao;
    private final ProcessadorLote processador;
    private Connection conexao;
    private Channel canal;

    public Mensageria() {
        this(new Eventos(), Executors.newSingleThreadScheduledExecutor(), ProcessadorLote.workersConfigurados());
    }

    Mensageria(Eventos eventos, ScheduledExecutorService recepcao) {
        this(eventos, recepcao, ProcessadorLote.workersConfigurados());
    }

    Mensageria(Eventos eventos, ScheduledExecutorService recepcao, int workers) {
        this.eventos = eventos;
        this.recepcao = recepcao;
        this.processador = new ProcessadorLote(workers);
    }

    public int workers() {
        return processador.workers();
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
            List<ProcessadorLote.Entrega> lote = new ArrayList<>();
            for (int i = 0; i < TAMANHO_LOTE && !Thread.currentThread().isInterrupted(); i++) {
                GetResponse entrega = canal.basicGet(FILA, false);
                if (entrega == null) {
                    break;
                }
                lote.add(new ProcessadorLote.Entrega(
                    entrega.getEnvelope().getDeliveryTag(),
                    entrega.getProps().getMessageId(),
                    entrega.getEnvelope().getRoutingKey(),
                    new String(entrega.getBody(), StandardCharsets.UTF_8)
                ));
                if (entrega.getMessageCount() == 0) {
                    break;
                }
            }
            if (lote.isEmpty()) {
                return;
            }
            List<ProcessadorLote.Resultado> resultados = processador.processar(lote, eventos::processar);
            for (ProcessadorLote.Resultado resultado : resultados) {
                switch (resultado.status()) {
                    case SUCESSO -> {
                        canal.basicAck(resultado.deliveryTag(), false);
                        System.out.println("Evento persistido: " + resultado.routingKey() + " | " + resultado.messageId());
                    }
                    case INVALIDO -> {
                        canal.basicReject(resultado.deliveryTag(), false);
                        System.err.println("Evento inválido encaminhado à fila de erros: "
                            + resultado.routingKey() + " | " + resultado.messageId());
                    }
                    case FALHA_TEMPORARIA -> {
                        canal.basicNack(resultado.deliveryTag(), false, true);
                        System.err.println("Evento será repetido: "
                            + resultado.routingKey() + " | " + resultado.messageId());
                    }
                }
            }
        } catch (InterruptedException erro) {
            Thread.currentThread().interrupt();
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
        processador.close();
        try {
            if (recepcao.awaitTermination(15, TimeUnit.SECONDS)) {
                desconectar();
            }
        } catch (InterruptedException erro) {
            Thread.currentThread().interrupt();
        }
    }
}
