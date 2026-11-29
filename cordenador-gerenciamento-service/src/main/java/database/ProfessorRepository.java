package database;

import entidades.Professor;

import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class ProfessorRepository {

    private static final String EXCHANGE = "ajudanois.eventos";

    // LISTAR PROFESSORES
    public void listarProfessores() {

        String sql = "SELECT id, nome FROM professores";

        try (
            Connection conexao = Conexao.conectar();
            PreparedStatement stmt = conexao.prepareStatement(sql);
            ResultSet resultado = stmt.executeQuery()
        ) {

            while (resultado.next()) {

                int id = resultado.getInt("id");
                String nome = resultado.getString("nome");

                System.out.println(id + " - " + nome);
            }

        } catch (SQLException e) {
            e.printStackTrace();
        }
    }

    // RETORNAR IDs DOS PROFESSORES
    public List<Integer> retornarProfessores() {

        List<Integer> idProfessores = new ArrayList<>();

        String sql = "SELECT id FROM professores";

        try (
            Connection conexao = Conexao.conectar();
            PreparedStatement stmt = conexao.prepareStatement(sql);
            ResultSet resultado = stmt.executeQuery()
        ) {

            while (resultado.next()) {

                idProfessores.add(resultado.getInt("id"));
            }

            return idProfessores;

        } catch (SQLException e) {
            e.printStackTrace();
            return null;
        }
    }

    // BUSCAR PROFESSOR PELO ID
    public Professor buscarProfessor(int id) {

        String sql = "SELECT * FROM professores WHERE id = ?";

        try (
            Connection conexao = Conexao.conectar();
            PreparedStatement stmt = conexao.prepareStatement(sql)
        ) {

            stmt.setInt(1, id);

            try (ResultSet resultado = stmt.executeQuery()) {

                if (resultado.next()) {

                    return new Professor(
                        resultado.getInt("id"),
                        resultado.getString("nome"),
                        resultado.getString("login"),
                        resultado.getString("senha")
                    );
                }
            }

        } catch (SQLException e) {
            e.printStackTrace();
        }

        return null;
    }

    // VERIFICAR SE PROFESSOR EXISTE
    public boolean existeProfessor(int id) {

        String sql = "SELECT 1 FROM professores WHERE id = ?";

        try (
            Connection conexao = Conexao.conectar();
            PreparedStatement stmt = conexao.prepareStatement(sql)
        ) {

            stmt.setInt(1, id);

            try (ResultSet resultado = stmt.executeQuery()) {

                return resultado.next();
            }

        } catch (SQLException e) {
            e.printStackTrace();
            return false;
        }
    }

    // INSERIR PROFESSOR
    public boolean inserirProfessor(Professor professor) {

        String sql = """
            INSERT INTO professores (id, nome, login, senha)
            VALUES (?, ?, ?, ?)
            """;

        try (Connection conexao = Conexao.conectar()) {

            conexao.setAutoCommit(false);

            try (PreparedStatement stmt = conexao.prepareStatement(sql)) {

                stmt.setInt(1, professor.getId());
                stmt.setString(2, professor.getNome());
                stmt.setString(3, professor.getLogin());
                stmt.setString(4, professor.getSenha());

                if (stmt.executeUpdate() == 0) {

                    conexao.rollback();
                    return false;
                }

                OutboxRepository.registrarEvento(
                    conexao,
                    EXCHANGE,
                    "professor.criado",
                    Map.of(
                        "id", professor.getId(),
                        "nome", professor.getNome(),
                        "login", professor.getLogin(),
                        "senha", professor.getSenha()
                    )
                );

                conexao.commit();

                return true;

            } catch (Exception e) {

                try {
                    conexao.rollback();
                } catch (SQLException erroRollback) {
                    e.addSuppressed(erroRollback);
                }

                e.printStackTrace();
                return false;
            }

        } catch (SQLException e) {

            e.printStackTrace();
            return false;
        }
    }

    // ATUALIZAR PROFESSOR
    public boolean atualizarProfessor(Professor professor) {

        String sql = """
            UPDATE professores
            SET nome = ?, login = ?, senha = ?
            WHERE id = ?
            """;

        try (Connection conexao = Conexao.conectar()) {

            conexao.setAutoCommit(false);

            try (PreparedStatement stmt = conexao.prepareStatement(sql)) {

                stmt.setString(1, professor.getNome());
                stmt.setString(2, professor.getLogin());
                stmt.setString(3, professor.getSenha());
                stmt.setInt(4, professor.getId());

                if (stmt.executeUpdate() == 0) {

                    conexao.rollback();
                    return false;
                }

                OutboxRepository.registrarEvento(
                    conexao,
                    EXCHANGE,
                    "professor.atualizado",
                    Map.of(
                        "id", professor.getId(),
                        "nome", professor.getNome(),
                        "login", professor.getLogin(),
                        "senha", professor.getSenha()
                    )
                );

                conexao.commit();

                return true;

            } catch (Exception e) {

                try {
                    conexao.rollback();
                } catch (SQLException erroRollback) {
                    e.addSuppressed(erroRollback);
                }

                e.printStackTrace();
                return false;
            }

        } catch (SQLException e) {

            e.printStackTrace();
            return false;
        }
    }

    // DELETAR PROFESSOR
    public boolean deletarProfessor(int id) {

        String sql = "DELETE FROM professores WHERE id = ?";

        try (Connection conexao = Conexao.conectar()) {

            conexao.setAutoCommit(false);

            try (PreparedStatement stmt = conexao.prepareStatement(sql)) {

                stmt.setInt(1, id);

                if (stmt.executeUpdate() == 0) {

                    conexao.rollback();
                    return false;
                }

                OutboxRepository.registrarEvento(
                    conexao,
                    EXCHANGE,
                    "professor.removido",
                    Map.of("id", id)
                );

                conexao.commit();

                return true;

            } catch (Exception e) {

                try {
                    conexao.rollback();
                } catch (SQLException erroRollback) {
                    e.addSuppressed(erroRollback);
                }

                e.printStackTrace();
                return false;
            }

        } catch (SQLException e) {

            e.printStackTrace();
            return false;
        }
    }
}
