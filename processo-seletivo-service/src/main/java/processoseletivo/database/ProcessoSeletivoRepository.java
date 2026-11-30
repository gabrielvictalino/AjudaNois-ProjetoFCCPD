package processoseletivo.database;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import processoseletivo.Payloads;
import processoseletivo.RegraDeNegocioException;
import processoseletivo.Validacao;

/**
 * Dono das entidades ProcessoSeletivo e Monitor. Toda alteração grava o dado E o evento da outbox
 * na mesma transação.
 *
 * <p>Consistência: o limite de vagas é uma invariante que NÃO pode ser violada, então é FORTE
 * dentro do MS3: toda operação sobre um processo começa travando a linha dele
 * ({@code SELECT ... FOR UPDATE}), o que serializa aceitações simultâneas. A leitura das
 * inscrições vem de uma cópia do MS4 (consistência eventual).
 */
public class ProcessoSeletivoRepository {
    private static final int ERRO_CHAVE_DUPLICADA = 1062;

    public record Processo(int id, int salaId, int professorId, String titulo, int maxVagas, String status,
                           int monitores) {}

    public record Inscrito(int alunoId, String nome, String status, boolean monitor) {}

    public record SalaCopia(int id, String nome) {}

    /** Nome do professor (cópia do MS1) se ele existe e está ativo; senão {@code null}. */
    public String nomeDoProfessor(int professorId) throws SQLException {
        try (Connection conexao = Conexao.conectar()) {
            return professorAtivo(conexao, professorId);
        }
    }

    // ------------------------------------------------------------------ escrita

    public Processo publicar(int professorId, int salaId, String titulo, int maxVagas) throws Exception {
        String tituloValido = Validacao.titulo(titulo);
        int vagasValidas = Validacao.maxVagas(maxVagas);
        return Conexao.transacaoRetornando(conexao -> {
            if (professorAtivo(conexao, professorId) == null) {
                throw new RegraDeNegocioException("Professor " + professorId
                    + " não encontrado ou inativo (o cadastro vem do coordenador, via evento).");
            }
            // Trava a cópia da sala: serializa com o tratamento de sala.removida (que faz o mesmo).
            try (PreparedStatement stmt = conexao.prepareStatement(
                    "SELECT professor_id, ativo FROM salas WHERE id = ? FOR UPDATE")) {
                stmt.setInt(1, salaId);
                try (ResultSet resultado = stmt.executeQuery()) {
                    if (!resultado.next()) {
                        throw new RegraDeNegocioException("Sala " + salaId
                            + " não encontrada (o MS2 precisa tê-la criado e o evento sala.criada ter chegado).");
                    }
                    if (!resultado.getBoolean("ativo")) {
                        throw new RegraDeNegocioException("A sala " + salaId + " foi removida.");
                    }
                    int dono = resultado.getInt("professor_id");
                    if (resultado.wasNull()) {
                        throw new RegraDeNegocioException("O dono da sala " + salaId + " ainda não é conhecido.");
                    }
                    if (dono != professorId) {
                        throw new RegraDeNegocioException("A sala " + salaId + " não pertence a você.");
                    }
                }
            }
            int id;
            try (PreparedStatement stmt = conexao.prepareStatement("""
                INSERT INTO processos_seletivos (sala_id, professor_id, titulo, max_vagas) VALUES (?, ?, ?, ?)
                """, Statement.RETURN_GENERATED_KEYS)) {
                stmt.setInt(1, salaId);
                stmt.setInt(2, professorId);
                stmt.setString(3, tituloValido);
                stmt.setInt(4, vagasValidas);
                stmt.executeUpdate();
                try (ResultSet chaves = stmt.getGeneratedKeys()) {
                    if (!chaves.next()) {
                        throw new SQLException("O banco não devolveu o ID do processo seletivo criado.");
                    }
                    id = chaves.getInt(1);
                }
            }
            OutboxRepository.registrar(conexao, "processo_seletivo.publicado",
                Payloads.processo(id, salaId, professorId, tituloValido, "ABERTO", vagasValidas));
            return new Processo(id, salaId, professorId, tituloValido, vagasValidas, "ABERTO", 0);
        });
    }

