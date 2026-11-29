package processoseletivo;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

/** Log simples com hora e origem; é o que aparece em `docker compose logs processo-seletivo` na demonstração. */
public final class Log {
    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm:ss.SSS");

    private Log() {
    }

    public static void info(String origem, String mensagem) {
        System.out.println(LocalTime.now().format(HORA) + " [processo-seletivo/" + origem + "] " + mensagem);
    }

    public static void erro(String origem, String mensagem) {
        System.err.println(LocalTime.now().format(HORA) + " [processo-seletivo/" + origem + "] " + mensagem);
    }
}
