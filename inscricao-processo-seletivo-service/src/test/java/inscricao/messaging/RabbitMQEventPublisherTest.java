package inscricao.messaging;

import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.Return;
import com.rabbitmq.client.ReturnCallback;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class RabbitMQEventPublisherTest {

    @Test
    void devePublicarComPublisherConfirmsMandatoryEMessageId() throws Exception {
        AtomicBoolean confirmSelectChamado = new AtomicBoolean(false);
        AtomicBoolean waitForConfirmsChamado = new AtomicBoolean(false);
        AtomicReference<AMQP.BasicProperties> propsPublicadas = new AtomicReference<>();
        AtomicBoolean mandatoryPublicado = new AtomicBoolean(false);

        Channel fakeChannel = criarFakeChannel(
                confirmSelectChamado,
                waitForConfirmsChamado,
                propsPublicadas,
                mandatoryPublicado,
                false
        );
        Connection fakeConnection = criarFakeConnection(fakeChannel);

        try (RabbitMQEventPublisher publisher = new RabbitMQEventPublisher(() -> fakeConnection)) {
            publisher.publicar(
                    "ms4-outbox-10",
                    RabbitMQConfig.EXCHANGE_EVENTOS,
                    RabbitMQConfig.RK_INSCRICAO_CRIADA,
                    "{\"inscricao_id\":10}"
            );
        }

        assertTrue(confirmSelectChamado.get(), "confirmSelect() deve ser ativado");
        assertTrue(waitForConfirmsChamado.get(), "waitForConfirmsOrDie() deve ser aguardado");
        assertTrue(mandatoryPublicado.get(), "publicação deve usar mandatory = true");
        assertNotNull(propsPublicadas.get());
        assertEquals("ms4-outbox-10", propsPublicadas.get().getMessageId());
        assertEquals("application/json", propsPublicadas.get().getContentType());
        assertEquals(2, propsPublicadas.get().getDeliveryMode());
    }

    @Test
    void deveLancarIOExceptionQuandoMensagemMandatoryNaoForRoteavel() {
        Channel fakeChannel = criarFakeChannel(
                new AtomicBoolean(),
                new AtomicBoolean(),
                new AtomicReference<>(),
                new AtomicBoolean(),
                true
        );
        Connection fakeConnection = criarFakeConnection(fakeChannel);

        try (RabbitMQEventPublisher publisher = new RabbitMQEventPublisher(() -> fakeConnection)) {
            IOException ex = assertThrows(
                    IOException.class,
                    () -> publisher.publicar(
                            "ms4-outbox-11",
                            RabbitMQConfig.EXCHANGE_EVENTOS,
                            "evento.sem.fila",
                            "{}"
                    )
            );
            assertTrue(ex.getMessage().contains("evento.sem.fila"));
        }
    }

    private static Channel criarFakeChannel(
            AtomicBoolean confirmSelectChamado,
            AtomicBoolean waitForConfirmsChamado,
            AtomicReference<AMQP.BasicProperties> propsPublicadas,
            AtomicBoolean mandatoryPublicado,
            boolean simularRetornoSemRota
    ) {
        AtomicBoolean aberto = new AtomicBoolean(true);
        AtomicReference<ReturnCallback> returnCallbackRef = new AtomicReference<>();

        return (Channel) Proxy.newProxyInstance(
                Channel.class.getClassLoader(),
                new Class<?>[]{Channel.class},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "confirmSelect" -> {
                            confirmSelectChamado.set(true);
                            return null;
                        }
                        case "addReturnListener" -> {
                            if (args != null && args.length == 1 && args[0] instanceof ReturnCallback cb) {
                                returnCallbackRef.set(cb);
                            }
                            return null;
                        }
                        case "basicPublish" -> {
                            String exchange = (String) args[0];
                            String rk = (String) args[1];
                            boolean mandatory = (Boolean) args[2];
                            AMQP.BasicProperties props = (AMQP.BasicProperties) args[3];
                            byte[] body = (byte[]) args[4];
                            mandatoryPublicado.set(mandatory);
                            propsPublicadas.set(props);
                            if (simularRetornoSemRota && returnCallbackRef.get() != null) {
                                returnCallbackRef.get().handle(new Return(
                                        312,
                                        "NO_ROUTE",
                                        exchange,
                                        rk,
                                        props,
                                        body != null ? body : "{}".getBytes(StandardCharsets.UTF_8)
                                ));
                            }
                            return null;
                        }
                        case "waitForConfirmsOrDie" -> {
                            waitForConfirmsChamado.set(true);
                            return null;
                        }
                        case "isOpen" -> {
                            return aberto.get();
                        }
                        case "close" -> {
                            aberto.set(false);
                            return null;
                        }
                        default -> {
                            return null;
                        }
                    }
                }
        );
    }

    private static Connection criarFakeConnection(Channel channel) {
        AtomicBoolean aberta = new AtomicBoolean(true);
        return (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "createChannel" -> channel;
                    case "isOpen" -> aberta.get();
                    case "close" -> {
                        aberta.set(false);
                        yield null;
                    }
                    default -> null;
                }
        );
    }
}
