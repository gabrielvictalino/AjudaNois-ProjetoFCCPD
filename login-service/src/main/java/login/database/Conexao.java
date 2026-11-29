package login.database;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

public class Conexao {
    public static Connection conectar() throws SQLException {
        String url = System.getenv().getOrDefault("DB_URL",
            "jdbc:mysql://localhost:3317/login_db?connectionTimeZone=UTC"
                + "&forceConnectionTimeZoneToSession=true&connectTimeout=3000&socketTimeout=10000");
        return DriverManager.getConnection(url,
            System.getenv().getOrDefault("DB_USER", "login"),
            System.getenv().getOrDefault("DB_PASSWORD", "senha"));
    }

    @FunctionalInterface
    public interface Operacao {
        void executar(Connection conexao) throws Exception;
    }

    public static void transacao(Operacao operacao) throws Exception {
        try (Connection conexao = conectar()) {
            conexao.setAutoCommit(false);
            try {
                operacao.executar(conexao);
                conexao.commit();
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
}
