package salas;

/**
 * Atualização das cópias locais a partir de eventos de outros serviços. Cada método aplica a
 * alteração e registra o {@code messageId} na MESMA transação; se o messageId já foi visto, a
 * chamada não faz nada (idempotência).
 */
public interface Copias {
    /** professor.criado / professor.atualizado (MS1). */
    void professorSalvo(String messageId, String routingKey, int id, String nome) throws Exception;

    /** professor.removido (MS1): remoção lógica. */
    void professorRemovido(String messageId, String routingKey, int id) throws Exception;

    /** aluno.criado / aluno.atualizado (MS1). */
    void alunoSalvo(String messageId, String routingKey, int id, String nome) throws Exception;

    /** aluno.removido (MS1): remoção lógica (a matrícula antiga fica no histórico). */
    void alunoRemovido(String messageId, String routingKey, int id) throws Exception;

    /** processo_seletivo.publicado / processo_seletivo.encerrado (MS3). */
    void processoSeletivoAtualizado(String messageId, String routingKey, int id, int salaId, String status)
            throws Exception;
}
