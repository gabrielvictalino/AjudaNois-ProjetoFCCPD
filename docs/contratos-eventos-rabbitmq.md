# Contratos de Eventos RabbitMQ — AjudaNois (8 Microsserviços)

Este documento define o **contrato oficial de mensageria assíncrona** entre os **8 microsserviços** do sistema **AjudaNois (FCCPD)**, garantindo compatibilidade entre produtores, consumidores e os schemas MySQL definidos em `database/ms1-*` até `database/ms8-*`.

> Todos os payloads e nomes abaixo são 100% compatíveis com o **MS4 (`inscricao-processo-seletivo-service`)** e com os DTOs em `mensageria-base` (`mensageria.contratos.EventosDominio`).

---

## 1. Topologia Padrão no RabbitMQ

### Exchanges compartilhadas

| Exchange | Tipo | Durável | Papel |
| :--- | :---: | :---: | :--- |
| `ajudanois.events` | `topic` | `true` | Exchange principal onde todos os microsserviços publicam eventos de domínio. |
| `ajudanois.dlx` | `direct` | `true` | Dead Letter Exchange compartilhada para encaminhar mensagens rejeitadas para a DLQ do serviço. |

### Exchanges e filas isoladas por microsserviço (`<ms>` = `ms1`..`ms8`)

Para evitar vazamento de mensagens de retry entre microsserviços diferentes, cada serviço `<ms>` declara sua própria malha de retry e DLQ (já automatizada por `RabbitMQEventConsumer` em `mensageria-base`):

| Recurso | Padrão de Nome | Configuração |
| :--- | :--- | :--- |
| Dead Letter Queue (DLQ) | `<ms>.dlq` | `durable = true`, ligada em `ajudanois.dlx` com routing key `<ms>.dlq`. |
| Exchange de Retry | `<ms>.retry` (`topic`) | Recebe falhas transitórias (`SQLException`, evento fora de ordem) com header `x-<ms>-retry-count`. |
| Fila de Retry (TTL) | `<ms>.sync.retry` | `durable = true`, `x-message-ttl = 2000` (2s), `x-dead-letter-exchange = <ms>.retry.return`. |
| Exchange de Retorno | `<ms>.retry.return` (`topic`) | Reentrega mensagens expiradas apenas para as filas do próprio `<ms>`. |

### Garantias obrigatórias contra perda de mensagens (Requisitos 2 e 6)

1. **Produtor (Transactional Outbox + Publisher Confirms):**
   - A alteração no banco local e o `INSERT INTO eventos_outbox` acontecem na **mesma transação SQL**.
   - O `OutboxRelay` publica com `deliveryMode = 2` (persistente), `mandatory = true`, `confirmSelect()` + `waitForConfirmsOrDie`, e só marca `status = 'PUBLICADO'` após confirmação do broker sem `basic.return` (`NO_ROUTE`).
   - Cada produtor pré-declara as filas duráveis de saída esperadas, impedindo descarte caso o consumidor ainda não tenha subido pela primeira vez.
2. **Consumidor (ACK manual + Idempotência + Retry/DLQ):**
   - Consumo obrigatório com `autoAck = false` e `basicQos(10)`.
   - Toda gravação em tabela de `1. CÓPIAS` deve ser **idempotente** (`INSERT ... ON DUPLICATE KEY UPDATE`), pois a entrega é *at-least-once*.
   - Erros permanentes (JSON inválido, campo obrigatório ausente, routing key desconhecida) vão direto para `<ms>.dlq` (`basicNack(..., requeue = false)`).
   - Erros transitórios (falha momentânea de banco ou evento fora de ordem, ex.: `processo_seletivo.publicado` chegando antes de `sala.criada`) passam pela fila `<ms>.sync.retry` por até 3 tentativas antes da DLQ.

---

## 2. Mapa Geral de Fluxo de Eventos

```mermaid
flowchart LR
    MS1["MS1: Coordenador"] -- "coordenador.*, professor.*, aluno.*" --> EX["ajudanois.events"]
    MS2["MS2: Salas"] -- "sala.*" --> EX
    MS3["MS3: Processo Seletivo"] -- "processo_seletivo.*, monitor.*" --> EX
    MS4["MS4: Inscricao"] -- "inscricao.*" --> EX
    MS5["MS5: Atividades e Correcao"] -- "atividade.*, resultado.*" --> EX
    MS6["MS6: Respostas"] -- "resposta.*" --> EX
    MS8["MS8: Matricula"] -- "matricula.*" --> EX

    EX --> MS2
    EX --> MS3
    EX --> MS4
    EX --> MS5
    EX --> MS6
    EX --> MS7["MS7: Login"]
    EX --> MS8
```

---

## 3. Matriz de Filas e Bindings por Microsserviço

