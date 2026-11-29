package inscricao.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.BuiltinExchangeType;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import inscricao.config.AppConfig;
import inscricao.exception.RegraDeNegocioException;
import inscricao.exception.RegraDeNegocioException.TipoErro;
import inscricao.model.Eventos.AlunoSyncEvent;
import inscricao.model.Eventos.ProcessoSeletivoSyncEvent;
import inscricao.model.Eventos.RemocaoSyncEvent;
import inscricao.model.Eventos.SalaSyncEvent;
import inscricao.service.InscricaoService;
import mensageria.ConexaoRabbitMQ;
import mensageria.Consumidor;
import mensageria.MensagemRecebida;
import mensageria.rabbitmq.DadosInvalidosException;

import java.io.IOException;
import java.sql.SQLException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Worker de recepção assíncrona do Microsserviço 4 em thread dedicada,
 * utilizando {@link ConexaoRabbitMQ} e {@link Consumidor} da biblioteca {@code atividade:mensageria:1.0}.
 *
 * <p>Alinhado ao padrão de MS5 e MS6:
 * <ul>
 *   <li>Consome da fila única durável {@code inscricao.eventos} (bindings {@code aluno.*},
 *       {@code sala.*}, {@code processo_seletivo.*}) na exchange {@code ajudanois.eventos};</li>
 *   <li>Executa recepção agendada a cada 1s (configurável via {@code CONSUMER_POLL_MS}) com
 *       {@code basicGet(fila, false)} e ACK manual;</li>
 *   <li>Deduplica eventos via {@code messageId} gravado na tabela {@code eventos_recebidos}
 *       na mesma transação da atualização local;</li>
 *   <li>Distingue payloads inválidos ({@code basicNack(..., requeue = false)} → DLQ
 *       {@code inscricao.eventos.erros}) de falhas temporárias ({@code basicNack(..., requeue = true)}).</li>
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
    private final ConexaoRabbitMQ conexaoRabbitMQ;
    private final InscricaoService service;
    private final ObjectMapper mapper;
    private final AtomicBoolean rodando = new AtomicBoolean(false);
    private final Object lifecycleLock = new Object();

    private ScheduledExecutorService scheduler;
    private Connection connection;
    private Consumidor consumidor;
    private boolean topologiaPronta = false;

    public EventConsumer(AppConfig config, InscricaoService service, ObjectMapper mapper) {
        this.config = config;
        this.conexaoRabbitMQ = new ConexaoRabbitMQ(config.toMensageriaConfig());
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
            garantirConsumidorConectado();
            int processadas = consumidor.consumirLote(
                    RabbitMQConfig.QUEUE_EVENTOS,
                    LOTE_CONSUMO,
                    this::tratarMensagemBroker
            );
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

    private void tratarMensagemBroker(MensagemRecebida mensagem) throws Exception {
        try {
            boolean aplicada = processarMensagem(mensagem.messageId(), mensagem.routingKey(), mensagem.payload());
            if (!aplicada) {
                System.out.printf("[RABBITMQ-CONSUMER] Evento duplicado ignorado (messageId=%s, rk=%s).%n",
                        mensagem.messageId(), mensagem.routingKey());
            }
        } catch (RegraDeNegocioException regra) {
            if (regra.getTipoErro() == TipoErro.DADOS_INVALIDOS) {
                System.out.printf("[RABBITMQ-CONSUMER] Payload inválido em '%s' enviado para DLQ: %s%n",
                        mensagem.routingKey(), regra.getMessage());
                throw new DadosInvalidosException(regra.getMessage(), regra);
            }
            System.out.printf("[RABBITMQ-CONSUMER] Falha temporária em '%s' (requeue=true): %s%n",
                    mensagem.routingKey(), regra.getMessage());
            throw regra;
        } catch (JsonProcessingException | IllegalArgumentException erroInvalido) {
            System.out.printf("[RABBITMQ-CONSUMER] Mensagem malformada em '%s' enviada para DLQ: %s%n",
                    mensagem.routingKey(), erroInvalido.getMessage());
            throw erroInvalido;
        } catch (SQLException sqlErr) {
            System.out.printf("[RABBITMQ-CONSUMER] Erro transitório de banco em '%s' (requeue=true): %s%n",
                    mensagem.routingKey(), sqlErr.getMessage());
            throw sqlErr;
        }
    }

    private void garantirConsumidorConectado() throws IOException, TimeoutException {
        if (connection != null && connection.isOpen() && consumidor != null && topologiaPronta) {
            return;
        }
        fecharConexaoSilenciosamente();

        connection = conexaoRabbitMQ.criarConexao("ms4-inscricao-consumer");
        garantirTopologiaEntrada(connection);
        consumidor = new Consumidor(connection);
        topologiaPronta = true;
        System.out.printf("[RABBITMQ-CONSUMER] Conectado e monitorando fila '%s' (exchange '%s').%n",
                RabbitMQConfig.QUEUE_EVENTOS, RabbitMQConfig.EXCHANGE_EVENTOS);
    }

    private void garantirTopologiaEntrada(Connection conn) throws IOException {
        try (Channel ch = conn.createChannel()) {
            ch.exchangeDeclare(RabbitMQConfig.EXCHANGE_EVENTOS, BuiltinExchangeType.TOPIC, true);
            ch.exchangeDeclare(RabbitMQConfig.EXCHANGE_DLX, BuiltinExchangeType.DIRECT, true);

            ch.queueDeclare(RabbitMQConfig.QUEUE_DLQ, true, false, false, null);
            ch.queueBind(RabbitMQConfig.QUEUE_DLQ, RabbitMQConfig.EXCHANGE_DLX, RabbitMQConfig.ROUTING_KEY_DLQ);

            ch.queueDeclare(RabbitMQConfig.QUEUE_EVENTOS, true, false, false, RabbitMQConfig.dlqArguments());
            ch.queueBind(RabbitMQConfig.QUEUE_EVENTOS, RabbitMQConfig.EXCHANGE_EVENTOS, RabbitMQConfig.BINDING_ALUNO);
            ch.queueBind(RabbitMQConfig.QUEUE_EVENTOS, RabbitMQConfig.EXCHANGE_EVENTOS, RabbitMQConfig.BINDING_SALA);
            ch.queueBind(
                    RabbitMQConfig.QUEUE_EVENTOS,
                    RabbitMQConfig.EXCHANGE_EVENTOS,
                    RabbitMQConfig.BINDING_PROCESSO_SELETIVO
            );
        } catch (TimeoutException e) {
            throw new IOException("Timeout ao fechar canal de setup da topologia de entrada.", e);
        }
    }

    /**
     * Decide se uma falha no consumo deve ser reenfileirada ({@code basicNack(..., true)})
     * ou rejeitada para a DLQ ({@code basicNack(..., false)}).
     */
    public static AcaoFalha classificarFalha(Throwable erro) {
        if (erro instanceof RegraDeNegocioException regra) {
            return regra.getTipoErro() == TipoErro.DADOS_INVALIDOS
                    ? AcaoFalha.ENVIAR_PARA_DLQ
                    : AcaoFalha.REENFILEIRAR;
        }
        return Consumidor.deveReenfileirar(erro)
                ? AcaoFalha.REENFILEIRAR
                : AcaoFalha.ENVIAR_PARA_DLQ;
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
        topologiaPronta = false;
        try {
            if (consumidor != null) {
                consumidor.close();
            }
        } catch (Exception ignored) {
        }
        try {
            if (connection != null && connection.isOpen()) {
                connection.close();
            }
        } catch (Exception ignored) {
        }
        consumidor = null;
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
