package mensageria.rabbitmq;

/**
 * Exceção lançada pelo {@link MessageHandler} quando uma mensagem possui payload inválido
 * ou incompatível com as regras permanentes de domínio e deve ir direto para a DLQ (sem retry).
 */
public class DadosInvalidosException extends RuntimeException {

    public DadosInvalidosException(String message) {
        super(message);
    }

    public DadosInvalidosException(String message, Throwable cause) {
        super(message, cause);
    }
}
