package database;
import java.sql.*;
import java.util.ArrayList;
import java.util.List;

import entidades.Professor;

//Fazer consultas dos professores
public class ProfessorRepository {

    public void listarProfessores() {

        String sql = "SELECT * FROM professores";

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
    public List<Integer> retornarProfessores() {
        List<Integer> idProfessores = new ArrayList<>();
        String sql = "SELECT * FROM professores";

        try (
            Connection conexao = Conexao.conectar();
            PreparedStatement stmt = conexao.prepareStatement(sql);
            ResultSet resultado = stmt.executeQuery()
        ) {

            while (resultado.next()) {

                int id = resultado.getInt("id");
                idProfessores.add(id);
            }
            return idProfessores;
        } catch (SQLException e) {
            e.printStackTrace();
        }
        return null;
    }
    public boolean inserirProfessor(Professor professor) {

        String sql = "INSERT INTO professores (id, nome, login, senha) VALUES (?, ?, ?, ?)";

        try (
            Connection conexao = Conexao.conectar();
            PreparedStatement stmt = conexao.prepareStatement(sql)
        ) {

            stmt.setInt(1, professor.getId());
            stmt.setString(2, professor.getNome());
            stmt.setString(3, professor.getLogin());
            stmt.setString(4, professor.getSenha());

            return stmt.executeUpdate() > 0;

        } catch (SQLException e) {
            e.printStackTrace();
            return false;
        }
    }
    public boolean atualizarProfessor(Professor professor) {

    String sql = "UPDATE professores SET nome = ?, login = ?, senha = ? WHERE id = ?";

        try (
            Connection conexao = Conexao.conectar();
            PreparedStatement stmt = conexao.prepareStatement(sql)
        ) {

            stmt.setString(1, professor.getNome());
            stmt.setString(2, professor.getLogin());
            stmt.setString(3, professor.getSenha());
            stmt.setInt(4, professor.getId());

            return stmt.executeUpdate() > 0;

        } catch (SQLException e) {
            e.printStackTrace();
            return false;
        }
    
    }
    public boolean deletarProfessor(int id) {

        String sql = "DELETE FROM professores WHERE id = ?";

        try (
            Connection conexao = Conexao.conectar();
            PreparedStatement stmt = conexao.prepareStatement(sql)
        ) {

            stmt.setInt(1, id);

            return stmt.executeUpdate() > 0;

        } catch (SQLException e) {
            e.printStackTrace();
            return false;
        }
    }
}