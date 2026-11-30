package processoseletivo;

/** Validações de entrada do menu (sem acesso a banco, fáceis de testar). */
public final class Validacao {
    public static final int TITULO_MAX = 200;
    public static final int VAGAS_MAX = 1000;

    private Validacao() {
    }

    /** Título do processo: obrigatório, sem espaços nas pontas, até 200 caracteres. */
    public static String titulo(String titulo) {
        String limpo = titulo == null ? "" : titulo.trim();
        if (limpo.isEmpty()) {
            throw new RegraDeNegocioException("O título do processo seletivo é obrigatório.");
        }
        if (limpo.length() > TITULO_MAX) {
            throw new RegraDeNegocioException("O título deve ter no máximo " + TITULO_MAX + " caracteres.");
        }
        return limpo;
    }

    /** Número de vagas de monitor: de 1 a 1000. */
    public static int maxVagas(int vagas) {
        if (vagas < 1 || vagas > VAGAS_MAX) {
            throw new RegraDeNegocioException("O número de vagas deve estar entre 1 e " + VAGAS_MAX + ".");
        }
        return vagas;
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
