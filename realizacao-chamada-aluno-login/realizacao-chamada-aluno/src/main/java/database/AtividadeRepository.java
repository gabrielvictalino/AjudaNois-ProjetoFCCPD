package database;

import java.sql.*;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import com.fasterxml.jackson.databind.*;

public class AtividadeRepository {
    private static final ObjectMapper mapper=new ObjectMapper();
    public record Sala(int id,String nome) {}
    public record Atividade(int id,boolean finalizada,String questoes,String respostaId,String envio,String resultado) {}
    public List<Sala> listarSalas(int aluno) throws SQLException {
        List<Sala> lista=new ArrayList<>();
        try(Connection c=Conexao.conectar(); PreparedStatement s=c.prepareStatement("""
            SELECT s.id,s.nome FROM aluno_salas s JOIN aluno_matriculas m ON m.sala_id=s.id
            JOIN aluno_perfis p ON p.id=m.aluno_id WHERE m.aluno_id=? AND m.ativo AND s.ativo AND p.ativo ORDER BY s.nome,s.id
            """)){s.setInt(1,aluno);try(ResultSet r=s.executeQuery()){while(r.next())lista.add(new Sala(r.getInt(1),r.getString(2)));}}
        return lista;
    }
    public List<Atividade> listarAtividades(int aluno,int sala) throws SQLException {
        List<Atividade> lista=new ArrayList<>();
        try(Connection c=Conexao.conectar();PreparedStatement s=c.prepareStatement("""
            SELECT a.id,a.finalizada,a.questoes,r.resposta_id,r.enviada_em,
            CASE WHEN co.resposta_id IS NULL THEN NULL ELSE CONCAT(IF(co.correta,'Correta','Incorreta'),' | pontos: ',co.pontos,' | posição: ',COALESCE(CAST(co.posicao AS CHAR),'-')) END
            FROM aluno_atividades a JOIN aluno_salas sa ON sa.id=a.sala_id
            JOIN aluno_matriculas m ON m.sala_id=a.sala_id JOIN aluno_perfis p ON p.id=m.aluno_id
            LEFT JOIN aluno_respostas r ON r.atividade_id=a.id AND r.aluno_id=m.aluno_id
            LEFT JOIN aluno_resultados co ON co.resposta_id=r.resposta_id AND co.aluno_id=m.aluno_id AND co.atividade_id=a.id
            WHERE m.aluno_id=? AND a.sala_id=? AND m.ativo AND sa.ativo AND p.ativo ORDER BY a.id DESC
            """)){s.setInt(1,aluno);s.setInt(2,sala);try(ResultSet r=s.executeQuery()){while(r.next())lista.add(new Atividade(r.getInt(1),r.getBoolean(2),r.getString(3),r.getString(4),r.getString(5),r.getString(6)));}}
        return lista;
    }
    public String enviar(int aluno,int sala,int atividade,Map<String,String> respostas) throws Exception {
        return Conexao.transacao(c -> {
            String questoes;
            try(PreparedStatement s=c.prepareStatement("""
                SELECT a.questoes,a.finalizada FROM aluno_atividades a JOIN aluno_salas sa ON sa.id=a.sala_id
                JOIN aluno_matriculas m ON m.sala_id=a.sala_id JOIN aluno_perfis p ON p.id=m.aluno_id
                WHERE a.id=? AND a.sala_id=? AND m.aluno_id=? AND m.ativo AND sa.ativo AND p.ativo FOR UPDATE
                """)){s.setInt(1,atividade);s.setInt(2,sala);s.setInt(3,aluno);try(ResultSet r=s.executeQuery()){
                    if(!r.next()||r.getBoolean(2))throw new IllegalArgumentException("Atividade indisponível ou encerrada");questoes=r.getString(1);}}
            Set<String> ids=new HashSet<>();for(JsonNode q:mapper.readTree(questoes))ids.add(q.get("id").asText());
            if(!ids.equals(respostas.keySet())||respostas.values().stream().anyMatch(v->v==null||v.length()>500))throw new IllegalArgumentException("Respostas inválidas");
            String uuid=UUID.randomUUID().toString(), data=Instant.now().truncatedTo(ChronoUnit.MILLIS).toString();
            try(PreparedStatement s=c.prepareStatement("INSERT INTO aluno_respostas(resposta_id,atividade_id,aluno_id,enviada_em,respostas) VALUES (?,?,?,?,?)")){
                s.setString(1,uuid);s.setInt(2,atividade);s.setInt(3,aluno);s.setString(4,data);s.setString(5,mapper.writeValueAsString(respostas));s.executeUpdate();}
            OutboxRepository.registrarEvento(c,OutboxRepository.EXCHANGE,"resposta.enviada",Map.of("resposta_id",uuid,"atividade_id",atividade,"aluno_id",aluno,"enviada_em",data,"respostas",respostas));
            return uuid;
        });
    }
    public String statusEnvio(int aluno,String uuid) throws SQLException {
        try(Connection c=Conexao.conectar();PreparedStatement s=c.prepareStatement("""
            SELECT o.status,o.ultimo_erro FROM eventos_outbox o JOIN aluno_respostas r
            ON JSON_UNQUOTE(JSON_EXTRACT(o.payload,'$.resposta_id'))=r.resposta_id
            WHERE r.aluno_id=? AND r.resposta_id=? AND o.routing_key='resposta.enviada' ORDER BY o.id DESC LIMIT 1
            """)){s.setInt(1,aluno);s.setString(2,uuid);try(ResultSet r=s.executeQuery()){return r.next()?r.getString(1)+(r.getString(2)==null?"":" | "+r.getString(2)):"Sem registro de publicação";}}
    }
}
