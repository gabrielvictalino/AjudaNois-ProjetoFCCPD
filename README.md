# AjudaNois-ProjetoFCCPD

Projeto destinado à disciplina de **Fundamentos de Computação Concorrente, Paralela e Distribuída (FCCPD)**.

## Estrutura do Repositório

Projeto multi-módulo em **Java 21 + Maven**, utilizando **RabbitMQ**, **MySQL** e **Docker Compose**:

- `entidades/` — Modelos de domínio compartilhados (`Aluno`, `Atividade`, `Coordenador`, `Correcao`, `Monitor`, `ProcessoSeletivo`, `Professor`, `Questao`, `Sala`).
- `cliente/` — Cliente legado que publica na fila `atividades`.
- `mensageria-simplificada/` — Biblioteca compartilhada de conexão e publicação no RabbitMQ.
- `resposta-atividade-service/` — MS6: API HTTP de respostas, consumo de eventos e publicação por outbox. [Execução e contratos](resposta-atividade-service/README.md).
- `cordenador-gerenciamento-service/` — Serviço de gerenciamento de acessos integrado ao MySQL e RabbitMQ.
- `salas-service/` — MS2: professor cria, renomeia e remove salas. [Documentação](docs/ms2-salas.md).
- `rabbitmq/` — Exchanges, filas, bindings e filas de erros versionados.
- `docker-compose.yml` — Orquestração local dos serviços e bancos.
- `processo-seletivo-service/` — MS3: professor publica processo seletivo e aceita alunos como monitores. [Documentação](docs/ms3-processo-seletivo.md).
- `inscricao-processo-seletivo-service/` — MS4: aluno consulta processos seletivos abertos e realiza/cancela inscrição com consistência forte e Transactional Outbox. [Documentação](docs/ms4-inscricao-processo-seletivo.md).

## Executar o MS6

```bash
docker compose up -d --build aluno
curl http://localhost:8086/health
curl http://localhost:8086/alunos/11/salas
```

O MS6 usa Java 21 e o schema existente em `database/ms6-respostas/01-schema.sql`, sem migrações adicionais. Maven é executado na construção da imagem. Para compilar apenas este serviço e suas dependências fora do Docker:

```bash
mvn -pl resposta-atividade-service -am package -Dmaven.test.skip=true
```

## Colaboração e Fluxo de Git

Antes de criar sua primeira branch ou abrir um Pull Request, leia o guia completo:

- [Fluxo de Git & Guia de Colaboração](docs/git-workflow.md)

### Resumo das regras

- Branches protegidas: `main` (entregas revisadas) e `dev` (integração contínua).
- Todo trabalho acontece em branches `<tipo>/<descricao-curta>` criadas a partir de `dev` e integradas via Pull Request com aprovação de review e CI verde.
- Commits e títulos de PR seguem **Conventional Commits** (`<tipo>(<escopo>): <resumo>`).
- **Documentação viva:** se um PR alterar decisões de arquitetura, contratos de mensageria/banco ou regras de fluxo, atualize a documentação correspondente no mesmo PR.
