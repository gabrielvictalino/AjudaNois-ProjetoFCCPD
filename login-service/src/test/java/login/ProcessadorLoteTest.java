package login;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import login.ProcessadorLote.Entrega;
import login.ProcessadorLote.Resultado;
import login.ProcessadorLote.Status;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ProcessadorLoteTest {

    @Test
    void processaUsuariosDistintosEmParaleloUsandoMultiplasThreads() throws Exception {
        List<Entrega> lote = List.of(
            new Entrega(1, "m1", "aluno.criado", "{\"id\":1,\"login\":\"a1\",\"senha\":\"s1\"}"),
            new Entrega(2, "m2", "aluno.criado", "{\"id\":2,\"login\":\"a2\",\"senha\":\"s2\"}"),
            new Entrega(3, "m3", "aluno.criado", "{\"id\":3,\"login\":\"a3\",\"senha\":\"s3\"}"),
            new Entrega(4, "m4", "aluno.criado", "{\"id\":4,\"login\":\"a4\",\"senha\":\"s4\"}")
        );

        CountDownLatch todasIniciaram = new CountDownLatch(4);
        Set<String> threadsUsadas = ConcurrentHashMap.newKeySet();

        try (ProcessadorLote processador = new ProcessadorLote(4)) {
            List<Resultado> resultados = processador.processar(lote, (id, rk, payload) -> {
                threadsUsadas.add(Thread.currentThread().getName());
                todasIniciaram.countDown();
                assertTrue(todasIniciaram.await(5, TimeUnit.SECONDS),
                    "Todas as 4 tarefas deveriam executar simultaneamente no pool de 4 workers");
            });

            assertEquals(4, resultados.size());
            assertEquals(4, threadsUsadas.size());
            for (int i = 0; i < 4; i++) {
                assertEquals(i + 1, resultados.get(i).deliveryTag());
                assertEquals(Status.SUCESSO, resultados.get(i).status());
            }
        }
    }

    @Test
    void preservaOrdemCausalParaEventosDoMesmoUsuarioNoMesmoLote() throws Exception {
        List<Entrega> lote = List.of(
            new Entrega(1, "m1", "aluno.criado", "{\"id\":10,\"login\":\"ana\",\"senha\":\"123\"}"),
            new Entrega(2, "m2", "aluno.criado", "{\"id\":20,\"login\":\"beto\",\"senha\":\"123\"}"),
            new Entrega(3, "m3", "aluno.atualizado", "{\"id\":10,\"login\":\"ana2\",\"senha\":\"456\"}"),
            new Entrega(4, "m4", "aluno.removido", "{\"id\":10}")
        );

        List<String> ordemAluno10 = Collections.synchronizedList(new ArrayList<>());

        try (ProcessadorLote processador = new ProcessadorLote(4)) {
            List<Resultado> resultados = processador.processar(lote, (id, rk, payload) -> {
                if (payload.contains("\"id\":10")) {
                    if (rk.equals("aluno.criado")) {
                        Thread.sleep(60);
                    }
                    ordemAluno10.add(rk);
                }
            });

            assertEquals(List.of("aluno.criado", "aluno.atualizado", "aluno.removido"), ordemAluno10);
            assertEquals(4, resultados.size());
            assertTrue(resultados.stream().allMatch(r -> r.status() == Status.SUCESSO));
        }
    }

    @Test
    void isolaEventoInvalidoEFalhaTemporariaSemPerderOsDemais() throws Exception {
        List<Entrega> lote = List.of(
            new Entrega(1, "m1", "aluno.criado", "{\"id\":1}"),
            new Entrega(2, "m2", "aluno.criado", "json-invalido"),
            new Entrega(3, "m3", "aluno.criado", "{\"id\":2}"),
            new Entrega(4, "m4", "aluno.atualizado", "{\"id\":2}")
        );

        try (ProcessadorLote processador = new ProcessadorLote(4)) {
            List<Resultado> resultados = processador.processar(lote, (id, rk, payload) -> {
                if (id.equals("m2")) {
                    throw new IllegalArgumentException("Payload inválido");
                }
                if (id.equals("m3")) {
                    throw new SQLException("Banco temporariamente indisponível");
                }
            });

            assertEquals(Status.SUCESSO, resultados.get(0).status());
            assertEquals(Status.INVALIDO, resultados.get(1).status());
            assertEquals(Status.FALHA_TEMPORARIA, resultados.get(2).status());
            // Evento seguinte do mesmo usuário #2 não roda após falha temporária do anterior
            assertEquals(Status.FALHA_TEMPORARIA, resultados.get(3).status());
        }
    }
}
