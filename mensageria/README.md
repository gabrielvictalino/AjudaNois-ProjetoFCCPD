# `mensageria` — Biblioteca Compartilhada de Mensageria (`atividade:mensageria:1.0`)

Módulo Maven JAR (não executável) compartilhado entre os microsserviços do projeto **AjudaNois (FCCPD)**.

Centraliza a conexão com o RabbitMQ, publicação confiável com **Publisher Confirms**, consumo com **ACK manual**, utilitários de **Transactional Outbox** e os contratos JSON oficiais em `snake_case`.

Consulte todos os payloads, filas e *routing keys* oficiais em [docs/contratos-eventos-rabbitmq.md](../docs/contratos-eventos-rabbitmq.md) e a topologia centralizada em [rabbitmq/definitions.json](../rabbitmq/definitions.json).

---

## O que este módulo oferece

### API principal (PDF Técnico / Arquitetura Atualizada)

- **`mensageria.ConexaoRabbitMQ`** — Cria conexões isoladas com o RabbitMQ a partir de `RABBITMQ_HOST`, `RABBITMQ_PORT`, `RABBITMQ_USER`, `RABBITMQ_PASS` (ou `MensageriaConfig`).
- **`mensageria.Publicador`** — Habilita `confirmSelect()` e `ReturnListener` no construtor; publica com `mandatory = true`, `messageId` único, `contentType = application/json`, `deliveryMode = 2` (persistente) e aguarda `waitForConfirmsOrDie(5000)`.
- **`mensageria.Consumidor`** — Suporta consumo contínuo com `basicConsume(fila, false, ...)` e recepção controlada por polling com `basicGet(fila, false)` (`receberUm` / `consumirLote`), distinguindo payload inválido (`basicNack` sem requeue → DLQ) de falha temporária (`basicNack` com `requeue = true`).
- **`mensageria.MensagemRecebida` & `mensageria.MensagemHandler`** — Entregam `messageId`, `routingKey` e `payload` para suportar deduplicação transacional (`eventos_recebidos`) antes do `basicAck`.

### Utilitários complementares

- **`mensageria.outbox.JdbcOutboxRepository` + `OutboxRelay`** — Gravação atômica na tabela `eventos_outbox` e worker em thread dedicada (`ScheduledExecutorService`, lotes de até 100 a cada 2s) usando `messageId` único por serviço (`<serviceId>-outbox-<id>`).
- **`mensageria.rabbitmq.TopologiaRabbitMQ` + `RabbitMQEventPublisher` + `RabbitMQEventConsumer`** — Convenções alinhadas à exchange `ajudanois.eventos` e às filas em `rabbitmq/definitions.json`.
- **`mensageria.contratos.EventosDominio`** — Records Java 21 com serialização em `snake_case` e suporte a `@JsonAlias` para compatibilidade durante a integração.
- **`mensageria.database.ConexaoJdbc`** — Provedor JDBC desacoplado (MySQL em Docker e H2 em testes).

---

## Como usar no seu microsserviço

1. Declare a dependência no `pom.xml` do seu microsserviço:

```xml
<dependency>
    <groupId>atividade</groupId>
    <artifactId>mensageria</artifactId>
    <version>1.0</version>
</dependency>
```

2. Separe a lógica de negócio da mensageria usando threads dedicadas (`ScheduledExecutorService`):
   - **Publicação (a cada 2s, lotes de até 100):** busca registros `PENDENTE` na `eventos_outbox`, chama `publicador.publicar(messageId, exchange, routingKey, payload)` e, somente após confirmação, executa `marcarPublicado(evento.id())`.
   - **Recepção (a cada 1s):** consome da fila durável do serviço com `basicGet(fila, false)` ou `basicConsume` com `autoAck = false`, grava a projeção local e o `messageId` na tabela `eventos_recebidos` na mesma transação e envia `basicAck`.

---

## Como instalar e testar este módulo

```bash
mvn -B clean install -pl mensageria -am
```
