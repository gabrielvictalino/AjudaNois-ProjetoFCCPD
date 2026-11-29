package login.database;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import login.Senha;
import login.suporte.BancoSimulado;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class UsuarioRepositoryTest {
    private BancoSimulado banco;
    private final UsuarioRepository usuarios = new UsuarioRepository();
    private PreparedStatement inserir;

    @BeforeEach
    void preparar() throws Exception {
        banco = new BancoSimulado();
        banco.consultar("SELECT login, senha FROM usuarios");
        inserir = banco.preparar("INSERT INTO usuarios");
    }

    @AfterEach
    void fechar() {
        banco.close();
    }

    @Test
    void persisteHashETipoDaReferenciaAntesDoCommit() throws Exception {
        usuarios.criar("ALUNO", 11, "ana", "senha-exemplo");

        ArgumentCaptor<String> hash = ArgumentCaptor.forClass(String.class);
        verify(inserir).setString(eq(2), hash.capture());
        assertTrue(Senha.confere("senha-exemplo", hash.getValue()));
        verify(inserir).setString(3, "ALUNO");
        verify(inserir).setInt(4, 11);
        var ordem = inOrder(inserir, banco.conexao);
        ordem.verify(inserir).executeUpdate();
        ordem.verify(banco.conexao).commit();
    }

    @Test
    void reentregaIdenticaNaoInsereUsuarioNemTrocaHash() throws Exception {
        var existente = banco.consultar("SELECT login, senha FROM usuarios");
        when(existente.next()).thenReturn(true);
        when(existente.getString("login")).thenReturn("ana");
        when(existente.getString("senha")).thenReturn(Senha.criar("senha-exemplo"));

        usuarios.criar("ALUNO", 11, "ana", "senha-exemplo");

        verify(inserir, never()).executeUpdate();
        verify(banco.conexao, times(1)).prepareStatement(anyString());
        verify(banco.conexao).commit();
    }

    @Test
    void falhaDePersistenciaFazRollbackEPodeSerReentregue() throws Exception {
        SQLException falha = new SQLException("Falha temporária");
        when(inserir.executeUpdate()).thenThrow(falha);

        assertSame(falha, assertThrows(SQLException.class,
            () -> usuarios.criar("ALUNO", 11, "ana", "senha-exemplo")));

        verify(banco.conexao).rollback();
        verify(banco.conexao, never()).commit();
    }

    @Test
    void remocaoIdentificaUsuarioPeloTipoEReferencia() throws Exception {
        PreparedStatement remover = banco.preparar("DELETE FROM usuarios");

        usuarios.remover("PROFESSOR", 11);

        verify(remover).setString(1, "PROFESSOR");
        verify(remover).setInt(2, 11);
        verify(remover).executeUpdate();
        verify(banco.conexao).commit();
    }

    @Test
    void autenticaNoBancoLocalERecusaSenhaDiferente() throws Exception {
        var usuario = banco.consultar("SELECT senha, tipo, referencia_id FROM usuarios");
        when(usuario.next()).thenReturn(true);
        when(usuario.getString("senha")).thenReturn(Senha.criar("senha-exemplo"));
        when(usuario.getString("tipo")).thenReturn("ALUNO");
        when(usuario.getInt("referencia_id")).thenReturn(11);

        assertEquals(new UsuarioRepository.Usuario("ALUNO", 11), usuarios.autenticar("ana", "senha-exemplo"));
        assertNull(usuarios.autenticar("ana", "incorreta"));
    }
}
