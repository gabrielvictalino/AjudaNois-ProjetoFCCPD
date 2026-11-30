package processoseletivo.database;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import processoseletivo.Copias;
import processoseletivo.Log;
import processoseletivo.Payloads;

/** Cópias locais (professores, alunos, salas e inscrições) mantidas por eventos de outros serviços. */
public class CopiaRepository implements Copias {
    private static final int ERRO_CHAVE_DUPLICADA = 1062;

    @Override
    public void professorSalvo(String messageId, String routingKey, int id, String nome) throws Exception {
        salvarPessoa("professores", messageId, routingKey, id, nome);
    }

    @Override
    public void professorRemovido(String messageId, String routingKey, int id) throws Exception {
        removerPessoa("professores", messageId, routingKey, id);
    }

    @Override
    public void alunoSalvo(String messageId, String routingKey, int id, String nome) throws Exception {
        salvarPessoa("alunos", messageId, routingKey, id, nome);
    }

    @Override
    public void alunoRemovido(String messageId, String routingKey, int id) throws Exception {
        removerPessoa("alunos", messageId, routingKey, id);
    }

    // `tabela` vem sempre de uma constante deste arquivo, nunca da mensagem.
    private void salvarPessoa(String tabela, String messageId, String routingKey, int id, String nome)
            throws Exception {
        Conexao.transacao(conexao -> {
            if (!primeiraVez(conexao, messageId, routingKey)) {
                return;
            }
            try (PreparedStatement stmt = conexao.prepareStatement(
                    "INSERT INTO " + tabela + " (id, nome, ativo) VALUES (?, ?, TRUE) "
                        + "ON DUPLICATE KEY UPDATE nome = ?, ativo = TRUE")) {
                stmt.setInt(1, id);
                stmt.setString(2, nome);
                stmt.setString(3, nome);
                stmt.executeUpdate();
            }
        });
    }

    private void removerPessoa(String tabela, String messageId, String routingKey, int id) throws Exception {
        Conexao.transacao(conexao -> {
            if (!primeiraVez(conexao, messageId, routingKey)) {
                return;
            }
            // Remoção lógica (mantém o histórico). Sem criação prévia, guarda um nome provisório.
            try (PreparedStatement stmt = conexao.prepareStatement(
                    "INSERT INTO " + tabela + " (id, nome, ativo) VALUES (?, ?, FALSE) "
                        + "ON DUPLICATE KEY UPDATE ativo = FALSE")) {
                stmt.setInt(1, id);
                stmt.setString(2, "#" + id);
                stmt.executeUpdate();
            }
        });
    }

    @Override
    public void salaSalva(String messageId, String routingKey, int id, String nome, Integer professorId,
                          String professorNome, Integer versao) throws Exception {
        Conexao.transacao(conexao -> {
            if (!primeiraVez(conexao, messageId, routingKey)) {
                return;
            }
            boolean existe = false;
            boolean ativa = false;
            int versaoAtual = 0;
            try (PreparedStatement stmt = conexao.prepareStatement(
                    "SELECT versao, ativo FROM salas WHERE id = ? FOR UPDATE")) {
                stmt.setInt(1, id);
                try (ResultSet resultado = stmt.executeQuery()) {
                    if (resultado.next()) {
                        existe = true;
                        versaoAtual = resultado.getInt(1);
                        ativa = resultado.getBoolean(2);
                    }
                }
            }
            if (!existe) {
                try (PreparedStatement stmt = conexao.prepareStatement("""
                    INSERT INTO salas (id, nome, professor_id, professor_nome, versao, ativo)
                    VALUES (?, ?, ?, ?, ?, TRUE)
                    """)) {
                    stmt.setInt(1, id);
                    stmt.setString(2, nome);
                    inteiroOuNulo(stmt, 3, professorId);
                    if (professorNome == null) {
                        stmt.setNull(4, Types.VARCHAR);
                    } else {
                        stmt.setString(4, professorNome);
                    }
                    stmt.setInt(5, versao == null ? 0 : versao);
                    stmt.executeUpdate();
                }
            } else if (!ativa) {
                // Sala removida é definitiva (IDs do MS2 não se repetem): atualização atrasada não a ressuscita.
                Log.info("recepcao", "Atualização atrasada de sala já removida ignorada: " + id + " | " + messageId);
            } else if (versao != null && versao < versaoAtual) {
                Log.info("recepcao", "Atualização antiga da sala " + id + " ignorada (versão " + versao
                    + " < " + versaoAtual + ") | " + messageId);
            } else {
                try (PreparedStatement stmt = conexao.prepareStatement("""
                    UPDATE salas SET nome = ?, professor_id = COALESCE(?, professor_id),
                        professor_nome = COALESCE(?, professor_nome), versao = COALESCE(?, versao)
                    WHERE id = ?
                    """)) {
                    stmt.setString(1, nome);
                    inteiroOuNulo(stmt, 2, professorId);
                    if (professorNome == null) {
                        stmt.setNull(3, Types.VARCHAR);
                    } else {
                        stmt.setString(3, professorNome);
                    }
                    inteiroOuNulo(stmt, 4, versao);
                    stmt.setInt(5, id);
                    stmt.executeUpdate();
                }
            }
        });
    }

