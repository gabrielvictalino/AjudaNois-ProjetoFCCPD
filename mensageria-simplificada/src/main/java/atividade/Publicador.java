import com.rabbitmq.client.Channel;
import com.rabbitmq.client.MessageProperties;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;

public class Publicador {

    private final Channel canal;
    private final ObjectMapper mapper;

    public Publicador(Channel canal) {
        this.canal = canal;
        this.mapper = new ObjectMapper();
    }

    public void publicar(
        String exchange,
        String evento,
        Object dados
    ) throws IOException {

        byte[] mensagem = mapper.writeValueAsBytes(dados);

        canal.basicPublish(
            exchange,
            evento,
            MessageProperties.PERSISTENT_BASIC,
            mensagem
        );
    }
}