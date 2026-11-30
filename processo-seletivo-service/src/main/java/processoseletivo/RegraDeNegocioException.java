package processoseletivo;

/**
 * Violação de uma regra do domínio (vagas esgotadas, aluno sem inscrição...). A mensagem é
 * mostrada ao professor. Estende IllegalArgumentException para que, se algum dia vier de um
 * evento, seja tratada como erro permanente (fila de erros) e não como falha temporária.
 */
public class RegraDeNegocioException extends IllegalArgumentException {
    private static final long serialVersionUID = 1L;

    public RegraDeNegocioException(String mensagem) {
        super(mensagem);
    }
}
