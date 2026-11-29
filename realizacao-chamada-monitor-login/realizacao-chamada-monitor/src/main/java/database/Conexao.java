package database;

import java.sql.*;

public class Conexao {
    public static Connection conectar() throws SQLException {
        String url = System.getenv().getOrDefault("DB_URL",
            "jdbc:mysql://localhost:3307/monitor_db?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true&connectTimeout=3000&socketTimeout=10000");
        return DriverManager.getConnection(url,
            System.getenv().getOrDefault("DB_USER", "monitor"),
            System.getenv().getOrDefault("DB_PASSWORD", "monitor_dev"));
    }

    @FunctionalInterface
    public interface Operacao<T> { T executar(Connection c) throws Exception; }

    public static <T> T transacao(Operacao<T> operacao) throws Exception {
        try (Connection c = conectar()) {
            c.setAutoCommit(false);
            try {
                T resultado = operacao.executar(c);
                c.commit();
                return resultado;
            } catch (Exception e) {
                try { c.rollback(); } catch (SQLException erro) { e.addSuppressed(erro); }
                throw e;
            }
        }
    }
}
