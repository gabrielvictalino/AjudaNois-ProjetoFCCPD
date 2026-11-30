package inscricao.config;

/**
 * Configuração do Microsserviço 4 carregada a partir de variáveis de ambiente
 * com valores padrão adequados para execução local ou via Docker Compose.
 */
public record AppConfig(
        String dbUrl,
        String dbUser,
        String dbPassword,
        String rabbitHost,
        int rabbitPort,
        String rabbitUser,
        String rabbitPassword,
        long outboxRetryIntervalMs,
        long consumerPollIntervalMs,
        Integer alunoIdSessao
) {

    public AppConfig(
            String dbUrl,
            String dbUser,
            String dbPassword,
            String rabbitHost,
            int rabbitPort,
            String rabbitUser,
            String rabbitPassword,
            long outboxRetryIntervalMs
    ) {
        this(dbUrl, dbUser, dbPassword, rabbitHost, rabbitPort, rabbitUser, rabbitPassword,
                outboxRetryIntervalMs, 1_000L, null);
    }

    public static AppConfig fromEnv() {
        Integer alunoId = null;
        String alunoIdRaw = System.getenv("ALUNO_ID");
        if (alunoIdRaw != null && !alunoIdRaw.isBlank()) {
            try {
                int parsed = Integer.parseInt(alunoIdRaw.trim());
                if (parsed > 0) {
                    alunoId = parsed;
                }
            } catch (NumberFormatException ignored) {
            }
        }
        String rabbitPassword = envOrNull("RABBITMQ_PASSWORD");
        if (rabbitPassword == null) {
            rabbitPassword = envOrDefault("RABBITMQ_PASS", "admin");
        }
        return new AppConfig(
                envOrDefault("DB_URL", "jdbc:mysql://localhost:3314/inscricao_ps_db?useSSL=false&allowPublicKeyRetrieval=true"),
                envOrDefault("DB_USER", "inscricao"),
                envOrDefault("DB_PASSWORD", "senha"),
                envOrDefault("RABBITMQ_HOST", "rabbitmq"),
                Integer.parseInt(envOrDefault("RABBITMQ_PORT", "5672")),
                envOrDefault("RABBITMQ_USER", "admin"),
                rabbitPassword,
                Long.parseLong(envOrDefault("OUTBOX_RETRY_MS", "2000")),
                Long.parseLong(envOrDefault("CONSUMER_POLL_MS", "1000")),
                alunoId
        );
    }

    private static String envOrNull(String key) {
        String value = System.getenv(key);
        return (value == null || value.isBlank()) ? null : value;
    }

    private static String envOrDefault(String key, String defaultValue) {
        String value = envOrNull(key);
        return value == null ? defaultValue : value;
    }
}
