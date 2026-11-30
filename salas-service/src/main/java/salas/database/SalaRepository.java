package salas.database;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import salas.Payloads;
import salas.RegraDeNegocioException;
import salas.Validacao;

/**
 * Dono da entidade Sala. Toda alteração grava a sala E o evento da outbox na mesma transação.
 *
 * <p>Consistência: as salas são dado FORTEMENTE consistente dentro do MS2 (transação ACID +
 * controle de concorrência otimista pela coluna {@code versao}); para os demais serviços a
 * consistência é EVENTUAL (eles recebem {@code sala.*} pelo RabbitMQ).
 */
public class SalaRepository {
    private static final int ERRO_CHAVE_DUPLICADA = 1062;

    public record Sala(int id, String nome, int professorId, int versao) {}

    /** Nome do professor (cópia do MS1) se ele existe e está ativo; senão {@code null}. */
    public String nomeDoProfessor(int professorId) throws SQLException {
        try (Connection conexao = Conexao.conectar()) {
            return professorAtivo(conexao, professorId);
        }
    }

    public Sala criar(int professorId, String nome) throws Exception {
        String nomeValido = Validacao.nomeDaSala(nome);
        try {
            return Conexao.transacaoRetornando(conexao -> {
                String professorNome = professorAtivo(conexao, professorId);
                if (professorNome == null) {
                    throw new RegraDeNegocioException("Professor " + professorId
                        + " não encontrado ou inativo (o cadastro vem do coordenador, via evento).");
                }
                int id = inserir(conexao, nomeValido, professorId);
                OutboxRepository.registrar(conexao, "sala.criada",
                    Payloads.sala(id, nomeValido, professorId, professorNome, 1));
                return new Sala(id, nomeValido, professorId, 1);
            });
        } catch (SQLException erro) {
            throw traduzir(erro, nomeValido);
        }
    }

    /**
     * Renomeia a sala se, e somente se, ela ainda estiver na versão que o professor leu
     * ({@code versaoLida}). Se outra sessão alterou no meio tempo, a alteração é rejeitada em vez
     * de sobrescrever em silêncio (nada de "lost update").
     */
    public Sala renomear(int salaId, int professorId, String novoNome, int versaoLida) throws Exception {
        String nomeValido = Validacao.nomeDaSala(novoNome);
        try {
            return Conexao.transacaoRetornando(conexao -> {
                if (!atualizarSeVersaoConfere(conexao, salaId, professorId, nomeValido, versaoLida)) {
                    Sala atual = buscar(conexao, salaId, professorId, false);
                    if (atual == null) {
                        throw naoEncontrada(salaId);
                    }
                    throw new RegraDeNegocioException("Conflito: a sala " + salaId + " foi alterada por outra sessão"
                        + " (você viu a versão " + versaoLida + "; a atual é " + atual.versao()
                        + "). Consulte a sala de novo e repita a alteração.");
                }
                Sala sala = buscar(conexao, salaId, professorId, false);
                OutboxRepository.registrar(conexao, "sala.atualizada",
                    Payloads.sala(sala.id(), sala.nome(), professorId, nomeDoProfessorQualquer(conexao, professorId),
                        sala.versao()));
                return sala;
            });
        } catch (SQLException erro) {
            throw traduzir(erro, nomeValido);
        }
    }

    public void remover(int salaId, int professorId) throws Exception {
        Conexao.transacao(conexao -> {
            // Trava a linha: ninguém renomeia nem remove esta sala enquanto decidimos.
            Sala sala = buscar(conexao, salaId, professorId, true);
            if (sala == null) {
                throw naoEncontrada(salaId);
            }
            int abertos = contarProcessosAbertos(conexao, salaId);
            if (abertos > 0) {
                throw new RegraDeNegocioException("A sala " + salaId + " tem " + abertos
                    + " processo(s) seletivo(s) aberto(s). Encerre-o(s) antes de remover a sala.");
            }
            try (PreparedStatement stmt = conexao.prepareStatement("DELETE FROM salas WHERE id = ?")) {
                stmt.setInt(1, salaId);
                stmt.executeUpdate();
            }
            OutboxRepository.registrar(conexao, "sala.removida", Payloads.salaRemovida(salaId));
        });
    }

    public List<Sala> listarDoProfessor(int professorId) throws SQLException {
        List<Sala> salas = new ArrayList<>();
        try (Connection conexao = Conexao.conectar();
             PreparedStatement stmt = conexao.prepareStatement(
                 "SELECT id, nome, professor_id, versao FROM salas WHERE professor_id = ? ORDER BY id")) {
            stmt.setInt(1, professorId);
            try (ResultSet resultado = stmt.executeQuery()) {
                while (resultado.next()) {
                    salas.add(ler(resultado));
                }
            }
        }
        return salas;
    }