| Microsserviço | Fila Durável | Binding em `ajudanois.events` | Tabelas de `1. CÓPIAS` alimentadas |
| :--- | :--- | :--- | :--- |
| **MS1 (`coordenador`)** | *(nenhuma)* | — | *(dono raiz dos cadastros)* |
| **MS2 (`salas`)** | `ms2.professores.sync` | `professor.*` | `professores` |
| **MS2 (`salas`)** | `ms2.processos-seletivos.sync` | `processo_seletivo.*` | `processos_seletivos` |
| **MS3 (`processo-seletivo`)** | `ms3.professores.sync` | `professor.*` | `professores` |
| **MS3 (`processo-seletivo`)** | `ms3.alunos.sync` | `aluno.*` | `alunos` |
| **MS3 (`processo-seletivo`)** | `ms3.salas.sync` | `sala.*` | `salas` |
| **MS3 (`processo-seletivo`)** | `ms3.inscricoes.processo-seletivo` | `inscricao.*` | `inscricoes` |
| **MS4 (`inscricao`)** | `ms4.alunos.sync` | `aluno.*` | `alunos` |
| **MS4 (`inscricao`)** | `ms4.salas.sync` | `sala.*` | `salas` |
| **MS4 (`inscricao`)** | `ms4.processos-seletivos.sync` | `processo_seletivo.*` | `processos_seletivos` |
| **MS5 (`atividades`)** | `ms5.alunos.sync` | `aluno.*` | `alunos` |
| **MS5 (`atividades`)** | `ms5.salas.sync` | `sala.*` | `salas` |
| **MS5 (`atividades`)** | `ms5.monitores.sync` | `monitor.*` | `monitores` |
| **MS5 (`atividades`)** | `ms5.respostas.correcao` | `resposta.*` | *(dispara correção paralela em `correcoes`)* |
| **MS6 (`respostas`)** | `ms6.alunos.sync` | `aluno.*` | `alunos` |
| **MS6 (`respostas`)** | `ms6.salas.sync` | `sala.*` | `salas` |
| **MS6 (`respostas`)** | `ms6.matriculas.sync` | `matricula.*` | `matriculas` |
| **MS6 (`respostas`)** | `ms6.atividades.sync` | `atividade.*` | `atividades`, `questoes` |
| **MS6 (`respostas`)** | `ms6.resultados.sync` | `resultado.*` | `resultados` |
| **MS7 (`login`)** | `ms7.usuarios.sync` | `coordenador.*`, `professor.*`, `aluno.*` | `usuarios` *(dono de credenciais)* |
| **MS8 (`matricula`)** | `ms8.alunos.sync` | `aluno.*` | `alunos` |
| **MS8 (`matricula`)** | `ms8.salas.sync` | `sala.*` | `salas` |

---

## 4. Contratos de Payload JSON (Produtor por Produtor)

Regra geral para todos os consumidores: configurar `@JsonIgnoreProperties(ignoreUnknown = true)` (já presente em `EventosDominio`) para tolerar campos extras sem quebrar deserialização. Datas/instantes trafegam em ISO-8601 UTC (`Instant.toString()`, ex.: `"2026-11-28T12:00:00Z"`).

### 4.1. MS1 — Coordenador (`coordenador.*`, `professor.*`, `aluno.*`)

> **Regra de segurança:** nunca publicar senha em texto puro no RabbitMQ. O MS1 gera o hash (`BCrypt`/`Argon2`) antes de gravar o evento no `eventos_outbox`. Serviços que não autenticam usuários (MS2–MS6, MS8) simplesmente ignoram o campo `senhaHash`.

#### `coordenador.criado` / `coordenador.atualizado`
- **Consumidores:** MS7 (`ms7.usuarios.sync`)
```json
{
  "id": 1,
  "nome": "Coordenação FCCPD",
  "login": "coordenacao",
  "senhaHash": "$2a$10$..."
}
```

#### `professor.criado` / `professor.atualizado`
- **Consumidores:** MS2 (`ms2.professores.sync`), MS3 (`ms3.professores.sync`), MS7 (`ms7.usuarios.sync`)
```json
{
  "id": 100,
  "nome": "Prof. Ricardo",
  "login": "ricardo",
  "senhaHash": "$2a$10$..."
}
```

#### `aluno.criado` / `aluno.atualizado`
- **Consumidores:** MS3 (`ms3.alunos.sync`), MS4 (`ms4.alunos.sync`), MS5 (`ms5.alunos.sync`), MS6 (`ms6.alunos.sync`), MS7 (`ms7.usuarios.sync`), MS8 (`ms8.alunos.sync`)
```json
{
  "id": 1,
  "nome": "Ana Paula",
  "login": "ana.paula",
  "senhaHash": "$2a$10$..."
}
```

---

### 4.2. MS2 — Salas (`sala.*`)

#### `sala.criada` / `sala.atualizada`
- **Consumidores:** MS3 (`ms3.salas.sync`), MS4 (`ms4.salas.sync`), MS5 (`ms5.salas.sync`), MS6 (`ms6.salas.sync`), MS8 (`ms8.salas.sync`)
```json
{
  "id": 10,
  "nome": "Sistemas Distribuídos",
  "professorId": 100,
  "professorNome": "Prof. Ricardo"
}
```

---

