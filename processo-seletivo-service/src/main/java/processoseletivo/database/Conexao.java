package processoseletivo.database;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

public class Conexao {
    public static Connection conectar() throws SQLException {
        String url = System.getenv().getOrDefault("DB_URL",
            "jdbc:mysql://localhost:3313/processo_seletivo_db?connectionTimeZone=UTC"
                + "&forceConnectionTimeZoneToSession=true&connectTimeout=3000&socketTimeout=10000");
        return DriverManager.getConnection(url,
            System.getenv().getOrDefault("DB_USER", "processo_seletivo"),
            System.getenv().getOrDefault("DB_PASSWORD", "senha"));
    }

    @FunctionalInterface
    public interface Operacao {
        void executar(Connection conexao) throws Exception;
    }

    @FunctionalInterface
    public interface Consulta<T> {
        T executar(Connection conexao) throws Exception;
    }

    /**
     * Executa tudo numa única transação: ou o dado E o evento da outbox são gravados, ou nada é.
     * READ COMMITTED: cada leitura enxerga o que já foi confirmado (nada de "foto velha" do
     * REPEATABLE READ) e há menos bloqueios de intervalo, o que reduz deadlocks.
     */
    public static <T> T transacaoRetornando(Consulta<T> consulta) throws Exception {
        try (Connection conexao = conectar()) {
            conexao.setAutoCommit(false);
            conexao.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
            try {
                T resultado = consulta.executar(conexao);
                conexao.commit();
                return resultado;
            } catch (Exception erro) {
                try {
                    conexao.rollback();
                } catch (SQLException rollback) {
                    erro.addSuppressed(rollback);
                }
                throw erro;
            }
        }
    }

    public static void transacao(Operacao operacao) throws Exception {
        transacaoRetornando(conexao -> {
            operacao.executar(conexao);
            return null;
        });
    }
}
