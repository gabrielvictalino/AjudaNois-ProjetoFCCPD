package login;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.sql.SQLException;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import login.database.UsuarioRepository;

public class Api implements AutoCloseable {
    private final ObjectMapper json = new ObjectMapper().setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE);
    private final ExecutorService requisicoes = Executors.newFixedThreadPool(4);
    private final HttpServer servidor;
    private final UsuarioRepository usuarios;

    public Api(int porta) throws IOException {
        this(HttpServer.create(new InetSocketAddress(porta), 0), new UsuarioRepository());
    }

    Api(HttpServer servidor, UsuarioRepository usuarios) {
        this.servidor = servidor;
        this.usuarios = usuarios;
        servidor.createContext("/", this::atender);
        servidor.setExecutor(requisicoes);
    }

    public void iniciar() {
        servidor.start();
    }

    private void atender(HttpExchange chamada) throws IOException {
        try {
            String caminho = chamada.getRequestURI().getPath();
            String metodo = chamada.getRequestMethod();
            if (caminho.equals("/health") && metodo.equals("GET")) {
                responder(chamada, 200, Map.of("status", "UP"));
                return;
            }
            if (!caminho.equals("/login")) {
                responder(chamada, 404, Map.of("erro", "Rota não encontrada."));
                return;
            }
            if (!metodo.equals("POST")) {
                chamada.getResponseHeaders().set("Allow", "POST");
                responder(chamada, 405, Map.of("erro", "Use POST para autenticar."));
                return;
            }
            byte[] corpo = chamada.getRequestBody().readNBytes(4097);
            if (corpo.length > 4096) {
                throw new IllegalArgumentException();
            }
            JsonNode dados = json.readTree(corpo);
            String tipo = texto(dados, "tipo");
            if (!Set.of("ALUNO", "PROFESSOR", "COORDENADOR").contains(tipo)) {
                throw new IllegalArgumentException();
            }
            var usuario = usuarios.autenticar(tipo, texto(dados, "login"), texto(dados, "senha"));
            if (usuario == null) {
                responder(chamada, 401, Map.of("erro", "Login ou senha inválidos."));
                return;
            }
            responder(chamada, 200, usuario);
        } catch (IllegalArgumentException | JsonProcessingException erro) {
            responder(chamada, 400, Map.of("erro", "Informe tipo (ALUNO, PROFESSOR ou COORDENADOR), login e senha válidos, com até 100 caracteres cada."));
        } catch (SQLException erro) {
            responder(chamada, 503, Map.of("erro", "Banco indisponível. Tente novamente."));
        } catch (Exception erro) {
            System.err.println("Falha ao autenticar: " + erro.getClass().getSimpleName());
            responder(chamada, 500, Map.of("erro", "Não foi possível concluir o login."));
        } finally {
            chamada.close();
        }
    }

    private String texto(JsonNode dados, String campo) {
        JsonNode valor = dados == null ? null : dados.get(campo);
        if (valor == null || !valor.isTextual() || valor.asText().isBlank() || valor.asText().length() > 100) {
            throw new IllegalArgumentException();
        }
        return valor.asText();
    }

    private void responder(HttpExchange chamada, int status, Object dados) throws IOException {
        byte[] corpo = json.writeValueAsBytes(dados);
        chamada.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        chamada.sendResponseHeaders(status, corpo.length);
        chamada.getResponseBody().write(corpo);
    }

    @Override
    public void close() {
        servidor.stop(2);
        requisicoes.shutdownNow();
    }
}
