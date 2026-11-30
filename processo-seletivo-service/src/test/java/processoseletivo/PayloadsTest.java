package processoseletivo;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

class PayloadsTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void processoTemOsCamposDoContrato() throws Exception {
        String corpo = json.writeValueAsString(Payloads.processo(1001, 10, 5, "Monitoria FCCPD", "ABERTO", 2));
        assertEquals("{\"id\":1001,\"sala_id\":10,\"professor_id\":5,\"titulo\":\"Monitoria FCCPD\","
            + "\"status\":\"ABERTO\",\"max_vagas\":2}", corpo);
    }

    @Test
    void monitorTemAlunoESala() throws Exception {
        assertEquals("{\"aluno_id\":11,\"sala_id\":10}", json.writeValueAsString(Payloads.monitor(11, 10)));
    }
}
