package processoseletivo;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.GetResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import mensageria.ConexaoRabbitMQ;
import mensageria.Publicador;
import processoseletivo.database.OutboxRepository;

/**
 * Dois workers em threads próprias, para o menu nunca esperar pelo RabbitMQ:
 *
 * <ul>
 *   <li><b>recepção</b>: lê a fila durável {@code processo_seletivo.eventos} com ACK manual. O ACK só sai depois
 *       do commit da cópia + messageId. Falha temporária = NACK com requeue; evento inválido = reject
 *       sem requeue, que cai na fila de erros ({@code processo_seletivo.eventos.erros}).</li>
 *   <li><b>publicação</b>: lê a outbox, publica com publisher confirms ({@code mandatory}, mensagem
 *       persistente, messageId) e só então marca como PUBLICADO. Se o RabbitMQ estiver fora, o
 *       evento fica PENDENTE e é reenviado quando ele voltar. Entrega é "pelo menos uma vez"; quem
 *       recebe deduplica pelo messageId.</li>
 * </ul>
 *
 * Cada worker usa a sua própria conexão/canal (canais não são thread-safe).
 */
public class Mensageria implements AutoCloseable {
    public static final String FILA = "processo_seletivo.eventos";
    private static final String PREFIXO_MESSAGE_ID = "processo-seletivo-";

    private final Eventos eventos;
    private final OutboxRepository outbox;
    private final long intervaloRecepcaoMs = lerMs("CONSUMER_POLL_MS", 1000);
    private final long intervaloPublicacaoMs = lerMs("OUTBOX_POLL_MS", 2000);
    private final ScheduledExecutorService recepcao = Executors.newSingleThreadScheduledExecutor();
    private final ScheduledExecutorService publicacao = Executors.newSingleThreadScheduledExecutor();

    // Só a thread de recepção mexe nestes campos (e o close(), depois que ela terminou).
    private Connection conexaoConsumo;
    private Channel canalConsumo;

    private volatile boolean fechado;
    private volatile String estadoRecepcao = "";
    private volatile String estadoPublicacao = "";

    public Mensageria(Eventos eventos, OutboxRepository outbox) {
        this.eventos = eventos;
        this.outbox = outbox;
    }

    public void iniciar() {
        recepcao.scheduleWithFixedDelay(this::receber, 0, intervaloRecepcaoMs, TimeUnit.MILLISECONDS);
        publicacao.scheduleWithFixedDelay(this::publicar, 0, intervaloPublicacaoMs, TimeUnit.MILLISECONDS);
    }

    // ------------------------------------------------------------------ recepção

    private void receber() {
        try {
            conectarConsumo();
            mudouEstadoRecepcao("ONLINE", "Consumindo a fila " + FILA);
            for (int i = 0; i < 100 && !Thread.currentThread().isInterrupted(); i++) {
                GetResponse entrega = canalConsumo.basicGet(FILA, false);
                if (entrega == null) {
                    break;
                }
                long tag = entrega.getEnvelope().getDeliveryTag();
                String chave = entrega.getEnvelope().getRoutingKey();
                String id = entrega.getProps().getMessageId();
                try {
                    eventos.processar(id, chave, new String(entrega.getBody(), StandardCharsets.UTF_8));
                } catch (IllegalArgumentException | JsonProcessingException erro) {
                    canalConsumo.basicReject(tag, false);
                    Log.erro("recepcao", "Evento inválido enviado à fila de erros: " + chave + " | " + id
                        + " | " + erro.getMessage());
                    continue;
                } catch (Exception erro) {
                    canalConsumo.basicNack(tag, false, true);
                    Log.erro("recepcao", "Falha temporária em " + chave + " | " + id + " (" + erro.getMessage()
                        + "); a mensagem volta para a fila e será repetida.");
                    break;
                }
                canalConsumo.basicAck(tag, false);
                Log.info("recepcao", "Evento processado e confirmado (ACK): " + chave + " | " + id);
            }
        } catch (Exception erro) {
            mudouEstadoRecepcao("INDISPONÍVEL", "RabbitMQ inacessível (" + erro.getMessage()
                + "); nova tentativa em " + intervaloRecepcaoMs + " ms.");
            fecharConsumo();
        }
    }

