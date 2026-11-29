# Contratos de Eventos RabbitMQ — AjudaNois

Este documento define o **contrato oficial de mensageria assíncrona** do sistema **AjudaNois (FCCPD)**, alinhado à biblioteca compartilhada `atividade:mensageria:1.0` (`mensageria/`) e à topologia centralizada em [`rabbitmq/definitions.json`](../rabbitmq/definitions.json).

---

## 1. Topologia Centralizada no RabbitMQ

A topologia é provisionada centralmente via `rabbitmq/definitions.json`, importado por `rabbitmq/rabbitmq.conf` (`load_definitions = /etc/rabbitmq/definitions.json`):

| Exchange | Tipo | Durável | Papel |
| :--- | :---: | :---: | :--- |
| `ajudanois.eventos` | `topic` | `true` | Exchange principal onde todos os microsserviços publicam eventos JSON. |
| `ajudanois.dlx` | `direct` | `true` | Dead Letter Exchange para mensagens rejeitadas sem `requeue`. |

### Filas duráveis e Dead Letter Queues

Uma única fila durável por microsserviço recebe múltiplos bindings (não é necessário criar fila por sala ou por usuário):

| Microsserviço | Fila Durável | DLQ (`ajudanois.dlx`) | Bindings em `ajudanois.eventos` |
| :--- | :--- | :--- | :--- |
| **MS4 — Inscrição** | `inscricao.eventos` | `inscricao.eventos.erros` | `aluno.*`, `sala.*`, `processo_seletivo.*` |
| **MS3 — Processo Seletivo** | `processo_seletivo.eventos` | `processo_seletivo.eventos.erros` | `professor.*`, `aluno.*`, `sala.*`, `inscricao.*` |
| **MS5 — Monitor** | `monitor.eventos` | `monitor.eventos.erros` | `aluno.*`, `sala.*`, `monitor.designado`, `monitor.removido`, `resposta.enviada` |
| **MS6 — Aluno** | `aluno.respostas.eventos` | `aluno.respostas.eventos.erros` | `aluno.*`, `sala.*`, `matricula.*`, `atividade.criada`, `atividade.finalizada`, `correcao.realizada` |

---

## 2. Garantias de Entrega e Concorrência

1. **Transactional Outbox + Publisher Confirms (Produtor):**
   - A escrita de negócio e o `INSERT INTO eventos_outbox` ocorrem na **mesma transação JDBC**.
   - Um worker em thread separada (`ScheduledExecutorService`, intervalo de 2s, lotes de até 100 ordenados por ID) publica via `Publicador` com `mandatory = true`, `messageId` único (`<servico>-outbox-<id>`), `contentType = application/json`, `deliveryMode = 2` e `waitForConfirmsOrDie(5000)`.
   - Somente após confirmação do broker sem devolução (`NO_ROUTE`) o serviço atualiza o registro para `PUBLICADO`.
2. **ACK Manual + Deduplicação Transacional (Consumidor):**
   - Recepção em thread própria (ex.: `basicGet(fila, false)` a cada 1s ou `basicConsume` com `autoAck = false`).
   - A projeção local e o `messageId` em `eventos_recebidos` são gravados na **mesma transação SQL** antes do `basicAck`.
   - Falhas temporárias (ex.: banco indisponível, evento fora de ordem) provocam `basicNack(..., requeue = true)` ou retry; payloads inválidos provocam `basicNack(..., requeue = false)` e seguem para a DLQ.

---

## 3. Contratos JSON (`snake_case`)

Todos os DTOs oficiais estão definidos em `mensageria.contratos.EventosDominio` (com `@JsonIgnoreProperties(ignoreUnknown = true)` e `@JsonAlias` para tolerar `camelCase` durante a integração).

| Routing Key | Produtor | Campos Principais |
| :--- | :--- | :--- |
| `professor.criado` / `professor.atualizado` | MS1 | `id`, `nome` |
| `professor.removido` | MS1 | `id` |
| `aluno.criado` / `aluno.atualizado` | MS1 | `id`, `nome` *(sem senha; `login` opcional)* |
| `aluno.removido` | MS1 | `id` |
| `sala.criada` / `sala.atualizada` | MS2 | `id`, `nome` *(e opcionalmente `professor_id`, `professor_nome`)* |
| `sala.removida` | MS2 | `id` |
| `processo_seletivo.publicado` / `processo_seletivo.encerrado` | MS3 | `id`, `sala_id`, `professor_id`, `titulo`, `status`, `max_vagas` |
| `monitor.designado` / `monitor.removido` | MS3 | `aluno_id`, `sala_id` |
| `inscricao.criada` | MS4 | `inscricao_id`, `aluno_id`, `aluno_nome`, `processo_seletivo_id`, `sala_id`, `sala_nome`, `status`, `data_inscricao` |
| `inscricao.cancelada` | MS4 | `inscricao_id`, `aluno_id`, `processo_seletivo_id`, `sala_id`, `cancelado_em` |
| `atividade.criada` | MS5 | `id`, `sala_id`, `monitor_id`, `data_envio`, `questoes [{id, enunciado, pontuacao}]` *(sem gabarito)* |
| `resposta.enviada` | MS6 | `resposta_id`, `atividade_id`, `aluno_id`, `enviada_em`, `respostas {"<questao_id>": "<texto>"}` |
| `correcao.realizada` | MS5 | `atividade_id`, `sala_id`, `monitor_id`, `aluno_id`, `resposta_id`, `enviada_em`, `correta`, `posicao`, `pontos` |
| `atividade.finalizada` | MS5 | `id`, `sala_id`, `monitor_id`, `total_correcoes` |
| `matricula.criada` / `matricula.removida` | MS8 | `aluno_id`, `sala_id` |

### Exemplo de `inscricao.criada` (MS4 → MS3)

```json
{
  "inscricao_id": 1,
  "aluno_id": 11,
  "aluno_nome": "Ana Paula",
  "processo_seletivo_id": 1001,
  "sala_id": 10,
  "sala_nome": "Sistemas Distribuídos",
  "status": "INSCRITO",
  "data_inscricao": "2026-11-28T23:00:00Z"
}
```

### Exemplo de `resposta.enviada` (MS6 → MS5)

```json
{
  "resposta_id": "1b499b5d-6627-45fd-980b-1410b87561bb",
  "atividade_id": 1,
  "aluno_id": 11,
  "enviada_em": "2026-11-28T23:00:00.120Z",
  "respostas": {
    "7": "Busca em largura"
  }
}
```
