package mensageria;

import com.rabbitmq.client.Channel;
import com.rabbitmq.client.AMQP;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

public class Publicador {

    private final Channel canal;

    private final AtomicBoolean mensagemRetornada = new AtomicBoolean(false);

    public Publicador(Channel canal) throws IOException {

        this.canal = canal;

        // Ativar Publisher Confirms
        canal.confirmSelect();

        // Identificar mensagens que não chegaram a nenhuma fila
        canal.addReturnListener(retorno -> {

            mensagemRetornada.set(true);

        });
    }

    public void publicar(
        String id,
        String exchange,
        String routingKey,
        String payload

    ) throws IOException, InterruptedException, TimeoutException {

        mensagemRetornada.set(false);

        AMQP.BasicProperties propriedades =
            new AMQP.BasicProperties.Builder()
                .messageId(id)
                .contentType("application/json")
                .deliveryMode(2)
                .build();

        canal.basicPublish(
            exchange,
            routingKey,
            true,
            propriedades,
            payload.getBytes(StandardCharsets.UTF_8)
        );

        // Aguardar confirmação do RabbitMQ
        canal.waitForConfirmsOrDie(5000);

        // Verificar se a mensagem foi roteada
        if (mensagemRetornada.get()) {

            throw new IOException(
                "Nenhuma fila recebeu a mensagem: " + routingKey
            );
        }
    }
}