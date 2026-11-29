package mensageria.outbox;

import mensageria.database.ConexaoJdbc;
import mensageria.rabbitmq.TopologiaRabbitMQ;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.sql.Connection;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class OutboxRelayTest {

    private ConexaoJdbc conexao;
    private JdbcOutboxRepository repository;

    @BeforeEach
    void setUp() throws Exception {
        String dbName = "relay_test_" + UUID.randomUUID().toString().replace("-", "");
        conexao = new ConexaoJdbc(
                "jdbc:h2:mem:" + dbName + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
                "sa",
                ""
        );
        try (Connection conn = conexao.conectar(); Statement stmt = conn.createStatement()) {
            stmt.execute("""
                    CREATE TABLE IF NOT EXISTS eventos_outbox (
                        id BIGINT AUTO_INCREMENT PRIMARY KEY,
                        exchange_name VARCHAR(120) NOT NULL,
                        routing_key VARCHAR(120) NOT NULL,
                        payload TEXT NOT NULL,
                        status VARCHAR(20) NOT NULL DEFAULT 'PENDENTE',
                        tentativas INT NOT NULL DEFAULT 0,
                        ultimo_erro VARCHAR(500),
                        criado_em TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                        publicado_em TIMESTAMP NULL
                    )
                    """);
        }
        repository = new JdbcOutboxRepository(conexao);
    }

    @Test
    void deveManterPendenteNaQuedaDoBrokerERecuperarComMessageIdsUnicos() throws Exception {
        try (Connection conn = conexao.conectar()) {
            conn.setAutoCommit(false);
            repository.inserir(conn, TopologiaRabbitMQ.EXCHANGE_EVENTOS, TopologiaRabbitMQ.RK_ALUNO_CRIADO, "{\"id\":1,\"nome\":\"Ana\"}");
            repository.inserir(conn, TopologiaRabbitMQ.EXCHANGE_EVENTOS, TopologiaRabbitMQ.RK_ALUNO_CRIADO, "{\"id\":2,\"nome\":\"Bruno\"}");
            conn.commit();
        }

        AtomicBoolean brokerOnline = new AtomicBoolean(false);
        List<String> messageIds = new ArrayList<>();
        List<String> entregues = new ArrayList<>();

        try (OutboxRelay relay = new OutboxRelay("ms1", repository, (msgId, ex, rk, body) -> {
            if (!brokerOnline.get()) {
                throw new IOException("Broker indisponível");
            }
            messageIds.add(msgId);
            entregues.add(body);
        }, 60_000)) {
            assertEquals(0, relay.despacharPendentes());
            assertEquals(2, repository.contarPendentes());

            brokerOnline.set(true);
            assertEquals(2, relay.despacharPendentes());
            assertEquals(0, repository.contarPendentes());
            assertEquals(List.of("ms1-outbox-1", "ms1-outbox-2"), messageIds);
            assertEquals(List.of("{\"id\":1,\"nome\":\"Ana\"}", "{\"id\":2,\"nome\":\"Bruno\"}"), entregues);
        }
    }

    @Test
    void deveDespacharAssincronamenteSemBloquearChamador() throws Exception {
        try (Connection conn = conexao.conectar()) {
            conn.setAutoCommit(false);
            repository.inserir(conn, TopologiaRabbitMQ.EXCHANGE_EVENTOS, TopologiaRabbitMQ.RK_MATRICULA_CRIADA, "{\"aluno_id\":1,\"sala_id\":5}");
            conn.commit();
        }

        CountDownLatch latch = new CountDownLatch(1);
        try (OutboxRelay relay = new OutboxRelay("ms8", repository, (msgId, ex, rk, body) -> latch.countDown(), 60_000)) {
            relay.iniciar();
            relay.dispararAssincrono();
            assertTrue(latch.await(3, TimeUnit.SECONDS), "Evento deveria ter sido despachado assincronamente");
        }
        assertEquals(0, repository.contarPendentes());
    }
}
