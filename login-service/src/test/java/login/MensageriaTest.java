package login;

import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.Envelope;
import com.rabbitmq.client.GetResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import mensageria.ConexaoRabbitMQ;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MensageriaTest {
    private final Eventos eventos = mock(Eventos.class);
    private final Connection conexao = mock(Connection.class);
    private final Channel canal = mock(Channel.class);
    private final ScheduledExecutorService executor = mock(ScheduledExecutorService.class);
    private MockedStatic<ConexaoRabbitMQ> rabbitmq;
    private Mensageria mensageria;
    private Runnable receber;

    @BeforeEach
    void preparar() throws Exception {
        rabbitmq = mockStatic(ConexaoRabbitMQ.class);
        rabbitmq.when(ConexaoRabbitMQ::conectar).thenReturn(conexao);
        when(conexao.createChannel()).thenReturn(canal);
        when(conexao.isOpen()).thenReturn(true);
        when(canal.isOpen()).thenReturn(true);
        when(executor.awaitTermination(anyLong(), any(TimeUnit.class))).thenReturn(true);
        doAnswer(chamada -> {
            receber = chamada.getArgument(0);
            return null;
        }).when(executor).scheduleWithFixedDelay(any(Runnable.class), anyLong(), anyLong(), any(TimeUnit.class));
        mensageria = new Mensageria(eventos, executor);
        mensageria.iniciar();
        GetResponse entrega = new GetResponse(new Envelope(1, false, "ajudanois.eventos", "aluno.criado"),
            new AMQP.BasicProperties.Builder().messageId("evento-1").build(),
            "{}".getBytes(StandardCharsets.UTF_8), 0);
        when(canal.basicGet(Mensageria.FILA, false)).thenReturn(entrega).thenReturn(null);
    }

    @AfterEach
    void fechar() {
        mensageria.close();
        rabbitmq.close();
    }

    @Test
    void enviaAckSomenteDepoisDeAplicarEvento() throws Exception {
        receber.run();

        var ordem = inOrder(eventos, canal);
        ordem.verify(eventos).processar("evento-1", "aluno.criado", "{}");
        ordem.verify(canal).basicAck(1, false);
    }

    @Test
    void reenfileiraFalhaTemporariaSemConfirmarEntrega() throws Exception {
        doThrow(new SQLException("Banco indisponível")).when(eventos).processar(anyString(), anyString(), anyString());

        receber.run();

        verify(canal).basicNack(1, false, true);
        verify(canal, never()).basicAck(anyLong(), anyBoolean());
        verify(canal, times(1)).basicGet(Mensageria.FILA, false);
    }

    @Test
    void rejeitaEventoInvalidoSemRepetirIndefinidamente() throws Exception {
        doThrow(new IllegalArgumentException("Dados inválidos")).when(eventos).processar(anyString(), anyString(), anyString());

        receber.run();

        verify(canal).basicReject(1, false);
        verify(canal, never()).basicAck(anyLong(), anyBoolean());
    }

    @Test
    void reconectaNoProximoCicloDepoisDeFalhaDoBroker() throws Exception {
        rabbitmq.when(ConexaoRabbitMQ::conectar).thenThrow(new IOException("Broker indisponível")).thenReturn(conexao);

        receber.run();
        verifyNoInteractions(eventos);
        receber.run();

        verify(eventos).processar("evento-1", "aluno.criado", "{}");
        verify(canal).basicAck(1, false);
    }
}
