package mensageria;

import com.rabbitmq.client.Connection;
import com.rabbitmq.client.ConnectionFactory;
import mensageria.config.MensageriaConfig;

import java.io.IOException;
import java.util.Objects;
import java.util.concurrent.TimeoutException;

/**
 * Fábrica de conexões com o RabbitMQ da biblioteca compartilhada {@code atividade:mensageria:1.0}.
 *
 * <p>Permite criar conexões isoladas por fluxo (recepção e publicação) utilizando
 * as variáveis de ambiente padrão ({@code RABBITMQ_HOST}, {@code RABBITMQ_PORT},
 * {@code RABBITMQ_USER}, {@code RABBITMQ_PASS}) ou uma {@link MensageriaConfig} explícita.
 */
public class ConexaoRabbitMQ {

    private final MensageriaConfig config;
    private final ConnectionFactory factory;

    public ConexaoRabbitMQ() {
        this(MensageriaConfig.fromEnv());
    }

    public ConexaoRabbitMQ(MensageriaConfig config) {
        this.config = Objects.requireNonNull(config, "config é obrigatória");
        this.factory = criarFactory(config);
    }

    public ConexaoRabbitMQ(String host, int port, String user, String password) {
        this(new MensageriaConfig(host, port, user, password, 2_000L));
    }

    public Connection criarConexao() throws IOException, TimeoutException {
        return factory.newConnection();
    }

    public Connection criarConexao(String clientProvidedName) throws IOException, TimeoutException {
        if (clientProvidedName == null || clientProvidedName.isBlank()) {
            return factory.newConnection();
        }
        return factory.newConnection(clientProvidedName);
    }

    public MensageriaConfig getConfig() {
        return config;
    }

    public static Connection conectar() throws IOException, TimeoutException {
        return new ConexaoRabbitMQ().criarConexao();
    }

    public static Connection conectar(String clientProvidedName) throws IOException, TimeoutException {
        return new ConexaoRabbitMQ().criarConexao(clientProvidedName);
    }

    public static ConnectionFactory criarFactory(MensageriaConfig config) {
        ConnectionFactory factory = new ConnectionFactory();
        factory.setHost(config.rabbitHost());
        factory.setPort(config.rabbitPort());
        factory.setUsername(config.rabbitUser());
        factory.setPassword(config.rabbitPassword());
        factory.setAutomaticRecoveryEnabled(true);
        factory.setNetworkRecoveryInterval(3_000);
        factory.setConnectionTimeout(5_000);
        return factory;
    }
}
