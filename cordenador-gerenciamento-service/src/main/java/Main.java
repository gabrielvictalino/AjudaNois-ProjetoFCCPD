import java.util.Scanner;
import entidades.*;
import database.*;
import java.util.List;

public class Main {

    public static void main(String[] args) {

        Scanner scanner = new Scanner(System.in);

        ProfessorRepository professorRepository = new ProfessorRepository();
        AlunoRepository alunoRepository = new AlunoRepository();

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

            int escolha = scanner.nextInt();
            scanner.nextLine();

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

                        // Publicar evento professor.criado no RabbitMQ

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

                        // Publicar evento professor.atualizado no RabbitMQ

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

                        // Publicar evento professor.removido no RabbitMQ

                        System.out.println("Professor removido com sucesso!");

                    } else {
                        System.out.println("Não foi possível remover o professor!");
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

                        // Publicar evento aluno.criado no RabbitMQ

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

                        // Publicar evento aluno.atualizado no RabbitMQ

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

                        // Publicar evento aluno.removido no RabbitMQ

                        System.out.println("Aluno removido com sucesso!");

                    } else {
                        System.out.println("Não foi possível remover o aluno!");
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
                    scanner.close();
                    return;
                }

                default:
                    System.out.println("Opção inválida!");
            }
        }
    }

    public static Professor criarAcessoProfessor(
        int id, String nome, String login, String senha
    ) {
        return new Professor(id, nome, login, senha);
    }

    public static Aluno criarAcessoAluno(
        int id, String nome, String login, String senha
    ) {
        return new Aluno(id, nome, login, senha);
    }
}