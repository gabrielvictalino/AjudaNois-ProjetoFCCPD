package salas;

import java.io.PrintStream;
import java.util.List;
import java.util.Scanner;
import salas.database.SalaRepository;
import salas.database.SalaRepository.Sala;

/** Menu do professor para gerenciar as próprias salas (funcionalidade 2). */
public class Cli {
    public enum Resultado { SAIU, FIM_DA_ENTRADA }

    private final Scanner entrada;
    private final PrintStream saida;
    private final SalaRepository salas;

    public Cli(Scanner entrada, PrintStream saida, SalaRepository salas) {
        this.entrada = entrada;
        this.saida = saida;
        this.salas = salas;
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
                professorNome = salas.nomeDoProfessor(professorId);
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
                    String nome = salas.nomeDoProfessor(id);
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
            saida.println("================================");
            saida.println("  SALAS - professor " + professorId + " (" + professorNome + ")");
            saida.println("================================");
            saida.println("1 - Criar sala");
            saida.println("2 - Renomear sala");
            saida.println("3 - Remover sala");
            saida.println("4 - Listar minhas salas");
            saida.println("5 - Trocar de professor");
            saida.println("0 - Sair");
            String opcao = perguntar("Escolha uma opção: ");
            if (opcao == null) {
                return Resultado.FIM_DA_ENTRADA;
            }
            try {
                switch (opcao.trim()) {
                    case "1" -> criar(professorId);
                    case "2" -> renomear(professorId);
                    case "3" -> remover(professorId);
                    case "4" -> listar(professorId);
                    case "5" -> professorId = null;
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

    private void criar(int professorId) throws Exception {
        String nome = Validacao.nomeDaSala(perguntarObrigatorio("Nome da nova sala: "));
        List<SalaRepository.Aluno> disponiveis = salas.listarAlunosAtivos();
        if (disponiveis.isEmpty()) {
            throw new RegraDeNegocioException("Nenhum aluno cadastrado ainda. O coordenador (MS1) precisa cadastrar"
                + " os alunos e o evento aluno.criado precisa ter chegado aqui.");
        }
        saida.println("ALUNOS DISPONÍVEIS");
        for (SalaRepository.Aluno aluno : disponiveis) {
            saida.println(aluno.id() + " - " + aluno.nome());
        }
        List<Integer> alunos = Validacao.idsDosAlunos(
            perguntarObrigatorio("IDs dos alunos da sala (separados por vírgula): "));
        Sala sala = salas.criar(professorId, nome, alunos);
        saida.println("Sala criada: ID " + sala.id() + " - \"" + sala.nome() + "\" com " + alunos.size()
            + " aluno(s) (sala.criada e matricula.criada vão para a outbox).");
    }

    private void renomear(int professorId) throws Exception {
        listar(professorId);
        int id = Validacao.idPositivo("ID da sala", perguntarObrigatorio("ID da sala a renomear: "));
        Sala lida = salas.buscarDoProfessor(id, professorId);
        if (lida == null) {
            throw new RegraDeNegocioException("Sala " + id + " não encontrada para este professor.");
        }
        saida.println("Sala " + lida.id() + " está na versão " + lida.versao() + " com o nome \"" + lida.nome() + "\".");
        String novoNome = perguntarObrigatorio("Novo nome: ");
        // A versão LIDA acima é a que vale: se outra sessão alterar enquanto o professor digita, dá conflito.
        Sala nova = salas.renomear(id, professorId, novoNome, lida.versao());
        saida.println("Sala renomeada para \"" + nova.nome() + "\" (versão " + nova.versao() + ").");
    }

    private void remover(int professorId) throws Exception {
        listar(professorId);
        int id = Validacao.idPositivo("ID da sala", perguntarObrigatorio("ID da sala a remover: "));
        salas.remover(id, professorId);
        saida.println("Sala " + id + " removida.");
    }

    private void listar(int professorId) throws Exception {
        List<Sala> lista = salas.listarDoProfessor(professorId);
        if (lista.isEmpty()) {
            saida.println("Você ainda não tem salas.");
            return;
        }
        saida.println("MINHAS SALAS");
        for (Sala sala : lista) {
            saida.println(sala.id() + " - " + sala.nome() + " (versão " + sala.versao() + ")");
            for (SalaRepository.Aluno aluno : salas.alunosDaSala(sala.id())) {
                saida.println("    aluno " + aluno.id() + " - " + aluno.nome());
            }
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
