package database;

import com.fasterxml.jackson.databind.*;
import java.sql.*;
import java.time.Instant;
import java.util.*;

public class EventoRecebidoRepository {
    private static final ObjectMapper mapper = new ObjectMapper();
    public void processar(String messageId, String evento, String payload) throws Exception {
        if(messageId==null || messageId.isBlank() || messageId.length()>191) throw new IllegalArgumentException("messageId inválido");
        JsonNode d=mapper.readTree(payload);
        if(d==null || !d.isObject()) throw new IllegalArgumentException("JSON inválido");
        Conexao.transacao(c -> {
            try(PreparedStatement s=c.prepareStatement("INSERT INTO aluno_eventos_recebidos(message_id) VALUES (?)")) {
                s.setString(1,messageId);
                try{s.executeUpdate();}catch(SQLException e){if(e.getErrorCode()==1062)return null;throw e;}
            }
            switch(evento) {
                case "aluno.criado", "aluno.atualizado" -> copiar(c,"aluno_perfis",d,true);
                case "aluno.removido" -> copiar(c,"aluno_perfis",d,false);
                case "sala.criada", "sala.atualizada" -> copiar(c,"aluno_salas",d,true);
                case "sala.removida" -> copiar(c,"aluno_salas",d,false);
                case "matricula.criada", "matricula.confirmada", "matricula.atualizada" -> matricula(c,d,true);
                case "matricula.removida", "matricula.cancelada" -> matricula(c,d,false);
                case "atividade.criada" -> atividade(c,d);
                case "atividade.finalizada" -> finalizar(c,id(d,"id"));
                case "correcao.realizada" -> resultado(c,d);
                default -> throw new IllegalArgumentException("Evento desconhecido: "+evento);
            }
            return null;
        });
    }
    private void copiar(Connection c,String tabela,JsonNode d,boolean ativo) throws SQLException {
        int id=id(d,"id"); String nome=ativo?texto(d,"nome",150):"#"+id;
        try(PreparedStatement s=c.prepareStatement("INSERT INTO "+tabela+"(id,nome,ativo) VALUES (?,?,?) ON DUPLICATE KEY UPDATE nome=IF(?, ?, nome),ativo=?")){
            s.setInt(1,id);s.setString(2,nome);s.setBoolean(3,ativo);s.setBoolean(4,ativo);s.setString(5,nome);s.setBoolean(6,ativo);s.executeUpdate();
        }
    }
    private void matricula(Connection c,JsonNode d,boolean ativo) throws SQLException {
        try(PreparedStatement s=c.prepareStatement("INSERT INTO aluno_matriculas VALUES (?,?,?) ON DUPLICATE KEY UPDATE ativo=?")){
            s.setInt(1,id(d,"aluno_id"));s.setInt(2,id(d,"sala_id"));s.setBoolean(3,ativo);s.setBoolean(4,ativo);s.executeUpdate();
        }
    }
    private void atividade(Connection c,JsonNode d) throws Exception {
        int id=id(d,"id"), sala=id(d,"sala_id"), monitor=id(d,"monitor_id");
        String data=texto(d,"data_envio",50); validarData(data);
        JsonNode qs=d.get("questoes");
        if(qs==null || !qs.isArray() || qs.isEmpty())throw new IllegalArgumentException("Questões ausentes");
        var publicas=mapper.createArrayNode(); Set<Integer> ids=new HashSet<>();
        for(JsonNode q:qs){int qi=id(q,"id");if(!ids.add(qi))throw new IllegalArgumentException("Questão duplicada");
            JsonNode p=q.get("pontuacao");if(p==null||!p.isNumber()||p.decimalValue().signum()<=0)throw new IllegalArgumentException("Pontuação inválida");
            publicas.addObject().put("id",qi).put("enunciado",texto(q,"enunciado",2000)).put("pontuacao",p.decimalValue());}
        try(PreparedStatement s=c.prepareStatement("INSERT INTO aluno_atividades(id,sala_id,monitor_id,data_envio,questoes,finalizada) VALUES (?,?,?,?,?,EXISTS(SELECT 1 FROM aluno_encerramentos WHERE atividade_id=?)) ON DUPLICATE KEY UPDATE id=aluno_atividades.id")){
            s.setInt(1,id);s.setInt(2,sala);s.setInt(3,monitor);s.setString(4,data);s.setString(5,publicas.toString());s.setInt(6,id);s.executeUpdate();
        }
    }
    private void finalizar(Connection c,int id) throws SQLException {
        try(PreparedStatement s=c.prepareStatement("INSERT INTO aluno_encerramentos VALUES (?) ON DUPLICATE KEY UPDATE atividade_id=aluno_encerramentos.atividade_id")){s.setInt(1,id);s.executeUpdate();}
        try(PreparedStatement s=c.prepareStatement("UPDATE aluno_atividades SET finalizada=TRUE WHERE id=?")){s.setInt(1,id);s.executeUpdate();}
    }
    private void resultado(Connection c,JsonNode d) throws SQLException {
        String uuid=UUID.fromString(texto(d,"resposta_id",36)).toString();
        JsonNode correta=d.get("correta"), pontos=d.get("pontos"), pos=d.get("posicao");
        if(correta==null||!correta.isBoolean()||pontos==null||!pontos.isNumber()||pontos.decimalValue().signum()<0)throw new IllegalArgumentException("Correção inválida");
        Integer posicao=pos==null||pos.isNull()?null:id(d,"posicao");
        try(PreparedStatement s=c.prepareStatement("INSERT INTO aluno_resultados VALUES (?,?,?,?,?,?) ON DUPLICATE KEY UPDATE correta=?,posicao=?,pontos=?")){
            s.setString(1,uuid);s.setInt(2,id(d,"atividade_id"));s.setInt(3,id(d,"aluno_id"));s.setBoolean(4,correta.booleanValue());s.setObject(5,posicao,Types.INTEGER);s.setBigDecimal(6,pontos.decimalValue());s.setBoolean(7,correta.booleanValue());s.setObject(8,posicao,Types.INTEGER);s.setBigDecimal(9,pontos.decimalValue());s.executeUpdate();
        }
    }
    static int id(JsonNode d,String k){JsonNode n=d.get(k);if(n==null||!n.isIntegralNumber()||!n.canConvertToInt()||n.intValue()<=0)throw new IllegalArgumentException(k+" inválido");return n.intValue();}
    static String texto(JsonNode d,String k,int max){JsonNode n=d.get(k);if(n==null||!n.isTextual()||n.textValue().isBlank()||n.textValue().length()>max)throw new IllegalArgumentException(k+" inválido");return n.textValue();}
    static void validarData(String t){try{Instant.parse(t);}catch(java.time.DateTimeException e){throw new IllegalArgumentException("Data inválida",e);}}
}
