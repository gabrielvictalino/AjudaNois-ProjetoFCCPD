import database.AtividadeRepository;
import database.OutboxRepository;
import monitor.MensageriaMonitor;
import monitor.RegraCorrecao;
import java.math.BigDecimal;
import java.util.*;

public class Main {
    private static final AtividadeRepository repo=new AtividadeRepository();
    private static final OutboxRepository outbox=new OutboxRepository();
    private static final Scanner scanner=new Scanner(System.in);
    private static final class FimEntrada extends RuntimeException {}

    public static void main(String[] args) {
        try {
            // Ponto de integração: o futuro login deverá fornecer o ID
            // autenticado por um inicializador confiável, nunca pelo menu.
            final int monitor = identificarMonitor(System.getenv("MONITOR_ID"));
            try (MensageriaMonitor mensageria = new MensageriaMonitor()) {
                mensageria.iniciar();
                menuSalas(monitor, mensageria);
            }
        } catch (FimEntrada e) {
            System.out.println("\nEntrada encerrada.");
        } catch (Exception e) {
            System.err.println("Erro ao executar sessão do monitor: " + limpar(e.getMessage()));
        } finally {
            scanner.close();
        }
    }

    // Valida apenas o formato da identidade recebida; não autentica o usuário.
    static int identificarMonitor(String valor) {
        if (valor != null) {
            try {
                int id = Integer.parseInt(valor.strip());
                if (id > 0) return id;
            } catch (NumberFormatException ignored) {}
        }
        throw new IllegalArgumentException("Sessão sem MONITOR_ID válido. Inicie pelo login (ou configure o ID no ambiente de desenvolvimento).");
    }

