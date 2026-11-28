package atividade;

import com.rabbitmq.client.Channel;
import java.nio.charset.StandardCharsets;
import java.util.function.BiConsumer;
import java.io.IOException;

public class Consumidor {

    private final Channel canal;

    public Consumidor(Channel canal) {
        this.canal = canal;
    }

    public void consumir(
        String fila,
        BiConsumer<String, String> processar
    ) throws IOException {

        canal.basicConsume(
            fila,
            false,
            (tag, delivery) -> {

                String mensagem = new String(
                    delivery.getBody(),
                    StandardCharsets.UTF_8
                );

                String evento = delivery
                    .getEnvelope()
                    .getRoutingKey();

                long deliveryTag = delivery
                    .getEnvelope()
                    .getDeliveryTag();

                try {

                    processar.accept(evento, mensagem);

                } catch (Exception e) {

                    e.printStackTrace();

                    canal.basicNack(deliveryTag, false, false);
                    return;
                }

                canal.basicAck(deliveryTag, false);
            },
            tag -> {}
        );
    }
}