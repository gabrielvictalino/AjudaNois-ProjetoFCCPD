package respostas;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.GetResponse;
import mensageria.ConexaoRabbitMQ;
import mensageria.Publicador;
import respostas.database.EventoRepository;
import respostas.database.OutboxRepository;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class Mensageria implements AutoCloseable {
    public static final String FILA = "aluno.respostas.eventos";
    private final ScheduledExecutorService recepcao;
    private final ScheduledExecutorService publicacao;
    private final EventoRepository eventos;
    private final OutboxRepository outbox;
    private final ObjectMapper json = new ObjectMapper();
    private Connection conexaoConsumo;
    private Channel canalConsumo;

    public Mensageria() {
        this(new EventoRepository(), new OutboxRepository(),
            Executors.newSingleThreadScheduledExecutor(), Executors.newSingleThreadScheduledExecutor());
    }

    Mensageria(EventoRepository eventos, OutboxRepository outbox,
               ScheduledExecutorService recepcao, ScheduledExecutorService publicacao) {
        this.eventos = eventos;
        this.outbox = outbox;
        this.recepcao = recepcao;
        this.publicacao = publicacao;
    }

    public void iniciar() {
        recepcao.scheduleWithFixedDelay(this::receber, 0, 2, TimeUnit.SECONDS);
        publicacao.scheduleWithFixedDelay(this::publicar, 0, 2, TimeUnit.SECONDS);
    }

    private void conectarConsumo() throws Exception {
        if (conexaoConsumo != null && conexaoConsumo.isOpen()
                && canalConsumo != null && canalConsumo.isOpen()) {
            return;
        }
        fecharConsumo();
        conexaoConsumo = ConexaoRabbitMQ.conectar();
        canalConsumo = conexaoConsumo.createChannel();
    }

    private void receber() {
        try {
            conectarConsumo();
            for (int i = 0; i < 50 && !Thread.currentThread().isInterrupted(); i++) {
                GetResponse entrega = canalConsumo.basicGet(FILA, false);
                if (entrega == null) {
                    break;
                }
                long tag = entrega.getEnvelope().getDeliveryTag();
                String evento = entrega.getEnvelope().getRoutingKey();
                String id = entrega.getProps().getMessageId();
                try {
                    eventos.processar(id, evento, new String(entrega.getBody(), StandardCharsets.UTF_8));
                } catch (IllegalArgumentException | JsonProcessingException erro) {
                    canalConsumo.basicReject(tag, false);
                    System.err.println("Evento enviado à fila de erros: " + evento + " | " + id + " | " + erro.getMessage());
                    continue;
                } catch (Exception erro) {
                    canalConsumo.basicNack(tag, false, true);
                    System.err.println("Consumo será repetido: " + evento + " | " + id + " | " + erro.getMessage());
                    break;
                }
                canalConsumo.basicAck(tag, false);
                System.out.println("Evento persistido: " + evento + " | " + id);
            }
        } catch (Exception erro) {
            System.err.println("Recepção indisponível; nova tentativa em 2s: " + erro.getMessage());
            fecharConsumo();
        }
    }

    private void publicar() {
        try {
            var pendentes = outbox.listarPendentes();
            if (pendentes.isEmpty()) {
                return;
            }
            try (Connection conexao = ConexaoRabbitMQ.conectar(); Channel canal = conexao.createChannel()) {
                Publicador publicador = new Publicador(canal);
                for (OutboxRepository.Evento evento : pendentes) {
                    if (Thread.currentThread().isInterrupted()) {
                        break;
                    }
                    try {
                        String resposta = json.readTree(evento.payload()).get("resposta_id").asText();
                        publicador.publicar("ms6-resposta-" + resposta,
                            evento.exchange(), evento.routingKey(), evento.payload());
                        outbox.marcarPublicado(evento.id());
                        System.out.println("Resposta publicada: " + resposta);
                    } catch (InterruptedException erro) {
                        Thread.currentThread().interrupt();
                        break;
                    } catch (Exception erro) {
                        outbox.registrarFalha(evento.id(), erro.getMessage());
                        System.err.println("Outbox pendente #" + evento.id() + ": " + erro.getMessage());
                        break;
                    }
                }
            }
        } catch (Exception erro) {
            System.err.println("Publicação indisponível; outbox preservada: " + erro.getMessage());
        }
    }

    private void fecharConsumo() {
        if (canalConsumo != null) {
            try {
                canalConsumo.abort();
            } catch (Exception erro) {
                System.err.println("Canal de consumo já indisponível: " + erro.getMessage());
            }
        }
        if (conexaoConsumo != null) {
            conexaoConsumo.abort();
        }
        canalConsumo = null;
        conexaoConsumo = null;
    }

    @Override
    public void close() {
        recepcao.shutdownNow();
        publicacao.shutdownNow();
        try {
            if (recepcao.awaitTermination(15, TimeUnit.SECONDS)) {
                fecharConsumo();
            }
            publicacao.awaitTermination(15, TimeUnit.SECONDS);
        } catch (InterruptedException erro) {
            Thread.currentThread().interrupt();
        }
    }
}