    /**
     * Aceita um aluno inscrito como monitor. A linha do processo é travada ANTES de contar as vagas:
     * duas aceitações simultâneas ficam em fila, e a segunda enxerga a vaga já ocupada pela primeira.
     * Sem esse lock, as duas contariam "1 vaga livre" e o processo passaria do limite.
     */
    public void aceitarMonitor(int professorId, int processoId, int alunoId) throws Exception {
        try {
            Conexao.transacao(conexao -> {
                Processo processo = travar(conexao, professorId, processoId, true);
                if (!alunoAtivo(conexao, alunoId)) {
                    throw new RegraDeNegocioException("Aluno " + alunoId
                        + " não encontrado ou inativo (o cadastro vem do coordenador, via evento).");
                }
                if (!temInscricaoAtiva(conexao, alunoId, processoId)) {
                    throw new RegraDeNegocioException("O aluno " + alunoId
                        + " não tem inscrição ativa no processo seletivo " + processoId + ".");
                }
                if (jaEMonitorDaSala(conexao, alunoId, processo.salaId())) {
                    throw new RegraDeNegocioException("O aluno " + alunoId + " já é monitor da sala "
                        + processo.salaId() + ".");
                }
                int ocupadas = contarMonitores(conexao, processoId);
                if (ocupadas >= processo.maxVagas()) {
                    throw new RegraDeNegocioException("Vagas esgotadas: " + ocupadas + " de "
                        + processo.maxVagas() + " já preenchidas.");
                }
                try (PreparedStatement stmt = conexao.prepareStatement(
                        "INSERT INTO monitores (aluno_id, sala_id, processo_seletivo_id) VALUES (?, ?, ?)")) {
                    stmt.setInt(1, alunoId);
                    stmt.setInt(2, processo.salaId());
                    stmt.setInt(3, processoId);
                    stmt.executeUpdate();
                }
                OutboxRepository.registrar(conexao, "monitor.designado", Payloads.monitor(alunoId, processo.salaId()));
            });
        } catch (SQLException erro) {
            if (erro.getErrorCode() == ERRO_CHAVE_DUPLICADA) {
                throw new RegraDeNegocioException("O aluno " + alunoId + " já é monitor desta sala.");
            }
            throw erro;
        }
    }

    public void removerMonitor(int professorId, int processoId, int alunoId) throws Exception {
        Conexao.transacao(conexao -> {
            // Pode remover monitor mesmo com o processo já encerrado (é o resultado do processo).
            Processo processo = travar(conexao, professorId, processoId, false);
            try (PreparedStatement stmt = conexao.prepareStatement(
                    "DELETE FROM monitores WHERE aluno_id = ? AND processo_seletivo_id = ?")) {
                stmt.setInt(1, alunoId);
                stmt.setInt(2, processoId);
                if (stmt.executeUpdate() == 0) {
                    throw new RegraDeNegocioException("O aluno " + alunoId
                        + " não é monitor do processo seletivo " + processoId + ".");
                }
            }
            OutboxRepository.registrar(conexao, "monitor.removido", Payloads.monitor(alunoId, processo.salaId()));
        });
    }

    public void encerrar(int professorId, int processoId) throws Exception {
        Conexao.transacao(conexao -> {
            Processo processo = travar(conexao, professorId, processoId, true);
            try (PreparedStatement stmt = conexao.prepareStatement(
                    "UPDATE processos_seletivos SET status = 'ENCERRADO' WHERE id = ?")) {
                stmt.setInt(1, processoId);
                stmt.executeUpdate();
            }
            OutboxRepository.registrar(conexao, "processo_seletivo.encerrado",
                Payloads.processo(processo.id(), processo.salaId(), processo.professorId(), processo.titulo(),
                    "ENCERRADO", processo.maxVagas()));
        });
    }

    // ------------------------------------------------------------------ consultas

    public List<SalaCopia> listarSalasDoProfessor(int professorId) throws SQLException {
        List<SalaCopia> salas = new ArrayList<>();
        try (Connection conexao = Conexao.conectar();
             PreparedStatement stmt = conexao.prepareStatement(
                 "SELECT id, nome FROM salas WHERE professor_id = ? AND ativo = TRUE ORDER BY id")) {
            stmt.setInt(1, professorId);
            try (ResultSet resultado = stmt.executeQuery()) {
                while (resultado.next()) {
                    salas.add(new SalaCopia(resultado.getInt("id"), resultado.getString("nome")));
                }
            }
        }
        return salas;
    }

    public List<Processo> listarDoProfessor(int professorId) throws SQLException {
        List<Processo> processos = new ArrayList<>();
        try (Connection conexao = Conexao.conectar();
             PreparedStatement stmt = conexao.prepareStatement("""
                 SELECT p.id, p.sala_id, p.professor_id, p.titulo, p.max_vagas, p.status,
                        (SELECT COUNT(*) FROM monitores m WHERE m.processo_seletivo_id = p.id) AS monitores
                 FROM processos_seletivos p WHERE p.professor_id = ? ORDER BY p.id
                 """)) {
            stmt.setInt(1, professorId);
            try (ResultSet resultado = stmt.executeQuery()) {
                while (resultado.next()) {
                    processos.add(new Processo(resultado.getInt("id"), resultado.getInt("sala_id"),
                        resultado.getInt("professor_id"), resultado.getString("titulo"),
                        resultado.getInt("max_vagas"), resultado.getString("status"), resultado.getInt("monitores")));
                }
            }
        }
        return processos;
    }

