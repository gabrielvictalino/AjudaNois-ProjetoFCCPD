package mensageria.rabbitmq;

/**
 * Exceção lançada pelo {@link MessageHandler} quando uma mensagem falha por condição temporária
 * (ex.: evento fora de ordem cuja dependência ainda não chegou ou indisponibilidade momentânea)
 * e deve ser reagendada na fila de retry com TTL.
 */
public class FalhaTransitoriaException extends RuntimeException {

    public FalhaTransitoriaException(String message) {
        super(message);
    }

    public FalhaTransitoriaException(String message, Throwable cause) {
        super(message, cause);
    }
}
