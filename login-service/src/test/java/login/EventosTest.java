package login;

import login.database.UsuarioRepository;
import org.junit.jupiter.api.Test;
import static org.mockito.Mockito.*;

class EventosTest {
    private final UsuarioRepository usuarios = mock(UsuarioRepository.class);
    private final Eventos eventos = new Eventos(usuarios);

    @Test
    void identificaTipoPelaRoutingKeyNaCriacao() throws Exception {
        String corpo = "{\"id\":11,\"nome\":\"Ana\",\"login\":\"ana\",\"senha\":\"senha-exemplo\"}";

        eventos.processar("evento-1", "aluno.criado", corpo);
        eventos.processar("evento-2", "professor.criado", corpo);

        verify(usuarios).criar("ALUNO", 11, "ana", "senha-exemplo");
        verify(usuarios).criar("PROFESSOR", 11, "ana", "senha-exemplo");
    }

    @Test
    void identificaTipoPelaRoutingKeyNaAtualizacao() throws Exception {
        String corpo = "{\"id\":11,\"login\":\"ana-novo\",\"senha\":\"senha-nova\"}";

        eventos.processar("evento-1", "aluno.atualizado", corpo);
        eventos.processar("evento-2", "professor.atualizado", corpo);

        verify(usuarios).atualizar("ALUNO", 11, "ana-novo", "senha-nova");
        verify(usuarios).atualizar("PROFESSOR", 11, "ana-novo", "senha-nova");
        verify(usuarios, never()).criar(anyString(), anyInt(), anyString(), anyString());
    }

    @Test
    void processaRemocoesSemExigirCredenciais() throws Exception {
        eventos.processar("evento-1", "aluno.removido", "{\"id\":11}");
        eventos.processar("evento-2", "professor.removido", "{\"id\":11}");

        verify(usuarios).remover("ALUNO", 11);
        verify(usuarios).remover("PROFESSOR", 11);
    }
}
