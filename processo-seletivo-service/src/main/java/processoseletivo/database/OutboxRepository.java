package processoseletivo.database;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/**
 * Transactional Outbox: o evento é gravado na mesma transação da alteração do dado
 * ({@link #registrar}) e só depois um worker o publica no RabbitMQ.
 */
public class OutboxRepository {
    public static final String EXCHANGE = "ajudanois.eventos";
    private static final ObjectMapper JSON = new ObjectMapper();

    public record Evento(long id, String exchange, String routingKey, String payload) {}

    /** Grava o evento usando a conexão (transação) da própria alteração. */
    public static void registrar(Connection conexao, String routingKey, Object dados) throws Exception {
        try (PreparedStatement stmt = conexao.prepareStatement(
                "INSERT INTO eventos_outbox (exchange_name, routing_key, payload) VALUES (?, ?, ?)")) {
            stmt.setString(1, EXCHANGE);
            stmt.setString(2, routingKey);
            stmt.setString(3, JSON.writeValueAsString(dados));
            stmt.executeUpdate();
        }
    }

    public List<Evento> listarPendentes() throws SQLException {
        List<Evento> eventos = new ArrayList<>();
        try (Connection conexao = Conexao.conectar();
             PreparedStatement stmt = conexao.prepareStatement("""
                 SELECT id, exchange_name, routing_key, payload
                 FROM eventos_outbox WHERE status = 'PENDENTE' ORDER BY id LIMIT 100
                 """);
             ResultSet resultado = stmt.executeQuery()) {
            while (resultado.next()) {
                eventos.add(new Evento(resultado.getLong("id"), resultado.getString("exchange_name"),
                    resultado.getString("routing_key"), resultado.getString("payload")));
            }
        }
        return eventos;
    }

    /** Só é chamado depois que o RabbitMQ confirmou o recebimento (publisher confirm). */
    public void marcarPublicado(long id) throws SQLException {
        try (Connection conexao = Conexao.conectar();
             PreparedStatement stmt = conexao.prepareStatement("""
                 UPDATE eventos_outbox SET status = 'PUBLICADO', publicado_em = CURRENT_TIMESTAMP,
                     tentativas = tentativas + 1, ultimo_erro = NULL
                 WHERE id = ? AND status = 'PENDENTE'
                 """)) {
            stmt.setLong(1, id);
            stmt.executeUpdate();
        }
    }

    public void registrarFalha(long id, String mensagem) throws SQLException {
        String erro = mensagem == null ? "Falha de publicação" : mensagem;
        try (Connection conexao = Conexao.conectar();
             PreparedStatement stmt = conexao.prepareStatement("""
                 UPDATE eventos_outbox SET tentativas = tentativas + 1, ultimo_erro = ?
                 WHERE id = ? AND status = 'PENDENTE'
                 """)) {
            stmt.setString(1, erro.substring(0, Math.min(500, erro.length())));
            stmt.setLong(2, id);
            stmt.executeUpdate();
        }
    }
}
