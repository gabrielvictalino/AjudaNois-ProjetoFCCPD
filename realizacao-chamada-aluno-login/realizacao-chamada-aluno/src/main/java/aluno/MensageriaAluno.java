package aluno;

import com.rabbitmq.client.*;
import com.fasterxml.jackson.core.JsonProcessingException;
import database.EventoRecebidoRepository;
import database.OutboxRepository;
import mensageria.ConexaoRabbitMQ;
import mensageria.Publicador;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;

/** Dois workers de I/O; o Main não aguarda o RabbitMQ. Canais nunca são compartilhados. */
public class MensageriaAluno implements AutoCloseable {
    private static final String FILA="aluno.respostas.eventos";
    private final ScheduledExecutorService recepcao=Executors.newSingleThreadScheduledExecutor();
    private final ScheduledExecutorService publicacao=Executors.newSingleThreadScheduledExecutor();
    private final EventoRecebidoRepository recebidos=new EventoRecebidoRepository();
    private final OutboxRepository outbox=new OutboxRepository();
    private Connection conexaoConsumo;
    private Channel canalConsumo;
    private volatile String statusRecepcao="Iniciando";
    private volatile String statusPublicacao="Iniciando";

    public void iniciar() {
        recepcao.scheduleWithFixedDelay(this::receber,0,1,TimeUnit.SECONDS);
        publicacao.scheduleWithFixedDelay(this::publicar,0,2,TimeUnit.SECONDS);
    }
    public String status() { return "Recepção: "+statusRecepcao+" | Publicação: "+statusPublicacao; }
    private void conectarConsumo() throws Exception {
        if(conexaoConsumo!=null && conexaoConsumo.isOpen() && canalConsumo!=null && canalConsumo.isOpen())return;
        fecharConsumo();
        conexaoConsumo=ConexaoRabbitMQ.conectar();
        canalConsumo=conexaoConsumo.createChannel();
    }
    private void receber() {
        try {
            conectarConsumo();
            statusRecepcao="Online";
            // Poll manual, sem autoAck; mantém conexão aberta entre ciclos.
            for(int i=0;i<100 && !Thread.currentThread().isInterrupted();i++) {
                GetResponse entrega=canalConsumo.basicGet(FILA,false);
                if(entrega==null)break;
                long tag=entrega.getEnvelope().getDeliveryTag();
                try {
                    recebidos.processar(entrega.getProps().getMessageId(),entrega.getEnvelope().getRoutingKey(),
                        new String(entrega.getBody(),StandardCharsets.UTF_8));
                } catch(IllegalArgumentException | JsonProcessingException e) {
                    // A fila aluno.respostas.eventos deve ter DLX configurada; payload inválido não entra em retry infinito.
                    canalConsumo.basicReject(tag,false);
                    statusRecepcao="Evento inválido encaminhado à DLQ: "+e.getMessage();
                    continue;
                } catch(Exception e) {
                    canalConsumo.basicNack(tag,false,true);
                    statusRecepcao="Falha temporária: "+e.getMessage();
                    break;
                }
                canalConsumo.basicAck(tag,false); // só após commit da transação local
            }
        } catch(Exception e) {
            statusRecepcao="Indisponível: "+e.getMessage();
            fecharConsumo();
        }
    }
    private void publicar() {
        try {
            var eventos=outbox.buscarPendentes();
            if(eventos.isEmpty()){statusPublicacao="Sem pendências";return;}
            try(Connection conexao=ConexaoRabbitMQ.conectar();Channel canal=conexao.createChannel()) {
                Publicador publicador=new Publicador(canal);
                for(var evento:eventos) {
                    if(Thread.currentThread().isInterrupted())return;
                    try {
                        publicador.publicar("respostas-"+evento.id(),evento.exchange(),evento.routingKey(),evento.payload());
                        outbox.marcarPublicado(evento.id());
                        statusPublicacao="Confirmado #"+evento.id();
                    } catch(InterruptedException e) {
                        Thread.currentThread().interrupt();return;
                    } catch(Exception e) {
                        outbox.registrarFalha(evento.id(),e.getMessage());
                        statusPublicacao="Evento #"+evento.id()+" pendente: "+e.getMessage();
                        break; // fecha canal antes de tentar novamente (especialmente timeout)
                    }
                }
            }
        } catch(Exception e) { statusPublicacao="Indisponível: "+e.getMessage(); }
    }
    private void fecharConsumo() {
        if(canalConsumo!=null)try{canalConsumo.abort();}catch(Exception ignored){}
        if(conexaoConsumo!=null)try{conexaoConsumo.abort();}catch(Exception ignored){}
        canalConsumo=null;conexaoConsumo=null;
    }
    @Override public void close() {
        recepcao.shutdownNow(); publicacao.shutdownNow();
        try {
            if(recepcao.awaitTermination(15,TimeUnit.SECONDS))fecharConsumo();
            else System.err.println("Worker de recepção ainda encerrando; entregas sem ACK serão recuperadas.");
            if(!publicacao.awaitTermination(15,TimeUnit.SECONDS))System.err.println("Worker de publicação ainda encerrando; outbox preservada.");
        } catch(InterruptedException e){Thread.currentThread().interrupt();}
    }
}
