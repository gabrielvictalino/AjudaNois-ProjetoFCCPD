package mensageria;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Return;
import mensageria.rabbitmq.DadosInvalidosException;
import mensageria.rabbitmq.FalhaTransitoriaException;
import mensageria.rabbitmq.TopologiaRabbitMQ;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class PublicadorConsumidorTest {

    @Test
    void deveConstruirPropriedadesPersistentesJsonComMessageId() {
        AMQP.BasicProperties props = Publicador.construirPropriedades("ms4-outbox-42");
        assertEquals("ms4-outbox-42", props.getMessageId());
        assertEquals("application/json", props.getContentType());
        assertEquals("UTF-8", props.getContentEncoding());
        assertEquals(2, props.getDeliveryMode());
    }

    @Test
    void deveRejeitarRetornoSemRotaNoPublicador() {
        Return retorno = new Return(
                312,
                "NO_ROUTE",
                TopologiaRabbitMQ.EXCHANGE_EVENTOS,
                TopologiaRabbitMQ.RK_INSCRICAO_CRIADA,
                Publicador.construirPropriedades("ms4-outbox-1"),
                "{}".getBytes(StandardCharsets.UTF_8)
        );
        IOException ex = assertThrows(
                IOException.class,
                () -> Publicador.validarRetornoRoteamento(
                        retorno,
                        TopologiaRabbitMQ.EXCHANGE_EVENTOS,
                        TopologiaRabbitMQ.RK_INSCRICAO_CRIADA
                )
        );
        assertTrue(ex.getMessage().contains("NO_ROUTE"));
    }

    @Test
    void deveDistinguirPayloadInvalidoDeFalhaTemporariaNoConsumidor() {
        ObjectMapper mapper = new ObjectMapper();
        Exception jsonInvalido = assertThrows(Exception.class, () -> mapper.readTree("{invalido"));

        assertFalse(Consumidor.deveReenfileirar(jsonInvalido));
        assertFalse(Consumidor.deveReenfileirar(new IllegalArgumentException("campo ausente")));
        assertFalse(Consumidor.deveReenfileirar(new DadosInvalidosException("payload invalido")));

        assertTrue(Consumidor.deveReenfileirar(new SQLException("conexao perdida")));
        assertTrue(Consumidor.deveReenfileirar(new FalhaTransitoriaException("sala ainda nao sincronizada")));
    }

    @Test
    void deveValidarTopologiaCentralizadaEmDefinitionsJson() throws Exception {
        Path definitionsPath = Path.of("..", "rabbitmq", "definitions.json");
        if (!Files.exists(definitionsPath)) {
            definitionsPath = Path.of("rabbitmq", "definitions.json");
        }
        assertTrue(Files.exists(definitionsPath), "rabbitmq/definitions.json deve existir");

        ObjectMapper mapper = new ObjectMapper();
        JsonNode root = mapper.readTree(Files.readString(definitionsPath));

        Set<String> exchanges = new HashSet<>();
        root.path("exchanges").forEach(n -> exchanges.add(n.path("name").asText()));
        assertTrue(exchanges.contains("ajudanois.eventos"));
        assertTrue(exchanges.contains("ajudanois.dlx"));

        Set<String> queues = new HashSet<>();
        root.path("queues").forEach(n -> queues.add(n.path("name").asText()));
        assertTrue(queues.contains("monitor.eventos"));
        assertTrue(queues.contains("monitor.eventos.erros"));
        assertTrue(queues.contains("aluno.respostas.eventos"));
        assertTrue(queues.contains("aluno.respostas.eventos.erros"));
        assertTrue(queues.contains("inscricao.eventos"));
        assertTrue(queues.contains("inscricao.eventos.erros"));
        assertTrue(queues.contains("processo_seletivo.eventos"));
        assertTrue(queues.contains("processo_seletivo.eventos.erros"));
    }
}
