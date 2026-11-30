// Referência para a biblioteca existente mensageria, caso ainda use a versão antiga.
// Copiar para mensageria/src/main/java/mensageria/Publicador.java após revisar usos antigos.
package mensageria;

import com.rabbitmq.client.Channel;
import com.rabbitmq.client.AMQP;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

public class Publicador {
    private final Channel canal;
    private final AtomicBoolean mensagemRetornada=new AtomicBoolean(false);
    public Publicador(Channel canal) throws IOException {
        this.canal=canal;
        canal.confirmSelect();
        canal.addReturnListener(retorno -> mensagemRetornada.set(true));
    }
    // Canal exclusivo, apenas uma publicação pendente de confirmação por vez.
    // Se ocorrer erro/timeout, fechar o canal antes de tentar novamente.
    public void publicar(String id,String exchange,String routingKey,String payload)
        throws IOException,InterruptedException,TimeoutException {
        mensagemRetornada.set(false);
        var propriedades=new AMQP.BasicProperties.Builder().messageId(id)
            .contentType("application/json").deliveryMode(2).build();
        canal.basicPublish(exchange,routingKey,true,propriedades,payload.getBytes(StandardCharsets.UTF_8));
        canal.waitForConfirmsOrDie(5000);
        if(mensagemRetornada.get())throw new IOException("Nenhuma fila recebeu: "+routingKey);
    }
}
