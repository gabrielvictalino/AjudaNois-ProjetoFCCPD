package mensageria.rabbitmq;

import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Return;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class RabbitMQEventPublisherTest {

    @Test
    void deveFalharQuandoBrokerRetornaMensagemNaoRoteavel() {
        Return retorno = new Return(
                312,
                "NO_ROUTE",
                TopologiaRabbitMQ.EXCHANGE_EVENTOS,
                TopologiaRabbitMQ.RK_MATRICULA_CRIADA,
                new AMQP.BasicProperties.Builder().build(),
                "{}".getBytes(StandardCharsets.UTF_8)
        );

        IOException ex = assertThrows(
                IOException.class,
                () -> RabbitMQEventPublisher.validarRetornoRoteamento(
                        retorno,
                        TopologiaRabbitMQ.EXCHANGE_EVENTOS,
                        TopologiaRabbitMQ.RK_MATRICULA_CRIADA
                )
        );

        assertTrue(ex.getMessage().contains("312"));
        assertTrue(ex.getMessage().contains("NO_ROUTE"));
    }

    @Test
    void devePassarQuandoNaoHaRetornoDeErro() {
        assertDoesNotThrow(() -> RabbitMQEventPublisher.validarRetornoRoteamento(
                null,
                TopologiaRabbitMQ.EXCHANGE_EVENTOS,
                TopologiaRabbitMQ.RK_MATRICULA_CRIADA
        ));
    }
}
