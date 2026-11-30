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

    @Test
    void desativaAlunoEApagaMatriculasNaMesmaTransacaoMesmoSemCopiaAnterior() throws Exception {
        PreparedStatement desativar = banco.preparar("INSERT INTO alunos");
        PreparedStatement remover = banco.preparar("DELETE FROM matriculas");

        eventos.processar("remocao-1", "aluno.removido", "{\"id\":11}");

        verify(desativar).setInt(1, 11);
        verify(desativar).setString(2, "#11");
        verify(remover).setInt(1, 11);
        var ordem = inOrder(desativar, remover, banco.conexao);
        ordem.verify(desativar).executeUpdate();
        ordem.verify(remover).executeUpdate();
        ordem.verify(banco.conexao).commit();
    }

    @Test
    void falhaNaRemocaoDosVinculosTambemDesfazDesativacao() throws Exception {
        PreparedStatement desativar = banco.preparar("INSERT INTO salas");
        PreparedStatement remover = banco.preparar("DELETE FROM matriculas");
        SQLException falha = new SQLException("Banco indisponível");
        when(remover.executeUpdate()).thenThrow(falha);

        assertSame(falha, assertThrows(SQLException.class,
            () -> eventos.processar("remocao-1", "sala.removida", "{\"id\":4}")));

        verify(desativar).executeUpdate();
        verify(banco.conexao).rollback();
        verify(banco.conexao, never()).commit();
    }

    @Test
    void descartaMatriculaDeAlunoInativoSemGravarVinculo() throws Exception {
        PreparedStatement matricula = prepararMatricula(false, true);

        eventos.processar("matricula-1", "matricula.criada", "{\"aluno_id\":11,\"sala_id\":4}");

        verifyNoInteractions(matricula);
        verify(banco.conexao).commit();
    }

    @Test
    void descartaMatriculaDeSalaInativaSemGravarVinculo() throws Exception {
        PreparedStatement matricula = prepararMatricula(true, false);

        eventos.processar("matricula-1", "matricula.confirmada", "{\"aluno_id\":11,\"sala_id\":4}");

        verifyNoInteractions(matricula);
        verify(banco.conexao).commit();
    }

    @Test
    void mantemMatriculaQuandoCopiasAindaNaoChegaram() throws Exception {
        banco.consultar("SELECT ativo FROM alunos");
        banco.consultar("SELECT ativo FROM salas");
        PreparedStatement matricula = banco.preparar("INSERT INTO matriculas");

        eventos.processar("matricula-1", "matricula.atualizada", "{\"aluno_id\":11,\"sala_id\":4}");

        verify(matricula).setInt(1, 11);
        verify(matricula).setInt(2, 4);
        verify(matricula).executeUpdate();
        verify(banco.conexao).commit();
    }

    private PreparedStatement prepararMatricula(boolean alunoAtivo, boolean salaAtiva) throws Exception {
        var aluno = banco.consultar("SELECT ativo FROM alunos");
        when(aluno.next()).thenReturn(true);
        when(aluno.getBoolean("ativo")).thenReturn(alunoAtivo);
        var sala = banco.consultar("SELECT ativo FROM salas");
        when(sala.next()).thenReturn(true);
        when(sala.getBoolean("ativo")).thenReturn(salaAtiva);
        return banco.preparar("INSERT INTO matriculas");
    }
}
