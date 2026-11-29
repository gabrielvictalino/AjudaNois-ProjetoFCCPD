package database;

import java.sql.*;
import java.util.*;
import com.fasterxml.jackson.databind.ObjectMapper;

public class OutboxRepository {
    private static final ObjectMapper mapper = new ObjectMapper();
    public static final String EXCHANGE = "ajudanois.eventos";
    public record Evento(long id, String exchange, String routingKey, String payload) {}

    public static void registrarEvento(Connection c, String exchange, String routingKey, Object dados) throws Exception {
        try (PreparedStatement s = c.prepareStatement("INSERT INTO eventos_outbox (exchange_name,routing_key,payload) VALUES (?,?,?)")) {
            String payload = mapper.writeValueAsString(dados);
            if (payload.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 65535)
                throw new IllegalArgumentException("Evento excede o limite TEXT da outbox; reduza a atividade.");
            s.setString(1, exchange); s.setString(2, routingKey); s.setString(3, payload);
            s.executeUpdate();
        }
    }
    public List<Evento> buscarPendentes() throws SQLException {
        List<Evento> lista = new ArrayList<>();
        try (Connection c = Conexao.conectar(); PreparedStatement s = c.prepareStatement(
            "SELECT id,exchange_name,routing_key,payload FROM eventos_outbox WHERE status='PENDENTE' ORDER BY id LIMIT 100");
            ResultSet r = s.executeQuery()) {
            while (r.next()) lista.add(new Evento(r.getLong(1), r.getString(2), r.getString(3), r.getString(4)));
        }
        return lista;
    }
    public void marcarPublicado(long id) throws SQLException {
        try (Connection c = Conexao.conectar(); PreparedStatement s = c.prepareStatement("""
            UPDATE eventos_outbox SET status='PUBLICADO', publicado_em=CURRENT_TIMESTAMP,
                tentativas=tentativas+1, ultimo_erro=NULL WHERE id=? AND status='PENDENTE'
            """)) {
            s.setLong(1,id); s.executeUpdate();
        }
    }
    public void registrarFalha(long id, String erro) throws SQLException {
        if (erro == null) erro = "Erro desconhecido";
        try (Connection c = Conexao.conectar(); PreparedStatement s = c.prepareStatement("""
            UPDATE eventos_outbox SET tentativas=tentativas+1, ultimo_erro=? WHERE id=? AND status='PENDENTE'
            """)) {
            s.setString(1,erro.substring(0,Math.min(500,erro.length()))); s.setLong(2,id); s.executeUpdate();
        }
    }
    public int contarPendentes() throws SQLException {
        try (Connection c=Conexao.conectar(); PreparedStatement s=c.prepareStatement("SELECT COUNT(*) FROM eventos_outbox WHERE status='PENDENTE'"); ResultSet r=s.executeQuery()) {
            r.next(); return r.getInt(1);
        }
    }
}
