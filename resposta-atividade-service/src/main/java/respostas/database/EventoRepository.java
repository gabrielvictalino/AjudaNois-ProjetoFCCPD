package respostas.database;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

public class EventoRepository {
    private static final ObjectMapper JSON = new ObjectMapper();

    public void processar(String messageId, String evento, String payload) throws Exception {
        if (messageId == null || messageId.isBlank()) {
            throw new IllegalArgumentException("Evento sem messageId.");
        }
        JsonNode dados = JSON.readTree(payload);
        if (dados == null || !dados.isObject()) {
            throw new IllegalArgumentException("O corpo do evento deve ser um objeto JSON.");
        }
        Conexao.transacao(conexao -> {
            switch (evento) {
                case "aluno.criado" -> copiar(conexao, "alunos", dados, true);
                case "aluno.atualizado" -> copiar(conexao, "alunos", dados, false);
                case "sala.criada", "sala.atualizada" -> copiar(conexao, "salas", dados, false);
                case "aluno.removido" -> desativar(conexao, "alunos", "aluno_id", id(dados, "id"));
                case "sala.removida" -> desativar(conexao, "salas", "sala_id", id(dados, "id"));
                case "matricula.criada", "matricula.confirmada", "matricula.atualizada" ->
                    matricula(conexao, dados, true);
                case "matricula.removida", "matricula.cancelada" -> matricula(conexao, dados, false);
                case "atividade.criada" -> atividade(conexao, dados);
                case "correcao.realizada" -> resultado(conexao, dados);
                default -> throw new IllegalArgumentException("Evento não suportado: " + evento);
            }
            return null;
        });
    }

    private void copiar(Connection conexao, String tabela, JsonNode dados, boolean reativar) throws Exception {
        String sql = "INSERT INTO " + tabela + " (id, nome, ativo) VALUES (?, ?, TRUE) "
            + "ON DUPLICATE KEY UPDATE "
            + (reativar ? "nome = ?, ativo = TRUE" : "nome = IF(ativo, ?, nome)");
        String nome = texto(dados, "nome", 150);
        try (PreparedStatement stmt = conexao.prepareStatement(sql)) {
            stmt.setInt(1, id(dados, "id"));
            stmt.setString(2, nome);
            stmt.setString(3, nome);
            stmt.executeUpdate();
        }
    }

    private void desativar(Connection conexao, String tabela, String coluna, int id) throws Exception {
        // Registra a remoção mesmo quando a criação ainda não chegou e preserva o histórico.
        try (PreparedStatement stmt = conexao.prepareStatement("INSERT INTO " + tabela
                + " (id, nome, ativo) VALUES (?, ?, FALSE) ON DUPLICATE KEY UPDATE ativo = FALSE")) {
            stmt.setInt(1, id);
            stmt.setString(2, "#" + id);
            stmt.executeUpdate();
        }
        try (PreparedStatement stmt = conexao.prepareStatement("DELETE FROM matriculas WHERE " + coluna + " = ?")) {
            stmt.setInt(1, id);
            stmt.executeUpdate();
        }
    }

    private void matricula(Connection conexao, JsonNode dados, boolean ativa) throws Exception {
        int aluno = id(dados, "aluno_id");
        int sala = id(dados, "sala_id");
        if (ativa && (inativa(conexao, "alunos", aluno) || inativa(conexao, "salas", sala))) {
            // O evento é confirmado sem recriar vínculo e não será reaplicado depois.
            return;
        }
        String sql = ativa
            ? "INSERT INTO matriculas (aluno_id, sala_id) VALUES (?, ?) ON DUPLICATE KEY UPDATE aluno_id = aluno_id"
            : "DELETE FROM matriculas WHERE aluno_id = ? AND sala_id = ?";
        try (PreparedStatement stmt = conexao.prepareStatement(sql)) {
            stmt.setInt(1, aluno);
            stmt.setInt(2, sala);
            stmt.executeUpdate();
        }
    }

    private boolean inativa(Connection conexao, String tabela, int id) throws Exception {
        try (PreparedStatement stmt = conexao.prepareStatement("SELECT ativo FROM " + tabela + " WHERE id = ? FOR UPDATE")) {
            stmt.setInt(1, id);
            try (ResultSet resultado = stmt.executeQuery()) {
                return resultado.next() && !resultado.getBoolean("ativo");
            }
        }
    }

