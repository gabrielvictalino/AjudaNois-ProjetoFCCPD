package entidades;
import java.util.ArrayList;
import java.util.List;

public class ProcessoSeletivo {
    public int id;
    public Professor professorQueCriouProcesso;
    public List<Aluno> alunosInscritos;
    public List<Monitor> monitoresAceitos;
    public Sala sala;
    public String titulo;
    public int maxVagas;
    public String status;

    public ProcessoSeletivo(int id, Professor professorQueCriouProcesso,Sala sala){
        this.id = id;
        this.professorQueCriouProcesso = professorQueCriouProcesso;
        this.alunosInscritos = new ArrayList<>();
        this.monitoresAceitos = new ArrayList<>();
        this.sala = sala;
        this.status = "ABERTO";
    }

    public ProcessoSeletivo(int id, Professor professorQueCriouProcesso, Sala sala, String titulo, int maxVagas, String status){
        this(id, professorQueCriouProcesso, sala);
        this.titulo = titulo;
        this.maxVagas = maxVagas;
        this.status = status;
    }

    public int getId() {
        return this.id;
    }

    public void setId(int id) {
        this.id = id;
    }

    public Professor getProfessorQueCriouProcesso() {
        return this.professorQueCriouProcesso;
    }

    public void setProfessorQueCriouProcesso(Professor professorQueCriouProcesso) {
        this.professorQueCriouProcesso = professorQueCriouProcesso;
    }

    public List<Aluno> getAlunosInscritos() {
        return this.alunosInscritos;
    }

    public void setAlunosInscritos(List<Aluno> alunosInscritos) {
        this.alunosInscritos = alunosInscritos;
    }

    public List<Monitor> getMonitoresAceitos() {
        return this.monitoresAceitos;
    }

    public void setMonitoresAceitos(List<Monitor> monitoresAceitos) {
        this.monitoresAceitos = monitoresAceitos;
    }

    public Sala getSala() {
        return this.sala;
    }

    public void setSala(Sala sala) {
        this.sala = sala;
    }
}
