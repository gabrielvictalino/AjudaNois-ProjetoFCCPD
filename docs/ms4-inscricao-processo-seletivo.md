# Microsserviço 4 — Inscrição de Alunos em Processo Seletivo

Módulo Maven: [`inscricao-processo-seletivo-service/`](../inscricao-processo-seletivo-service/) · Banco: `db-inscricao-ps` ([`database/ms4-inscricao/01-schema.sql`](../database/ms4-inscricao/01-schema.sql))

## Responsabilidade

Permitir que **alunos** consultem processos seletivos abertos (vinculados às suas respectivas **salas**), realizem ou cancelem sua inscrição e notifiquem os demais microsserviços (em especial o **Microsserviço 3**, onde o professor avalia e designa monitores).

---

## Arquitetura & Banco de Dados

Segue o padrão **Database per Service** com MySQL 8.4 dedicado (`db-inscricao-ps`, porta host `3314`) e comunicação assíncrona via RabbitMQ (`ajudanois-rabbitmq`) utilizando a biblioteca compartilhada **`atividade:mensageria:1.0`** ([`mensageria-simplificada/`](../mensageria-simplificada/) — `ConexaoRabbitMQ` e `Publicador`):

```mermaid
flowchart LR
    MS1["MS1: Coordenador<br/>(aluno.*)"] --> EX["RabbitMQ Exchange<br/>ajudanois.eventos (topic)"]
    MS2["MS2: Salas<br/>(sala.*)"] --> EX
    MS3["MS3: Processo Seletivo<br/>(processo_seletivo.*)"] --> EX

    EX --> QIN["inscricao.eventos<br/>(DLQ: inscricao.eventos.erros)"]
    QIN --> MS4["MS4: Inscrição em Processo Seletivo"]

    MS4 <--> DB[("MySQL 8.4<br/>db-inscricao-ps<br/>+ eventos_outbox<br/>+ eventos_recebidos")]
    MS4 -- "OutboxRelay + Publicador (Publisher Confirms)<br/>(inscricao.*)" --> EX
    EX --> QOUT["processo_seletivo.eventos"]
    QOUT --> MS3
```

### Fluxos Concorrentes (Threads Separadas)

- **Thread principal (`Main`):** menu interativo da CLI (ou modo headless se `stdin` atingir EOF, usado no `docker compose up`), suportando opcionalmente `ALUNO_ID` por variável de ambiente.
- **Worker de recepção (`EventConsumer`):** `ScheduledExecutorService` a cada `1s` (`CONSUMER_POLL_MS`) consumindo da fila `inscricao.eventos` com `basicGet(fila, false)` e ACK manual.
- **Worker de publicação (`OutboxRelay`):** `ScheduledExecutorService` a cada `2s` (`OUTBOX_RETRY_MS`) despachando lotes de até 100 eventos `PENDENTE` via `Publicador` com `messageId` único (`ms4-outbox-<id>`).

### Schema (`database/ms4-inscricao/01-schema.sql` e `schema.sql`)

- `alunos` — projeção local de alunos (`id`, `nome`, `login` opcional, `ativo`, `atualizado_em`).
- `salas` — projeção local de salas (`id`, `nome`, `professor_id`, `professor_nome`, `ativo`, `atualizado_em`).
- `processos_seletivos` — projeção local de processos seletivos (`id`, `sala_id`, `professor_id`, `titulo`, `status`, `max_vagas`).
- `inscricoes` — registros oficiais de inscrição (`id`, `aluno_id`, `processo_seletivo_id`, `sala_id`, `status`, `data_inscricao`) com restrição `UNIQUE (aluno_id, processo_seletivo_id)`.
- `eventos_recebidos` — tabela de deduplicação transacional (`message_id VARCHAR(191)`, `routing_key`, `recebido_em`).
- `eventos_outbox` — fila transacional de saída (`exchange_name`, `routing_key`, `payload`, `status`, `tentativas`, `ultimo_erro`, `criado_em`, `publicado_em`).

---