    private void atividade(Connection conexao, JsonNode dados) throws Exception {
        int atividade = id(dados, "id");
        int sala = id(dados, "sala_id");
        JsonNode questoes = dados.get("questoes");
        if (questoes == null || !questoes.isArray() || questoes.isEmpty()) {
            throw new IllegalArgumentException("A atividade precisa conter questões.");
        }
        try (PreparedStatement stmt = conexao.prepareStatement("""
            INSERT INTO atividades (id, sala_id) VALUES (?, ?)
            ON DUPLICATE KEY UPDATE sala_id = ?
            """)) {
            stmt.setInt(1, atividade);
            stmt.setInt(2, sala);
            stmt.setInt(3, sala);
            stmt.executeUpdate();
        }
        Set<Integer> ids = new HashSet<>();
        for (JsonNode questao : questoes) {
            int id = id(questao, "id");
            if (!ids.add(id)) {
                throw new IllegalArgumentException("Questão repetida: " + id);
            }
            String enunciado = texto(questao, "enunciado", 2000);
            BigDecimal pontuacao = decimal(questao, "pontuacao");
            if (pontuacao.signum() == 0) {
                throw new IllegalArgumentException("A pontuação da questão deve ser positiva.");
            }
            try (PreparedStatement stmt = conexao.prepareStatement("""
                SELECT atividade_id FROM questoes WHERE id = ?
                """)) {
                stmt.setInt(1, id);
                try (ResultSet resultado = stmt.executeQuery()) {
                    if (resultado.next() && resultado.getInt(1) != atividade) {
                        throw new IllegalArgumentException("Questão pertence a outra atividade: " + id);
                    }
                }
            }
            try (PreparedStatement stmt = conexao.prepareStatement("""
                INSERT INTO questoes (id, atividade_id, enunciado, pontuacao) VALUES (?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE enunciado = ?, pontuacao = ?
                """)) {
                stmt.setInt(1, id);
                stmt.setInt(2, atividade);
                stmt.setString(3, enunciado);
                stmt.setBigDecimal(4, pontuacao);
                stmt.setString(5, enunciado);
                stmt.setBigDecimal(6, pontuacao);
                stmt.executeUpdate();
            }
        }
    }

    private void resultado(Connection conexao, JsonNode dados) throws Exception {
        String resposta = UUID.fromString(texto(dados, "resposta_id", 36)).toString();
        JsonNode correta = dados.get("correta");
        if (correta == null || !correta.isBoolean()) {
            throw new IllegalArgumentException("correta deve ser um booleano.");
        }
        BigDecimal pontos = decimal(dados, "pontos");
        Integer posicao = dados.hasNonNull("posicao") ? id(dados, "posicao") : null;
        try (PreparedStatement stmt = conexao.prepareStatement("""
            SELECT 1 FROM respostas WHERE id = ? AND atividade_id = ? AND aluno_id = ?
            """)) {
            stmt.setString(1, resposta);
            stmt.setInt(2, id(dados, "atividade_id"));
            stmt.setInt(3, id(dados, "aluno_id"));
            try (ResultSet resultado = stmt.executeQuery()) {
                if (!resultado.next()) {
                    throw new IllegalArgumentException("A correção não corresponde a uma entrega local.");
                }
            }
        }
        try (PreparedStatement stmt = conexao.prepareStatement("""
            INSERT INTO resultados (resposta_id, correta, posicao, pontos) VALUES (?, ?, ?, ?)
            ON DUPLICATE KEY UPDATE correta = ?, posicao = ?, pontos = ?
            """)) {
            stmt.setString(1, resposta);
            stmt.setBoolean(2, correta.booleanValue());
            stmt.setObject(3, posicao, java.sql.Types.INTEGER);
            stmt.setBigDecimal(4, pontos);
            stmt.setBoolean(5, correta.booleanValue());
            stmt.setObject(6, posicao, java.sql.Types.INTEGER);
            stmt.setBigDecimal(7, pontos);
            stmt.executeUpdate();
        }
    }

    private int id(JsonNode dados, String campo) {
        JsonNode valor = dados.get(campo);
        if (valor == null || !valor.isIntegralNumber() || !valor.canConvertToInt() || valor.intValue() <= 0) {
            throw new IllegalArgumentException(campo + " deve ser um inteiro positivo.");
        }
        return valor.intValue();
    }

    private String texto(JsonNode dados, String campo, int limite) {
        JsonNode valor = dados.get(campo);
        if (valor == null || !valor.isTextual() || valor.asText().isBlank() || valor.asText().length() > limite) {
            throw new IllegalArgumentException(campo + " inválido; limite de " + limite + " caracteres.");
        }
        return valor.asText();
    }

    private BigDecimal decimal(JsonNode dados, String campo) {
        JsonNode valor = dados.get(campo);
        if (valor == null || !valor.isNumber()) {
            throw new IllegalArgumentException(campo + " deve ser numérico.");
        }
        BigDecimal numero = valor.decimalValue();
        if (numero.signum() < 0 || numero.compareTo(new BigDecimal("9999.99")) > 0
                || numero.stripTrailingZeros().scale() > 2) {
            throw new IllegalArgumentException(campo + " deve caber em DECIMAL(6,2), sem valor negativo.");
        }
        return numero;
    }
}
