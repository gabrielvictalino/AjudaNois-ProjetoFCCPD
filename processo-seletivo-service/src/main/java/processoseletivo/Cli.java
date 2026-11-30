package processoseletivo;

import java.io.PrintStream;
import java.util.List;
import java.util.Scanner;
import processoseletivo.database.ProcessoSeletivoRepository;
import processoseletivo.database.ProcessoSeletivoRepository.Inscrito;
import processoseletivo.database.ProcessoSeletivoRepository.Processo;
import processoseletivo.database.ProcessoSeletivoRepository.SalaCopia;

/** Menu do professor: publica processo seletivo e aceita os alunos inscritos como monitores (funcionalidade 3). */
public class Cli {
    public enum Resultado { SAIU, FIM_DA_ENTRADA }

    private final Scanner entrada;
    private final PrintStream saida;
    private final ProcessoSeletivoRepository processos;

    public Cli(Scanner entrada, PrintStream saida, ProcessoSeletivoRepository processos) {
        this.entrada = entrada;
        this.saida = saida;
        this.processos = processos;
    }

    /**
     * @param professorInicial ID já conhecido (variável PROFESSOR_ID) ou {@code null} para perguntar
     * @return SAIU se o professor escolheu sair; FIM_DA_ENTRADA se não há terminal interativo (o
     *         processo segue só com os workers de mensageria)
     */
    public Resultado executar(Integer professorInicial) {
        Integer professorId = professorInicial;
        String professorNome = null;
        try {
            if (professorId != null) {
                professorNome = processos.nomeDoProfessor(professorId);
                if (professorNome == null) {
                    saida.println("Professor " + professorId + " não encontrado/ativo (ainda não sincronizado?).");
                    professorId = null;
                }
            }
        } catch (Exception erro) {
            saida.println("Não foi possível consultar o professor agora: " + erro.getMessage());
            professorId = null;
        }

        while (true) {
            if (professorId == null) {
                String texto = perguntar("ID do professor (identifica quem está usando o menu): ");
                if (texto == null) {
                    return Resultado.FIM_DA_ENTRADA;
                }
                try {
                    int id = Validacao.idPositivo("ID do professor", texto);
                    String nome = processos.nomeDoProfessor(id);
                    if (nome == null) {
                        saida.println("Professor " + id + " não encontrado ou inativo. O coordenador (MS1) precisa"
                            + " cadastrá-lo e o evento professor.criado precisa ter chegado aqui.");
                        continue;
                    }
                    professorId = id;
                    professorNome = nome;
                } catch (RegraDeNegocioException erro) {
                    saida.println(erro.getMessage());
                } catch (Exception erro) {
                    saida.println("Erro ao consultar o professor: " + erro.getMessage());
                }
                continue;
            }

            saida.println();
            saida.println("========================================");
            saida.println("  PROCESSO SELETIVO - professor " + professorId + " (" + professorNome + ")");
            saida.println("========================================");
            saida.println("1 - Listar minhas salas");
            saida.println("2 - Publicar processo seletivo");
            saida.println("3 - Listar meus processos seletivos");
            saida.println("4 - Ver inscritos de um processo");
            saida.println("5 - Aceitar aluno como monitor");
            saida.println("6 - Remover monitor");
            saida.println("7 - Encerrar processo seletivo");
            saida.println("8 - Trocar de professor");
            saida.println("0 - Sair");
            String opcao = perguntar("Escolha uma opção: ");
            if (opcao == null) {
                return Resultado.FIM_DA_ENTRADA;
            }
            try {
                switch (opcao.trim()) {
                    case "1" -> listarSalas(professorId);
                    case "2" -> publicar(professorId);
                    case "3" -> listarProcessos(professorId);
                    case "4" -> verInscritos(professorId);
                    case "5" -> aceitar(professorId);
                    case "6" -> removerMonitor(professorId);
                    case "7" -> encerrar(professorId);
                    case "8" -> professorId = null;
                    case "0" -> {
                        saida.println("Encerrando...");
                        return Resultado.SAIU;
                    }
                    default -> saida.println("Opção inválida!");
                }
            } catch (EntradaEncerrada fim) {
                return Resultado.FIM_DA_ENTRADA;
            } catch (RegraDeNegocioException erro) {
                saida.println(erro.getMessage());
            } catch (Exception erro) {
                saida.println("Erro inesperado: " + erro.getMessage());
            }
        }
    }

    private void listarSalas(int professorId) throws Exception {
        List<SalaCopia> salas = processos.listarSalasDoProfessor(professorId);
        if (salas.isEmpty()) {
            saida.println("Nenhuma sala sua conhecida ainda (elas chegam do MS2 pelo evento sala.criada).");
            return;
        }
        saida.println("MINHAS SALAS");
        for (SalaCopia sala : salas) {
            saida.println(sala.id() + " - " + sala.nome());
        }
    }

