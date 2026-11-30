package database;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.*;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

public class EventoRecebidoRepository {
    private static final ObjectMapper mapper = new ObjectMapper();

    public void processar(String messageId,String evento,String payload) throws Exception {
        if(messageId==null || messageId.isBlank() || messageId.length()>191) throw new IllegalArgumentException("messageId obrigatório (máximo 191 caracteres).");
        JsonNode dados=mapper.readTree(payload);
        if(dados==null || !dados.isObject()) throw new IllegalArgumentException("Payload deve ser um objeto JSON.");
        Conexao.transacao(c -> {
            // A reserva do ID e a alteração local são confirmadas juntas.
            try(PreparedStatement s=c.prepareStatement("INSERT INTO eventos_recebidos(message_id) VALUES (?)")) {
                s.setString(1,messageId);
                try {s.executeUpdate();} catch(SQLException e) {if(e.getErrorCode()==1062)return null;throw e;}
            }
            switch(evento) {
                case "aluno.criado","aluno.atualizado" -> copiar(c,"alunos",dados);
                case "aluno.removido" -> desativar(c,"alunos",inteiro(dados,"id"));
                case "sala.criada","sala.atualizada" -> copiar(c,"salas",dados);
                case "sala.removida" -> desativar(c,"salas",inteiro(dados,"id"));
                case "monitor.designado","monitor.criado","monitor.atualizado" -> vinculo(c,dados,true);
                case "monitor.removido" -> vinculo(c,dados,false);
                case "resposta.enviada" -> receberResposta(c,dados);
                default -> throw new IllegalArgumentException("Evento não suportado: "+evento);
            }
            return null;
        });
    }
    private void copiar(Connection c,String tabela,JsonNode d) throws SQLException {
        int id=inteiro(d,"id"); String nome=texto(d,"nome",150);
        // tabela é constante escolhida pelo switch, não vem da mensagem.
        try(PreparedStatement s=c.prepareStatement("INSERT INTO "+tabela+" (id,nome,ativo) VALUES (?,?,TRUE) ON DUPLICATE KEY UPDATE nome=?,ativo=TRUE")) {
            s.setInt(1,id);s.setString(2,nome);s.setString(3,nome);s.executeUpdate();
        }
    }
    private void desativar(Connection c,String tabela,int id) throws SQLException {
        // Preserva referências históricas. Nome provisório se remoção chegar antes da criação.
        try(PreparedStatement s=c.prepareStatement("INSERT INTO "+tabela+" (id,nome,ativo) VALUES (?,?,FALSE) ON DUPLICATE KEY UPDATE ativo=FALSE")) {
            s.setInt(1,id);s.setString(2,"#"+id);s.executeUpdate();
        }
    }
    private void vinculo(Connection c,JsonNode d,boolean ativo) throws SQLException {
        try(PreparedStatement s=c.prepareStatement("INSERT INTO monitores(aluno_id,sala_id,ativo) VALUES (?,?,?) ON DUPLICATE KEY UPDATE ativo=?")) {
            s.setInt(1,inteiro(d,"aluno_id"));s.setInt(2,inteiro(d,"sala_id"));s.setBoolean(3,ativo);s.setBoolean(4,ativo);s.executeUpdate();
        }
    }
    private void receberResposta(Connection c,JsonNode d) throws Exception {
        int atividade=inteiro(d,"atividade_id"),aluno=inteiro(d,"aluno_id");
        String id=UUID.fromString(texto(d,"resposta_id",36)).toString();
        Instant enviada;
        try {enviada=Instant.parse(texto(d,"enviada_em",50)).truncatedTo(ChronoUnit.MILLIS);}
        catch(java.time.DateTimeException e) {throw new IllegalArgumentException("enviada_em deve ser ISO-8601 UTC.",e);}
        if(enviada.isBefore(Instant.parse("1970-01-01T00:00:01Z")) || enviada.isAfter(Instant.parse("2038-01-19T03:14:07Z")))
            throw new IllegalArgumentException("enviada_em fora do intervalo TIMESTAMP do MySQL.");
        JsonNode respostas=d.get("respostas");
        if(respostas==null || !respostas.isObject()) throw new IllegalArgumentException("respostas deve ser um objeto com IDs de questões.");
        String status;
        try(PreparedStatement s=c.prepareStatement("SELECT status FROM atividades WHERE id=? FOR UPDATE")) {
            s.setInt(1,atividade);try(ResultSet r=s.executeQuery()){if(!r.next())throw new IllegalArgumentException("Atividade inexistente.");status=r.getString(1);}
        }
        // UUID estável: reentrega com outro messageId também não duplica a resposta.
        try(PreparedStatement s=c.prepareStatement("SELECT resposta_id,atividade_id,aluno_id,enviada_em,payload FROM respostas_recebidas WHERE resposta_id=? OR (atividade_id=? AND aluno_id=?)")) {
            s.setString(1,id);s.setInt(2,atividade);s.setInt(3,aluno);
            try(ResultSet r=s.executeQuery()){
                if(r.next()) {
                    if(r.getString(1).equals(id) && r.getInt(2)==atividade && r.getInt(3)==aluno && r.getTimestamp(4).toInstant().equals(enviada) && mapper.readTree(r.getString(5)).equals(respostas))return;
                    throw new IllegalArgumentException("Já existe resposta para este aluno/atividade ou UUID conflitante.");
                }
            }
        }
        if(!status.equals("ABERTA")) throw new IllegalArgumentException("Atividade finalizada: resposta tardia.");
        Set<String> ids=new HashSet<>();
        try(PreparedStatement s=c.prepareStatement("SELECT id FROM questoes WHERE atividade_id=?")) {
            s.setInt(1,atividade);try(ResultSet r=s.executeQuery()){while(r.next())ids.add(Integer.toString(r.getInt(1)));}
        }
        var campos=respostas.fields();
        while(campos.hasNext()) {
            var campo=campos.next();
            if(!ids.contains(campo.getKey()) || !campo.getValue().isTextual() || campo.getValue().textValue().length()>500)
                throw new IllegalArgumentException("Resposta com questão inexistente, tipo inválido ou mais de 500 caracteres.");
        }
        try(PreparedStatement s=c.prepareStatement("INSERT INTO respostas_recebidas(resposta_id,atividade_id,aluno_id,enviada_em,payload) VALUES (?,?,?,?,?)")) {
            s.setString(1,id);s.setInt(2,atividade);s.setInt(3,aluno);s.setTimestamp(4,Timestamp.from(enviada));s.setString(5,mapper.writeValueAsString(respostas));s.executeUpdate();
        }
    }
    private static int inteiro(JsonNode d,String campo) {
        JsonNode n=d.get(campo);
        if(n==null || !n.isIntegralNumber() || !n.canConvertToInt() || n.intValue()<=0)throw new IllegalArgumentException(campo+" deve ser inteiro positivo.");
        return n.intValue();
    }
    private static String texto(JsonNode d,String campo,int max) {
        JsonNode n=d.get(campo);
        if(n==null || !n.isTextual() || n.textValue().isBlank() || n.textValue().length()>max)throw new IllegalArgumentException(campo+" inválido.");
        return n.textValue();
    }
}
