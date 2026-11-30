# Microsserviço 2 — Salas

Módulo Maven: [`salas-service/`](../salas-service/) · Banco: `db-salas` ([`database/ms2-salas`](../database/ms2-salas/01-schema.sql))

## Responsabilidade

O **professor** cria, renomeia e remove as **salas** que terão os processos seletivos. A sala já é criada **com os alunos dentro** (matrículas). O MS2 é o **único dono** da entidade `Sala`; os demais serviços (MS3, MS4, MS5, MS6, MS8) guardam só cópias, atualizadas por evento.

## Arquitetura

```mermaid
flowchart LR
    MS1["MS1 Coordenador"] -- "professor.* / aluno.*" --> EX["ajudanois.eventos (topic)"]
    MS3["MS3 Processo Seletivo"] -- "processo_seletivo.*" --> EX
    EX --> Q["salas.eventos<br/>(DLQ: salas.eventos.erros)"]
    Q --> MS2["MS2 Salas"]
    MS2 <--> DB[("db-salas<br/>salas + matriculas + cópias<br/>eventos_outbox / eventos_recebidos")]
    MS2 -- "sala.* / matricula.criada / matricula.removida" --> EX
```

Duas threads de mensageria rodam à parte do menu, então o professor nunca espera o RabbitMQ:

| Worker | Intervalo (env) | O que faz |
| --- | --- | --- |
| recepção | 1 s (`CONSUMER_POLL_MS`) | `basicGet` com ACK manual em `salas.eventos`; atualiza a cópia + `eventos_recebidos` na mesma transação e só então dá ACK |
| publicação (outbox) | 2 s (`OUTBOX_POLL_MS`) | lê `eventos_outbox` `PENDENTE`, publica com publisher confirms e só depois marca `PUBLICADO` |

## Eventos

**Publicados** (exchange `ajudanois.eventos`, `messageId = salas-<id da outbox>`):

| Routing key | Corpo JSON |
| --- | --- |
| `sala.criada` | `{"id", "nome", "professor_id", "professor_nome", "versao", "alunos_ids"}` |
| `sala.atualizada` | `{"id", "nome", "professor_id", "professor_nome", "versao"}` |
| `sala.removida` | `{"id"}` |
| `matricula.criada` | `{"aluno_id", "sala_id"}` — um por aluno colocado na sala (lido pelo MS6) |
| `matricula.removida` | `{"aluno_id", "sala_id"}` — um por aluno quando a sala é removida |

**Consumidos** (fila `salas.eventos`):

| Routing key | Efeito na cópia local |
| --- | --- |
| `professor.criado` / `professor.atualizado` (MS1) | upsert em `professores`, `ativo = TRUE` (login/senha do evento são ignorados) |
| `professor.removido` (MS1) | remoção lógica (`ativo = FALSE`) |
| `aluno.criado` / `aluno.atualizado` (MS1) | upsert em `alunos`, `ativo = TRUE` (login/senha ignorados) |
| `aluno.removido` (MS1) | remoção lógica (`ativo = FALSE`) |
| `processo_seletivo.publicado` / `.encerrado` (MS3) | upsert em `processos_seletivos`; `ENCERRADO` é definitivo |

## Regras

- Só professor **ativo** (cópia do MS1) cria sala.
- Nome da sala: obrigatório, até 150 caracteres, **único por professor**.
- A sala é criada com **pelo menos um aluno** (até 200). Todos precisam estar **ativos** na cópia do MS1; se algum não estiver, a sala não é criada.
- Sala, matrículas e eventos (`sala.criada` + um `matricula.criada` por aluno) vão na **mesma transação**: entra tudo ou nada. Os alunos escolhidos ficam travados (`FOR SHARE`) até o commit, então um `aluno.removido` simultâneo espera.
- Ao remover a sala, as matrículas saem junto (`ON DELETE CASCADE`) e sai um `matricula.removida` por aluno.
- Só o dono mexe na sala.
- Não é possível remover sala com processo seletivo `ABERTO` (usa a cópia de MS3).

## Consistência (requisito 5)

- **Dentro do MS2: forte.** Sala + evento da outbox são gravados numa transação ACID (`READ COMMITTED`).
- **Conflito de escrita: concorrência otimista.** Cada sala tem `versao`. O menu lê a versão, o professor digita o novo nome e o `UPDATE ... WHERE id = ? AND versao = ?` só vale se ninguém alterou no meio tempo; senão responde *Conflito: a sala foi alterada por outra sessão* (sem *lost update*).
- **Entre serviços: eventual.** Os outros serviços recebem `sala.*` pelo RabbitMQ. Consequência aceita: a checagem "sala sem processo aberto" usa uma cópia que pode estar alguns segundos atrasada; o MS3 compensa fechando os processos abertos quando recebe `sala.removida`.

**Demonstração do conflito** (dois terminais, com um professor e uma sala já criados):

```bash
docker compose up -d --build salas
docker compose run --rm -e PROFESSOR_ID=1 salas      # terminal A
docker compose run --rm -e PROFESSOR_ID=1 salas      # terminal B
# A: opção 2, escolhe a sala e para no "Novo nome:" (sem dar Enter)
# B: opção 2, mesma sala, novo nome "B", Enter  -> sucesso (versão 2)
# A: digita "A", Enter                          -> Conflito (viu versão 1, atual é 2)
```

## Tolerância a falhas (requisito 6)

| Falha provocada | O que acontece |
| --- | --- |
| `docker compose stop rabbitmq`, criar sala, `docker compose start rabbitmq` | a sala é gravada normalmente; o evento fica `PENDENTE` na outbox (log `INDISPONÍVEL`) e é publicado quando o broker volta (log `RabbitMQ voltou`) |
| `docker kill ajudanois-salas` no meio do processamento | mensagem sem ACK volta para a fila; ao reiniciar (`restart: unless-stopped`) é reprocessada e o `messageId` em `eventos_recebidos` evita aplicar duas vezes |
| banco fora do ar | recepção dá NACK com requeue e tenta de novo; nada é perdido |
| evento malformado | `basicReject` sem requeue, vai para `salas.eventos.erros` e não trava a fila |

```bash
docker compose logs -f salas
```

Garantias de mensagem: fila e mensagens **duráveis/persistentes**, `mandatory` + publisher confirms, ACK manual, outbox transacional, DLQ. Entrega **pelo menos uma vez**, com idempotência no consumidor.

## Como rodar

```bash
docker compose down -v                      # só na primeira vez: o schema do banco mudou
docker compose up -d --build rabbitmq db-salas salas
docker compose run --rm salas               # menu interativo (pergunta o ID do professor)
mvn -B -pl salas-service -am test           # testes unitários
```

O professor precisa existir no `db-salas` (vem do MS1 via `professor.criado`). Para testar sem o MS1, publique o evento pela UI do RabbitMQ (`localhost:15672`, admin/admin) em `ajudanois.eventos`, routing key `professor.criado`, propriedade `message_id` preenchida e corpo `{"id":1,"nome":"Ana"}`.
