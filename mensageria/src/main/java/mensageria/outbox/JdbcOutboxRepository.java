package mensageria.outbox;

import mensageria.database.ConexaoJdbc;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Implementação JDBC pronta para a tabela padrão {@code eventos_outbox} compartilhada
 * por todos os 8 microsserviços do AjudaNois (compatível com MySQL 8.4 e H2 MODE=MySQL).
 */
public class JdbcOutboxRepository implements OutboxRepository {

    private static final int TAMANHO_MAX_ERRO = 480;

    private final ConexaoJdbc conexao;

    public JdbcOutboxRepository(ConexaoJdbc conexao) {
        this.conexao = conexao;
    }

    /**
     * Grava um evento pendente na tabela {@code eventos_outbox} usando a mesma conexão/transação
     * SQL da operação de domínio (Transactional Outbox).
     */
    public void inserir(
            Connection conn,
            String exchangeName,
            String routingKey,
            String payloadJson
    ) throws SQLException {
        String sql = """
                INSERT INTO eventos_outbox (exchange_name, routing_key, payload, status, tentativas)
                VALUES (?, ?, ?, 'PENDENTE', 0)
                """;
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, exchangeName);
            stmt.setString(2, routingKey);
            stmt.setString(3, payloadJson);
            stmt.executeUpdate();
        }
    }

    @Override
    public List<EventoOutbox> buscarPendentes(int limite) throws SQLException {
        String sql = """
                SELECT id, exchange_name, routing_key, payload, status, tentativas, ultimo_erro, criado_em, publicado_em
                  FROM eventos_outbox
                 WHERE status = 'PENDENTE'
                 ORDER BY id ASC
                 LIMIT ?
                """;
        List<EventoOutbox> pendentes = new ArrayList<>();
        try (Connection conn = conexao.conectar();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, limite);
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    pendentes.add(mapear(rs));
                }
            }
        }
        return pendentes;
    }

    @Override
    public List<EventoOutbox> listarRecentes(int limite) throws SQLException {
        String sql = """
                SELECT id, exchange_name, routing_key, payload, status, tentativas, ultimo_erro, criado_em, publicado_em
                  FROM eventos_outbox
                 ORDER BY id DESC
                 LIMIT ?
                """;
        List<EventoOutbox> lista = new ArrayList<>();
        try (Connection conn = conexao.conectar();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, limite);
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    lista.add(mapear(rs));
                }
            }
        }
        return lista;
    }

    @Override
    public int contarPendentes() throws SQLException {
        String sql = "SELECT COUNT(*) FROM eventos_outbox WHERE status = 'PENDENTE'";
        try (Connection conn = conexao.conectar();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {
            return rs.next() ? rs.getInt(1) : 0;
        }
    }

    @Override
    public void marcarPublicado(long outboxId) throws SQLException {
        String sql = """
                UPDATE eventos_outbox
                   SET status = 'PUBLICADO',
                       tentativas = tentativas + 1,
                       ultimo_erro = NULL,
                       publicado_em = CURRENT_TIMESTAMP
                 WHERE id = ?
                """;
        try (Connection conn = conexao.conectar();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setLong(1, outboxId);
            stmt.executeUpdate();
        }
    }

    @Override
    public void registrarFalha(long outboxId, String erro) throws SQLException {
        String erroTruncado = (erro != null && erro.length() > TAMANHO_MAX_ERRO)
                ? erro.substring(0, TAMANHO_MAX_ERRO)
                : erro;
        String sql = """
                UPDATE eventos_outbox
                   SET tentativas = tentativas + 1,
                       ultimo_erro = ?
                 WHERE id = ?
                """;
        try (Connection conn = conexao.conectar();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, erroTruncado);
            stmt.setLong(2, outboxId);
            stmt.executeUpdate();
        }
    }

    private EventoOutbox mapear(ResultSet rs) throws SQLException {
        Timestamp criado = rs.getTimestamp("criado_em");
        Timestamp publicado = rs.getTimestamp("publicado_em");
        return new EventoOutbox(
                rs.getLong("id"),
                rs.getString("exchange_name"),
                rs.getString("routing_key"),
                rs.getString("payload"),
                rs.getString("status"),
                rs.getInt("tentativas"),
                rs.getString("ultimo_erro"),
                criado != null ? criado.toInstant() : Instant.EPOCH,
                publicado != null ? publicado.toInstant() : null
        );
    }
}
