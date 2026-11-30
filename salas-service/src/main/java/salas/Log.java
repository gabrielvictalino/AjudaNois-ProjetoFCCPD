package salas;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

/** Log simples com hora e origem; é o que aparece em `docker compose logs salas` na demonstração. */
public final class Log {
    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm:ss.SSS");

    private Log() {
    }

    public static void info(String origem, String mensagem) {
        System.out.println(LocalTime.now().format(HORA) + " [salas/" + origem + "] " + mensagem);
    }

    public static void erro(String origem, String mensagem) {
        System.err.println(LocalTime.now().format(HORA) + " [salas/" + origem + "] " + mensagem);
    }
}