### 4.3. MS3 — Processo Seletivo e Monitores (`processo_seletivo.*`, `monitor.*`)

#### `processo_seletivo.publicado` / `processo_seletivo.encerrado`
- **Consumidores:** MS2 (`ms2.processos-seletivos.sync`), MS4 (`ms4.processos-seletivos.sync`)
- **Valores válidos de `status`:** `"ABERTO"` ou `"ENCERRADO"`
```json
{
  "id": 1001,
  "salaId": 10,
  "professorId": 100,
  "titulo": "Monitoria FCCPD 2026.2",
  "status": "ABERTO",
  "maxVagas": 2
}
```

#### `monitor.aceito`
- **Consumidores:** MS5 (`ms5.monitores.sync`)
```json
{
  "alunoId": 1,
  "processoSeletivoId": 1001,
  "salaId": 10
}
```

---

### 4.4. MS4 — Inscrição em Processo Seletivo (`inscricao.*`)

#### `inscricao.criada`
- **Consumidores:** MS3 (`ms3.inscricoes.processo-seletivo`)
```json
{
  "inscricaoId": 1,
  "alunoId": 1,
  "alunoNome": "Ana Paula",
  "processoSeletivoId": 1001,
  "salaId": 10,
  "salaNome": "Sistemas Distribuídos",
  "status": "INSCRITO",
  "dataInscricaoIso": "2026-11-28T12:00:00Z"
}
```

#### `inscricao.cancelada`
- **Consumidores:** MS3 (`ms3.inscricoes.processo-seletivo`)
- **Observação para o MS3:** ao receber `inscricao.cancelada`, atualizar `inscricoes.status = 'CANCELADA'` para o `inscricaoId` correspondente.
```json
{
  "inscricaoId": 1,
  "alunoId": 1,
  "processoSeletivoId": 1001,
  "salaId": 10,
  "canceladoEmIso": "2026-11-28T12:05:00Z"
}
```

---

### 4.5. MS5 — Atividades, Correção Paralela e Ranking (`atividade.*`, `resultado.*`)

#### `atividade.criada`
- **Consumidores:** MS6 (`ms6.atividades.sync`)
- **Regra de negócio:** **nunca** incluir o gabarito (`questoes.resposta`) no payload publicado para o MS6 — o gabarito pertence exclusivamente ao MS5.
```json
{
  "id": 50,
  "salaId": 10,
  "monitorId": 1,
  "dataEnvioIso": "2026-11-28T12:10:00Z",
  "questoes": [
    {
      "id": 101,
      "enunciado": "Explique a diferença entre consistência forte e eventual.",
      "pontuacao": 1.00
    }
  ]
}
```

#### `resultado.calculado`
- **Consumidores:** MS6 (`ms6.resultados.sync`)
- **Observação:** `posicao` é `null` quando `correta = false` (ou fora do pódio, conforme regra adotada no MS5).
```json
{
  "respostaId": "550e8400-e29b-41d4-a716-446655440000",
  "atividadeId": 50,
  "alunoId": 2,
  "correta": true,
  "posicao": 1,
  "pontos": 1.00
}
```

---

### 4.6. MS6 — Respostas dos Alunos (`resposta.*`)

#### `resposta.enviada`
- **Consumidores:** MS5 (`ms5.respostas.correcao`)
- **Observação:** `respostaId` é um UUID (`CHAR(36)`) gerado no MS6, usado como chave de idempotência em `ms5.correcoes(resposta_id)` para evitar duplicidade em reentregas. `enviadaEmIso` preserva milissegundos (`TIMESTAMP(3)`) para desempate do ranking.
```json
{
  "respostaId": "550e8400-e29b-41d4-a716-446655440000",
  "atividadeId": 50,
  "alunoId": 2,
  "enviadaEmIso": "2026-11-28T12:15:00.123Z",
  "itens": [
    {
      "questaoId": 101,
      "resposta": "A"
    }
  ]
}
```

---

### 4.7. MS7 — Login

- **Consome:** `coordenador.*`, `professor.*` e `aluno.*` na fila `ms7.usuarios.sync`, gravando em `usuarios (login, senha, tipo, referencia_id)` com `tipo` derivado do prefixo da *routing key* (`COORDENADOR`, `PROFESSOR` ou `ALUNO`).
- **Publica:** não precisa publicar eventos obrigatórios para o fluxo principal (a tabela `eventos_outbox` fica pronta caso a equipe adicione eventos de auditoria como `login.autenticado`).

---

### 4.8. MS8 — Matrícula em Sala (`matricula.*`)

#### `matricula.criada`
- **Consumidores:** MS6 (`ms6.matriculas.sync`)
```json
{
  "alunoId": 2,
  "salaId": 10
}
```

---

## 5. Como Usar no Código Java

Todos os DTOs acima, a topologia `ajudanois.events` / `ajudanois.dlx` / `<ms>.retry`, o `JdbcOutboxRepository`, o `OutboxRelay` e o `RabbitMQEventConsumer` já estão prontos no módulo compartilhado [`mensageria-base/`](../mensageria-base/README.md).
