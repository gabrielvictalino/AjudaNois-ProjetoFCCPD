package mensageria.contratos;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * Contratos JSON oficiais de eventos de domínio trocados via RabbitMQ (exchange {@code ajudanois.eventos}).
 *
 * <p>Serializam no padrão {@code snake_case} adotado no registro técnico (MS1, MS5, MS6) e utilizam
 * {@code @JsonIgnoreProperties(ignoreUnknown = true)} + {@code @JsonAlias} para tolerar variações
 * durante a integração entre os microsserviços.
 */
public final class EventosDominio {

    private EventosDominio() {
    }

    // -------------------------------------------------------------------------
    // MS1 — Coordenador (professor.*, aluno.*, coordenador.*)
    // -------------------------------------------------------------------------

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ProfessorEvent(
            int id,
            String nome
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AlunoEvent(
            int id,
            String nome,
            String login
    ) {
        public AlunoEvent(int id, String nome) {
            this(id, nome, null);
        }
    }

    /**
     * Evento de remoção lógica/física ({@code professor.removido}, {@code aluno.removido}, {@code sala.removida}).
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RemocaoEvent(
            int id
    ) {
    }

    // -------------------------------------------------------------------------
    // MS2 — Salas (sala.*)
    // -------------------------------------------------------------------------

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SalaEvent(
            int id,
            String nome,
            @JsonProperty("professor_id") @JsonAlias("professorId") Integer professorId,
            @JsonProperty("professor_nome") @JsonAlias("professorNome") String professorNome
    ) {
        public SalaEvent(int id, String nome) {
            this(id, nome, null, null);
        }
    }

    // -------------------------------------------------------------------------
    // MS3 — Processo Seletivo e Monitores (processo_seletivo.*, monitor.*)
    // -------------------------------------------------------------------------

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ProcessoSeletivoEvent(
            int id,
            @JsonProperty("sala_id") @JsonAlias("salaId") int salaId,
            @JsonProperty("professor_id") @JsonAlias("professorId") int professorId,
            String titulo,
            String status,
            @JsonProperty("max_vagas") @JsonAlias("maxVagas") int maxVagas
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record MonitorVinculoEvent(
            @JsonProperty("aluno_id") @JsonAlias("alunoId") int alunoId,
            @JsonProperty("sala_id") @JsonAlias("salaId") int salaId
    ) {
    }

    // -------------------------------------------------------------------------
    // MS4 — Inscrição em Processo Seletivo (inscricao.*)
    // -------------------------------------------------------------------------

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record InscricaoCriadaEvent(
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

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record InscricaoCanceladaEvent(
            @JsonProperty("inscricao_id") @JsonAlias("inscricaoId") long inscricaoId,
            @JsonProperty("aluno_id") @JsonAlias("alunoId") int alunoId,
            @JsonProperty("processo_seletivo_id") @JsonAlias("processoSeletivoId") int processoSeletivoId,
            @JsonProperty("sala_id") @JsonAlias("salaId") int salaId,
            @JsonProperty("cancelado_em") @JsonAlias("canceladoEmIso") String canceladoEm
    ) {
    }

    // -------------------------------------------------------------------------
    // MS5 — Atividades, Correção e Ranking (atividade.*, correcao.*)
    // -------------------------------------------------------------------------

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record QuestaoPublicaEvent(
            int id,
            String enunciado,
            BigDecimal pontuacao
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AtividadeCriadaEvent(
            int id,
            @JsonProperty("sala_id") @JsonAlias("salaId") int salaId,
            @JsonProperty("monitor_id") @JsonAlias("monitorId") int monitorId,
            @JsonProperty("data_envio") @JsonAlias("dataEnvioIso") String dataEnvio,
            List<QuestaoPublicaEvent> questoes
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CorrecaoRealizadaEvent(
            @JsonProperty("atividade_id") @JsonAlias("atividadeId") int atividadeId,
            @JsonProperty("sala_id") @JsonAlias("salaId") int salaId,
            @JsonProperty("monitor_id") @JsonAlias("monitorId") int monitorId,
            @JsonProperty("aluno_id") @JsonAlias("alunoId") int alunoId,
            @JsonProperty("resposta_id") @JsonAlias("respostaId") String respostaId,
            @JsonProperty("enviada_em") @JsonAlias("enviadaEmIso") String enviadaEm,
            boolean correta,
            Integer posicao,
            BigDecimal pontos
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AtividadeFinalizadaEvent(
            int id,
            @JsonProperty("sala_id") @JsonAlias("salaId") int salaId,
            @JsonProperty("monitor_id") @JsonAlias("monitorId") int monitorId,
            @JsonProperty("total_correcoes") @JsonAlias("totalCorrecoes") int totalCorrecoes
    ) {
    }

    // -------------------------------------------------------------------------
    // MS6 — Respostas dos Alunos (resposta.*)
    // -------------------------------------------------------------------------

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RespostaEnviadaEvent(
            @JsonProperty("resposta_id") @JsonAlias("respostaId") String respostaId,
            @JsonProperty("atividade_id") @JsonAlias("atividadeId") int atividadeId,
            @JsonProperty("aluno_id") @JsonAlias("alunoId") int alunoId,
            @JsonProperty("enviada_em") @JsonAlias("enviadaEmIso") String enviadaEm,
            Map<String, String> respostas
    ) {
    }

    // -------------------------------------------------------------------------
    // MS8 — Matrícula em Sala (matricula.*)
    // -------------------------------------------------------------------------

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record MatriculaEvent(
            @JsonProperty("aluno_id") @JsonAlias("alunoId") int alunoId,
            @JsonProperty("sala_id") @JsonAlias("salaId") int salaId
    ) {
    }
}