    /** Sala do professor ou {@code null}. */
    public Sala buscarDoProfessor(int salaId, int professorId) throws SQLException {
        try (Connection conexao = Conexao.conectar()) {
            return buscar(conexao, salaId, professorId, false);
        }
    }

    // ------------------------------------------------------------------ internos

    private static boolean atualizarSeVersaoConfere(Connection conexao, int salaId, int professorId, String nome,
                                                    int versaoLida) throws SQLException {
        try (PreparedStatement stmt = conexao.prepareStatement("""
            UPDATE salas SET nome = ?, versao = versao + 1
            WHERE id = ? AND professor_id = ? AND versao = ?
            """)) {
            stmt.setString(1, nome);
            stmt.setInt(2, salaId);
            stmt.setInt(3, professorId);
            stmt.setInt(4, versaoLida);
            return stmt.executeUpdate() == 1;
        }
    }

    private static int inserir(Connection conexao, String nome, int professorId) throws SQLException {
        try (PreparedStatement stmt = conexao.prepareStatement(
                "INSERT INTO salas (nome, professor_id) VALUES (?, ?)", Statement.RETURN_GENERATED_KEYS)) {
            stmt.setString(1, nome);
            stmt.setInt(2, professorId);
            stmt.executeUpdate();
            try (ResultSet chaves = stmt.getGeneratedKeys()) {
                if (!chaves.next()) {
                    throw new SQLException("O banco não devolveu o ID da sala criada.");
                }
                return chaves.getInt(1);
            }
        }
    }

    private static Sala buscar(Connection conexao, int salaId, int professorId, boolean travar) throws SQLException {
        String sql = "SELECT id, nome, professor_id, versao FROM salas WHERE id = ? AND professor_id = ?"
            + (travar ? " FOR UPDATE" : "");
        try (PreparedStatement stmt = conexao.prepareStatement(sql)) {
            stmt.setInt(1, salaId);
            stmt.setInt(2, professorId);
            try (ResultSet resultado = stmt.executeQuery()) {
                return resultado.next() ? ler(resultado) : null;
            }
        }
    }

    private static int contarProcessosAbertos(Connection conexao, int salaId) throws SQLException {
        try (PreparedStatement stmt = conexao.prepareStatement(
                "SELECT COUNT(*) FROM processos_seletivos WHERE sala_id = ? AND status = 'ABERTO'")) {
            stmt.setInt(1, salaId);
            try (ResultSet resultado = stmt.executeQuery()) {
                resultado.next();
                return resultado.getInt(1);
            }
        }
    }

    private static String professorAtivo(Connection conexao, int professorId) throws SQLException {
        try (PreparedStatement stmt = conexao.prepareStatement(
                "SELECT nome FROM professores WHERE id = ? AND ativo = TRUE")) {
            stmt.setInt(1, professorId);
            try (ResultSet resultado = stmt.executeQuery()) {
                return resultado.next() ? resultado.getString(1) : null;
            }
        }
    }

    /** Nome do professor mesmo que ele tenha sido desativado depois (para o corpo do evento). */
    private static String nomeDoProfessorQualquer(Connection conexao, int professorId) throws SQLException {
        try (PreparedStatement stmt = conexao.prepareStatement("SELECT nome FROM professores WHERE id = ?")) {
            stmt.setInt(1, professorId);
            try (ResultSet resultado = stmt.executeQuery()) {
                return resultado.next() ? resultado.getString(1) : "#" + professorId;
            }
        }
    }

    private static Sala ler(ResultSet resultado) throws SQLException {
        return new Sala(resultado.getInt("id"), resultado.getString("nome"),
            resultado.getInt("professor_id"), resultado.getInt("versao"));
    }

    private static RegraDeNegocioException naoEncontrada(int salaId) {
        return new RegraDeNegocioException("Sala " + salaId + " não encontrada para este professor.");
    }

    /** Nome repetido para o mesmo professor (UNIQUE) vira mensagem de negócio; o resto sobe como está. */
    private static Exception traduzir(SQLException erro, String nome) {
        if (erro.getErrorCode() == ERRO_CHAVE_DUPLICADA) {
            return new RegraDeNegocioException("Você já tem uma sala chamada \"" + nome + "\".");
        }
        return erro;
    }
}
