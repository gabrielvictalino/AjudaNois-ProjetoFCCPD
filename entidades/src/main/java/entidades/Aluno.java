package entidades;
import java.util.ArrayList;
import java.util.List;

public class Aluno {
    public int id;
    public String nome;
    public List<Sala> salas;
    public String login;
    public String senha;

    public Aluno(int id, String nome, String login,String senha){
        this.id = id;
        this.nome = nome;
        this.login = login;
        this.senha = senha;
        this.salas = new ArrayList<>();
    }
    public Aluno(Aluno aluno){
        this.id = aluno.id;
        this.nome = aluno.nome;
        this.login = aluno.login;
        this.senha = aluno.senha;
        this.salas = new ArrayList<>(aluno.salas);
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

    public List<Sala> getSalas() {
        return this.salas;
    }

    public void setSalas(List<Sala> salas) {
        this.salas = salas;
    }

    public String getLogin() {
        return this.login;
    }

    public void setLogin(String login) {
        this.login = login;
    }

    public String getSenha() {
        return this.senha;
    }

    public void setSenha(String senha) {
        this.senha = senha;
    }
}