## Contratos de Mensageria (RabbitMQ)

A topologia é provisionada centralmente em [`rabbitmq/definitions.json`](../rabbitmq/definitions.json):

- **Exchange principal:** `ajudanois.eventos` (tipo `topic`, `durable = true`)
- **Dead Letter Exchange / Queue:** `ajudanois.inscricao.dlx` (routing key `inscricao.erro`) → `inscricao.eventos.erros`
- **Padrão JSON:** `snake_case` (com `@JsonAlias` aceitando `camelCase` durante a integração).

### Eventos consumidos pelo MS4 (fila `inscricao.eventos`)

| Routing Key | Payload JSON esperado | Comportamento |
| --- | --- | --- |
| `aluno.criado` / `aluno.atualizado` | `{"id": 11, "nome": "Ana Paula"}` (`login` opcional) | `UPSERT` idempotente com `ativo = TRUE` |
| `aluno.removido` | `{"id": 11}` | Remoção lógica (`ativo = FALSE`) preservando FKs |
| `sala.criada` / `sala.atualizada` | `{"id": 10, "nome": "FCCPD", "professor_id": 1, "professor_nome": "Prof. Ana", "versao": 1}` | `UPSERT` idempotente com `ativo = TRUE` |
| `sala.removida` | `{"id": 10}` | Remoção lógica (`ativo = FALSE`) preservando FKs |
| `processo_seletivo.publicado` / `processo_seletivo.encerrado` | `{"id": 1001, "sala_id": 10, "professor_id": 100, "titulo": "Monitoria FCCPD", "status": "ABERTO", "max_vagas": 2}` | `UPSERT` idempotente (reenfileira se sala ainda não chegou) |

### Eventos publicados pelo MS4 (via `Publicador` + Publisher Confirms)

Entregues à fila durável `processo_seletivo.eventos` (MS3):

| Routing Key | Payload JSON (`snake_case`) |
| --- | --- |
| `inscricao.criada` | `{"inscricao_id": 1, "aluno_id": 11, "aluno_nome": "Ana Paula", "processo_seletivo_id": 1001, "sala_id": 10, "sala_nome": "Sistemas Distribuídos", "status": "INSCRITO", "data_inscricao": "..."}` |
| `inscricao.cancelada` | `{"inscricao_id": 1, "aluno_id": 11, "processo_seletivo_id": 1001, "sala_id": 10, "cancelado_em": "..."}` |

---

## Modelo de Consistência e Tolerância a Falhas

1. **Consistência forte nas inscrições:** toda inscrição executa em transação ACID com `SELECT ... FOR UPDATE` na linha do processo seletivo e restrição `UNIQUE (aluno_id, processo_seletivo_id)`.
2. **Consistência eventual com deduplicação transacional:** projeções e `eventos_recebidos(message_id)` são gravados na mesma transação SQL antes do `basicAck`.
3. **Tolerância a falhas (Transactional Outbox + Publisher Confirms + DLQ):**
   - A gravação em `inscricoes` e em `eventos_outbox` ocorre no mesmo commit.
   - Se o RabbitMQ cair ou não houver rota (`NO_ROUTE`), o evento permanece `PENDENTE` e é reenviado pelo `OutboxRelay` assim que o broker voltar.
   - No consumo, payloads inválidos recebem `basicReject(..., false)` e seguem para `inscricao.eventos.erros`; falhas temporárias (banco ou evento fora de ordem) recebem `basicNack(..., true)`.

---

## Como compilar, testar e executar

### Testes unitários e de integração (H2 em memória)

```bash
mvn -B -pl inscricao-processo-seletivo-service -am test
```

### Execução com Docker Compose

```bash
# Subir RabbitMQ, banco do MS4 e o worker em modo headless
docker compose up -d --build rabbitmq db-inscricao-ps inscricao-processo-seletivo

# Abrir a CLI interativa do Microsserviço 4 (opcionalmente com -e ALUNO_ID=1)
docker compose run --rm inscricao-processo-seletivo
```
