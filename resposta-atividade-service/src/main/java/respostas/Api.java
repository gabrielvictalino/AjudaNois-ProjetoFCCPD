package respostas;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import respostas.database.AtividadeRepository;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class Api implements AutoCloseable {
    private final ObjectMapper json = new ObjectMapper().setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE);
    private final AtividadeRepository atividades;
    private final ExecutorService requisicoes = Executors.newFixedThreadPool(4);
    private final HttpServer servidor;

    public Api(int porta) throws IOException {
        this(HttpServer.create(new InetSocketAddress(porta), 0), new AtividadeRepository());
    }

    Api(HttpServer servidor, AtividadeRepository atividades) {
        this.servidor = servidor;
        this.atividades = atividades;
        servidor.createContext("/", this::atender);
        servidor.setExecutor(requisicoes);
    }

    public void iniciar() {
        servidor.start();
    }

    private void atender(HttpExchange chamada) throws IOException {
        try {
            String[] caminho = chamada.getRequestURI().getPath().split("/");
            String metodo = chamada.getRequestMethod();
            if (caminho.length == 2 && caminho[1].equals("health") && metodo.equals("GET")) {
                responder(chamada, 200, Map.of("status", "UP"));
                return;
            }
            if (caminho.length < 4 || !caminho[1].equals("alunos")) {
                responder(chamada, 404, Map.of("erro", "Rota não encontrada."));
                return;
            }
            int aluno = id(caminho[2]);
            if (caminho.length == 4 && caminho[3].equals("salas") && metodo.equals("GET")) {
                responder(chamada, 200, atividades.listarSalas(aluno));
                return;
            }
            if (caminho.length == 6 && caminho[3].equals("salas")
                    && caminho[5].equals("atividades") && metodo.equals("GET")) {
                responder(chamada, 200, atividades.listarAtividades(aluno, id(caminho[4])));
                return;
            }
            if (caminho.length >= 5 && caminho[3].equals("atividades")) {
                int atividade = id(caminho[4]);
                var dados = atividades.buscarAtividade(aluno, atividade);
                if (dados == null) {
                    responder(chamada, 404, Map.of("erro", "Atividade não disponível para este aluno."));
                    return;
                }
                if (caminho.length == 5 && metodo.equals("GET")) {
                    Map<String, Object> detalhe = new LinkedHashMap<>();
                    detalhe.put("atividade", dados);
                    detalhe.put("questoes", atividades.listarQuestoes(atividade));
                    detalhe.put("status_envio", dados.respostaId() == null ? "NAO_ENVIADA"
                        : atividades.statusEnvio(aluno, dados.respostaId()));
                    responder(chamada, 200, detalhe);
                    return;
                }
                if (caminho.length == 6 && caminho[5].equals("respostas") && metodo.equals("POST")) {
                    Map<String, String> respostas = lerRespostas(chamada);
                    String resposta = atividades.enviar(aluno, atividades.buscarSala(atividade), atividade, respostas);
                    responder(chamada, 202, Map.of("resposta_id", resposta, "status_envio", "PENDENTE"));
                    return;
                }
            }
            responder(chamada, 404, Map.of("erro", "Rota ou método não disponível."));
        } catch (IllegalStateException erro) {
            responder(chamada, 409, Map.of("erro", erro.getMessage()));
        } catch (IllegalArgumentException | JsonProcessingException erro) {
            responder(chamada, 400, Map.of("erro", "Requisição inválida: " + erro.getMessage()));
        } catch (SQLException erro) {
            System.err.println("Falha no banco ao atender requisição: " + erro.getMessage());
            responder(chamada, 503, Map.of("erro", "Banco indisponível. Tente novamente."));
        } catch (Exception erro) {
            System.err.println("Falha na API: " + erro.getMessage());
            responder(chamada, 500, Map.of("erro", "Não foi possível concluir a operação."));
        } finally {
            chamada.close();
        }
    }

    private Map<String, String> lerRespostas(HttpExchange chamada) throws IOException {
        byte[] corpo = chamada.getRequestBody().readNBytes(65536);
        if (corpo.length > 65535) {
            throw new IllegalArgumentException("A entrega excede o tamanho permitido.");
        }
        JsonNode dados = json.readTree(corpo);
        JsonNode respostas = dados == null ? null : dados.get("respostas");
        if (respostas == null || !respostas.isObject()) {
            throw new IllegalArgumentException("Informe o objeto respostas com os IDs das questões.");
        }
        Map<String, String> resultado = new LinkedHashMap<>();
        var campos = respostas.fields();
        while (campos.hasNext()) {
            var campo = campos.next();
            if (!campo.getValue().isTextual()) {
                throw new IllegalArgumentException("As respostas devem ser textos.");
            }
            resultado.put(campo.getKey(), campo.getValue().asText());
        }
        return resultado;
    }

    private int id(String valor) {
        int id = Integer.parseInt(valor);
        if (id <= 0) {
            throw new IllegalArgumentException("O ID deve ser positivo.");
        }
        return id;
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