    private void conectarConsumo() throws Exception {
        if (conexaoConsumo != null && conexaoConsumo.isOpen() && canalConsumo != null && canalConsumo.isOpen()) {
            return;
        }
        fecharConsumo();
        conexaoConsumo = ConexaoRabbitMQ.conectar();
        canalConsumo = conexaoConsumo.createChannel();
    }

    private void fecharConsumo() {
        if (canalConsumo != null) {
            try {
                canalConsumo.abort();
            } catch (Exception ignorado) {
                // canal já estava fechado
            }
        }
        if (conexaoConsumo != null) {
            try {
                conexaoConsumo.abort();
            } catch (Exception ignorado) {
                // conexão já estava fechada
            }
        }
        canalConsumo = null;
        conexaoConsumo = null;
    }

    // ------------------------------------------------------------------ publicação (outbox)

    private void publicar() {
        try {
            List<OutboxRepository.Evento> pendentes = outbox.listarPendentes();
            if (pendentes.isEmpty()) {
                return;
            }
            try (Connection conexao = ConexaoRabbitMQ.conectar(); Channel canal = conexao.createChannel()) {
                Publicador publicador = new Publicador(canal);
                for (OutboxRepository.Evento evento : pendentes) {
                    if (Thread.currentThread().isInterrupted()) {
                        return;
                    }
                    try {
                        publicador.publicar(PREFIXO_MESSAGE_ID + evento.id(), evento.exchange(),
                            evento.routingKey(), evento.payload());
                        // Só depois da confirmação do broker:
                        outbox.marcarPublicado(evento.id());
                        recuperouPublicacao();
                        Log.info("outbox", "Evento #" + evento.id() + " (" + evento.routingKey()
                            + ") confirmado pelo RabbitMQ e marcado como PUBLICADO.");
                    } catch (InterruptedException erro) {
                        Thread.currentThread().interrupt();
                        return;
                    } catch (Exception erro) {
                        outbox.registrarFalha(evento.id(), erro.getMessage());
                        Log.erro("outbox", "Evento #" + evento.id() + " (" + evento.routingKey()
                            + ") continua PENDENTE: " + erro.getMessage());
                        break; // fecha o canal e tenta de novo no próximo ciclo, mantendo a ordem
                    }
                }
            }
        } catch (Exception erro) {
            mudouEstadoPublicacao("INDISPONÍVEL", "Não foi possível publicar (" + erro.getMessage()
                + "). Os eventos continuam PENDENTES na outbox e serão reenviados.");
        }
    }

    // ------------------------------------------------------------------ ciclo de vida

    @Override
    public void close() {
        if (fechado) {
            return;
        }
        fechado = true;
        recepcao.shutdownNow();
        publicacao.shutdownNow();
        try {
            if (recepcao.awaitTermination(15, TimeUnit.SECONDS)) {
                fecharConsumo();
            } else {
                Log.erro("main", "Worker de recepção ainda encerrando; mensagens sem ACK voltam para a fila.");
            }
            if (!publicacao.awaitTermination(15, TimeUnit.SECONDS)) {
                Log.erro("main", "Worker de publicação ainda encerrando; a outbox está preservada.");
            }
        } catch (InterruptedException erro) {
            Thread.currentThread().interrupt();
        }
    }

    /** Registra só as MUDANÇAS de estado, para o log não repetir a mesma linha a cada segundo. */
    private void mudouEstadoRecepcao(String estado, String mensagem) {
        if (!estado.equals(estadoRecepcao)) {
            estadoRecepcao = estado;
            Log.info("recepcao", estado + " - " + mensagem);
        }
    }

    private void mudouEstadoPublicacao(String estado, String mensagem) {
        if (!estado.equals(estadoPublicacao)) {
            estadoPublicacao = estado;
            Log.erro("outbox", estado + " - " + mensagem);
        }
    }

    /** Uma publicação confirmada depois de uma queda prova que o RabbitMQ voltou. */
    private void recuperouPublicacao() {
        if ("INDISPONÍVEL".equals(estadoPublicacao)) {
            Log.info("outbox", "RabbitMQ voltou: publicação dos eventos pendentes retomada.");
        }
        estadoPublicacao = "ONLINE";
    }

    private static long lerMs(String variavel, long padrao) {
        try {
            long valor = Long.parseLong(System.getenv().getOrDefault(variavel, Long.toString(padrao)));
            return valor > 0 ? valor : padrao;
        } catch (NumberFormatException erro) {
            return padrao;
        }
    }
}