    public List<Inscrito> listarInscritos(int professorId, int processoId) throws SQLException {
        List<Inscrito> inscritos = new ArrayList<>();
        try (Connection conexao = Conexao.conectar()) {
            try (PreparedStatement stmt = conexao.prepareStatement(
                    "SELECT professor_id FROM processos_seletivos WHERE id = ?")) {
                stmt.setInt(1, processoId);
                try (ResultSet resultado = stmt.executeQuery()) {
                    if (!resultado.next()) {
                        throw naoEncontrado(processoId);
                    }
                    if (resultado.getInt(1) != professorId) {
                        throw new RegraDeNegocioException("O processo seletivo " + processoId + " não pertence a você.");
                    }
                }
            }
            try (PreparedStatement stmt = conexao.prepareStatement("""
                SELECT i.aluno_id, a.nome, i.status,
                       EXISTS (SELECT 1 FROM monitores m
                               WHERE m.aluno_id = i.aluno_id AND m.processo_seletivo_id = i.processo_seletivo_id) AS monitor
                FROM inscricoes i LEFT JOIN alunos a ON a.id = i.aluno_id
                WHERE i.processo_seletivo_id = ? ORDER BY i.inscricao_id
                """)) {
                stmt.setInt(1, processoId);
                try (ResultSet resultado = stmt.executeQuery()) {
                    while (resultado.next()) {
                        String nome = resultado.getString("nome");
                        inscritos.add(new Inscrito(resultado.getInt("aluno_id"),
                            nome == null ? "(aluno ainda não sincronizado)" : nome,
                            resultado.getString("status"), resultado.getBoolean("monitor")));
                    }
                }
            }
        }
        return inscritos;
    }

    // ------------------------------------------------------------------ internos

    /** Trava a linha do processo e confere dono (e, se pedido, que ainda esteja aberto). */
    private static Processo travar(Connection conexao, int professorId, int processoId, boolean exigirAberto)
            throws SQLException {
        try (PreparedStatement stmt = conexao.prepareStatement("""
            SELECT id, sala_id, professor_id, titulo, max_vagas, status
            FROM processos_seletivos WHERE id = ? FOR UPDATE
            """)) {
            stmt.setInt(1, processoId);
            try (ResultSet resultado = stmt.executeQuery()) {
                if (!resultado.next()) {
                    throw naoEncontrado(processoId);
                }
                if (resultado.getInt("professor_id") != professorId) {
                    throw new RegraDeNegocioException("O processo seletivo " + processoId + " não pertence a você.");
                }
                String status = resultado.getString("status");
                if (exigirAberto && !"ABERTO".equals(status)) {
                    throw new RegraDeNegocioException("O processo seletivo " + processoId + " está " + status + ".");
                }
                return new Processo(resultado.getInt("id"), resultado.getInt("sala_id"),
                    resultado.getInt("professor_id"), resultado.getString("titulo"),
                    resultado.getInt("max_vagas"), status, 0);
            }
        }
    }

    private static int contarMonitores(Connection conexao, int processoId) throws SQLException {
        try (PreparedStatement stmt = conexao.prepareStatement(
                "SELECT COUNT(*) FROM monitores WHERE processo_seletivo_id = ?")) {
            stmt.setInt(1, processoId);
            try (ResultSet resultado = stmt.executeQuery()) {
                resultado.next();
                return resultado.getInt(1);
            }
        }
    }

    private static boolean jaEMonitorDaSala(Connection conexao, int alunoId, int salaId) throws SQLException {
        try (PreparedStatement stmt = conexao.prepareStatement(
                "SELECT 1 FROM monitores WHERE aluno_id = ? AND sala_id = ?")) {
            stmt.setInt(1, alunoId);
            stmt.setInt(2, salaId);
            try (ResultSet resultado = stmt.executeQuery()) {
                return resultado.next();
            }
        }
    }

    private static boolean temInscricaoAtiva(Connection conexao, int alunoId, int processoId) throws SQLException {
        try (PreparedStatement stmt = conexao.prepareStatement("""
            SELECT 1 FROM inscricoes
            WHERE aluno_id = ? AND processo_seletivo_id = ? AND status = 'INSCRITO' LIMIT 1
            """)) {
            stmt.setInt(1, alunoId);
            stmt.setInt(2, processoId);
            try (ResultSet resultado = stmt.executeQuery()) {
                return resultado.next();
            }
        }
    }

    private static boolean alunoAtivo(Connection conexao, int alunoId) throws SQLException {
        try (PreparedStatement stmt = conexao.prepareStatement(
                "SELECT 1 FROM alunos WHERE id = ? AND ativo = TRUE")) {
            stmt.setInt(1, alunoId);
            try (ResultSet resultado = stmt.executeQuery()) {
                return resultado.next();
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

    private static RegraDeNegocioException naoEncontrado(int processoId) {
        return new RegraDeNegocioException("Processo seletivo " + processoId + " não encontrado.");
    }
}
