package processoseletivo;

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

    /** aluno.removido (MS1): remoção lógica. */
    void alunoRemovido(String messageId, String routingKey, int id) throws Exception;

    /**
     * sala.criada / sala.atualizada (MS2). {@code professorId}, {@code professorNome} e {@code versao}
     * são opcionais no contrato ({@code null} = não veio): nesse caso o valor guardado é mantido.
     */
    void salaSalva(String messageId, String routingKey, int id, String nome, Integer professorId,
                   String professorNome, Integer versao) throws Exception;

    /** sala.removida (MS2): remoção definitiva; fecha os processos abertos da sala. */
    void salaRemovida(String messageId, String routingKey, int id) throws Exception;

    /** inscricao.criada (MS4). */
    void inscricaoCriada(String messageId, String routingKey, long inscricaoId, int alunoId, int processoSeletivoId)
            throws Exception;

    /** inscricao.cancelada (MS4). */
    void inscricaoCancelada(String messageId, String routingKey, long inscricaoId, int alunoId,
                            int processoSeletivoId) throws Exception;
}
