package processoseletivo;

import java.nio.charset.StandardCharsets;
import java.util.Scanner;
import java.util.concurrent.CountDownLatch;
import processoseletivo.database.CopiaRepository;
import processoseletivo.database.ProcessoSeletivoRepository;
import processoseletivo.database.OutboxRepository;

/**
 * MS3 - Processo Seletivo. O professor publica um processo seletivo para uma de suas salas e aceita os
 * alunos inscritos, que viram monitores.
 *
 * <p>Sem terminal interativo (ex.: {@code docker compose up -d processo-seletivo}) o serviço roda só os workers
 * de mensageria, que é o que mantém o sistema consistente. Para abrir o menu:
 * {@code docker compose run --rm processo-seletivo}.
 */
public class Main {
    public static void main(String[] args) throws Exception {
        Mensageria mensageria = new Mensageria(new Eventos(new CopiaRepository()), new OutboxRepository());
        CountDownLatch encerramento = new CountDownLatch(1);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            mensageria.close();
            encerramento.countDown();
        }));
        mensageria.iniciar();
        Log.info("main", "MS3 (processo seletivo) iniciado: recepção em '" + Mensageria.FILA + "' e publicação da outbox ativas.");

        Cli cli = new Cli(new Scanner(System.in, StandardCharsets.UTF_8), System.out, new ProcessoSeletivoRepository());
        Cli.Resultado resultado = cli.executar(professorDoAmbiente());

        if (resultado == Cli.Resultado.FIM_DA_ENTRADA) {
            Log.info("main", "Sem terminal interativo: seguindo só com a mensageria "
                + "(abra o menu com 'docker compose run --rm processo-seletivo').");
            encerramento.await();
        } else {
            mensageria.close();
            System.exit(0);
        }
    }

    private static Integer professorDoAmbiente() {
        String valor = System.getenv("PROFESSOR_ID");
        if (valor == null || valor.isBlank()) {
            return null;
        }
        try {
            return Validacao.idPositivo("PROFESSOR_ID", valor);
        } catch (RegraDeNegocioException erro) {
            Log.erro("main", "Variável PROFESSOR_ID ignorada: " + erro.getMessage());
            return null;
        }
    }
}
