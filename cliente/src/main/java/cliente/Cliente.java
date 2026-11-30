package cliente;

import entidades.Aluno;
import entidades.Atividade;
import entidades.Questao;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.ConnectionFactory;

import java.time.LocalDateTime;

public class Cliente {

    private static final String FILA = "atividades";

    public static void main(String[] args) throws Exception {

        // Verifica se foram informados os 5 dados
        if (args.length != 5) {

            System.out.println(
                    "Uso: java Cliente <aluno> <posicao> <Q1> <Q2> <Q3>"
            );

            return;
        }

        String aluno = args[0];
        int posicao = Integer.parseInt(args[1]);
        String Q1 = args[2];
        String Q2 = args[3];
        String Q3 = args[4];

        // Conecta ao RabbitMQ
        ConnectionFactory factory = new ConnectionFactory();

        factory.setHost("rabbitmq");

        Connection conexao = factory.newConnection();
        Channel canal = conexao.createChannel();

        // Cria a fila caso ela ainda não exista
        canal.queueDeclare(
                FILA,
                true,
                false,
                false,
                null
        );

        // Cria a atividade
        Atividade atividade = new Atividade(
                new Aluno(0, aluno, aluno, ""),
                posicao,
                LocalDateTime.now(),
                null
        );
        atividade.getQuestoes().add(new Questao(1, "Q1", Q1));
        atividade.getQuestoes().add(new Questao(2, "Q2", Q2));
        atividade.getQuestoes().add(new Questao(3, "Q3", Q3));

        // Converte a atividade para JSON
        ObjectMapper mapper = new ObjectMapper();

        String json = mapper.writeValueAsString(atividade);

        // Envia UMA atividade para a fila
        canal.basicPublish(
                "",
                FILA,
                null,
                json.getBytes()
        );

        System.out.println("Atividade enviada:");
        System.out.println(json);

        canal.close();
        conexao.close();
    }
}
