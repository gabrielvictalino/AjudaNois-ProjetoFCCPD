package respostas.database;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import respostas.suporte.BancoSimulado;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class EventoRepositoryTest {
    private static final String ATIVIDADE = """
        {"id":1,"sala_id":4,"questoes":[{"id":7,"enunciado":"Uma questão","pontuacao":1}]}
        """;
    private final EventoRepository eventos = new EventoRepository();
    private BancoSimulado banco;
    private PreparedStatement atividade;
    private PreparedStatement questao;

    @BeforeEach
    void preparar() throws Exception {
        banco = new BancoSimulado();
        atividade = banco.preparar("INSERT INTO atividades");
        banco.consultar("SELECT atividade_id FROM questoes");
        questao = banco.preparar("INSERT INTO questoes");
    }

    @AfterEach
    void fechar() {
        banco.close();
    }

    @Test
    void aplicaEventoExternoNaCopiaLocalEmUmaTransacao() throws Exception {
        eventos.processar("evento-1", "atividade.criada", ATIVIDADE);

        verify(atividade).setInt(1, 1);
        verify(atividade).setInt(2, 4);
        verify(questao).setInt(1, 7);
        verify(questao).setInt(2, 1);
        var ordem = inOrder(atividade, questao, banco.conexao);
        ordem.verify(atividade).executeUpdate();
        ordem.verify(questao).executeUpdate();
        ordem.verify(banco.conexao).commit();
        verify(banco.conexao, never()).rollback();
    }

    @Test
    void desfazAtualizacaoParcialEPreservaFalhaParaReentrega() throws Exception {
        SQLException falha = new SQLException("Banco indisponível");
        when(questao.executeUpdate()).thenThrow(falha);

        Exception erro = assertThrows(SQLException.class,
            () -> eventos.processar("evento-1", "atividade.criada", ATIVIDADE));

        assertSame(falha, erro);
        verify(atividade).executeUpdate();
        verify(banco.conexao).rollback();
        verify(banco.conexao, never()).commit();
    }
}
