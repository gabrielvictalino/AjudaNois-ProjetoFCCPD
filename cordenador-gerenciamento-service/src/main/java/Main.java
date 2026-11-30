import java.util.Scanner;
import java.util.List;
import java.util.NoSuchElementException;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import com.rabbitmq.client.Connection;
import com.rabbitmq.client.Channel;

import entidades.*;
import database.*;
import mensageria.*;

public class Main {

    public static void main(String[] args) {

        Scanner scanner = new Scanner(System.in);

        ProfessorRepository professorRepository =
            new ProfessorRepository();

        AlunoRepository alunoRepository =
            new AlunoRepository();

        // THREAD RESPONSÁVEL PELA OUTBOX
        ScheduledExecutorService executor =
            Executors.newSingleThreadScheduledExecutor();

        executor.scheduleWithFixedDelay(
            Main::publicarEventosPendentes,
            0,
            2,
            TimeUnit.SECONDS
        );

        CountDownLatch encerramento = new CountDownLatch(1);
        Runtime.getRuntime().addShutdownHook(new Thread(encerramento::countDown, "coordenador-shutdown"));

        try {

            while (true) {

                System.out.println("\n================================");
                System.out.println("    GERENCIAMENTO DE ACESSOS");
                System.out.println("================================");
                System.out.println("PROFESSORES");
                System.out.println("1 - Criar acesso Professor");
                System.out.println("2 - Atualizar Professor");
                System.out.println("3 - Deletar Professor");
                System.out.println("4 - Listar Professores");
                System.out.println("--------------------------------");
                System.out.println("ALUNOS");
                System.out.println("5 - Criar acesso Aluno");
                System.out.println("6 - Atualizar Aluno");
                System.out.println("7 - Deletar Aluno");
                System.out.println("8 - Listar Alunos");
                System.out.println("--------------------------------");
                System.out.println("0 - Sair");
                System.out.println("================================");
                System.out.print("Escolha uma opção: ");
                System.out.flush();

                if (!scanner.hasNextLine()) {
                    System.out.println("\n[MS1] Sem terminal interativo: mantendo worker da outbox ativo (use 'docker compose run --rm coordenador' para abrir o menu).");
                    try {
                        encerramento.await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    return;
                }

                String linhaEscolha = scanner.nextLine().trim();
                int escolha;
                try {
                    escolha = Integer.parseInt(linhaEscolha);
                } catch (NumberFormatException e) {
                    System.out.println("Opção inválida!");
                    continue;
                }

                switch (escolha) {

                    // CRIAR PROFESSOR
                    case 1: {

                        System.out.print("Digite o ID: ");
                        int id = scanner.nextInt();
                        scanner.nextLine();

                        List<Integer> idProfessores =
                            professorRepository.retornarProfessores();

                        if (idProfessores == null) {

                            System.out.println("Erro ao consultar o banco!");
                            break;
                        }

                        if (idProfessores.contains(id)) {

                            System.out.println("ID já cadastrado!");
                            break;
                        }

                        System.out.print("Digite o nome: ");
                        String nome = scanner.nextLine();

                        System.out.print("Digite o login: ");
                        String login = scanner.nextLine();

                        System.out.print("Digite a senha: ");
                        String senha = scanner.nextLine();

                        Professor professor = criarAcessoProfessor(
                            id, nome, login, senha
                        );

                        if (professorRepository.inserirProfessor(professor)) {

                            System.out.println("Professor criado com sucesso!");

                        } else {

                            System.out.println("Erro ao cadastrar professor!");
                        }

                        break;
                    }

                    // ATUALIZAR PROFESSOR
                    case 2: {

                        System.out.print("Digite o ID do professor: ");
                        int id = scanner.nextInt();
                        scanner.nextLine();

                        List<Integer> idProfessores =
                            professorRepository.retornarProfessores();

                        if (idProfessores == null) {

                            System.out.println("Erro ao consultar o banco!");
                            break;
                        }

                        if (!idProfessores.contains(id)) {

                            System.out.println("Professor não encontrado!");
                            break;
                        }

                        System.out.print("Digite o novo nome: ");
                        String nome = scanner.nextLine();

                        System.out.print("Digite o novo login: ");
                        String login = scanner.nextLine();

                        System.out.print("Digite a nova senha: ");
                        String senha = scanner.nextLine();

                        Professor professor = criarAcessoProfessor(
                            id, nome, login, senha
                        );

                        if (professorRepository.atualizarProfessor(professor)) {

                            System.out.println("Professor atualizado com sucesso!");

                        } else {

                            System.out.println("Erro ao atualizar professor!");
                        }

                        break;
                    }

                    // DELETAR PROFESSOR
                    case 3: {

                        System.out.print("Digite o ID do professor: ");
                        int id = scanner.nextInt();
                        scanner.nextLine();

                        if (professorRepository.deletarProfessor(id)) {

                            System.out.println("Professor removido com sucesso!");

                        } else {

                            System.out.println("Erro ao remover professor!");
                        }

                        break;
                    }

                    // LISTAR PROFESSORES
                    case 4: {

                        System.out.println("\nPROFESSORES CADASTRADOS");

                        professorRepository.listarProfessores();

                        break;
                    }

                    // CRIAR ALUNO
                    case 5: {

                        System.out.print("Digite o ID: ");
                        int id = scanner.nextInt();
                        scanner.nextLine();

                        List<Integer> idAlunos =
                            alunoRepository.retornarAlunos();

                        if (idAlunos == null) {

                            System.out.println("Erro ao consultar o banco!");
                            break;
                        }

                        if (idAlunos.contains(id)) {

                            System.out.println("ID já cadastrado!");
                            break;
                        }

                        System.out.print("Digite o nome: ");
                        String nome = scanner.nextLine();

                        System.out.print("Digite o login: ");
                        String login = scanner.nextLine();

                        System.out.print("Digite a senha: ");
                        String senha = scanner.nextLine();

                        Aluno aluno = criarAcessoAluno(
                            id, nome, login, senha
                        );

                        if (alunoRepository.inserirAluno(aluno)) {

                            System.out.println("Aluno criado com sucesso!");

                        } else {

                            System.out.println("Erro ao cadastrar aluno!");
                        }

                        break;
                    }

                    // ATUALIZAR ALUNO
                    case 6: {

                        System.out.print("Digite o ID do aluno: ");
                        int id = scanner.nextInt();
                        scanner.nextLine();

                        List<Integer> idAlunos =
                            alunoRepository.retornarAlunos();

                        if (idAlunos == null) {

                            System.out.println("Erro ao consultar o banco!");
                            break;
                        }

                        if (!idAlunos.contains(id)) {

                            System.out.println("Aluno não encontrado!");
                            break;
                        }

                        System.out.print("Digite o novo nome: ");
                        String nome = scanner.nextLine();

                        System.out.print("Digite o novo login: ");
                        String login = scanner.nextLine();

                        System.out.print("Digite a nova senha: ");
                        String senha = scanner.nextLine();

                        Aluno aluno = criarAcessoAluno(
                            id, nome, login, senha
                        );

                        if (alunoRepository.atualizarAluno(aluno)) {

                            System.out.println("Aluno atualizado com sucesso!");

                        } else {

                            System.out.println("Erro ao atualizar aluno!");
                        }

                        break;
                    }

                    // DELETAR ALUNO
                    case 7: {

                        System.out.print("Digite o ID do aluno: ");
                        int id = scanner.nextInt();
                        scanner.nextLine();

                        if (alunoRepository.deletarAluno(id)) {

                            System.out.println("Aluno removido com sucesso!");

                        } else {

                            System.out.println("Erro ao remover aluno!");
                        }

                        break;
                    }

                    // LISTAR ALUNOS
                    case 8: {

                        System.out.println("\nALUNOS CADASTRADOS");

                        alunoRepository.listarAlunos();

                        break;
                    }

                    case 0: {

                        System.out.println("Encerrando sistema...");

                        return;
                    }

                    default:

                        System.out.println("Opção inválida!");
                }
            }

        } catch (NoSuchElementException fimEntrada) {
            System.out.println("\n[MS1] Entrada encerrada.");
        } finally {

            executor.shutdown();

            try {

                if (!executor.awaitTermination(
                        10, TimeUnit.SECONDS)) {

                    executor.shutdownNow();
                }

            } catch (InterruptedException e) {

                executor.shutdownNow();

                Thread.currentThread().interrupt();
            }

            scanner.close();
        }
    }

    // CRIAR ENTIDADE PROFESSOR
    public static Professor criarAcessoProfessor(
        int id, String nome, String login, String senha
    ) {

        return new Professor(id, nome, login, senha);
    }

    // CRIAR ENTIDADE ALUNO
    public static Aluno criarAcessoAluno(
        int id, String nome, String login, String senha
    ) {

        return new Aluno(id, nome, login, senha);
    }

    // PUBLICAR EVENTOS PENDENTES
    public static void publicarEventosPendentes() {

        OutboxRepository outbox = new OutboxRepository();

        try {

            List<OutboxRepository.Evento> eventos =
                outbox.buscarPendentes();

            if (eventos.isEmpty()) {
                return;
            }

            try (
                Connection conexao = ConexaoRabbitMQ.conectar();
                Channel canal = conexao.createChannel()
            ) {

                Publicador publicador =
                    new Publicador(canal);

                for (OutboxRepository.Evento evento : eventos) {

                    try {

                        publicador.publicar(
                            "coordenador-" + evento.id(),
                            evento.exchange(),
                            evento.routingKey(),
                            evento.payload()
                        );

                        // SOMENTE EXECUTADO APÓS A CONFIRMAÇÃO
                        outbox.marcarPublicado(evento.id());

                        System.out.println(
                            "\nEvento confirmado: " + evento.id()
                        );

                    } catch (InterruptedException e) {

                        Thread.currentThread().interrupt();

                        return;

                    } catch (Exception e) {

                        outbox.registrarFalha(
                            evento.id(),
                            e.getMessage()
                        );

                        System.err.println(
                            "\nFalha ao publicar evento: " + evento.id()
                        );

                        // Tentar novamente na próxima execução
                        break;
                    }
                }
            }

        } catch (Exception e) {

            System.err.println(
                "\nErro ao processar eventos da outbox: "
                + e.getMessage()
            );
        }
    }
}