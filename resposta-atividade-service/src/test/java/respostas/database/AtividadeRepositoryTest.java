package respostas.database;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import respostas.suporte.BancoSimulado;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AtividadeRepositoryTest {
    private BancoSimulado banco;
    private final AtividadeRepository atividades = new AtividadeRepository();
    private PreparedStatement entrega;
    private PreparedStatement itens;
    private PreparedStatement outbox;

    @BeforeEach
    void preparar() throws Exception {
        banco = new BancoSimulado();
        var acesso = banco.consultar("FROM atividades a");
        when(acesso.next()).thenReturn(true);
        var questoes = banco.consultar("FROM questoes");
        when(questoes.next()).thenReturn(true, false);
        when(questoes.getInt("id")).thenReturn(7);
        when(questoes.getBigDecimal("pontuacao")).thenReturn(BigDecimal.ONE);
        entrega = banco.preparar("INSERT INTO respostas");
        itens = banco.preparar("INSERT INTO itens_resposta");
        outbox = banco.preparar("INSERT INTO eventos_outbox");
    }

    @AfterEach
    void fechar() {
        banco.close();
    }

    @Test
    void gravaEntregaItensEEventoNoMesmoCommit() throws Exception {
        Map<String, String> respostas = Map.of("7", "Fila de mensagens");

        String uuid = atividades.enviar(11, 4, 1, respostas);

        verify(entrega).setString(1, uuid);
        verify(itens).setString(1, uuid);
        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(outbox).setString(eq(2), payload.capture());
        var evento = new ObjectMapper().readTree(payload.getValue());
        assertEquals(uuid, evento.get("resposta_id").asText());
        assertEquals(1, evento.get("atividade_id").asInt());
        assertEquals(11, evento.get("aluno_id").asInt());
        assertEquals(new ObjectMapper().valueToTree(respostas), evento.get("respostas"));
        var ordem = inOrder(entrega, itens, outbox, banco.conexao);
        ordem.verify(entrega).executeUpdate();
        ordem.verify(itens).executeBatch();
        ordem.verify(outbox).executeUpdate();
        ordem.verify(banco.conexao).commit();
        verify(banco.conexao, never()).rollback();
    }

    @Test
    void desfazEntregaEItensSeNaoConseguirGravarOEvento() throws Exception {
        SQLException falha = new SQLException("Outbox indisponível");
        when(outbox.executeUpdate()).thenThrow(falha);

        Exception erro = assertThrows(SQLException.class,
            () -> atividades.enviar(11, 4, 1, Map.of("7", "Resposta")));

        assertSame(falha, erro);
        verify(entrega).executeUpdate();
        verify(itens).executeBatch();
        verify(banco.conexao).rollback();
        verify(banco.conexao, never()).commit();
    }

    @Test
    void naoGeraOutroEventoQuandoBancoRecusaEntregaDuplicada() throws Exception {
        SQLException duplicata = new SQLException("Entrega repetida", "23000", 1062);
        when(entrega.executeUpdate()).thenThrow(duplicata);

        assertThrows(IllegalStateException.class,
            () -> atividades.enviar(11, 4, 1, Map.of("7", "Resposta")));

        verify(itens, never()).executeBatch();
        verify(outbox, never()).executeUpdate();
        verify(banco.conexao).rollback();
        verify(banco.conexao, never()).commit();
    }

    @Test
    void recusaEntregaSemAcessoAntesDeGravarRespostaOuOutbox() throws Exception {
        var acesso = banco.consultar("FROM atividades a");
        when(acesso.next()).thenReturn(false);

        assertThrows(IllegalArgumentException.class,
            () -> atividades.enviar(11, 4, 1, Map.of("7", "Resposta")));

        verifyNoInteractions(entrega, itens, outbox);
        verify(banco.conexao).rollback();
        verify(banco.conexao, never()).commit();
    }
}