    /**
     * Sala removida: marca a cópia como inativa e FECHA os processos seletivos abertos dela, avisando
     * os outros serviços com {@code processo_seletivo.encerrado}. Compensa a janela em que o MS2
     * removeu a sala olhando uma cópia ainda sem o processo recém-publicado. A linha da sala é
     * travada primeiro, na mesma ordem que {@code publicar()}, então os dois nunca se cruzam.
     */
    @Override
    public void salaRemovida(String messageId, String routingKey, int id) throws Exception {
        Conexao.transacao(conexao -> {
            if (!primeiraVez(conexao, messageId, routingKey)) {
                return;
            }
            try (PreparedStatement stmt = conexao.prepareStatement("""
                INSERT INTO salas (id, nome, versao, ativo) VALUES (?, ?, 0, FALSE)
                ON DUPLICATE KEY UPDATE ativo = FALSE
                """)) {
                stmt.setInt(1, id);
                stmt.setString(2, "#" + id);
                stmt.executeUpdate();
            }
            record Aberto(int id, int professorId, String titulo, int maxVagas) {}
            List<Aberto> abertos = new ArrayList<>();
            try (PreparedStatement stmt = conexao.prepareStatement("""
                SELECT id, professor_id, titulo, max_vagas FROM processos_seletivos
                WHERE sala_id = ? AND status = 'ABERTO' FOR UPDATE
                """)) {
                stmt.setInt(1, id);
                try (ResultSet resultado = stmt.executeQuery()) {
                    while (resultado.next()) {
                        abertos.add(new Aberto(resultado.getInt(1), resultado.getInt(2), resultado.getString(3),
                            resultado.getInt(4)));
                    }
                }
            }
            for (Aberto processo : abertos) {
                try (PreparedStatement stmt = conexao.prepareStatement(
                        "UPDATE processos_seletivos SET status = 'ENCERRADO' WHERE id = ?")) {
                    stmt.setInt(1, processo.id());
                    stmt.executeUpdate();
                }
                OutboxRepository.registrar(conexao, "processo_seletivo.encerrado",
                    Payloads.processo(processo.id(), id, processo.professorId(), processo.titulo(), "ENCERRADO",
                        processo.maxVagas()));
                Log.info("recepcao", "Sala " + id + " removida: processo seletivo " + processo.id() + " encerrado.");
            }
        });
    }

    @Override
    public void inscricaoCriada(String messageId, String routingKey, long inscricaoId, int alunoId,
                                int processoSeletivoId) throws Exception {
        Conexao.transacao(conexao -> {
            if (!primeiraVez(conexao, messageId, routingKey)) {
                return;
            }
            // Se a linha já existe (inclusive CANCELADA, por evento fora de ordem), nada muda.
            try (PreparedStatement stmt = conexao.prepareStatement("""
                INSERT INTO inscricoes (inscricao_id, aluno_id, processo_seletivo_id, status)
                VALUES (?, ?, ?, 'INSCRITO')
                ON DUPLICATE KEY UPDATE inscricao_id = inscricao_id
                """)) {
                stmt.setLong(1, inscricaoId);
                stmt.setInt(2, alunoId);
                stmt.setInt(3, processoSeletivoId);
                stmt.executeUpdate();
            }
        });
    }

    @Override
    public void inscricaoCancelada(String messageId, String routingKey, long inscricaoId, int alunoId,
                                   int processoSeletivoId) throws Exception {
        Conexao.transacao(conexao -> {
            if (!primeiraVez(conexao, messageId, routingKey)) {
                return;
            }
            // O MS4 cria uma inscrição NOVA (outro inscricao_id) numa reinscrição, então CANCELADA é final.
            try (PreparedStatement stmt = conexao.prepareStatement("""
                INSERT INTO inscricoes (inscricao_id, aluno_id, processo_seletivo_id, status)
                VALUES (?, ?, ?, 'CANCELADA')
                ON DUPLICATE KEY UPDATE status = 'CANCELADA'
                """)) {
                stmt.setLong(1, inscricaoId);
                stmt.setInt(2, alunoId);
                stmt.setInt(3, processoSeletivoId);
                stmt.executeUpdate();
            }
        });
    }

    private static void inteiroOuNulo(PreparedStatement stmt, int posicao, Integer valor) throws SQLException {
        if (valor == null) {
            stmt.setNull(posicao, Types.INTEGER);
        } else {
            stmt.setInt(posicao, valor);
        }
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
