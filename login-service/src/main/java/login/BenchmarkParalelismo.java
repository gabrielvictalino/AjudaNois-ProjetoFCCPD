package login;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Compara o processamento sequencial (1 thread) e paralelo (N threads) do lote real de cadastro
 * de credenciais do MS7 usando {@link ProcessadorLote} + {@link Senha#criar(String)}
 * (PBKDF2-HMAC-SHA256 com 600.000 iterações).
 *
 * <p>Uso: {@code java -cp ... login.BenchmarkParalelismo [quantidadeUsuarios] [repeticoes]}
 */
public class BenchmarkParalelismo {
    public static void main(String[] args) throws Exception {
        int quantidade = args.length > 0 ? Integer.parseInt(args[0]) : 32;
        int repeticoes = args.length > 1 ? Integer.parseInt(args[1]) : 3;
        int nucleos = Runtime.getRuntime().availableProcessors();

        List<ProcessadorLote.Entrega> lote = gerarLote(quantidade);

        System.out.println("=== Comparativo de Paralelismo — MS7 (PBKDF2-HMAC-SHA256, 600.000 iterações) ===");
        System.out.printf(Locale.US, "Ambiente: Java %s | Núcleos disponíveis: %d | Lote: %d usuários | Repetições: %d (+1 aquecimento)%n%n",
            System.getProperty("java.version"), nucleos, quantidade, repeticoes);

        // Aquecimento da JVM/JCE (descartado)
        executarRodada(lote.subList(0, Math.min(4, quantidade)), Math.min(2, nucleos));

        Set<Integer> configuracoes = new LinkedHashSet<>();
        configuracoes.add(1);
        if (nucleos >= 2) {
            configuracoes.add(2);
        }
        if (nucleos >= 4) {
            configuracoes.add(4);
        }
        if (nucleos > 1) {
            configuracoes.add(nucleos);
        }

        double tempoSequencial = -1;
        System.out.printf("%-10s | %-12s | %-12s | %-14s | %-10s | %-10s%n",
            "Threads", "Média (s)", "Desvio (s)", "Throughput/s", "Speedup", "Eficiência");
        System.out.println("-----------+--------------+--------------+----------------+------------+-----------");

        for (int threads : configuracoes) {
            double[] tempos = new double[repeticoes];
            for (int r = 0; r < repeticoes; r++) {
                tempos[r] = executarRodada(lote, threads);
            }
            double media = media(tempos);
            double desvio = desvioPadrao(tempos, media);
            if (threads == 1) {
                tempoSequencial = media;
            }
            double throughput = quantidade / media;
            double speedup = tempoSequencial / media;
            double eficiencia = (speedup / threads) * 100.0;

            System.out.printf(Locale.US, "%-10d | %12.3f | %12.3f | %14.2f | %9.2fx | %9.1f%%%n",
                threads, media, desvio, throughput, speedup, eficiencia);
        }
    }

    private static double executarRodada(List<ProcessadorLote.Entrega> lote, int threads) throws Exception {
        MapHashes destino = new MapHashes();
        long inicio = System.nanoTime();
        try (ProcessadorLote processador = new ProcessadorLote(threads)) {
            List<ProcessadorLote.Resultado> resultados = processador.processar(lote, (id, rk, payload) -> {
                String hash = Senha.criar("senha-" + id);
                destino.registrar(id, hash);
            });
            for (ProcessadorLote.Resultado r : resultados) {
                if (r.status() != ProcessadorLote.Status.SUCESSO) {
                    throw new IllegalStateException("Falha inesperada na rodada: " + r);
                }
            }
        }
        long fim = System.nanoTime();
        if (destino.total() != lote.size()) {
            throw new IllegalStateException("Quantidade de hashes divergente.");
        }
        return (fim - inicio) / 1_000_000_000.0;
    }

    private static List<ProcessadorLote.Entrega> gerarLote(int quantidade) {
        List<ProcessadorLote.Entrega> lote = new ArrayList<>(quantidade);
        for (int i = 1; i <= quantidade; i++) {
            String payload = "{\"id\":" + i + ",\"nome\":\"Aluno " + i + "\",\"login\":\"aluno" + i + "\",\"senha\":\"senha" + i + "\"}";
            lote.add(new ProcessadorLote.Entrega(i, "bench-" + i, "aluno.criado", payload));
        }
        return lote;
    }

    private static double media(double[] valores) {
        double soma = 0;
        for (double v : valores) {
            soma += v;
        }
        return soma / valores.length;
    }

    private static double desvioPadrao(double[] valores, double media) {
        if (valores.length <= 1) {
            return 0;
        }
        double soma = 0;
        for (double v : valores) {
            double diff = v - media;
            soma += diff * diff;
        }
        return Math.sqrt(soma / (valores.length - 1));
    }

    private static final class MapHashes {
        private final ConcurrentHashMap<String, String> hashes = new ConcurrentHashMap<>();

        void registrar(String id, String hash) {
            hashes.put(id, hash);
        }

        int total() {
            return hashes.size();
        }
    }
}
