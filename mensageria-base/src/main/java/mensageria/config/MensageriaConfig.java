package mensageria.config;

/**
 * Configuração padrão de mensageria (RabbitMQ + Outbox) carregada de variáveis de ambiente,
 * com valores padrão adequados para execução local ou via Docker Compose.
 */
public record MensageriaConfig(
        String rabbitHost,
        int rabbitPort,
        String rabbitUser,
        String rabbitPassword,
        long outboxRetryIntervalMs
) {

    public static MensageriaConfig fromEnv() {
        return new MensageriaConfig(
                envOrDefault("RABBITMQ_HOST", "localhost"),
                Integer.parseInt(envOrDefault("RABBITMQ_PORT", "5672")),
                envOrDefault("RABBITMQ_USER", "admin"),
                envOrDefault("RABBITMQ_PASS", "admin"),
                Long.parseLong(envOrDefault("OUTBOX_RETRY_MS", "5000"))
        );
    }

    public static String envOrDefault(String key, String defaultValue) {
        String value = System.getenv(key);
        return (value == null || value.isBlank()) ? defaultValue : value;
    }
}
