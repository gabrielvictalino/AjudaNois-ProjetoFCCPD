package mensageria;

/**
 * Callback funcional para processar uma {@link MensagemRecebida} entregue pelo {@link Consumidor}.
 */
@FunctionalInterface
public interface MensagemHandler {

    void processar(MensagemRecebida mensagem) throws Exception;
}
