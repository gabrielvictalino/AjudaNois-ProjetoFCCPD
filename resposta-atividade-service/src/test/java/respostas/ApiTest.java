package respostas;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import respostas.database.AtividadeRepository;
import respostas.database.AtividadeRepository.Atividade;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ApiTest {
    private final AtividadeRepository atividades = mock(AtividadeRepository.class);
    private Api api;
    private HttpHandler handler;

    @BeforeEach
    void preparar() {
        HttpServer servidor = mock(HttpServer.class);
        api = new Api(servidor, atividades);
        ArgumentCaptor<HttpHandler> registro = ArgumentCaptor.forClass(HttpHandler.class);
        verify(servidor).createContext(eq("/"), registro.capture());
        handler = registro.getValue();
    }

    @AfterEach
    void fechar() {
        api.close();
    }

    @Test
    void aceitaEntregaComoPendenteSemEsperarResultadoDoMonitor() throws Exception {
        when(atividades.buscarAtividade(11, 1)).thenReturn(new Atividade(1, null, null, null, null));
        when(atividades.buscarSala(1)).thenReturn(4);
        when(atividades.enviar(11, 4, 1, Map.of("7", "Uma resposta"))).thenReturn("uuid-gerado");

        Resposta resposta = chamar("POST", "/alunos/11/atividades/1/respostas",
            "{\"respostas\":{\"7\":\"Uma resposta\"}}");

        assertEquals(202, resposta.status());
        assertEquals("uuid-gerado", resposta.corpo().get("resposta_id").asText());
        assertEquals("PENDENTE", resposta.corpo().get("status_envio").asText());
        verify(atividades).enviar(11, 4, 1, Map.of("7", "Uma resposta"));
        verify(atividades, never()).statusEnvio(anyInt(), anyString());
    }

    @Test
    void informaIndisponibilidadeQuandoNaoConseguePersistirEntrega() throws Exception {
        when(atividades.buscarAtividade(11, 1)).thenReturn(new Atividade(1, null, null, null, null));
        when(atividades.buscarSala(1)).thenReturn(4);
        when(atividades.enviar(anyInt(), anyInt(), anyInt(), anyMap()))
            .thenThrow(new SQLException("Banco indisponível"));

        Resposta resposta = chamar("POST", "/alunos/11/atividades/1/respostas",
            "{\"respostas\":{\"7\":\"Uma resposta\"}}");

        assertEquals(503, resposta.status());
        assertFalse(resposta.corpo().has("resposta_id"));
    }

    private Resposta chamar(String metodo, String caminho, String corpo) throws Exception {
        HttpExchange chamada = mock(HttpExchange.class);
        ByteArrayOutputStream saida = new ByteArrayOutputStream();
        when(chamada.getRequestMethod()).thenReturn(metodo);
        when(chamada.getRequestURI()).thenReturn(URI.create(caminho));
        when(chamada.getRequestBody()).thenReturn(new ByteArrayInputStream(corpo.getBytes(StandardCharsets.UTF_8)));
        when(chamada.getResponseBody()).thenReturn(saida);
        when(chamada.getResponseHeaders()).thenReturn(new Headers());

        handler.handle(chamada);

        ArgumentCaptor<Integer> status = ArgumentCaptor.forClass(Integer.class);
        verify(chamada).sendResponseHeaders(status.capture(), eq((long) saida.size()));
        verify(chamada).close();
        return new Resposta(status.getValue(), new ObjectMapper().readTree(saida.toByteArray()));
    }

    private record Resposta(int status, JsonNode corpo) {}
}
