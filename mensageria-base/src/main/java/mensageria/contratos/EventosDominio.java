package mensageria.contratos;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.math.BigDecimal;
import java.util.List;

/**
 * Contratos JSON oficiais trocados via RabbitMQ entre os 8 microsserviços do AjudaNois.
 *
 * <p>Todos os records usam {@code @JsonIgnoreProperties(ignoreUnknown = true)} para permitir
 * evolução independente entre produtores e consumidores (ex.: consumidores que não precisam de
 * {@code senhaHash} ignoram o campo automaticamente).
 */
public final class EventosDominio {

    private EventosDominio() {
    }

    // -------------------------------------------------------------------------
    // MS1 — Coordenador (coordenador.*, professor.*, aluno.*)
    // -------------------------------------------------------------------------

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CoordenadorEvent(
            int id,
            String nome,
            String login,
            String senhaHash
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ProfessorEvent(
            int id,
            String nome,
            String login,
            String senhaHash
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AlunoEvent(
            int id,
            String nome,
            String login,
            String senhaHash
    ) {
    }

    // -------------------------------------------------------------------------
    // MS2 — Salas (sala.*)
    // -------------------------------------------------------------------------

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SalaEvent(
            int id,
            String nome,
            int professorId,
            String professorNome
    ) {
    }

    // -------------------------------------------------------------------------
    // MS3 — Processo Seletivo e Monitores (processo_seletivo.*, monitor.*)
    // -------------------------------------------------------------------------

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ProcessoSeletivoEvent(
            int id,
            int salaId,
            int professorId,
            String titulo,
            String status,
            int maxVagas
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record MonitorAceitoEvent(
            int alunoId,
            int processoSeletivoId,
            int salaId
    ) {
    }

    // -------------------------------------------------------------------------
    // MS4 — Inscrição em Processo Seletivo (inscricao.*)
    // -------------------------------------------------------------------------

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record InscricaoCriadaEvent(
            long inscricaoId,
            int alunoId,
            String alunoNome,
            int processoSeletivoId,
            int salaId,
            String salaNome,
            String status,
            String dataInscricaoIso
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record InscricaoCanceladaEvent(
            long inscricaoId,
            int alunoId,
            int processoSeletivoId,
            int salaId,
            String canceladoEmIso
    ) {
    }

    // -------------------------------------------------------------------------
    // MS5 — Atividades, Correção Paralela e Ranking (atividade.*, resultado.*)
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
            int salaId,
            int monitorId,
            String dataEnvioIso,
            List<QuestaoPublicaEvent> questoes
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ResultadoCalculadoEvent(
            String respostaId,
            int atividadeId,
            int alunoId,
            boolean correta,
            Integer posicao,
            BigDecimal pontos
    ) {
    }

    // -------------------------------------------------------------------------
    // MS6 — Respostas dos Alunos (resposta.*)
    // -------------------------------------------------------------------------

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ItemRespostaEvent(
            int questaoId,
            String resposta
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RespostaEnviadaEvent(
            String respostaId,
            int atividadeId,
            int alunoId,
            String enviadaEmIso,
            List<ItemRespostaEvent> itens
    ) {
    }

    // -------------------------------------------------------------------------
    // MS8 — Matrícula em Sala (matricula.*)
    // -------------------------------------------------------------------------

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record MatriculaEvent(
            int alunoId,
            int salaId
    ) {
    }
}