    private static void menuSalas(int monitor,MensageriaMonitor mensageria) throws Exception {
        while(true) {
            cabecalho("MONITOR #"+monitor+" | SALAS");
            System.out.println(limpar(mensageria.status()));
            var salas=repo.listarSalas(monitor);
            if(salas.isEmpty())System.out.println("Nenhuma sala ativa vinculada a esta sessão. Aguarde a sincronização ou consulte o responsável.");
            else for(var sala:salas)System.out.printf("  %d | %s%n",sala.id(),limpar(sala.nome()));
            System.out.println("\n0 - Sair   R - Atualizar lista");
            String opcao=ler("ID da sala: ").strip();
            if(opcao.equals("0"))return;
            if(opcao.equalsIgnoreCase("R"))continue;
            var sala=salas.stream().filter(s->Integer.toString(s.id()).equals(opcao)).findFirst();
            if(sala.isEmpty()){System.out.println("Sala inválida.");continue;}
            try {menuSala(monitor,sala.get(),mensageria);} catch(FimEntrada e){throw e;} catch(Exception e){erro(e);}
        }
    }
    private static void menuSala(int monitor,AtividadeRepository.Sala sala,MensageriaMonitor mensageria) {
        while(true) {
            cabecalho("SALA #"+sala.id()+" | "+limpar(sala.nome()));
            System.out.println("1 - Elaborar e enviar atividade");
            System.out.println("2 - Ver minhas atividades / corrigir respostas");
            System.out.println("3 - Consultar status da mensageria");
            System.out.println("0 - Voltar para salas");
            try {
                switch(ler("Opção: ").strip()) {
                    case "1" -> elaborar(monitor,sala.id());
                    case "2" -> selecionarAtividade(monitor,sala.id());
                    case "3" -> {System.out.println(limpar(mensageria.status()));System.out.println("Eventos pendentes: "+outbox.contarPendentes());pausa();}
                    case "0" -> {return;}
                    default -> System.out.println("Opção inválida.");
                }
            } catch(FimEntrada e){throw e;} catch(Exception e){erro(e);}
        }
    }
    private static void elaborar(int monitor,int sala) throws Exception {
        cabecalho("ELABORAR ATIVIDADE");
        int n=inteiro("Quantidade de questões (1 a 100; 0 cancela): ",0,100);
        if(n==0)return;
        List<AtividadeRepository.NovaQuestao> questoes=new ArrayList<>();
        for(int i=1;i<=n;i++) {
            System.out.println("\nQuestão "+i+" de "+n);
            String enunciado=texto("Enunciado: ",2000);
            String resposta=texto("Gabarito (privado): ",500);
            BigDecimal peso=peso();
            questoes.add(new AtividadeRepository.NovaQuestao(enunciado,resposta,peso));
        }
        if(!sim("Salvar e enviar para a sala? [s/N]: "))return;
        int id=repo.criarAtividade(monitor,sala,questoes);
        System.out.println("Atividade #"+id+" salva; publicação registrada na outbox.");
        pausa();
    }
    private static void selecionarAtividade(int monitor,int sala) throws Exception {
        while(true) {
            cabecalho("MINHAS ATIVIDADES");
            var lista=repo.listarAtividades(monitor,sala);
            System.out.printf("%-7s %-13s %10s %10s  %s%n","ID","STATUS","PENDENTES","CORRIGIDAS","ENVIO (UTC)");
            for(var a:lista)System.out.printf("%-7d %-13s %10d %10d  %s%n",a.id(),a.status(),a.pendentes(),a.corrigidas(),a.dataEnvio());
            if(lista.isEmpty())System.out.println("Nenhuma atividade criada.");
            int id=inteiro("ID da atividade (0 volta): ",0,Integer.MAX_VALUE);
            if(id==0)return;
            if(lista.stream().noneMatch(a->a.id()==id)){System.out.println("Atividade inválida.");continue;}
            menuAtividade(monitor,id);
        }
    }
    private static void menuAtividade(int monitor,int atividade) throws Exception {
        while(true) {
            cabecalho("ATIVIDADE #"+atividade);
            System.out.println("1 - Ver questões e gabarito");
            System.out.println("2 - Ver respostas pendentes e corrigir");
            System.out.println("3 - Ver correções / pódio");
            System.out.println("4 - Finalizar atividade e publicar resultados");
            System.out.println("0 - Voltar");
            try {
                switch(ler("Opção: ").strip()) {
                    case "1" -> {
                        for(var q:repo.listarQuestoes(monitor,atividade)) {
                            System.out.printf("#%d | %s | Gabarito: %s | Peso: %s%n",q.id(),limpar(q.enunciado()),limpar(q.resposta()),q.pontuacao());
                        }
                        pausa();
                    }
                    case "2" -> corrigir(monitor,atividade);
                    case "3" -> resultados(monitor,atividade);
                    case "4" -> {
                        System.out.println("Finalizar fecha o recebimento local. Confira se os envios chegaram e todas as respostas foram corrigidas.");
                        if(sim("Finalizar definitivamente? [s/N]: ")){repo.finalizar(monitor,atividade);System.out.println("Resultados registrados na outbox.");pausa();}
                    }
                    case "0" -> {return;}
                    default -> System.out.println("Opção inválida.");
                }
            } catch(FimEntrada e){throw e;} catch(Exception e){erro(e);}
        }
    }
    private static void corrigir(int monitor,int atividade) throws Exception {
        while(true) {
            cabecalho("RESPOSTAS PENDENTES | ATIVIDADE #"+atividade);
            var pendentes=repo.listarPendentes(monitor,atividade);
            if(pendentes.isEmpty()){System.out.println("Nenhuma resposta pendente.");pausa();return;}
            for(int i=0;i<pendentes.size();i++) {
                var r=pendentes.get(i);
                System.out.printf("%3d | Aluno #%d - %s | %s%n",i+1,r.alunoId(),limpar(r.aluno()),r.enviadaEm());
            }
            int opcao=inteiro("Escolha uma resposta (0 volta): ",0,pendentes.size());
            if(opcao==0)return;
            var r=pendentes.get(opcao-1);
            var questoes=repo.listarQuestoes(monitor,atividade);
            boolean sugestao=!questoes.isEmpty();
            for(var q:questoes) {
                var no=r.respostas().get(Integer.toString(q.id()));
                String resposta=no==null?null:no.asText();
                boolean coincide=RegraCorrecao.coincide(q.resposta(),resposta);
                sugestao &= coincide;
                System.out.printf("%nQuestão #%d: %s%nGabarito: %s%nAluno: %s%nSugestão: %s%n",q.id(),limpar(q.enunciado()),limpar(q.resposta()),resposta==null?"(sem resposta)":limpar(resposta),coincide?"CORRETA":"INCORRETA");
            }
            System.out.println("\nResultado sugerido para a atividade: "+(sugestao?"CORRETA":"INCORRETA"));
            String decisao=ler("A - aceitar | C - correta | I - incorreta | 0 - voltar: ").strip().toUpperCase(Locale.ROOT);
            if(decisao.equals("0"))continue;
            if(!Set.of("A","C","I").contains(decisao)){System.out.println("Opção inválida.");continue;}
            repo.corrigir(monitor,atividade,r.id(),decisao.equals("A")?sugestao:decisao.equals("C"));
            System.out.println("Correção salva. Pódio e pontuação serão calculados na finalização.");
            pausa();
        }
    }
    private static void resultados(int monitor,int atividade) throws Exception {
        cabecalho("CORREÇÕES E PÓDIO");
        var lista=repo.listarCorrecoes(monitor,atividade);
        System.out.printf("%-8s %-24s %-12s %8s %10s%n","ALUNO","NOME","RESULTADO","POSIÇÃO","PONTOS");
        for(var r:lista)System.out.printf("%-8d %-24s %-12s %8s %10s%n",r.alunoId(),abreviar(limpar(r.aluno()),24),r.correta()?"CORRETA":"INCORRETA",r.posicao()==null?"-":r.posicao().toString(),r.pontos());
        if(lista.isEmpty())System.out.println("Nenhuma correção.");
        System.out.println("Posições e pontos ficam provisórios até a finalização.");
        pausa();
    }
    private static String limpar(String s){return s==null?"":s.replaceAll("[\\p{Cc}\\p{Cf}]"," ");}
    private static String abreviar(String s,int max){return s.length()<=max?s:s.substring(0,max-1)+"…";}
    private static void cabecalho(String titulo){System.out.println("\n+------------------------------------------------------------+");System.out.println("  "+limpar(titulo));System.out.println("+------------------------------------------------------------+");}
    private static String ler(String prompt){System.out.print(prompt);if(!scanner.hasNextLine())throw new FimEntrada();return scanner.nextLine();}
    private static boolean sim(String prompt){return ler(prompt).strip().equalsIgnoreCase("s");}
    private static void pausa(){ler("\nENTER para continuar...");}
    private static void erro(Exception e){System.out.println("Erro: "+limpar(e.getMessage()));pausa();}
    private static int inteiro(String prompt,int min,int max){while(true){try{int n=Integer.parseInt(ler(prompt).strip());if(n>=min&&n<=max)return n;}catch(NumberFormatException ignored){}System.out.println("Informe um inteiro entre "+min+" e "+max+".");}}
    private static String texto(String prompt,int max){while(true){String s=ler(prompt).strip();if(!s.isEmpty()&&s.length()<=max)return s;System.out.println("Informe entre 1 e "+max+" caracteres.");}}
    private static BigDecimal peso(){while(true){try{String s=ler("Peso [1.00]: ").strip().replace(',','.');BigDecimal p=s.isEmpty()?BigDecimal.ONE:new BigDecimal(s);if(p.signum()>0&&p.scale()<=2&&p.compareTo(new BigDecimal("9999.99"))<=0)return p;}catch(NumberFormatException ignored){}System.out.println("Peso positivo com até duas casas decimais.");}}
}
