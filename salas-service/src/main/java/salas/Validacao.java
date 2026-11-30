package salas;

/** Validações de entrada do menu (sem acesso a banco, fáceis de testar). */
public final class Validacao {
    public static final int NOME_MAX = 150;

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