    private void publicar(int professorId) throws Exception {
        listarSalas(professorId);
        int salaId = Validacao.idPositivo("ID da sala", perguntarObrigatorio("ID da sala: "));
        String titulo = Validacao.titulo(perguntarObrigatorio("Título do processo seletivo: "));
        int vagas = Validacao.maxVagas(
            Validacao.idPositivo("Número de vagas", perguntarObrigatorio("Vagas de monitor: ")));
        Processo processo = processos.publicar(professorId, salaId, titulo, vagas);
        saida.println("Processo seletivo " + processo.id() + " publicado na sala " + salaId
            + " (o evento processo_seletivo.publicado vai para a outbox).");
    }

    private void listarProcessos(int professorId) throws Exception {
        List<Processo> lista = processos.listarDoProfessor(professorId);
        if (lista.isEmpty()) {
            saida.println("Você ainda não publicou processos seletivos.");
            return;
        }
        saida.println("MEUS PROCESSOS SELETIVOS");
        for (Processo p : lista) {
            saida.println(p.id() + " - " + p.titulo() + " | sala " + p.salaId() + " | " + p.status()
                + " | monitores " + p.monitores() + "/" + p.maxVagas());
        }
    }

    private void verInscritos(int professorId) throws Exception {
        listarProcessos(professorId);
        int processoId = Validacao.idPositivo("ID do processo", perguntarObrigatorio("ID do processo: "));
        List<Inscrito> inscritos = processos.listarInscritos(professorId, processoId);
        if (inscritos.isEmpty()) {
            saida.println("Nenhuma inscrição recebida ainda (elas chegam do MS4 pelo evento inscricao.criada).");
            return;
        }
        saida.println("INSCRITOS");
        for (Inscrito i : inscritos) {
            saida.println(i.alunoId() + " - " + i.nome() + " | " + i.status() + (i.monitor() ? " | MONITOR" : ""));
        }
    }

    private void aceitar(int professorId) throws Exception {
        listarProcessos(professorId);
        int processoId = Validacao.idPositivo("ID do processo", perguntarObrigatorio("ID do processo: "));
        verInscritosDe(professorId, processoId);
        int alunoId = Validacao.idPositivo("ID do aluno", perguntarObrigatorio("ID do aluno a aceitar: "));
        processos.aceitarMonitor(professorId, processoId, alunoId);
        saida.println("Aluno " + alunoId + " aceito como monitor (o evento monitor.designado vai para a outbox).");
    }

    private void removerMonitor(int professorId) throws Exception {
        listarProcessos(professorId);
        int processoId = Validacao.idPositivo("ID do processo", perguntarObrigatorio("ID do processo: "));
        verInscritosDe(professorId, processoId);
        int alunoId = Validacao.idPositivo("ID do aluno", perguntarObrigatorio("ID do monitor a remover: "));
        processos.removerMonitor(professorId, processoId, alunoId);
        saida.println("Monitor " + alunoId + " removido (o evento monitor.removido vai para a outbox).");
    }

    private void encerrar(int professorId) throws Exception {
        listarProcessos(professorId);
        int processoId = Validacao.idPositivo("ID do processo", perguntarObrigatorio("ID do processo a encerrar: "));
        processos.encerrar(professorId, processoId);
        saida.println("Processo seletivo " + processoId + " encerrado.");
    }

    private void verInscritosDe(int professorId, int processoId) throws Exception {
        for (Inscrito i : processos.listarInscritos(professorId, processoId)) {
            saida.println(i.alunoId() + " - " + i.nome() + " | " + i.status() + (i.monitor() ? " | MONITOR" : ""));
        }
    }

    // ------------------------------------------------------------------ entrada

    /** Fim do terminal no meio de uma pergunta. */
    private static class EntradaEncerrada extends RuntimeException {
        private static final long serialVersionUID = 1L;
    }

    private String perguntarObrigatorio(String pergunta) {
        String resposta = perguntar(pergunta);
        if (resposta == null) {
            throw new EntradaEncerrada();
        }
        return resposta;
    }

    /** Mostra a pergunta e lê uma linha; {@code null} quando a entrada acabou (sem terminal). */
    private String perguntar(String pergunta) {
        saida.print(pergunta);
        saida.flush();
        if (!entrada.hasNextLine()) {
            saida.println(); // termina a linha da pergunta para não colar no próximo log
            return null;
        }
        return entrada.nextLine();
    }
}
