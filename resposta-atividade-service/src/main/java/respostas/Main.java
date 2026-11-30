package respostas;

import java.util.concurrent.CountDownLatch;

public class Main {
    public static void main(String[] args) throws Exception {
        Mensageria mensageria = new Mensageria();
        int porta = Integer.parseInt(System.getenv().getOrDefault("HTTP_PORT", "8086"));
        Api api = new Api(porta);
        CountDownLatch encerramento = new CountDownLatch(1);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            api.close();
            mensageria.close();
            encerramento.countDown();
        }));
        mensageria.iniciar();
        api.iniciar();
        System.out.println("MS6 iniciado na porta " + porta + ". Consumo e publicação ativos.");
        encerramento.await();
    }
}
