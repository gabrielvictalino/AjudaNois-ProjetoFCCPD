package mensageria.outbox;

import java.sql.SQLException;
import java.util.List;

/**
 * Contrato de persistência para a tabela {@code eventos_outbox}.
 */
public interface OutboxRepository {

    List<EventoOutbox> buscarPendentes(int limite) throws SQLException;

    List<EventoOutbox> listarRecentes(int limite) throws SQLException;

    int contarPendentes() throws SQLException;

    void marcarPublicado(long outboxId) throws SQLException;

    void registrarFalha(long outboxId, String erro) throws SQLException;
}
