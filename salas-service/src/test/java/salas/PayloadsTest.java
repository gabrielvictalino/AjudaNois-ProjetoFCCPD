package salas;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.Test;

class PayloadsTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void salaTemOsCamposDoContratoNaOrdemEsperada() throws Exception {
        String corpo = json.writeValueAsString(Payloads.sala(10, "FCCPD", 100, "Prof. Ana", 3));
        assertEquals("{\"id\":10,\"nome\":\"FCCPD\",\"professor_id\":100,\"professor_nome\":\"Prof. Ana\",\"versao\":3}",
            corpo);
    }

    @Test
    void salaRemovidaTemSoOId() throws Exception {
        assertEquals("{\"id\":10}", json.writeValueAsString(Payloads.salaRemovida(10)));
        assertEquals(List.of("id"), List.copyOf(Payloads.salaRemovida(10).keySet()));
    }
}
