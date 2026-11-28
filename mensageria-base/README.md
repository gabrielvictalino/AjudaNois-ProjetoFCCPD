# `mensageria-base` — Biblioteca Compartilhada de Mensageria e Outbox

Módulo Maven reutilizável extraído da arquitetura do **MS4 (`inscricao-processo-seletivo-service`)** para que todos os **8 microsserviços** do projeto **AjudaNois** compartilhem o mesmo padrão confiável de RabbitMQ, Transactional Outbox e conexão JDBC sem duplicar código.

Consulte todos os payloads, filas e *routing keys* oficiais em [docs/contratos-eventos-rabbitmq.md](../docs/contratos-eventos-rabbitmq.md).

---

## O que este módulo oferece

- **`mensageria.config.MensageriaConfig`** — Carrega `RABBITMQ_HOST`, `RABBITMQ_PORT`, `RABBITMQ_USER`, `RABBITMQ_PASS` e `OUTBOX_RETRY_MS` das variáveis de ambiente.
- **`mensageria.database.ConexaoJdbc`** — Provedor JDBC desacoplado (MySQL em Docker e H2 em testes) com `aguardarDisponibilidade(...)`.
- **`mensageria.outbox.JdbcOutboxRepository` + `OutboxRelay`** — Gravação atômica na tabela padrão `eventos_outbox` (na mesma transação SQL do domínio) e despacho assíncrono com retry automático caso o RabbitMQ caia.
- **`mensageria.rabbitmq.RabbitMQEventPublisher`** — Publicação com `deliveryMode = 2` (persistente), `Publisher Confirms` (`waitForConfirmsOrDie`), `mandatory = true` com detecção de `NO_ROUTE` e pré-declaração de filas duráveis de saída.
- **`mensageria.rabbitmq.RabbitMQEventConsumer`** — Consumo com `autoAck = false`, `basicQos(10)`, reconexão automática, malha de retry com TTL isolada por serviço (`<ms>.retry` → `<ms>.sync.retry` → `<ms>.retry.return`) e Dead Letter Queue (`<ms>.dlq`).
- **`mensageria.contratos.EventosDominio`** — Records Java 21 prontos para serializar/deserializar todos os eventos dos 8 microsserviços com Jackson.

---

## Como adicionar no seu microsserviço

1. No `pom.xml` do seu microsserviço, declare a dependência:

```xml
<dependency>
    <groupId>atividade</groupId>
    <artifactId>mensageria-base</artifactId>
    <version>1.0</version>
</dependency>
```

2. Exemplo completo (ex.: **MS8 — Matrícula**):

```java
import com.fasterxml.jackson.databind.ObjectMapper;
import mensageria.config.MensageriaConfig;
import mensageria.contratos.EventosDominio.AlunoEvent;
import mensageria.contratos.EventosDominio.MatriculaEvent;
import mensageria.contratos.EventosDominio.SalaEvent;
import mensageria.database.ConexaoJdbc;
import mensageria.outbox.JdbcOutboxRepository;
import mensageria.outbox.OutboxRelay;
import mensageria.rabbitmq.RabbitMQEventConsumer;
import mensageria.rabbitmq.RabbitMQEventPublisher;
import mensageria.rabbitmq.TopologiaRabbitMQ;
import mensageria.rabbitmq.TopologiaRabbitMQ.FilaBinding;

import java.sql.Connection;
import java.util.List;

// 1) Banco e Outbox
ConexaoJdbc db = ConexaoJdbc.fromEnv(
        "jdbc:mysql://localhost:3318/matricula_db?useSSL=false&allowPublicKeyRetrieval=true",
        "matricula",
        "senha"
);
db.aguardarDisponibilidade(15, 2_000);

MensageriaConfig mqConfig = MensageriaConfig.fromEnv();
ObjectMapper mapper = new ObjectMapper();
JdbcOutboxRepository outboxRepo = new JdbcOutboxRepository(db);

// 2) Publisher (pré-declara fila de saída do MS6 para não perder eventos se MS6 estiver offline)
RabbitMQEventPublisher publisher = new RabbitMQEventPublisher(
        "ms8",
        mqConfig,
        List.of(new FilaBinding("ms6.matriculas.sync", TopologiaRabbitMQ.BINDING_MATRICULA))
);
OutboxRelay relay = new OutboxRelay("ms8", outboxRepo, publisher, mqConfig.outboxRetryIntervalMs());
relay.iniciar();

// 3) Consumer com ACK manual, retry TTL isolado (ms8.sync.retry) e DLQ (ms8.dlq)
RabbitMQEventConsumer consumer = new RabbitMQEventConsumer(
        "ms8",
        mqConfig,
        List.of(
                new FilaBinding("ms8.alunos.sync", TopologiaRabbitMQ.BINDING_ALUNO),
                new FilaBinding("ms8.salas.sync", TopologiaRabbitMQ.BINDING_SALA)
        ),
        (routingKey, payloadJson) -> {
            if (routingKey.startsWith("aluno.")) {
                AlunoEvent aluno = mapper.readValue(payloadJson, AlunoEvent.class);
                // UPSERT idempotente na tabela copia alunos
            } else if (routingKey.startsWith("sala.")) {
                SalaEvent sala = mapper.readValue(payloadJson, SalaEvent.class);
                // UPSERT idempotente na tabela copia salas
            }
        }
);
consumer.iniciar();

// 4) Transação atômica domínio + outbox
try (Connection conn = db.conectar()) {
    conn.setAutoCommit(false);
    // ... INSERT INTO matriculas (aluno_id, sala_id) VALUES (?, ?) ...
    String json = mapper.writeValueAsString(new MatriculaEvent(2, 10));
    outboxRepo.inserir(conn, TopologiaRabbitMQ.EXCHANGE_EVENTOS, TopologiaRabbitMQ.RK_MATRICULA_CRIADA, json);
    conn.commit();
}
relay.dispararAssincrono();
```

---

## Como testar apenas este módulo

```bash
mvn -B -pl mensageria-base test
```
