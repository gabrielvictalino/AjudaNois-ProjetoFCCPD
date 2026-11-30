package salas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class ValidacaoTest {

    @Test
    void nomeDaSalaRemoveEspacosDasPontas() {
        assertEquals("Sistemas Distribuídos", Validacao.nomeDaSala("  Sistemas Distribuídos  "));
    }

    @Test
    void nomeDaSalaRejeitaVazioENulo() {
        assertThrows(RegraDeNegocioException.class, () -> Validacao.nomeDaSala("   "));
        assertThrows(RegraDeNegocioException.class, () -> Validacao.nomeDaSala(null));
    }

    @Test
    void nomeDaSalaAceitaOLimiteERejeitaAcima() {
        assertEquals(150, Validacao.nomeDaSala("a".repeat(150)).length());
        assertThrows(RegraDeNegocioException.class, () -> Validacao.nomeDaSala("a".repeat(151)));
    }

    @Test
    void idPositivoConverteNumeros() {
        assertEquals(7, Validacao.idPositivo("ID", " 7 "));
    }

    @Test
    void idPositivoRejeitaZeroNegativoETexto() {
        assertThrows(RegraDeNegocioException.class, () -> Validacao.idPositivo("ID", "0"));
        assertThrows(RegraDeNegocioException.class, () -> Validacao.idPositivo("ID", "-3"));
        assertThrows(RegraDeNegocioException.class, () -> Validacao.idPositivo("ID", "abc"));
        assertThrows(RegraDeNegocioException.class, () -> Validacao.idPositivo("ID", null));
    }

    @Test
    void idsDosAlunosAceitaVirgulaEEspacoEIgnoraRepetidos() {
        assertEquals(java.util.List.of(11, 12, 13), Validacao.idsDosAlunos(" 11, 12 13,11 "));
    }

    @Test
    void idsDosAlunosExigePeloMenosUmEIdsValidos() {
        assertThrows(RegraDeNegocioException.class, () -> Validacao.idsDosAlunos("  "));
        assertThrows(RegraDeNegocioException.class, () -> Validacao.idsDosAlunos(null));
        assertThrows(RegraDeNegocioException.class, () -> Validacao.idsDosAlunos("11, abc"));
        assertThrows(RegraDeNegocioException.class, () -> Validacao.idsDosAlunos("11, 0"));
    }
}
