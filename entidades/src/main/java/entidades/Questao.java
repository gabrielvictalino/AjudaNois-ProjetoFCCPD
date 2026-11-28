package entidades;

public class Questao {
    public int id;
    public String enunciado;
    public String resposta;
    public double pontuacao;
    
    public Questao(int id, String enunciado, String resposta){
       this.id = id;
       this.enunciado = enunciado;
       this.resposta =resposta; 
    }

    public int getId() {
        return this.id;
    }

    public void setId(int id) {
        this.id = id;
    }

    public String getEnunciado() {
        return this.enunciado;
    }

    public void setEnunciado(String enunciado) {
        this.enunciado = enunciado;
    }

    public String getResposta() {
        return this.resposta;
    }

    public void setResposta(String resposta) {
        this.resposta = resposta;
    }

    public double getPontuacao() {
        return this.pontuacao;
    }

    public void setPontuacao(double pontuacao) {
        this.pontuacao = pontuacao;
    }
}
