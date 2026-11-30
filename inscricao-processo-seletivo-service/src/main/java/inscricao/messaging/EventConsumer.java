package inscricao.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.GetResponse;
import inscricao.config.AppConfig;
import inscricao.exception.RegraDeNegocioException;
import inscricao.exception.RegraDeNegocioException.TipoErro;
import inscricao.model.Eventos.AlunoSyncEvent;
import inscricao.model.Eventos.ProcessoSeletivoSyncEvent;
import inscricao.model.Eventos.RemocaoSyncEvent;
import inscricao.model.Eventos.SalaSyncEvent;
import inscricao.service.InscricaoService;
import mensageria.ConexaoRabbitMQ;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Worker de recepção assíncrona do Microsserviço 4 em thread dedicada,
 * utilizando {@link ConexaoRabbitMQ} da biblioteca compartilhada {@code atividade:mensageria:1.0}.
 *
 * <p>Alinhado ao padrão dos demais serviços ({@code salas-service}, {@code processo-seletivo-service},
 * {@code resposta-atividade-service}):
 * <ul>
 *   <li>Consome da fila única durável {@code inscricao.eventos} provisionada em
 *       {@code rabbitmq/definitions.json};</li>
 *   <li>Executa recepção agendada a cada 1s (configurável via {@code CONSUMER_POLL_MS}) com
 *       {@code basicGet(fila, false)} e ACK manual;</li>
 *   <li>Deduplica eventos via {@code messageId} gravado na tabela {@code eventos_recebidos}
 *       na mesma transação da atualização local antes do {@code basicAck};</li>
 *   <li>Distingue payloads inválidos ({@code basicReject(..., false)} → DLQ
 *       {@code inscricao.eventos.erros} via {@code ajudanois.inscricao.dlx}) de falhas temporárias
 *       ({@code basicNack(..., true)} → requeue).</li>
 * </ul>
 */
public class EventConsumer implements AutoCloseable {

    private static final int LOTE_CONSUMO = 100;
    private static final long SHUTDOWN_GRACE_SECONDS = 2L;

    public enum AcaoFalha {
        REENFILEIRAR,
        ENVIAR_PARA_DLQ
    }

    private final AppConfig config;
    private final InscricaoService service;
    private final ObjectMapper mapper;
    private final AtomicBoolean rodando = new AtomicBoolean(false);
    private final Object lifecycleLock = new Object();

    private ScheduledExecutorService scheduler;
    private Connection connection;
    private Channel channel;

    public EventConsumer(AppConfig config, InscricaoService service, ObjectMapper mapper) {
        this.config = config;
        this.service = service;
        this.mapper = mapper;
    }

