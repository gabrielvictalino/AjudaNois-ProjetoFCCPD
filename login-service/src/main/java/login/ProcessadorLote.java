package login;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Processa lotes de eventos de credenciais em paralelo usando um pool fixo de threads.
 *
 * <p>Cada criação/atualização de usuário executa PBKDF2-HMAC-SHA256 (600.000 iterações) em
 * {@link Senha}, tarefa intensiva de CPU. Eventos de usuários distintos são processados em paralelo,
 * enquanto eventos do mesmo usuário no mesmo lote são serializados na mesma partição para preservar
 * a ordem causal (ex.: {@code aluno.criado} antes de {@code aluno.atualizado}/{@code aluno.removido}).
 */
public class ProcessadorLote implements AutoCloseable {
    public enum Status {
        SUCESSO,
        INVALIDO,
        FALHA_TEMPORARIA
    }

    public record Entrega(long deliveryTag, String messageId, String routingKey, String payload) {}

    public record Resultado(long deliveryTag, String messageId, String routingKey, Status status) {}

    @FunctionalInterface
    public interface AcaoEvento {
        void executar(String messageId, String routingKey, String payload) throws Exception;
    }

    private static final ObjectMapper JSON = new ObjectMapper();
    private final int workers;
    private final ExecutorService pool;

    public ProcessadorLote() {
        this(workersConfigurados());
    }

    public ProcessadorLote(int workers) {
        if (workers < 1) {
            throw new IllegalArgumentException("Número de workers deve ser pelo menos 1.");
        }
        this.workers = workers;
        if (workers == 1) {
            this.pool = null;
        } else {
            AtomicInteger contador = new AtomicInteger(1);
            this.pool = Executors.newFixedThreadPool(workers, tarefa -> {
                Thread thread = new Thread(tarefa, "login-worker-" + contador.getAndIncrement());
                thread.setDaemon(true);
                return thread;
            });
        }
    }

    public static int workersConfigurados() {
        String valor = System.getenv("LOGIN_WORKERS");
        if (valor != null && !valor.isBlank()) {
            try {
                int parsed = Integer.parseInt(valor.trim());
                if (parsed >= 1) {
                    return parsed;
                }
            } catch (NumberFormatException ignored) {
                // Usa o padrão baseado nos núcleos disponíveis.
            }
        }
        return Math.max(1, Runtime.getRuntime().availableProcessors());
    }

    public int workers() {
        return workers;
    }

    public List<Resultado> processar(List<Entrega> lote, AcaoEvento acao) throws InterruptedException {
        if (lote.isEmpty()) {
            return List.of();
        }
        if (workers == 1 || lote.size() == 1) {
            return processarParticao(lote, acao);
        }

        // Particiona por chave de usuário para preservar ordem causal dentro do lote.
        Map<String, List<Entrega>> particoes = new LinkedHashMap<>();
        for (Entrega entrega : lote) {
            String chave = chaveParticao(entrega);
            particoes.computeIfAbsent(chave, ignored -> new ArrayList<>()).add(entrega);
        }

        if (particoes.size() == 1) {
            return processarParticao(lote, acao);
        }

        List<Callable<List<Resultado>>> tarefas = new ArrayList<>(particoes.size());
        for (List<Entrega> particao : particoes.values()) {
            tarefas.add(() -> processarParticao(particao, acao));
        }

        List<Future<List<Resultado>>> futuros = pool.invokeAll(tarefas);
        Map<Long, Resultado> porTag = new LinkedHashMap<>(lote.size());
        for (Future<List<Resultado>> futuro : futuros) {
            try {
                for (Resultado resultado : futuro.get()) {
                    porTag.put(resultado.deliveryTag(), resultado);
                }
            } catch (ExecutionException erro) {
                throw new IllegalStateException("Falha inesperada ao processar lote em paralelo.", erro.getCause());
            }
        }

        List<Resultado> ordenados = new ArrayList<>(lote.size());
        for (Entrega entrega : lote) {
            ordenados.add(porTag.get(entrega.deliveryTag()));
        }
        return ordenados;
    }

    private List<Resultado> processarParticao(List<Entrega> particao, AcaoEvento acao) {
        List<Resultado> resultados = new ArrayList<>(particao.size());
        boolean falhaTemporaria = false;
        for (Entrega entrega : particao) {
            if (falhaTemporaria || Thread.currentThread().isInterrupted()) {
                resultados.add(new Resultado(
                    entrega.deliveryTag(), entrega.messageId(), entrega.routingKey(), Status.FALHA_TEMPORARIA));
                continue;
            }
            try {
                acao.executar(entrega.messageId(), entrega.routingKey(), entrega.payload());
                resultados.add(new Resultado(
                    entrega.deliveryTag(), entrega.messageId(), entrega.routingKey(), Status.SUCESSO));
            } catch (IllegalArgumentException | JsonProcessingException erro) {
                resultados.add(new Resultado(
                    entrega.deliveryTag(), entrega.messageId(), entrega.routingKey(), Status.INVALIDO));
            } catch (Exception erro) {
                falhaTemporaria = true;
                resultados.add(new Resultado(
                    entrega.deliveryTag(), entrega.messageId(), entrega.routingKey(), Status.FALHA_TEMPORARIA));
            }
        }
        return resultados;
    }

    static String chaveParticao(Entrega entrega) {
        String prefixo = prefixoTipo(entrega.routingKey());
        if (prefixo != null && entrega.payload() != null) {
            try {
                JsonNode dados = JSON.readTree(entrega.payload());
                JsonNode id = dados == null ? null : dados.get("id");
                if (id != null && id.isIntegralNumber() && id.canConvertToInt() && id.intValue() > 0) {
                    return prefixo + ":" + id.intValue();
                }
            } catch (Exception ignored) {
                // Payload malformado vai para partição isolada e será rejeitado para a DLQ.
            }
        }
        return "tag:" + entrega.deliveryTag();
    }

    private static String prefixoTipo(String routingKey) {
        if (routingKey == null) {
            return null;
        }
        if (routingKey.startsWith("aluno.")) {
            return "ALUNO";
        }
        if (routingKey.startsWith("professor.")) {
            return "PROFESSOR";
        }
        return null;
    }

    @Override
    public void close() {
        if (pool == null) {
            return;
        }
        pool.shutdownNow();
        try {
            pool.awaitTermination(15, TimeUnit.SECONDS);
        } catch (InterruptedException erro) {
            Thread.currentThread().interrupt();
        }
    }
}
