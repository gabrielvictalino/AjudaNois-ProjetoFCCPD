package login;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SenhaTest {
    @Test
    void guardaSaltEHashNoCampoExistenteEVerificaASenha() throws Exception {
        String hash = Senha.criar("senha-exemplo");

        assertTrue(hash.length() <= 100);
        assertNotEquals("senha-exemplo", hash);
        assertNotEquals(hash, Senha.criar("senha-exemplo"));
        assertTrue(Senha.confere("senha-exemplo", hash));
        assertFalse(Senha.confere("outra-senha", hash));
    }
}
