package mensageria.rabbitmq;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.AMQP;
import mensageria.config.MensageriaConfig;
import mensageria.rabbitmq.RabbitMQEventConsumer.AcaoFalha;
import mensageria.rabbitmq.TopologiaRabbitMQ.FilaBinding;
import org.junit.jupiter.api.Test;

import java.sql.SQLException;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class RabbitMQEventConsumerTest {

    private final MensageriaConfig dummyConfig = new MensageriaConfig("localhost", 5672, "admin", "admin", 5_000);

    @Test
    void deveIsolarTopologiaDeRetryEDlqPorMicrosservico() {
        assertEquals("ajudanois.eventos", TopologiaRabbitMQ.EXCHANGE_EVENTOS);
        assertEquals("ms5.eventos.erros", TopologiaRabbitMQ.dlqQueue("MS5"));
        assertEquals("ms5.retry", TopologiaRabbitMQ.retryExchange("ms5"));
        assertEquals("ms5.retry.return", TopologiaRabbitMQ.retryReturnExchange("ms5"));
        assertEquals("ms5.sync.retry", TopologiaRabbitMQ.retryQueue("ms5"));
        assertEquals("x-ms5-retry-count", TopologiaRabbitMQ.retryHeader("ms5"));

        assertNotEquals(TopologiaRabbitMQ.retryExchange("ms4"), TopologiaRabbitMQ.retryExchange("ms5"));
    }

    @Test
    void deveClassificarErrosPermanentesParaDlqETransitoriosParaRetry() {
        ObjectMapper mapper = new ObjectMapper();
        Exception jsonErr = assertThrows(Exception.class, () -> mapper.readTree("{quebrado"));

        assertEquals(AcaoFalha.ENVIAR_PARA_DLQ, RabbitMQEventConsumer.classificarFalha(jsonErr, 0, 3));
        assertEquals(AcaoFalha.ENVIAR_PARA_DLQ,
                RabbitMQEventConsumer.classificarFalha(new DadosInvalidosException("id <= 0"), 0, 3));
        assertEquals(AcaoFalha.ENVIAR_PARA_DLQ,
                RabbitMQEventConsumer.classificarFalha(new IllegalArgumentException("rk invalida"), 0, 3));

        assertEquals(AcaoFalha.AGENDAR_RETRY,
                RabbitMQEventConsumer.classificarFalha(new FalhaTransitoriaException("sala ainda nao chegou"), 0, 3));
        assertEquals(AcaoFalha.AGENDAR_RETRY,
                RabbitMQEventConsumer.classificarFalha(new SQLException("deadlock"), 2, 3));
        assertEquals(AcaoFalha.ENVIAR_PARA_DLQ,
                RabbitMQEventConsumer.classificarFalha(new SQLException("deadlock"), 3, 3));
    }

    @Test
    void deveIncrementarHeaderDeTentativasPreservandoPropriedadesOriginais() {
        try (RabbitMQEventConsumer consumer = new RabbitMQEventConsumer(
                "ms6",
                dummyConfig,
                List.of(new FilaBinding("ms6.alunos.sync", TopologiaRabbitMQ.BINDING_ALUNO)),
                (rk, payload) -> {}
        )) {
            AMQP.BasicProperties originais = new AMQP.BasicProperties.Builder()
                    .contentType("application/json")
                    .headers(Map.of("origem", "ms1"))
                    .build();

            assertEquals(0, consumer.extrairTentativasRetry(originais));

            AMQP.BasicProperties retryProps = consumer.construirPropriedadesRetry(originais, 1);
            assertEquals(2, retryProps.getDeliveryMode());
            assertEquals("application/json", retryProps.getContentType());
            assertEquals("ms1", retryProps.getHeaders().get("origem"));
            assertEquals(1, consumer.extrairTentativasRetry(retryProps));
        }
    }
}
