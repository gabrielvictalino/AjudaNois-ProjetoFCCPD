package login;

import java.util.concurrent.CountDownLatch;
import login.database.UsuarioRepository;

public class Main {
    public static void main(String[] args) throws Exception {
        String coordenadorLogin = System.getenv("COORDENADOR_LOGIN");
        String coordenadorSenha = System.getenv("COORDENADOR_SENHA");
        if (coordenadorLogin != null && !coordenadorLogin.isBlank()) {
            int id = Integer.parseInt(System.getenv().getOrDefault("COORDENADOR_ID", "1"));
            new UsuarioRepository().criar("COORDENADOR", id, coordenadorLogin, coordenadorSenha);
        }
        int porta = Integer.parseInt(System.getenv().getOrDefault("HTTP_PORT", "8087"));
        Api api = new Api(porta);
        Mensageria mensageria = new Mensageria();
        CountDownLatch encerramento = new CountDownLatch(1);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            api.close();
            mensageria.close();
            encerramento.countDown();
        }));
        mensageria.iniciar();
        api.iniciar();
        System.out.println("MS7 iniciado na porta " + porta + ". Consumo paralelo de usuários ativo ("
            + mensageria.workers() + " workers).");
        encerramento.await();
    }
}
