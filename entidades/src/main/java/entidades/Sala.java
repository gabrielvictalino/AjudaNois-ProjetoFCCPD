package entidades;
import java.util.ArrayList;
import java.util.List;

public class Sala {
    public int id;
    public String nome;
    public Professor professor;
    public List<Aluno> alunos;
    public List<Monitor> listaDeMonitores;
    public List<Atividade> atividades;

    public Sala(int id, String nome, Professor professor){
        this.id = id;
        this.nome = nome;
        this.professor = professor;
        this.listaDeMonitores = new ArrayList<>();
        this.alunos = new ArrayList<>();
        this.atividades = new ArrayList<>();
    }

    public int getId() {
        return this.id;
    }

    public void setId(int id) {
        this.id = id;
    }

    public String getNome() {
        return this.nome;
    }

    public void setNome(String nome) {
        this.nome = nome;
    }

    public Professor getProfessor() {
        return this.professor;
    }

    public void setProfessor(Professor professor) {
        this.professor = professor;
    }

    public List<Aluno> getAlunos() {
        return this.alunos;
    }

    public void setAlunos(List<Aluno> alunos) {
        this.alunos = alunos;
    }

    public List<Monitor> getListaDeMonitores() {
        return this.listaDeMonitores;
    }

    public void setListaDeMonitores(List<Monitor> listaDeMonitores) {
        this.listaDeMonitores = listaDeMonitores;
    }

    public List<Atividade> getAtividades() {
        return this.atividades;
    }

    public void setAtividades(List<Atividade> atividades) {
        this.atividades = atividades;
    }
}
