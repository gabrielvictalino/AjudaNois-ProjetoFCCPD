package respostas;

import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.Envelope;
import com.rabbitmq.client.GetResponse;
import com.rabbitmq.client.Return;
import com.rabbitmq.client.ReturnCallback;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import mensageria.ConexaoRabbitMQ;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import respostas.database.EventoRepository;
import respostas.database.OutboxRepository;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MensageriaTest {
    private final EventoRepository eventos = mock(EventoRepository.class);
    private final OutboxRepository outbox = mock(OutboxRepository.class);
    private final Connection conexao = mock(Connection.class);
    private final Channel canal = mock(Channel.class);
    private final ScheduledExecutorService recepcao = mock(ScheduledExecutorService.class);
    private final ScheduledExecutorService publicacao = mock(ScheduledExecutorService.class);
    private MockedStatic<ConexaoRabbitMQ> rabbitmq;
    private Mensageria mensageria;
    private Runnable receber;
    private Runnable publicar;

    @BeforeEach
    void preparar() throws Exception {
        rabbitmq = mockStatic(ConexaoRabbitMQ.class);
        rabbitmq.when(ConexaoRabbitMQ::conectar).thenReturn(conexao);
        when(conexao.createChannel()).thenReturn(canal);
        when(conexao.isOpen()).thenReturn(true);
        when(canal.isOpen()).thenReturn(true);
        when(recepcao.awaitTermination(anyLong(), any(TimeUnit.class))).thenReturn(true);
        when(publicacao.awaitTermination(anyLong(), any(TimeUnit.class))).thenReturn(true);
        doAnswer(chamada -> {
            receber = chamada.getArgument(0);
            return null;
        }).when(recepcao).scheduleWithFixedDelay(any(Runnable.class), anyLong(), anyLong(), any(TimeUnit.class));
        doAnswer(chamada -> {
            publicar = chamada.getArgument(0);
            return null;
        }).when(publicacao).scheduleWithFixedDelay(any(Runnable.class), anyLong(), anyLong(), any(TimeUnit.class));
        mensageria = new Mensageria(eventos, outbox, recepcao, publicacao);
        mensageria.iniciar();
    }

    @AfterEach
    void fechar() {
        mensageria.close();
        rabbitmq.close();
    }

    @Test
    void confirmaEntregaSomenteDepoisDePersistirOEvento() throws Exception {
        when(canal.basicGet(Mensageria.FILA, false)).thenReturn(entrega()).thenReturn(null);

        receber.run();

        var ordem = inOrder(eventos, canal);
        ordem.verify(eventos).processar("evento-1", "aluno.criado", "{}");
        ordem.verify(canal).basicAck(1, false);
        verify(canal, never()).basicNack(anyLong(), anyBoolean(), anyBoolean());
    }

    @Test
    void rejeitaEventoInvalidoSemReenfileirar() throws Exception {
        when(canal.basicGet(Mensageria.FILA, false)).thenReturn(entrega()).thenReturn(null);
        doThrow(new IllegalArgumentException("ID inválido")).when(eventos).processar(anyString(), anyString(), anyString());

        receber.run();

        verify(canal).basicReject(1, false);
        verify(canal, never()).basicAck(anyLong(), anyBoolean());
        verify(canal, never()).basicNack(anyLong(), anyBoolean(), anyBoolean());
    }

    @Test
    void reenfileiraFalhaTemporariaESuspendeLoteAteOProximoCiclo() throws Exception {
        when(canal.basicGet(Mensageria.FILA, false)).thenReturn(entrega());
        doThrow(new SQLException("Banco indisponível")).when(eventos).processar(anyString(), anyString(), anyString());

        receber.run();

        verify(canal).basicNack(1, false, true);
        verify(canal, times(1)).basicGet(Mensageria.FILA, false);
        verify(canal, never()).basicAck(anyLong(), anyBoolean());
        verify(canal, never()).basicReject(anyLong(), anyBoolean());
    }

    @Test
    void recuperaConexaoDeConsumoNoProximoCiclo() throws Exception {
        rabbitmq.when(ConexaoRabbitMQ::conectar).thenThrow(new IOException("Broker indisponível")).thenReturn(conexao);
        when(canal.basicGet(Mensageria.FILA, false)).thenReturn(entrega()).thenReturn(null);

        receber.run();
        verifyNoInteractions(eventos);
        receber.run();

        verify(eventos).processar("evento-1", "aluno.criado", "{}");
        verify(canal).basicAck(1, false);
    }

    @Test
    void publicaJsonPersistenteComIdEstavelEConfirmaAntesDeMarcarPublicado() throws Exception {
        OutboxRepository.Evento evento = evento(1, "uuid-1");
        when(outbox.listarPendentes()).thenReturn(List.of(evento));

        publicar.run();

        ArgumentCaptor<AMQP.BasicProperties> propriedades = ArgumentCaptor.forClass(AMQP.BasicProperties.class);
        ArgumentCaptor<byte[]> corpo = ArgumentCaptor.forClass(byte[].class);
        var ordem = inOrder(canal, outbox);
        ordem.verify(canal).basicPublish(eq("ajudanois.eventos"), eq("resposta.enviada"), eq(true),
            propriedades.capture(), corpo.capture());
        ordem.verify(canal).waitForConfirmsOrDie(5000);
        ordem.verify(outbox).marcarPublicado(1);
        assertEquals("ms6-resposta-uuid-1", propriedades.getValue().getMessageId());
        assertEquals("application/json", propriedades.getValue().getContentType());
        assertEquals(2, propriedades.getValue().getDeliveryMode());
        assertEquals(evento.payload(), new String(corpo.getValue(), StandardCharsets.UTF_8));
        verify(outbox, never()).registrarFalha(anyLong(), anyString());
    }

    @Test
    void preservaEventoPendenteEInterrompeLoteSeAConfirmacaoFalhar() throws Exception {
        when(outbox.listarPendentes()).thenReturn(List.of(evento(1, "uuid-1"), evento(2, "uuid-2")));
        doThrow(new IOException("Confirmação não recebida")).when(canal).waitForConfirmsOrDie(5000);

        publicar.run();

        verify(outbox).registrarFalha(1, "Confirmação não recebida");
        verify(outbox, never()).marcarPublicado(anyLong());
        verify(canal, times(1)).basicPublish(anyString(), anyString(), eq(true), any(), any(byte[].class));
    }

    @Test
    void naoMarcaComoPublicadoQuandoOBrokerRetornaMensagemSemRota() throws Exception {
        when(outbox.listarPendentes()).thenReturn(List.of(evento(1, "uuid-1")));
        AtomicReference<ReturnCallback> retorno = new AtomicReference<>();
        doAnswer(chamada -> {
            retorno.set(chamada.getArgument(0));
            return null;
        }).when(canal).addReturnListener(any(ReturnCallback.class));
        doAnswer(chamada -> {
            retorno.get().handle(new Return(312, "NO_ROUTE", "ajudanois.eventos", "resposta.enviada",
                chamada.getArgument(3), chamada.getArgument(4)));
            return null;
        }).when(canal).basicPublish(anyString(), anyString(), eq(true), any(), any(byte[].class));

        publicar.run();

        verify(outbox).registrarFalha(eq(1L), contains("Nenhuma fila recebeu"));
        verify(outbox, never()).marcarPublicado(anyLong());
    }

    @Test
    void repetePublicacaoComMesmoMessageIdDepoisDeFalha() throws Exception {
        when(outbox.listarPendentes()).thenReturn(List.of(evento(1, "uuid-1")));
        doThrow(new IOException("Falha temporária")).doNothing().when(canal).waitForConfirmsOrDie(5000);

        publicar.run();
        publicar.run();

        ArgumentCaptor<AMQP.BasicProperties> propriedades = ArgumentCaptor.forClass(AMQP.BasicProperties.class);
        verify(canal, times(2)).basicPublish(anyString(), anyString(), eq(true), propriedades.capture(), any(byte[].class));
        assertEquals(List.of("ms6-resposta-uuid-1", "ms6-resposta-uuid-1"),
            propriedades.getAllValues().stream().map(AMQP.BasicProperties::getMessageId).toList());
        verify(outbox).marcarPublicado(1);
        verify(outbox).registrarFalha(1, "Falha temporária");
    }

    private GetResponse entrega() {
        return new GetResponse(new Envelope(1, false, "ajudanois.eventos", "aluno.criado"),
            new AMQP.BasicProperties.Builder().messageId("evento-1").build(),
            "{}".getBytes(StandardCharsets.UTF_8), 0);
    }

    private OutboxRepository.Evento evento(long id, String resposta) {
        return new OutboxRepository.Evento(id, "ajudanois.eventos", "resposta.enviada",
            "{\"resposta_id\":\"" + resposta + "\",\"respostas\":{\"7\":\"Uma ação\"}}");
    }
}