    public void iniciar() {
        synchronized (lifecycleLock) {
            if (!rodando.compareAndSet(false, true)) {
                return;
            }
            long intervaloMs = Math.max(200L, config.consumerPollIntervalMs());
            scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "ms4-rabbitmq-consumer");
                t.setDaemon(true);
                return t;
            });
            scheduler.scheduleWithFixedDelay(
                    this::executarCicloRecepcao,
                    0L,
                    intervaloMs,
                    TimeUnit.MILLISECONDS
            );
        }
    }

    private void executarCicloRecepcao() {
        if (!rodando.get()) {
            return;
        }
        try {
            garantirCanalConectado();
            int processadas = 0;
            for (int i = 0; i < LOTE_CONSUMO && rodando.get(); i++) {
                GetResponse entrega = channel.basicGet(RabbitMQConfig.QUEUE_EVENTOS, false);
                if (entrega == null) {
                    break;
                }
                long deliveryTag = entrega.getEnvelope().getDeliveryTag();
                String routingKey = entrega.getEnvelope().getRoutingKey();
                String messageId = entrega.getProps() != null ? entrega.getProps().getMessageId() : null;
                String payload = new String(entrega.getBody(), StandardCharsets.UTF_8);

                try {
                    boolean aplicada = processarMensagem(messageId, routingKey, payload);
                    channel.basicAck(deliveryTag, false);
                    processadas++;
                    if (!aplicada) {
                        System.out.printf("[RABBITMQ-CONSUMER] Evento duplicado ignorado (messageId=%s, rk=%s).%n",
                                messageId, routingKey);
                    }
                } catch (Exception erro) {
                    AcaoFalha acao = classificarFalha(erro);
                    if (acao == AcaoFalha.ENVIAR_PARA_DLQ) {
                        channel.basicReject(deliveryTag, false);
                        System.out.printf("[RABBITMQ-CONSUMER] Payload inválido em '%s' (messageId=%s) enviado para DLQ: %s%n",
                                routingKey, messageId, erro.getMessage());
                    } else {
                        channel.basicNack(deliveryTag, false, true);
                        System.out.printf("[RABBITMQ-CONSUMER] Falha temporária em '%s' (messageId=%s, requeue=true): %s%n",
                                routingKey, messageId, erro.getMessage());
                        break;
                    }
                }
            }
            if (processadas > 0) {
                System.out.printf("[RABBITMQ-CONSUMER] Ciclo concluído: %d evento(s) sincronizado(s) com ACK.%n",
                        processadas);
            }
        } catch (Exception e) {
            if (rodando.get()) {
                System.out.printf("[RABBITMQ-CONSUMER] Broker indisponível ou erro no canal (%s). Tentará no próximo ciclo.%n",
                        e.getMessage());
            }
            fecharConexaoSilenciosamente();
        }
    }

    private void garantirCanalConectado() throws IOException, TimeoutException {
        if (connection != null && connection.isOpen() && channel != null && channel.isOpen()) {
            return;
        }
        fecharConexaoSilenciosamente();

        connection = ConexaoRabbitMQ.conectar();
        channel = connection.createChannel();
        System.out.printf("[RABBITMQ-CONSUMER] Conectado e monitorando fila '%s' (exchange '%s').%n",
                RabbitMQConfig.QUEUE_EVENTOS, RabbitMQConfig.EXCHANGE_EVENTOS);
    }

    /**
     * Decide se uma falha no consumo deve ser reenfileirada ({@code basicNack(..., true)})
     * ou rejeitada para a DLQ ({@code basicReject(..., false)}).
     */
    public static AcaoFalha classificarFalha(Throwable erro) {
        if (erro instanceof RegraDeNegocioException regra) {
            return regra.getTipoErro() == TipoErro.DADOS_INVALIDOS
                    ? AcaoFalha.ENVIAR_PARA_DLQ
                    : AcaoFalha.REENFILEIRAR;
        }
        if (erro instanceof JsonProcessingException || erro instanceof IllegalArgumentException) {
            return AcaoFalha.ENVIAR_PARA_DLQ;
        }
        return AcaoFalha.REENFILEIRAR;
    }

    /**
     * Roteia e aplica uma mensagem de sincronização recebida do broker sem {@code messageId} explícito.
     */
    public boolean processarMensagem(String routingKey, String payloadJson)
            throws JsonProcessingException, SQLException {
        return processarMensagem(null, routingKey, payloadJson);
    }

    /**
     * Roteia e aplica uma mensagem de sincronização recebida do broker com deduplicação transacional
     * por {@code messageId}.
     *
     * @return {@code true} se o evento foi aplicado, {@code false} se já havia sido processado (duplicado).
     */
    public boolean processarMensagem(String messageId, String routingKey, String payloadJson)
            throws JsonProcessingException, SQLException {
        if (routingKey == null || routingKey.isBlank()) {
            throw new IllegalArgumentException("Routing key vazia.");
        }

        if (RabbitMQConfig.RK_ALUNO_REMOVIDO.equals(routingKey)) {
            RemocaoSyncEvent event = mapper.readValue(payloadJson, RemocaoSyncEvent.class);
            return service.removerAluno(messageId, routingKey, event.id());
        }
        if (routingKey.startsWith("aluno.")) {
            AlunoSyncEvent event = mapper.readValue(payloadJson, AlunoSyncEvent.class);
            return service.sincronizarAluno(messageId, routingKey, event);
        }
        if (RabbitMQConfig.RK_SALA_REMOVIDA.equals(routingKey)) {
            RemocaoSyncEvent event = mapper.readValue(payloadJson, RemocaoSyncEvent.class);
            return service.removerSala(messageId, routingKey, event.id());
        }
        if (routingKey.startsWith("sala.")) {
            SalaSyncEvent event = mapper.readValue(payloadJson, SalaSyncEvent.class);
            return service.sincronizarSala(messageId, routingKey, event);
        }
        if (routingKey.startsWith("processo_seletivo.")) {
            ProcessoSeletivoSyncEvent event = mapper.readValue(payloadJson, ProcessoSeletivoSyncEvent.class);
            return service.sincronizarProcessoSeletivo(messageId, routingKey, event);
        }
        throw new IllegalArgumentException("Routing key não suportada pelo MS4: " + routingKey);
    }

    private void fecharConexaoSilenciosamente() {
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
        channel = null;
        connection = null;
    }

    @Override
    public void close() {
        rodando.set(false);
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
        fecharConexaoSilenciosamente();
    }
}
