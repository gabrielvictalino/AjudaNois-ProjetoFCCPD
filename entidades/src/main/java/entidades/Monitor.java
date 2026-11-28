package entidades;
import java.util.ArrayList;
import java.util.List;

public class Monitor extends Aluno{
    public List<Sala> salasDoMonitor;

    public Monitor(Aluno aluno,String login, String senha,Sala sala){
        super(aluno);
        this.salasDoMonitor = new ArrayList<>();
        salasDoMonitor.add(sala);
    }

    public List<Sala> getSalasDoMonitor() {
        return this.salasDoMonitor;
    }

    public void setSalasDoMonitor(List<Sala> salasDoMonitor) {
        this.salasDoMonitor = salasDoMonitor;
    }
}
