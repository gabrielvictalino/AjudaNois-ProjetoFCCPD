package salas.database;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import salas.Copias;
import salas.Log;

/** Cópias locais (professores, alunos e processos seletivos) mantidas por eventos de outros serviços. */
public class CopiaRepository implements Copias {
    private static final int ERRO_CHAVE_DUPLICADA = 1062;

    @Override
    public void professorSalvo(String messageId, String routingKey, int id, String nome) throws Exception {
        Conexao.transacao(conexao -> {
            if (!primeiraVez(conexao, messageId, routingKey)) {
                return;
            }
            try (PreparedStatement stmt = conexao.prepareStatement("""
                INSERT INTO professores (id, nome, ativo) VALUES (?, ?, TRUE)
                ON DUPLICATE KEY UPDATE nome = ?, ativo = TRUE
                """)) {
                stmt.setInt(1, id);
                stmt.setString(2, nome);
                stmt.setString(3, nome);
                stmt.executeUpdate();
            }
        });
    }

    @Override
    public void professorRemovido(String messageId, String routingKey, int id) throws Exception {
        Conexao.transacao(conexao -> {
            if (!primeiraVez(conexao, messageId, routingKey)) {
                return;
            }
            // Remoção lógica. Se o evento de criação ainda não chegou, guarda um nome provisório.
            try (PreparedStatement stmt = conexao.prepareStatement("""
                INSERT INTO professores (id, nome, ativo) VALUES (?, ?, FALSE)
                ON DUPLICATE KEY UPDATE ativo = FALSE
                """)) {
                stmt.setInt(1, id);
                stmt.setString(2, "#" + id);
                stmt.executeUpdate();
            }
        });
    }

    @Override
    public void alunoSalvo(String messageId, String routingKey, int id, String nome) throws Exception {
        Conexao.transacao(conexao -> {
            if (!primeiraVez(conexao, messageId, routingKey)) {
                return;
            }
            try (PreparedStatement stmt = conexao.prepareStatement("""
                INSERT INTO alunos (id, nome, ativo) VALUES (?, ?, TRUE)
                ON DUPLICATE KEY UPDATE nome = ?, ativo = TRUE
                """)) {
                stmt.setInt(1, id);
                stmt.setString(2, nome);
                stmt.setString(3, nome);
                stmt.executeUpdate();
            }
        });
    }

    @Override
    public void alunoRemovido(String messageId, String routingKey, int id) throws Exception {
        Conexao.transacao(conexao -> {
            if (!primeiraVez(conexao, messageId, routingKey)) {
                return;
            }
            try (PreparedStatement stmt = conexao.prepareStatement("""
                INSERT INTO alunos (id, nome, ativo) VALUES (?, ?, FALSE)
                ON DUPLICATE KEY UPDATE ativo = FALSE
                """)) {
                stmt.setInt(1, id);
                stmt.setString(2, "#" + id);
                stmt.executeUpdate();
            }
        });
    }

    @Override
    public void processoSeletivoAtualizado(String messageId, String routingKey, int id, int salaId, String status)
            throws Exception {
        Conexao.transacao(conexao -> {
            if (!primeiraVez(conexao, messageId, routingKey)) {
                return;
            }
            String atual = null;
            try (PreparedStatement stmt = conexao.prepareStatement(
                    "SELECT status FROM processos_seletivos WHERE id = ? FOR UPDATE")) {
                stmt.setInt(1, id);
                try (ResultSet resultado = stmt.executeQuery()) {
                    if (resultado.next()) {
                        atual = resultado.getString(1);
                    }
                }
            }
            if (atual == null) {
                try (PreparedStatement stmt = conexao.prepareStatement(
                        "INSERT INTO processos_seletivos (id, sala_id, status) VALUES (?, ?, ?)")) {
                    stmt.setInt(1, id);
                    stmt.setInt(2, salaId);
                    stmt.setString(3, status);
                    stmt.executeUpdate();
                }
            } else if (!"ENCERRADO".equals(atual)) {
                // ABERTO -> ENCERRADO é o único caminho: evento atrasado não reabre o processo.
                try (PreparedStatement stmt = conexao.prepareStatement(
                        "UPDATE processos_seletivos SET sala_id = ?, status = ? WHERE id = ?")) {
                    stmt.setInt(1, salaId);
                    stmt.setString(2, status);
                    stmt.setInt(3, id);
                    stmt.executeUpdate();
                }
            }
        });
    }

    /**
     * Deduplicação: registra o messageId; se ele já existe, o evento já foi aplicado antes
     * (reentrega do RabbitMQ ou reenvio da outbox) e deve ser ignorado.
     */
    private static boolean primeiraVez(Connection conexao, String messageId, String routingKey) throws SQLException {
        try (PreparedStatement stmt = conexao.prepareStatement(
                "INSERT INTO eventos_recebidos (message_id, routing_key) VALUES (?, ?)")) {
            stmt.setString(1, messageId);
            stmt.setString(2, routingKey);
            stmt.executeUpdate();
            return true;
        } catch (SQLException erro) {
            if (erro.getErrorCode() == ERRO_CHAVE_DUPLICADA) {
                Log.info("recepcao", "Evento duplicado ignorado (já aplicado): " + routingKey + " | " + messageId);
                return false;
            }
            throw erro;
        }
    }
}
