package login.database;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Set;
import login.Senha;

public class UsuarioRepository {
    public record Usuario(String tipo, int referenciaId) {}

    public void criar(String tipo, int referencia, String login, String senha) throws Exception {
        if (!Set.of("ALUNO", "PROFESSOR", "COORDENADOR").contains(tipo) || referencia <= 0
                || login == null || login.isBlank() || login.length() > 100
                || senha == null || senha.isBlank() || senha.length() > 100) {
            throw new IllegalArgumentException("Dados de criação de usuário inválidos.");
        }
        try {
            Conexao.transacao(conexao -> {
                try (PreparedStatement stmt = conexao.prepareStatement("""
                    SELECT login, senha FROM usuarios WHERE tipo = ? AND referencia_id = ? FOR UPDATE
                    """)) {
                    stmt.setString(1, tipo);
                    stmt.setInt(2, referencia);
                    try (ResultSet resultado = stmt.executeQuery()) {
                        if (resultado.next()) {
                            if (!login.equals(resultado.getString("login"))
                                    || !Senha.confere(senha, resultado.getString("senha"))) {
                                throw new IllegalArgumentException("Criação conflitante com usuário existente.");
                            }
                            return;
                        }
                    }
                }
                try (PreparedStatement stmt = conexao.prepareStatement("""
                    INSERT INTO usuarios (login, senha, tipo, referencia_id) VALUES (?, ?, ?, ?)
                    """)) {
                    stmt.setString(1, login);
                    stmt.setString(2, Senha.criar(senha));
                    stmt.setString(3, tipo);
                    stmt.setInt(4, referencia);
                    stmt.executeUpdate();
                }
            });
        } catch (SQLException erro) {
            if (erro.getErrorCode() == 1062) {
                throw new IllegalArgumentException("Login ou referência já cadastrado.");
            }
            throw erro;
        }
    }

    public void remover(String tipo, int referencia) throws Exception {
        Conexao.transacao(conexao -> {
            try (PreparedStatement stmt = conexao.prepareStatement("DELETE FROM usuarios WHERE tipo = ? AND referencia_id = ?")) {
                stmt.setString(1, tipo);
                stmt.setInt(2, referencia);
                stmt.executeUpdate();
            }
        });
    }

    public Usuario autenticar(String login, String senha) throws Exception {
        try (Connection conexao = Conexao.conectar();
             PreparedStatement stmt = conexao.prepareStatement("SELECT senha, tipo, referencia_id FROM usuarios WHERE login = ?")) {
            stmt.setString(1, login);
            try (ResultSet resultado = stmt.executeQuery()) {
                if (!resultado.next() || !Senha.confere(senha, resultado.getString("senha"))) {
                    return null;
                }
                return new Usuario(resultado.getString("tipo"), resultado.getInt("referencia_id"));
            }
        }
    }
}
