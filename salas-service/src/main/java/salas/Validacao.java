package salas;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Validações de entrada do menu (sem acesso a banco, fáceis de testar). */
public final class Validacao {
    public static final int NOME_MAX = 150;
    public static final int ALUNOS_MAX = 200;

    private Validacao() {
    }

    /** Nome da sala: obrigatório, sem espaços nas pontas, até 150 caracteres. */
    public static String nomeDaSala(String nome) {
        String limpo = nome == null ? "" : nome.trim();
        if (limpo.isEmpty()) {
            throw new RegraDeNegocioException("O nome da sala é obrigatório.");
        }
        if (limpo.length() > NOME_MAX) {
            throw new RegraDeNegocioException("O nome da sala deve ter no máximo " + NOME_MAX + " caracteres.");
        }
        return limpo;
    }

    /**
     * IDs dos alunos digitados separados por vírgula ou espaço (ex.: "11, 12 13"). Pelo menos um
     * aluno é obrigatório; repetidos são ignorados e a ordem digitada é mantida.
     */
    public static List<Integer> idsDosAlunos(String texto) {
        String limpo = texto == null ? "" : texto.trim();
        if (limpo.isEmpty()) {
            throw new RegraDeNegocioException("Informe pelo menos um aluno para a sala.");
        }
        Set<Integer> ids = new LinkedHashSet<>();
        for (String parte : limpo.split("[,;\\s]+")) {
            if (!parte.isEmpty()) {
                ids.add(idPositivo("ID do aluno \"" + parte + "\"", parte));
            }
        }
        if (ids.size() > ALUNOS_MAX) {
            throw new RegraDeNegocioException("Uma sala pode ser criada com no máximo " + ALUNOS_MAX + " alunos.");
        }
        return List.copyOf(ids);
    }

    /** Converte o texto digitado em um ID inteiro positivo. */
    public static int idPositivo(String rotulo, String texto) {
        try {
            int valor = Integer.parseInt(texto == null ? "" : texto.trim());
            if (valor > 0) {
                return valor;
            }
        } catch (NumberFormatException ignorado) {
            // cai na mensagem abaixo
        }
        throw new RegraDeNegocioException(rotulo + " inválido: digite um número inteiro positivo.");
    }
}
