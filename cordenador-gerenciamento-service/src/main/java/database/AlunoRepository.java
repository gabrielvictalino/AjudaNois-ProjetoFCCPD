package database;

import entidades.Aluno;

import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class AlunoRepository {

    private static final String EXCHANGE = "ajudanois.eventos";

    // LISTAR ALUNOS
    public void listarAlunos() {

        String sql = "SELECT id, nome FROM alunos";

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

    // RETORNAR IDs DOS ALUNOS
    public List<Integer> retornarAlunos() {

        List<Integer> idAlunos = new ArrayList<>();

        String sql = "SELECT id FROM alunos";

        try (
            Connection conexao = Conexao.conectar();
            PreparedStatement stmt = conexao.prepareStatement(sql);
            ResultSet resultado = stmt.executeQuery()
        ) {

            while (resultado.next()) {

                idAlunos.add(resultado.getInt("id"));
            }

            return idAlunos;

        } catch (SQLException e) {

            e.printStackTrace();
            return null;
        }
    }

    // BUSCAR ALUNO PELO ID
    public Aluno buscarAluno(int id) {

        String sql = "SELECT * FROM alunos WHERE id = ?";

        try (
            Connection conexao = Conexao.conectar();
            PreparedStatement stmt = conexao.prepareStatement(sql)
        ) {

            stmt.setInt(1, id);

            try (ResultSet resultado = stmt.executeQuery()) {

                if (resultado.next()) {

                    return new Aluno(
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

    // VERIFICAR SE ALUNO EXISTE
    public boolean existeAluno(int id) {

        String sql = "SELECT 1 FROM alunos WHERE id = ?";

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

    // INSERIR ALUNO
    public boolean inserirAluno(Aluno aluno) {

        String sql = """
            INSERT INTO alunos (id, nome, login, senha)
            VALUES (?, ?, ?, ?)
            """;

        try (Connection conexao = Conexao.conectar()) {

            conexao.setAutoCommit(false);

            try (PreparedStatement stmt = conexao.prepareStatement(sql)) {

                stmt.setInt(1, aluno.getId());
                stmt.setString(2, aluno.getNome());
                stmt.setString(3, aluno.getLogin());
                stmt.setString(4, aluno.getSenha());

                if (stmt.executeUpdate() == 0) {

                    conexao.rollback();
                    return false;
                }

                OutboxRepository.registrarEvento(
                    conexao,
                    EXCHANGE,
                    "aluno.criado",
                    Map.of(
                        "id", aluno.getId(),
                        "nome", aluno.getNome(),
                        "login", aluno.getLogin(),
                        "senha", aluno.getSenha()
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

    // ATUALIZAR ALUNO
    public boolean atualizarAluno(Aluno aluno) {

        String sql = """
            UPDATE alunos
            SET nome = ?, login = ?, senha = ?
            WHERE id = ?
            """;

        try (Connection conexao = Conexao.conectar()) {

            conexao.setAutoCommit(false);

            try (PreparedStatement stmt = conexao.prepareStatement(sql)) {

                stmt.setString(1, aluno.getNome());
                stmt.setString(2, aluno.getLogin());
                stmt.setString(3, aluno.getSenha());
                stmt.setInt(4, aluno.getId());

                if (stmt.executeUpdate() == 0) {

                    conexao.rollback();
                    return false;
                }

                OutboxRepository.registrarEvento(
                    conexao,
                    EXCHANGE,
                    "aluno.atualizado",
                    Map.of(
                        "id", aluno.getId(),
                        "nome", aluno.getNome(),
                        "login", aluno.getLogin(),
                        "senha", aluno.getSenha()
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

    // DELETAR ALUNO
    public boolean deletarAluno(int id) {

        String sql = "DELETE FROM alunos WHERE id = ?";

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
                    "aluno.removido",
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
