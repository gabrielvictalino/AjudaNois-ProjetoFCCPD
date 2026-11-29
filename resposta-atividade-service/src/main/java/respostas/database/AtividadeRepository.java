package respostas.database;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class AtividadeRepository {
    public record Sala(int id, String nome) {}
    public record Questao(int id, String enunciado, BigDecimal pontuacao) {}
    public record Atividade(int id, String respostaId, Boolean correta, Integer posicao, BigDecimal pontos) {}

    public List<Sala> listarSalas(int aluno) throws SQLException {
        List<Sala> salas = new ArrayList<>();
        try (Connection conexao = Conexao.conectar();
             PreparedStatement stmt = conexao.prepareStatement("""
                 SELECT s.id, s.nome FROM salas s
                 JOIN matriculas m ON m.sala_id = s.id
                 JOIN alunos al ON al.id = m.aluno_id
                 WHERE m.aluno_id = ? AND al.ativo AND s.ativo ORDER BY s.nome, s.id
                 """)) {
            stmt.setInt(1, aluno);
            try (ResultSet resultado = stmt.executeQuery()) {
                while (resultado.next()) {
                    salas.add(new Sala(resultado.getInt("id"), resultado.getString("nome")));
                }
            }
        }
        return salas;
    }

    public List<Atividade> listarAtividades(int aluno, int sala) throws SQLException {
        List<Atividade> atividades = new ArrayList<>();
        try (Connection conexao = Conexao.conectar();
             PreparedStatement stmt = conexao.prepareStatement("""
                 SELECT a.id, r.id AS resposta_id, co.correta, co.posicao, co.pontos
                 FROM atividades a
                 JOIN salas s ON s.id = a.sala_id
                 JOIN matriculas m ON m.sala_id = a.sala_id AND m.aluno_id = ?
                 JOIN alunos al ON al.id = m.aluno_id
                 LEFT JOIN respostas r ON r.atividade_id = a.id AND r.aluno_id = m.aluno_id
                 LEFT JOIN resultados co ON co.resposta_id = r.id
                 WHERE a.sala_id = ? AND al.ativo AND s.ativo ORDER BY a.id
                 """)) {
            stmt.setInt(1, aluno);
            stmt.setInt(2, sala);
            try (ResultSet resultado = stmt.executeQuery()) {
                while (resultado.next()) {
                    atividades.add(new Atividade(resultado.getInt("id"), resultado.getString("resposta_id"),
                        resultado.getObject("correta", Boolean.class), resultado.getObject("posicao", Integer.class),
                        resultado.getBigDecimal("pontos")));
                }
            }
        }
        return atividades;
    }

    public List<Questao> listarQuestoes(int atividade) throws SQLException {
        try (Connection conexao = Conexao.conectar()) {
            return listarQuestoes(conexao, atividade);
        }
    }

    private List<Questao> listarQuestoes(Connection conexao, int atividade) throws SQLException {
        List<Questao> questoes = new ArrayList<>();
        try (PreparedStatement stmt = conexao.prepareStatement("""
            SELECT id, enunciado, pontuacao FROM questoes WHERE atividade_id = ? ORDER BY id
            """)) {
            stmt.setInt(1, atividade);
            try (ResultSet resultado = stmt.executeQuery()) {
                while (resultado.next()) {
                    questoes.add(new Questao(resultado.getInt("id"), resultado.getString("enunciado"),
                        resultado.getBigDecimal("pontuacao")));
                }
            }
        }
        return questoes;
    }

    public String enviar(int aluno, int sala, int atividade, Map<String, String> respostas) throws Exception {
        try {
            return Conexao.transacao(conexao -> {
                try (PreparedStatement stmt = conexao.prepareStatement("""
                    SELECT a.id FROM atividades a
                    JOIN salas s ON s.id = a.sala_id
                    JOIN matriculas m ON m.sala_id = a.sala_id
                    JOIN alunos al ON al.id = m.aluno_id
                    WHERE a.id = ? AND a.sala_id = ? AND m.aluno_id = ? AND al.ativo AND s.ativo FOR UPDATE
                    """)) {
                    stmt.setInt(1, atividade);
                    stmt.setInt(2, sala);
                    stmt.setInt(3, aluno);
                    try (ResultSet resultado = stmt.executeQuery()) {
                        if (!resultado.next()) {
                            throw new IllegalArgumentException("Atividade indisponível ou aluno sem vínculo com a sala.");
                        }
                    }
                }
                List<Questao> questoes = listarQuestoes(conexao, atividade);
                var ids = new HashSet<String>();
                for (Questao questao : questoes) {
                    ids.add(Integer.toString(questao.id()));
                }
                if (ids.isEmpty() || !ids.equals(respostas.keySet())
                        || respostas.values().stream().anyMatch(valor -> valor == null || valor.length() > 500)) {
                    throw new IllegalArgumentException("Informe as respostas das questões da atividade, com até 500 caracteres.");
                }
                String uuid = UUID.randomUUID().toString();
                Instant enviadaEm = Instant.now().truncatedTo(ChronoUnit.MILLIS);
                try (PreparedStatement stmt = conexao.prepareStatement("""
                    INSERT INTO respostas (id, atividade_id, aluno_id, enviada_em) VALUES (?, ?, ?, ?)
                    """)) {
                    stmt.setString(1, uuid);
                    stmt.setInt(2, atividade);
                    stmt.setInt(3, aluno);
                    stmt.setTimestamp(4, Timestamp.from(enviadaEm));
                    stmt.executeUpdate();
                }
                try (PreparedStatement stmt = conexao.prepareStatement("""
                    INSERT INTO itens_resposta (resposta_id, questao_id, resposta) VALUES (?, ?, ?)
                    """)) {
                    for (Questao questao : questoes) {
                        stmt.setString(1, uuid);
                        stmt.setInt(2, questao.id());
                        stmt.setString(3, respostas.get(Integer.toString(questao.id())));
                        stmt.addBatch();
                    }
                    stmt.executeBatch();
                }
                OutboxRepository.registrar(conexao, Map.of(
                    "resposta_id", uuid, "atividade_id", atividade, "aluno_id", aluno,
                    "enviada_em", enviadaEm.toString(), "respostas", respostas));
                return uuid;
            });
        } catch (SQLException erro) {
            if (erro.getErrorCode() == 1062) {
                throw new IllegalStateException("O aluno já enviou uma resposta para esta atividade.");
            }
            throw erro;
        }
    }

    public String statusEnvio(int aluno, String resposta) throws SQLException {
        try (Connection conexao = Conexao.conectar();
             PreparedStatement stmt = conexao.prepareStatement("""
                 SELECT o.status FROM eventos_outbox o JOIN respostas r
                 ON JSON_UNQUOTE(JSON_EXTRACT(o.payload, '$.resposta_id')) = r.id
                 WHERE r.id = ? AND r.aluno_id = ? AND o.routing_key = 'resposta.enviada'
                 ORDER BY o.id DESC LIMIT 1
                 """)) {
            stmt.setString(1, resposta);
            stmt.setInt(2, aluno);
            try (ResultSet resultado = stmt.executeQuery()) {
                if (!resultado.next()) {
                    return "SEM_REGISTRO";
                }
                return resultado.getString("status");
            }
        }
    }

    public Atividade buscarAtividade(int aluno, int atividade) throws SQLException {
        try (Connection conexao = Conexao.conectar();
             PreparedStatement stmt = conexao.prepareStatement("""
                 SELECT a.id, r.id AS resposta_id, co.correta, co.posicao, co.pontos
                 FROM atividades a
                 JOIN salas s ON s.id = a.sala_id
                 JOIN matriculas m ON m.sala_id = a.sala_id AND m.aluno_id = ?
                 JOIN alunos al ON al.id = m.aluno_id
                 LEFT JOIN respostas r ON r.atividade_id = a.id AND r.aluno_id = m.aluno_id
                 LEFT JOIN resultados co ON co.resposta_id = r.id
                 WHERE a.id = ? AND al.ativo AND s.ativo
                 """)) {
            stmt.setInt(1, aluno);
            stmt.setInt(2, atividade);
            try (ResultSet resultado = stmt.executeQuery()) {
                if (!resultado.next()) {
                    return null;
                }
                return new Atividade(resultado.getInt("id"), resultado.getString("resposta_id"),
                    resultado.getObject("correta", Boolean.class), resultado.getObject("posicao", Integer.class),
                    resultado.getBigDecimal("pontos"));
            }
        }
    }

    public int buscarSala(int atividade) throws SQLException {
        try (Connection conexao = Conexao.conectar();
             PreparedStatement stmt = conexao.prepareStatement("SELECT sala_id FROM atividades WHERE id = ?")) {
            stmt.setInt(1, atividade);
            try (ResultSet resultado = stmt.executeQuery()) {
                if (!resultado.next()) {
                    throw new IllegalArgumentException("Atividade inexistente.");
                }
                return resultado.getInt(1);
            }
        }
    }
}
