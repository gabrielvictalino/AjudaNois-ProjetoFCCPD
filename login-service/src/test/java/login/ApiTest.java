package login;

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
import login.database.UsuarioRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ApiTest {
    private final UsuarioRepository usuarios = mock(UsuarioRepository.class);
    private Api api;
    private HttpHandler handler;

    @BeforeEach
    void preparar() {
        HttpServer servidor = mock(HttpServer.class);
        api = new Api(servidor, usuarios);
        ArgumentCaptor<HttpHandler> registro = ArgumentCaptor.forClass(HttpHandler.class);
        verify(servidor).createContext(eq("/"), registro.capture());
        handler = registro.getValue();
    }

    @AfterEach
    void fechar() {
        api.close();
    }

    @Test
    void retornaApenasTipoEReferenciaDoUsuarioAutenticado() throws Exception {
        when(usuarios.autenticar("ALUNO", "ana", "senha-exemplo")).thenReturn(new UsuarioRepository.Usuario("ALUNO", 11));

        Resposta resposta = chamar();

        assertEquals(200, resposta.status());
        assertEquals(new ObjectMapper().readTree("{\"tipo\":\"ALUNO\",\"referencia_id\":11}"), resposta.corpo());
    }

    @Test
    void credenciaisInvalidasNaoAutenticam() throws Exception {
        assertEquals(401, chamar().status());
    }

    @Test
    void bancoIndisponivelRetornaFalhaTemporaria() throws Exception {
        when(usuarios.autenticar(anyString(), anyString(), anyString())).thenThrow(new SQLException("Banco indisponível"));

        assertEquals(503, chamar().status());
    }

    @Test
    void exigeTipoAntesDeConsultarCredenciais() throws Exception {
        assertEquals(400, chamar("{\"login\":\"ana\",\"senha\":\"senha-exemplo\"}").status());
        verifyNoInteractions(usuarios);
    }

    @Test
    void rejeitaTipoDesconhecidoAntesDeConsultarCredenciais() throws Exception {
        assertEquals(400, chamar("{\"tipo\":\"ADMIN\",\"login\":\"ana\",\"senha\":\"senha-exemplo\"}").status());
        verifyNoInteractions(usuarios);
    }

    @Test
    void distingueContasComMesmoLoginPeloTipoInformado() throws Exception {
        when(usuarios.autenticar("ALUNO", "ana", "senha-exemplo")).thenReturn(new UsuarioRepository.Usuario("ALUNO", 11));
        when(usuarios.autenticar("PROFESSOR", "ana", "senha-exemplo")).thenReturn(new UsuarioRepository.Usuario("PROFESSOR", 22));

        assertEquals(11, chamar().corpo().get("referencia_id").intValue());
        Resposta professor = chamar("{\"tipo\":\"PROFESSOR\",\"login\":\"ana\",\"senha\":\"senha-exemplo\"}");
        assertEquals(200, professor.status());
        assertEquals("PROFESSOR", professor.corpo().get("tipo").asText());
        assertEquals(22, professor.corpo().get("referencia_id").intValue());
    }

    private Resposta chamar() throws Exception {
        return chamar("{\"tipo\":\"ALUNO\",\"login\":\"ana\",\"senha\":\"senha-exemplo\"}");
    }

    private Resposta chamar(String corpo) throws Exception {
        HttpExchange chamada = mock(HttpExchange.class);
        ByteArrayOutputStream saida = new ByteArrayOutputStream();
        when(chamada.getRequestMethod()).thenReturn("POST");
        when(chamada.getRequestURI()).thenReturn(URI.create("/login"));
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
