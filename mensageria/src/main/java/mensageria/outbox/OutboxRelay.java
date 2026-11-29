package mensageria.outbox;

import mensageria.rabbitmq.EventPublisher;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Worker reutilizável de reprocessamento do Transactional Outbox.
 *
 * <p>Garante tolerância a falhas na comunicação com o RabbitMQ: se o broker cair durante uma
 * escrita, o registro permanece em {@code eventos_outbox} com status {@code PENDENTE} e é
 * reenviado automaticamente assim que o broker se recuperar.
 */
public class OutboxRelay implements AutoCloseable {

    private static final int LOTE_PADRAO = 100;
    private static final long SHUTDOWN_GRACE_SECONDS = 2L;

    private final String serviceId;
    private final OutboxRepository repository;
    private final EventPublisher publisher;
    private final long retryIntervalMs;
    private final Object lifecycleLock = new Object();
    private final Object dispatchLock = new Object();
    private final AtomicBoolean disparoAgendado = new AtomicBoolean(false);
    private ScheduledExecutorService scheduler;

    public OutboxRelay(
            String serviceId,
            OutboxRepository repository,
            EventPublisher publisher,
            long retryIntervalMs
    ) {
        if (serviceId == null || serviceId.isBlank()) {
            throw new IllegalArgumentException("serviceId não pode ser vazio.");
        }
        this.serviceId = serviceId.trim().toLowerCase();
        this.repository = Objects.requireNonNull(repository, "repository é obrigatório");
        this.publisher = Objects.requireNonNull(publisher, "publisher é obrigatório");
        this.retryIntervalMs = Math.max(100L, retryIntervalMs);
    }

    public void iniciar() {
        synchronized (lifecycleLock) {
            if (scheduler != null && !scheduler.isShutdown()) {
                return;
            }
            scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, serviceId + "-outbox-relay");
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
     * Chamadas concorrentes são coalescidas em uma única tarefa pendente.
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
     * Tenta publicar todos os eventos pendentes no outbox (até {@link #LOTE_PADRAO} por ciclo).
     *
     * @return quantidade de eventos efetivamente confirmados pelo broker nesta execução.
     */
    public int despacharPendentes() {
        synchronized (dispatchLock) {
            int publicados = 0;
            try {
                List<EventoOutbox> pendentes = repository.buscarPendentes(LOTE_PADRAO);
                for (EventoOutbox evento : pendentes) {
                    try {
                        String messageId = serviceId + "-outbox-" + evento.id();
                        publisher.publicar(messageId, evento.exchangeName(), evento.routingKey(), evento.payload());
                        repository.marcarPublicado(evento.id());
                        publicados++;
                        System.out.printf(
                                "[%s-OUTBOX] Evento #%d (%s) publicado e confirmado no RabbitMQ.%n",
                                serviceId.toUpperCase(), evento.id(), evento.routingKey()
                        );
                    } catch (Exception falha) {
                        repository.registrarFalha(evento.id(), falha.getMessage());
                        System.out.printf(
                                "[%s-OUTBOX] Falha ao publicar evento #%d (%s) — permanecerá PENDENTE para retry: %s%n",
                                serviceId.toUpperCase(), evento.id(), evento.routingKey(), falha.getMessage()
                        );
                        // Interrompe o lote se o broker estiver indisponível para tentar no próximo ciclo
                        break;
                    }
                }
            } catch (Exception dbError) {
                System.out.printf("[%s-OUTBOX] Erro ao consultar eventos pendentes: %s%n",
                        serviceId.toUpperCase(), dbError.getMessage());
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
