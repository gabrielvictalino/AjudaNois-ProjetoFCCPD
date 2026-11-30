package entidades;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
public class Atividade {

    public int id;
    public LocalDateTime dataEnvio;
    public List<Questao> questoes;
    public Aluno aluno;
    public Correcao correcao;

    public Atividade(Aluno aluno, int id, LocalDateTime dataEnvio, Correcao correcao) {
        this.aluno = aluno;
        this.id = id;
        this.correcao = correcao;
        this.dataEnvio = dataEnvio;
        this.correcao = correcao;
        this.questoes = new ArrayList<>();
    }

    public int getId() {
        return this.id;
    }

    public void setId(int id) {
        this.id = id;
    }

    public LocalDateTime getDataEnvio() {
        return this.dataEnvio;
    }

    public void setDataEnvio(LocalDateTime dataEnvio) {
        this.dataEnvio = dataEnvio;
    }

    public List<Questao> getQuestoes() {
        return this.questoes;
    }

    public void setQuestoes(List<Questao> questoes) {
        this.questoes = questoes;
    }

    public Aluno getAluno() {
        return this.aluno;
    }

    public void setAluno(Aluno aluno) {
        this.aluno = aluno;
    }

    public Correcao getCorrecao() {
        return this.correcao;
    }

    public void setCorrecao(Correcao correcao) {
        this.correcao = correcao;
    }
}
