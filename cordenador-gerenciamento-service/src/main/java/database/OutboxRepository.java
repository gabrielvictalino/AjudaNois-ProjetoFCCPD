package database;
import java.sql.*;
import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.databind.ObjectMapper;

public class OutboxRepository {

    private static final ObjectMapper mapper = new ObjectMapper();

    public record Evento(
        long id,
        String exchange,
        String routingKey,
        String payload
    ) {}

    // Registrar evento na mesma transação do CRUD
    public static void registrarEvento(
        Connection conexao,
        String exchange,
        String routingKey,
        Object dados
    ) throws Exception {

        String sql = """
            INSERT INTO eventos_outbox
            (exchange_name, routing_key, payload)
            VALUES (?, ?, ?)
            """;

        try (
            PreparedStatement stmt =
                conexao.prepareStatement(sql)
        ) {

            stmt.setString(1, exchange);
            stmt.setString(2, routingKey);
            stmt.setString(3, mapper.writeValueAsString(dados));

            stmt.executeUpdate();
        }
    }

    // Buscar eventos ainda não publicados
    public List<Evento> buscarPendentes()
            throws SQLException {

        List<Evento> eventos = new ArrayList<>();

        String sql = """
            SELECT id, exchange_name, routing_key, payload
            FROM eventos_outbox
            WHERE status = 'PENDENTE'
            ORDER BY id
            LIMIT 100
            """;

        try (
            Connection conexao = Conexao.conectar();
            PreparedStatement stmt = conexao.prepareStatement(sql);
            ResultSet resultado = stmt.executeQuery()
        ) {

            while (resultado.next()) {

                eventos.add(new Evento(
                    resultado.getLong("id"),
                    resultado.getString("exchange_name"),
                    resultado.getString("routing_key"),
                    resultado.getString("payload")
                ));
            }
        }

        return eventos;
    }

    // Marcar evento como publicado
    public void marcarPublicado(long id)
            throws SQLException {

        String sql = """
            UPDATE eventos_outbox
            SET status = 'PUBLICADO',
                publicado_em = CURRENT_TIMESTAMP,
                tentativas = tentativas + 1,
                ultimo_erro = NULL
            WHERE id = ?
            """;

        try (
            Connection conexao = Conexao.conectar();
            PreparedStatement stmt = conexao.prepareStatement(sql)
        ) {

            stmt.setLong(1, id);

            stmt.executeUpdate();
        }
    }

    // Registrar uma tentativa que falhou
    public void registrarFalha(long id, String erro)
            throws SQLException {

        String sql = """
            UPDATE eventos_outbox
            SET tentativas = tentativas + 1,
                ultimo_erro = ?,
                status = 'PENDENTE'
            WHERE id = ?
            """;

        if (erro == null) {
            erro = "Erro desconhecido";
        }

        if (erro.length() > 500) {
            erro = erro.substring(0, 500);
        }

        try (
            Connection conexao = Conexao.conectar();
            PreparedStatement stmt = conexao.prepareStatement(sql)
        ) {

            stmt.setString(1, erro);
            stmt.setLong(2, id);

            stmt.executeUpdate();
        }
    }
}

