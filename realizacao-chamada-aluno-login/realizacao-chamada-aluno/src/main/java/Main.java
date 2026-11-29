import aluno.MensageriaAluno;
import database.AtividadeRepository;
import database.OutboxRepository;
import com.fasterxml.jackson.databind.*;
import java.util.*;

public class Main {
    private static final Scanner scanner=new Scanner(System.in);
    private static final AtividadeRepository repo=new AtividadeRepository();
    private static final ObjectMapper mapper=new ObjectMapper();
    public static void main(String[] args) {
        // Identidade provisória fornecida por um inicializador confiável, não pelo menu.
        final int aluno;
        try {aluno=Integer.parseInt(System.getenv("ALUNO_ID"));if(aluno<=0)throw new IllegalArgumentException();}
        catch(Exception e){System.err.println("Sessão ausente: configure ALUNO_ID para desenvolvimento.");return;}
        try(MensageriaAluno mensageria=new MensageriaAluno()) {
            mensageria.iniciar();
            menuSalas(aluno,mensageria);
        } finally {scanner.close();}
    }
    private static void cabecalho(String titulo){System.out.println("\n+--------------------------------------------------+\n  AJUDANOIS | "+titulo+"\n+--------------------------------------------------+");}
    private static String ler(String prompt){System.out.print(prompt);return scanner.hasNextLine()?scanner.nextLine():null;}
    private static void menuSalas(int aluno,MensageriaAluno m){
        while(true){
            cabecalho("ALUNO #"+aluno+" | SALAS");
            try {
                var salas=repo.listarSalas(aluno);
                if(salas.isEmpty())System.out.println("Nenhuma sala ativa recebida. Atualize após a sincronização.");
                for(var s:salas)System.out.printf("%d | %s%n",s.id(),s.nome());
                System.out.println("R - Atualizar | S - Status da mensageria | 0 - Sair");
                String op=ler("ID da sala: ");if(op==null||op.equals("0"))return;
                if(op.equalsIgnoreCase("R"))continue;
                if(op.equalsIgnoreCase("S")){System.out.println(m.status()+" | Pendências do serviço: "+new OutboxRepository().contarPendentes());continue;}
                int id=Integer.parseInt(op.trim());var sala=salas.stream().filter(s->s.id()==id).findFirst();
                if(sala.isPresent())menuAtividades(aluno,sala.get());else System.out.println("Sala não vinculada.");
            }catch(Exception e){System.out.println("Erro: "+e.getMessage());String voltar=ler("Enter para continuar (0 para sair): ");if(voltar==null||voltar.equals("0"))return;}
        }
    }
    private static void menuAtividades(int aluno,AtividadeRepository.Sala sala) throws Exception {
        while(true){
            cabecalho(sala.nome()+" | ATIVIDADES");var atividades=repo.listarAtividades(aluno,sala.id());
            if(atividades.isEmpty())System.out.println("Nenhuma atividade disponível.");
            for(var a:atividades){String estado=a.resultado()!=null?"CORRIGIDA":a.respostaId()!=null?"RESPONDIDA":a.finalizada()?"ENCERRADA":"DISPONÍVEL";System.out.printf("%d | %s%n",a.id(),estado);}
            String op=ler("ID da atividade (R atualiza, 0 volta): ");if(op==null||op.equals("0"))return;if(op.equalsIgnoreCase("R"))continue;
            try {int id=Integer.parseInt(op.trim());var a=atividades.stream().filter(x->x.id()==id).findFirst();if(a.isEmpty()){System.out.println("Atividade indisponível.");continue;}detalhar(aluno,sala.id(),a.get());}catch(Exception e){System.out.println("Erro: "+e.getMessage());}
        }
    }
    private static void detalhar(int aluno,int sala,AtividadeRepository.Atividade a) throws Exception {
        cabecalho("ATIVIDADE #"+a.id());var qs=mapper.readTree(a.questoes());
        for(JsonNode q:qs)System.out.println(q.get("id").asText()+" | "+q.get("enunciado").asText()+" ("+q.get("pontuacao").asText()+" pts)");
        if(a.respostaId()!=null){System.out.println("Envio: "+repo.statusEnvio(aluno,a.respostaId()));System.out.println(a.resultado()==null?"Aguardando correção; confirmação do broker não significa correção.":a.resultado());ler("Enter para voltar: ");return;}
        if(a.finalizada()){System.out.println("Atividade encerrada.");ler("Enter para voltar: ");return;}
        String op=ler("Responder? (S/N): ");if(!"S".equalsIgnoreCase(op))return;
        Map<String,String> respostas=new LinkedHashMap<>();
        for(JsonNode q:qs){String resposta;do{resposta=ler(q.get("enunciado").asText()+"\nResposta (máximo 500 caracteres): ");if(resposta==null)return;}while(resposta.length()>500);respostas.put(q.get("id").asText(),resposta);}
        if(!"S".equalsIgnoreCase(ler("Confirmar envio definitivo? (S/N): ")))return;
        String uuid=repo.enviar(aluno,sala,a.id(),respostas);System.out.println("Resposta registrada. Publicação pendente: "+uuid);ler("Enter para voltar: ");
    }
}
