package database;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import monitor.RegraCorrecao;
import java.math.BigDecimal;
import java.sql.*;
import java.time.Instant;
import java.util.*;

public class AtividadeRepository {
    private static final ObjectMapper mapper = new ObjectMapper();
    public record Sala(int id, String nome) {}
    public record NovaQuestao(String enunciado, String resposta, BigDecimal pontuacao) {}
    public record Questao(int id, String enunciado, String resposta, BigDecimal pontuacao) {}
    public record Atividade(int id, int salaId, String status, Instant dataEnvio, int pendentes, int corrigidas) {}
    public record Resposta(String id, int alunoId, String aluno, Instant enviadaEm, JsonNode respostas) {}
    public record Correcao(int alunoId, String aluno, boolean correta, Integer posicao, BigDecimal pontos, Instant enviadaEm) {}

    public List<Sala> listarSalas(int monitor) throws SQLException {
        List<Sala> lista = new ArrayList<>();
        try (Connection c=Conexao.conectar(); PreparedStatement s=c.prepareStatement("""
            SELECT s.id,s.nome FROM monitores m JOIN salas s ON s.id=m.sala_id
            JOIN alunos a ON a.id=m.aluno_id WHERE m.aluno_id=? AND m.ativo AND s.ativo AND a.ativo ORDER BY s.nome,s.id
            """)) {
            s.setInt(1,monitor);
            try(ResultSet r=s.executeQuery()) { while(r.next()) lista.add(new Sala(r.getInt(1),r.getString(2))); }
        }
        return lista;
    }

    private void verificarMonitor(Connection c, int monitor, int sala, boolean bloquear) throws SQLException {
        String sql="""
            SELECT m.aluno_id FROM monitores m JOIN alunos a ON a.id=m.aluno_id JOIN salas s ON s.id=m.sala_id
            WHERE m.aluno_id=? AND m.sala_id=? AND m.ativo AND a.ativo AND s.ativo
            """ + (bloquear ? " FOR UPDATE" : "");
        try (PreparedStatement s=c.prepareStatement(sql)) {
            s.setInt(1,monitor); s.setInt(2,sala);
            try(ResultSet r=s.executeQuery()) { if(!r.next()) throw new IllegalArgumentException("Monitor sem acesso a esta sala."); }
        }
    }

    public int criarAtividade(int monitor, int sala, List<NovaQuestao> questoes) throws Exception {
        if(questoes.isEmpty() || questoes.size()>100) throw new IllegalArgumentException("Informe de 1 a 100 questões.");
        BigDecimal total=BigDecimal.ZERO;
        for(NovaQuestao q:questoes) {
            if(q.enunciado().isBlank() || q.enunciado().length()>2000 || q.resposta().isBlank() || q.resposta().length()>500 ||
                q.pontuacao().signum()<=0 || q.pontuacao().scale()>2 || q.pontuacao().compareTo(new BigDecimal("9999.99"))>0)
                throw new IllegalArgumentException("Questão inválida.");
            total=total.add(q.pontuacao());
        }
        if(total.compareTo(new BigDecimal("9999.99"))>0) throw new IllegalArgumentException("A soma dos pesos excede 9999,99.");
        return Conexao.transacao(c -> {
            verificarMonitor(c,monitor,sala,true);
            int id;
            try(PreparedStatement s=c.prepareStatement("INSERT INTO atividades(sala_id,monitor_id) VALUES (?,?)",Statement.RETURN_GENERATED_KEYS)) {
                s.setInt(1,sala); s.setInt(2,monitor); s.executeUpdate();
                try(ResultSet r=s.getGeneratedKeys()) { if(!r.next()) throw new SQLException("ID da atividade não retornado."); id=r.getInt(1); }
            }
            List<Map<String,Object>> publicas=new ArrayList<>();
            try(PreparedStatement s=c.prepareStatement("INSERT INTO questoes(atividade_id,enunciado,resposta,pontuacao) VALUES (?,?,?,?)",Statement.RETURN_GENERATED_KEYS)) {
                for(NovaQuestao q:questoes) {
                    s.setInt(1,id); s.setString(2,q.enunciado()); s.setString(3,q.resposta()); s.setBigDecimal(4,q.pontuacao()); s.executeUpdate();
                    try(ResultSet r=s.getGeneratedKeys()) {
                        if(!r.next()) throw new SQLException("ID da questão não retornado.");
                        publicas.add(Map.of("id",r.getInt(1),"enunciado",q.enunciado(),"pontuacao",q.pontuacao()));
                    }
                }
            }
            Instant criada;
            try(PreparedStatement s=c.prepareStatement("SELECT data_envio FROM atividades WHERE id=?")) {
                s.setInt(1,id); try(ResultSet r=s.executeQuery()) { r.next(); criada=r.getTimestamp(1).toInstant(); }
            }
            OutboxRepository.registrarEvento(c,OutboxRepository.EXCHANGE,"atividade.criada",Map.of(
                "id",id,"sala_id",sala,"monitor_id",monitor,"data_envio",criada.toString(),"questoes",publicas));
            return id;
        });
    }

