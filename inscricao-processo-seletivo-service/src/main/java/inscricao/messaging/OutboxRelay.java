package inscricao.messaging;

import inscricao.database.InscricaoRepository;
import inscricao.model.EventoOutbox;

import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Worker de publicação do Transactional Outbox do MS4 em thread dedicada.
 *
 * <p>Separa a lógica de negócio da lógica de mensageria: busca eventos {@code PENDENTE} em lotes
 * de até 100 ordenados por ID (intervalo padrão de 2s), gera {@code messageId} único
 * ({@code ms4-outbox-<id>}) e delega o envio ao {@link EventPublisher} com Publisher Confirms.
 */
public class OutboxRelay implements AutoCloseable {

    private static final int LOTE_PADRAO = 100;
    private static final long SHUTDOWN_GRACE_SECONDS = 2L;

    private final InscricaoRepository repository;
    private final EventPublisher publisher;
    private final long retryIntervalMs;
    private final Object lifecycleLock = new Object();
    private final Object dispatchLock = new Object();
    private final AtomicBoolean disparoAgendado = new AtomicBoolean(false);
    private ScheduledExecutorService scheduler;

    public OutboxRelay(InscricaoRepository repository, EventPublisher publisher, long retryIntervalMs) {
        this.repository = repository;
        this.publisher = publisher;
        this.retryIntervalMs = retryIntervalMs;
    }

    public void iniciar() {
        synchronized (lifecycleLock) {
            if (scheduler != null && !scheduler.isShutdown()) {
                return;
            }
            scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "ms4-outbox-relay");
                t.setDaemon(true);
                return t;
            });
            scheduler.scheduleWithFixedDelay(
                    this::despacharPendentesSilencioso,
                    retryIntervalMs,
                    retryIntervalMs,
                    TimeUnit.MILLISECONDS
            );
        }
    }

    /**
     * Solicita um despacho assíncrono imediato sem bloquear a thread chamadora.
     */
    public void dispararAssincrono() {
        ScheduledExecutorService exec;
        synchronized (lifecycleLock) {
            exec = this.scheduler;
        }
        if (exec == null || exec.isShutdown()) {
            return;
        }
        if (!disparoAgendado.compareAndSet(false, true)) {
            return;
        }
        try {
            exec.execute(() -> {
                disparoAgendado.set(false);
                despacharPendentes();
            });
        } catch (RejectedExecutionException ignored) {
            disparoAgendado.set(false);
        }
    }

    /**
     * Publica até 100 eventos pendentes na outbox ordenados por ID.
     *
     * @return quantidade de eventos confirmados pelo broker nesta execução.
     */
    public int despacharPendentes() {
        synchronized (dispatchLock) {
            int publicados = 0;
            try {
                List<EventoOutbox> pendentes = repository.buscarOutboxPendentes(LOTE_PADRAO);
                for (EventoOutbox evento : pendentes) {
                    String messageId = "ms4-outbox-" + evento.id();
                    try {
                        publisher.publicar(messageId, evento.exchangeName(), evento.routingKey(), evento.payload());
                        repository.marcarOutboxPublicado(evento.id());
                        publicados++;
                        System.out.printf(
                                "[OUTBOX] Evento #%d (%s, messageId=%s) publicado e confirmado no RabbitMQ.%n",
                                evento.id(), evento.routingKey(), messageId
                        );
                    } catch (Exception falha) {
                        repository.registrarFalhaOutbox(evento.id(), falha.getMessage());
                        System.out.printf(
                                "[OUTBOX] Falha ao publicar evento #%d (%s) — permanecerá PENDENTE para retry: %s%n",
                                evento.id(), evento.routingKey(), falha.getMessage()
                        );
                        break;
                    }
                }
            } catch (Exception dbError) {
                System.out.println("[OUTBOX] Erro ao consultar eventos pendentes: " + dbError.getMessage());
            }
            return publicados;
        }
    }

    private void despacharPendentesSilencioso() {
        despacharPendentes();
    }

    @Override
    public void close() {
        ScheduledExecutorService exec;
        synchronized (lifecycleLock) {
            exec = this.scheduler;
            this.scheduler = null;
        }
        if (exec != null) {
            exec.shutdown();
            try {
                if (!exec.awaitTermination(SHUTDOWN_GRACE_SECONDS, TimeUnit.SECONDS)) {
                    exec.shutdownNow();
                }
            } catch (InterruptedException e) {
                exec.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }
    }
}
