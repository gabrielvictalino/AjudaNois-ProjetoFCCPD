package processoseletivo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class ValidacaoTest {

    @Test
    void tituloRemoveEspacosEAceitaOLimite() {
        assertEquals("Monitoria FCCPD", Validacao.titulo("  Monitoria FCCPD "));
        assertEquals(200, Validacao.titulo("a".repeat(200)).length());
    }

    @Test
    void tituloRejeitaVazioNuloEMuitoLongo() {
        assertThrows(RegraDeNegocioException.class, () -> Validacao.titulo(" "));
        assertThrows(RegraDeNegocioException.class, () -> Validacao.titulo(null));
        assertThrows(RegraDeNegocioException.class, () -> Validacao.titulo("a".repeat(201)));
    }

    @Test
    void vagasAceitaDe1A1000() {
        assertEquals(1, Validacao.maxVagas(1));
        assertEquals(1000, Validacao.maxVagas(1000));
    }

    @Test
    void vagasRejeitaZeroNegativoEAcimaDoLimite() {
        assertThrows(RegraDeNegocioException.class, () -> Validacao.maxVagas(0));
        assertThrows(RegraDeNegocioException.class, () -> Validacao.maxVagas(-1));
        assertThrows(RegraDeNegocioException.class, () -> Validacao.maxVagas(1001));
    }

    @Test
    void idPositivo() {
        assertEquals(12, Validacao.idPositivo("ID", " 12 "));
        assertThrows(RegraDeNegocioException.class, () -> Validacao.idPositivo("ID", "0"));
        assertThrows(RegraDeNegocioException.class, () -> Validacao.idPositivo("ID", "x"));
        assertThrows(RegraDeNegocioException.class, () -> Validacao.idPositivo("ID", null));
    }
}
