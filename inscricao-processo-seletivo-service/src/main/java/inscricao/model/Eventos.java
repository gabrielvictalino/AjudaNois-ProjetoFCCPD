package inscricao.model;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Contratos de eventos JSON trocados via RabbitMQ (exchange {@code ajudanois.eventos})
 * entre o Microsserviço 4 e os demais microsserviços do sistema AjudaNois.
 *
 * <p>Serializa oficialmente em {@code snake_case} (conforme registro técnico) e aceita
 * {@code camelCase} na desserialização via {@code @JsonAlias} para compatibilidade durante a integração.
 */
public final class Eventos {

    private Eventos() {
    }

    /**
     * Evento publicado pelo Microsserviço 1 (Coordenador) ao cadastrar/atualizar um aluno.
     * O campo {@code login} é opcional (o MS1 publica {@code id} e {@code nome}, sem senha).
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AlunoSyncEvent(
            int id,
            String nome,
            String login
    ) {
        public AlunoSyncEvent(int id, String nome) {
            this(id, nome, null);
        }
    }

    /**
     * Evento de remoção lógica ({@code aluno.removido}, {@code sala.removida}).
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RemocaoSyncEvent(
            int id
    ) {
    }

    /**
     * Evento publicado pelo Microsserviço 2 (Salas) ao criar/atualizar uma sala.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SalaSyncEvent(
            int id,
            String nome,
            @JsonProperty("professor_id") @JsonAlias("professorId") Integer professorId,
            @JsonProperty("professor_nome") @JsonAlias("professorNome") String professorNome
    ) {
        public SalaSyncEvent(int id, String nome) {
            this(id, nome, null, null);
        }
    }

    /**
     * Evento publicado pelo Microsserviço 3 (Processo Seletivo) ao publicar ou encerrar um processo seletivo.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ProcessoSeletivoSyncEvent(
            int id,
            @JsonProperty("sala_id") @JsonAlias("salaId") int salaId,
            @JsonProperty("professor_id") @JsonAlias("professorId") int professorId,
            String titulo,
            String status,
            @JsonProperty("max_vagas") @JsonAlias("maxVagas") int maxVagas
    ) {
    }

    /**
     * Evento publicado pelo Microsserviço 4 quando um aluno se inscreve em um processo seletivo.
     * Consumido pelo Microsserviço 3 para que o professor avalie e designe monitores.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AlunoInscritoEvent(
            @JsonProperty("inscricao_id") @JsonAlias("inscricaoId") long inscricaoId,
            @JsonProperty("aluno_id") @JsonAlias("alunoId") int alunoId,
            @JsonProperty("aluno_nome") @JsonAlias("alunoNome") String alunoNome,
            @JsonProperty("processo_seletivo_id") @JsonAlias("processoSeletivoId") int processoSeletivoId,
            @JsonProperty("sala_id") @JsonAlias("salaId") int salaId,
            @JsonProperty("sala_nome") @JsonAlias("salaNome") String salaNome,
            String status,
            @JsonProperty("data_inscricao") @JsonAlias("dataInscricaoIso") String dataInscricao
    ) {
    }

    /**
     * Evento publicado pelo Microsserviço 4 quando um aluno cancela sua inscrição.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record InscricaoCanceladaEvent(
            @JsonProperty("inscricao_id") @JsonAlias("inscricaoId") long inscricaoId,
            @JsonProperty("aluno_id") @JsonAlias("alunoId") int alunoId,
            @JsonProperty("processo_seletivo_id") @JsonAlias("processoSeletivoId") int processoSeletivoId,
            @JsonProperty("sala_id") @JsonAlias("salaId") int salaId,
            @JsonProperty("cancelado_em") @JsonAlias("canceladoEmIso") String canceladoEm
    ) {
    }
}
