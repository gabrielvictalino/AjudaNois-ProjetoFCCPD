package mensageria.outbox;

import mensageria.database.ConexaoJdbc;
import mensageria.rabbitmq.TopologiaRabbitMQ;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.Statement;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class JdbcOutboxRepositoryTest {

    private ConexaoJdbc conexao;
    private JdbcOutboxRepository repository;

    @BeforeEach
    void setUp() throws Exception {
        String dbName = "outbox_test_" + UUID.randomUUID().toString().replace("-", "");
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
    void deveInserirListarEMarcarEventoPublicado() throws Exception {
        try (Connection conn = conexao.conectar()) {
            conn.setAutoCommit(false);
            repository.inserir(conn, TopologiaRabbitMQ.EXCHANGE_EVENTOS, TopologiaRabbitMQ.RK_MATRICULA_CRIADA,
                    "{\"alunoId\":2,\"salaId\":10}");
            conn.commit();
        }

        assertEquals(1, repository.contarPendentes());
        List<EventoOutbox> pendentes = repository.buscarPendentes(10);
        assertEquals(1, pendentes.size());

        EventoOutbox evento = pendentes.get(0);
        assertEquals("PENDENTE", evento.status());
        assertEquals(TopologiaRabbitMQ.RK_MATRICULA_CRIADA, evento.routingKey());

        repository.registrarFalha(evento.id(), "Connection refused");
        EventoOutbox aposFalha = repository.listarRecentes(5).get(0);
        assertEquals(1, aposFalha.tentativas());
        assertEquals("Connection refused", aposFalha.ultimoErro());
        assertEquals("PENDENTE", aposFalha.status());

        repository.marcarPublicado(evento.id());
        assertEquals(0, repository.contarPendentes());
        EventoOutbox publicado = repository.listarRecentes(5).get(0);
        assertEquals("PUBLICADO", publicado.status());
        assertEquals(2, publicado.tentativas());
        assertNull(publicado.ultimoErro());
        assertNotNull(publicado.publicadoEm());
    }

    @Test
    void deveDescartarOutboxQuandoTransacaoSofreRollback() throws Exception {
        try (Connection conn = conexao.conectar()) {
            conn.setAutoCommit(false);
            repository.inserir(conn, TopologiaRabbitMQ.EXCHANGE_EVENTOS, TopologiaRabbitMQ.RK_SALA_CRIADA, "{}");
            conn.rollback();
        }

        assertEquals(0, repository.contarPendentes());
    }
}
