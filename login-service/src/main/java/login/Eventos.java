package login;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import login.database.UsuarioRepository;

public class Eventos {
    private final ObjectMapper json = new ObjectMapper();
    private final UsuarioRepository usuarios;

    public Eventos() {
        this(new UsuarioRepository());
    }

    Eventos(UsuarioRepository usuarios) {
        this.usuarios = usuarios;
    }

    public void processar(String messageId, String evento, String payload) throws Exception {
        if (messageId == null || messageId.isBlank() || messageId.length() > 191) {
            throw new IllegalArgumentException("messageId obrigatório, com até 191 caracteres.");
        }
        JsonNode dados = json.readTree(payload);
        if (dados == null || !dados.isObject()) {
            throw new IllegalArgumentException("O corpo do evento deve ser um objeto JSON.");
        }
        JsonNode referencia = dados.get("id");
        if (referencia == null || !referencia.isIntegralNumber() || !referencia.canConvertToInt() || referencia.intValue() <= 0) {
            throw new IllegalArgumentException("ID inválido.");
        }
        int id = referencia.intValue();
        switch (evento) {
            case "aluno.criado" -> usuarios.criar("ALUNO", id, texto(dados, "login"), texto(dados, "senha"));
            case "professor.criado" -> usuarios.criar("PROFESSOR", id, texto(dados, "login"), texto(dados, "senha"));
            case "aluno.atualizado" -> usuarios.atualizar("ALUNO", id, texto(dados, "login"), texto(dados, "senha"));
            case "professor.atualizado" -> usuarios.atualizar("PROFESSOR", id, texto(dados, "login"), texto(dados, "senha"));
            case "aluno.removido" -> usuarios.remover("ALUNO", id);
            case "professor.removido" -> usuarios.remover("PROFESSOR", id);
            default -> throw new IllegalArgumentException("Evento não suportado.");
        }
    }

    private String texto(JsonNode dados, String campo) {
        JsonNode valor = dados.get(campo);
        if (valor == null || !valor.isTextual() || valor.asText().isBlank() || valor.asText().length() > 100) {
            throw new IllegalArgumentException("Credenciais ausentes ou inválidas.");
        }
        return valor.asText();
    }
}