    public List<Atividade> listarAtividades(int monitor,int sala) throws SQLException {
        List<Atividade> lista=new ArrayList<>();
        try(Connection c=Conexao.conectar()) {
            verificarMonitor(c,monitor,sala,false);
            try(PreparedStatement s=c.prepareStatement("""
                SELECT a.id,a.sala_id,a.status,a.data_envio,
                    (SELECT COUNT(*) FROM respostas_recebidas r LEFT JOIN correcoes co ON co.resposta_id=r.resposta_id
                     WHERE r.atividade_id=a.id AND co.id IS NULL),
                    (SELECT COUNT(*) FROM correcoes co WHERE co.atividade_id=a.id)
                FROM atividades a WHERE a.monitor_id=? AND a.sala_id=? ORDER BY a.id DESC
                """)) {
                s.setInt(1,monitor);s.setInt(2,sala);
                try(ResultSet r=s.executeQuery()) { while(r.next()) lista.add(new Atividade(r.getInt(1),r.getInt(2),r.getString(3),r.getTimestamp(4).toInstant(),r.getInt(5),r.getInt(6))); }
            }
        }
        return lista;
    }

    // Serializa correção, finalização e recebimento da mesma atividade.
    private String verificarAtividade(Connection c,int monitor,int id,boolean bloquear) throws SQLException {
        int sala; String status;
        try(PreparedStatement s=c.prepareStatement("SELECT sala_id,monitor_id,status FROM atividades WHERE id=?"+(bloquear?" FOR UPDATE":""))) {
            s.setInt(1,id);
            try(ResultSet r=s.executeQuery()) {
                if(!r.next() || r.getInt(2)!=monitor) throw new IllegalArgumentException("Atividade não pertence ao monitor.");
                sala=r.getInt(1);status=r.getString(3);
            }
        }
        verificarMonitor(c,monitor,sala,bloquear);
        return status;
    }
    private List<Questao> questoes(Connection c,int id) throws SQLException {
        List<Questao> lista=new ArrayList<>();
        try(PreparedStatement s=c.prepareStatement("SELECT id,enunciado,resposta,pontuacao FROM questoes WHERE atividade_id=? ORDER BY id")) {
            s.setInt(1,id);
            try(ResultSet r=s.executeQuery()) {while(r.next()) lista.add(new Questao(r.getInt(1),r.getString(2),r.getString(3),r.getBigDecimal(4)));}
        }
        return lista;
    }
    public List<Questao> listarQuestoes(int monitor,int id) throws SQLException {
        try(Connection c=Conexao.conectar()) { verificarAtividade(c,monitor,id,false); return questoes(c,id); }
    }
    public List<Resposta> listarPendentes(int monitor,int id) throws Exception {
        List<Resposta> lista=new ArrayList<>();
        try(Connection c=Conexao.conectar()) {
            verificarAtividade(c,monitor,id,false);
            try(PreparedStatement s=c.prepareStatement("""
                SELECT r.resposta_id,r.aluno_id,COALESCE(a.nome,CONCAT('Aluno #',r.aluno_id)),r.enviada_em,r.payload
                FROM respostas_recebidas r LEFT JOIN alunos a ON a.id=r.aluno_id
                LEFT JOIN correcoes co ON co.resposta_id=r.resposta_id
                WHERE r.atividade_id=? AND co.id IS NULL ORDER BY r.enviada_em,r.resposta_id
                """)) {
                s.setInt(1,id);
                try(ResultSet r=s.executeQuery()) { while(r.next()) lista.add(new Resposta(r.getString(1),r.getInt(2),r.getString(3),r.getTimestamp(4).toInstant(),mapper.readTree(r.getString(5)))); }
            }
        }
        return lista;
    }
    public void corrigir(int monitor,int id,String respostaId,boolean correta) throws Exception {
        Conexao.transacao(c -> {
            if(!verificarAtividade(c,monitor,id,true).equals("ABERTA")) throw new IllegalArgumentException("Atividade finalizada.");
            try(PreparedStatement s=c.prepareStatement("""
                INSERT INTO correcoes(atividade_id,aluno_id,resposta_id,enviada_em,correta,posicao,pontos)
                SELECT atividade_id,aluno_id,resposta_id,enviada_em,?,NULL,0 FROM respostas_recebidas WHERE resposta_id=? AND atividade_id=?
                """)) {
                s.setBoolean(1,correta);s.setString(2,respostaId);s.setInt(3,id);
                if(s.executeUpdate()!=1) throw new IllegalArgumentException("Resposta inexistente nesta atividade.");
            }
            return null;
        });
    }
    public List<Correcao> listarCorrecoes(int monitor,int id) throws SQLException {
        List<Correcao> lista=new ArrayList<>();
        try(Connection c=Conexao.conectar()) {
            verificarAtividade(c,monitor,id,false);
            try(PreparedStatement s=c.prepareStatement("""
                SELECT co.aluno_id,COALESCE(a.nome,CONCAT('Aluno #',co.aluno_id)),co.correta,co.posicao,co.pontos,co.enviada_em
                FROM correcoes co LEFT JOIN alunos a ON a.id=co.aluno_id WHERE co.atividade_id=? ORDER BY co.posicao IS NULL,co.posicao,co.enviada_em,co.resposta_id
                """)) {
                s.setInt(1,id);
                try(ResultSet r=s.executeQuery()) { while(r.next()) lista.add(new Correcao(r.getInt(1),r.getString(2),r.getBoolean(3),r.getObject(4,Integer.class),r.getBigDecimal(5),r.getTimestamp(6).toInstant())); }
            }
        }
        return lista;
    }
    private record Resultado(String respostaId,int aluno,boolean correta,Instant enviadaEm) {}
    public void finalizar(int monitor,int id) throws Exception {
        Conexao.transacao(c -> {
            if(!verificarAtividade(c,monitor,id,true).equals("ABERTA")) throw new IllegalArgumentException("Atividade já finalizada.");
            try(PreparedStatement s=c.prepareStatement("""
                SELECT COUNT(*) FROM respostas_recebidas r LEFT JOIN correcoes co ON co.resposta_id=r.resposta_id
                WHERE r.atividade_id=? AND co.id IS NULL
                """)) {
                s.setInt(1,id);try(ResultSet r=s.executeQuery()) { r.next(); if(r.getInt(1)>0) throw new IllegalArgumentException("Corrija todas as respostas recebidas antes de finalizar."); }
            }
            BigDecimal total=questoes(c,id).stream().map(Questao::pontuacao).reduce(BigDecimal.ZERO,BigDecimal::add);
            int sala;
            try(PreparedStatement s=c.prepareStatement("SELECT sala_id FROM atividades WHERE id=?")) { s.setInt(1,id);try(ResultSet r=s.executeQuery()){r.next();sala=r.getInt(1);} }
            List<Resultado> resultados=new ArrayList<>();
            try(PreparedStatement s=c.prepareStatement("SELECT resposta_id,aluno_id,correta,enviada_em FROM correcoes WHERE atividade_id=? ORDER BY enviada_em,resposta_id")) {
                s.setInt(1,id);try(ResultSet r=s.executeQuery()){while(r.next())resultados.add(new Resultado(r.getString(1),r.getInt(2),r.getBoolean(3),r.getTimestamp(4).toInstant()));}
            }
            int rank=0;
            try(PreparedStatement s=c.prepareStatement("UPDATE correcoes SET posicao=?,pontos=? WHERE resposta_id=?")) {
                for(Resultado r:resultados) {
                    Integer posicao=r.correta()?++rank:null;
                    BigDecimal pontos=RegraCorrecao.pontos(total,posicao);
                    s.setObject(1,posicao,Types.INTEGER); s.setBigDecimal(2,pontos);s.setString(3,r.respostaId());s.executeUpdate();
                    Map<String,Object> payload=new LinkedHashMap<>();
                    payload.put("atividade_id",id);payload.put("sala_id",sala);payload.put("monitor_id",monitor);payload.put("aluno_id",r.aluno());
                    payload.put("resposta_id",r.respostaId());payload.put("enviada_em",r.enviadaEm().toString());payload.put("correta",r.correta());payload.put("posicao",posicao);payload.put("pontos",pontos);
                    OutboxRepository.registrarEvento(c,OutboxRepository.EXCHANGE,"correcao.realizada",payload);
                }
            }
            try(PreparedStatement s=c.prepareStatement("UPDATE atividades SET status='FINALIZADA' WHERE id=?")) {s.setInt(1,id);s.executeUpdate();}
            // Não publica atividade.finalizada: nenhum serviço da pilha assina esse evento (o MS6 não tem
            // estado de encerramento) e, sem fila de destino, o publish com mandatory volta e o evento
            // ficaria PENDENTE para sempre, travando toda a outbox do monitor, que publica em ordem.
            // O resultado da atividade já sai completo nos correcao.realizada desta mesma transação.
            return null;
        });
    }
}
