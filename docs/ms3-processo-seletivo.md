# Microsserviço 3 — Processo Seletivo e Monitores

Módulo Maven: [`processo-seletivo-service/`](../processo-seletivo-service/) · Banco: `db-processo-seletivo` ([`database/ms3-processo-seletivo`](../database/ms3-processo-seletivo/01-schema.sql))

## Responsabilidade

O **professor** publica um processo seletivo para uma das suas salas e **aceita** os alunos inscritos, que viram **monitores**. O MS3 é dono de `ProcessoSeletivo` e de `Monitor`. Quem se inscreve é o MS4; quem usa os monitores é o MS5.

## Arquitetura

```mermaid
flowchart LR
    MS1["MS1 Coordenador<br/>professor.* / aluno.*"] --> EX["ajudanois.eventos (topic)"]
    MS2["MS2 Salas<br/>sala.*"] --> EX
    MS4["MS4 Inscrição<br/>inscricao.*"] --> EX
    EX --> Q["processo_seletivo.eventos<br/>(DLQ: processo_seletivo.eventos.erros)"]
    Q --> MS3["MS3 Processo Seletivo"]
    MS3 <--> DB[("db-processo-seletivo<br/>processos + monitores + cópias<br/>eventos_outbox / eventos_recebidos")]
    MS3 -- "processo_seletivo.publicado / encerrado<br/>monitor.designado / removido" --> EX
```

Os workers de mensageria são os mesmos do MS2 (recepção a cada 1 s com `basicGet` + ACK manual; outbox a cada 2 s com publisher confirms), configuráveis por `CONSUMER_POLL_MS` e `OUTBOX_POLL_MS`. `messageId = processo-seletivo-<id da outbox>`.

## Eventos

**Publicados** (exchange `ajudanois.eventos`):

| Routing key | Corpo JSON | Quem usa |
| --- | --- | --- |
| `processo_seletivo.publicado` / `.encerrado` | `{"id", "sala_id", "professor_id", "titulo", "status", "max_vagas"}` | MS2 (`salas.eventos`), MS4 |
| `monitor.designado` / `monitor.removido` | `{"aluno_id", "sala_id"}` | MS5 (`monitor.eventos`) |

**Consumidos** (fila `processo_seletivo.eventos`):

| Routing key | Efeito |
| --- | --- |
| `professor.criado/atualizado/removido`, `aluno.criado/atualizado/removido` (MS1) | cópia em `professores` / `alunos` (login e senha do evento são ignorados; remoção é lógica) |
| `sala.criada` / `sala.atualizada` (MS2) | cópia em `salas`; descarta atualização com `versao` menor que a guardada |
| `sala.removida` (MS2) | sala inativa (definitivo) **e encerra os processos abertos dela**, publicando `processo_seletivo.encerrado` |
| `inscricao.criada` / `inscricao.cancelada` (MS4) | cópia em `inscricoes` (`CANCELADA` é final) |

## Regras

- Publicar: professor ativo, sala existente/ativa **e dele**, título (≤ 200), vagas de 1 a 1000.
- Aceitar monitor: processo **aberto e do professor**; aluno ativo com **inscrição `INSCRITO`** no processo; ainda não monitor da sala; **vagas disponíveis**.
- Remover monitor: permitido mesmo com o processo encerrado.
- Encerrar: só o dono, só se ainda aberto.

## Consistência (requisito 5)

- **Limite de vagas: consistência forte.** `max_vagas` é uma invariante que não pode ser violada. Toda operação começa com `SELECT ... FOR UPDATE` na linha do processo, então duas aceitações simultâneas entram em fila: a segunda enxerga a vaga que a primeira ocupou. Sem o lock as duas contariam "1 vaga livre" e o processo passaria do limite. Em `READ COMMITTED`, cada leitura vê o que já foi confirmado. Há ainda a `PRIMARY KEY (aluno_id, sala_id)` como segunda barreira.
- **Dados vindos de outros serviços: eventual.** As inscrições, as salas e as pessoas são cópias. Se `inscricao.criada` ainda não chegou, o professor recebe "aluno sem inscrição ativa" e tenta de novo; nada fica inconsistente.
- **Publicar × remover sala:** `publicar()` e o tratamento de `sala.removida` travam a mesma linha da cópia da sala, na mesma ordem. Ou o processo nasce antes (e é fechado ao chegar a remoção) ou a sala já está inativa (e a publicação é recusada).

**Demonstração da concorrência** (processo com **1 vaga** e dois alunos inscritos):

```bash
docker compose run --rm -e PROFESSOR_ID=1 processo-seletivo     # terminal A
docker compose run --rm -e PROFESSOR_ID=1 processo-seletivo     # terminal B
# A: opção 5, informa o processo e para no "ID do aluno" (sem Enter)
# B: opção 5, mesmo processo, aluno 2, Enter -> aceito (monitor.designado)
# A: digita o aluno 1, Enter               -> "Vagas esgotadas: 1 de 1 já preenchidas."
```

## Tolerância a falhas (requisito 6)

| Falha provocada | O que acontece |
| --- | --- |
| `docker compose stop rabbitmq`, aceitar um monitor, `docker compose start rabbitmq` | o monitor é gravado e o evento `monitor.designado` fica `PENDENTE` (log `INDISPONÍVEL`); ao voltar o broker, é publicado (log `RabbitMQ voltou`) |
| `docker kill ajudanois-processo-seletivo` durante o consumo | a mensagem sem ACK volta para a fila; o serviço reinicia (`restart: unless-stopped`) e o `messageId` em `eventos_recebidos` impede aplicar duas vezes |
| banco fora do ar | NACK com requeue e nova tentativa; nada se perde |
| evento malformado | `basicReject` sem requeue → `processo_seletivo.eventos.erros` |

Evidência: `docker compose logs -f processo-seletivo`. Entrega **pelo menos uma vez**, com idempotência no consumidor.

## Atenção ao integrar

- `processo_seletivo.*` só é roteável se houver fila ligada a essas chaves: hoje é `salas.eventos` (MS2) e, quando entrar, a fila do MS4. **Sem nenhuma delas, o broker devolve a mensagem (`mandatory`) e o evento fica `PENDENTE`**, e como a outbox preserva a ordem, os eventos seguintes (ex.: `monitor.designado`) esperam atrás dele. Integre o MS2 junto, ou antes.
- O MS4 usa `max_vagas` como limite de **inscrições**; aqui ele é o limite de **monitores aceitos**. Vale alinhar o significado no grupo.

## Como rodar

```bash
docker compose down -v                      # só na primeira vez: o schema do banco mudou
docker compose up -d --build rabbitmq db-processo-seletivo processo-seletivo
docker compose run --rm processo-seletivo   # menu interativo (pergunta o ID do professor)
mvn -B -pl processo-seletivo-service -am test
```

Para testar sem os outros serviços, publique eventos pela UI do RabbitMQ (`localhost:15672`, admin/admin) em `ajudanois.eventos`, **com `message_id` preenchido**: `professor.criado` `{"id":1,"nome":"Ana"}`, `aluno.criado` `{"id":11,"nome":"Beto"}`, `sala.criada` `{"id":10,"nome":"FCCPD","professor_id":1}` e `inscricao.criada` `{"inscricao_id":1,"aluno_id":11,"processo_seletivo_id":1}` (depois de publicar o processo).
