# AjudaNois-ProjetoFCCPD

Projeto destinado à disciplina de **Fundamentos de Computação Concorrente, Paralela e Distribuída (FCCPD)**.

Arquitetura baseada em microsserviços em **Java 21 + Maven**, com **Database per Service (MySQL 8.4)**, mensageria assíncrona via **RabbitMQ** (*Transactional Outbox*, *Publisher Confirms*, ACK manual e DLQ) e orquestração via **Docker Compose**.

---

## Estrutura do Repositório

| Caminho | Papel | Documentação |
| --- | --- | --- |
| `entidades/` | Modelos de domínio compartilhados (`Aluno`, `Atividade`, `Coordenador`, `Correcao`, `Monitor`, `ProcessoSeletivo`, `Professor`, `Questao`, `Sala`). | — |
| `mensageria-simplificada/` | Biblioteca compartilhada (`atividade:mensageria:1.0`) de conexão e publicação confiável no RabbitMQ. | — |
| `cordenador-gerenciamento-service/` | **MS1 — Coordenador:** cadastro, atualização, remoção e listagem de professores e alunos. | — |
| `salas-service/` | **MS2 — Salas:** professor cria (com alunos matriculados), renomeia e remove salas. | [docs/ms2-salas.md](docs/ms2-salas.md) |
| `processo-seletivo-service/` | **MS3 — Processo Seletivo e Monitores:** professor publica/encerra processos seletivos e aceita/remove monitores. | [docs/ms3-processo-seletivo.md](docs/ms3-processo-seletivo.md) |
| `inscricao-processo-seletivo-service/` | **MS4 — Inscrição em Processo Seletivo:** aluno consulta processos abertos e realiza/cancela inscrição. | [docs/ms4-inscricao-processo-seletivo.md](docs/ms4-inscricao-processo-seletivo.md) |
| `realizacao-chamada-monitor-login/realizacao-chamada-monitor/` | **MS5 — Atividades e Correção (Monitor):** monitor cria atividades, corrige respostas e gera pódio/ranking. | [realizacao-chamada-monitor-login/README.md](realizacao-chamada-monitor-login/README.md) |
| `resposta-atividade-service/` | **MS6 — Respostas de Atividades (Aluno):** API HTTP para consulta de salas/atividades e envio de respostas. | [resposta-atividade-service/README.md](resposta-atividade-service/README.md) |
| `login-service/` | **MS7 — Login:** API HTTP de autenticação para `ALUNO`, `PROFESSOR` e `COORDENADOR`. | [login-service/requisicoes.http](login-service/requisicoes.http) |
| `database/` | Schemas SQL (`01-schema.sql`, seeds e migrações) dos 7 bancos MySQL e script de validação. | [database/README.md](database/README.md) · [database/RODAR-DOCKER.md](database/RODAR-DOCKER.md) |
| `rabbitmq/` | Topologia versionada (`definitions.json` e `rabbitmq.conf`) com exchange `ajudanois.eventos`, filas, bindings e DLQs. | — |
| `docker-compose.yml` | Orquestração local do RabbitMQ, dos 7 bancos MySQL e dos microsserviços. | — |

---

## Pré-requisitos

- **Para compilar e rodar via Docker (recomendado):**
  - [Docker](https://www.docker.com/) e **Docker Compose v2** (`docker compose`) em execução.
  - Não é necessário ter Java ou Maven instalados localmente, pois cada imagem compila o respectivo serviço em *multi-stage build* (`maven:3.9-eclipse-temurin-21`).
- **Para compilar e executar testes localmente (sem Docker):**
  - **JDK 21+**
  - **Apache Maven 3.9+**

---

## 1. Configuração de Ambiente (Opcional)

Na raiz do repositório, copie o arquivo de exemplo caso queira personalizar as senhas ou configurar o usuário inicial de coordenador no serviço de login (MS7):

```bash
# Linux / macOS
cp .env.example .env

# Windows (PowerShell)
Copy-Item .env.example .env
```

Sem o arquivo `.env`, o `docker-compose.yml` utiliza os valores padrão (`DB_SENHA=senha` e `DB_ROOT_SENHA=root_senha`).

Variáveis opcionais aceitas pelo `docker-compose.yml`:

- `DB_SENHA` (padrão `senha`) e `DB_ROOT_SENHA` (padrão `root_senha`) — credenciais dos bancos MySQL.
- `COORDENADOR_ID` (padrão `1`), `COORDENADOR_LOGIN` e `COORDENADOR_SENHA` — cria automaticamente a conta inicial do coordenador no MS7 (`login`). O `.env.example` já traz `coordenacao` / `coordenacao`, o mesmo do seed do MS1; sem essas variáveis o `POST /login` do coordenador volta 401.
- `MONITOR_ID` — identidade do monitor ao abrir o terminal do MS5 (`monitor`).
- `ALUNO_ID` — identidade pré-preenchida ao abrir o terminal do MS4 (`inscricao-processo-seletivo`).

---

## 2. Compilar e Rodar Todo o Projeto com Docker Compose (Recomendado)

Execute todos os comandos a partir da **raiz do repositório**.

### 2.1. Construir as imagens e subir o ambiente completo

```bash
docker compose up -d --build
```

Esse comando compila e sobe:

1. **RabbitMQ** (`ajudanois-rabbitmq`) com a topologia de `rabbitmq/definitions.json` já importada.
2. **Os 7 bancos MySQL 8.4** (`db-coordenador`, `db-salas`, `db-processo-seletivo`, `db-inscricao-ps`, `db-atividades`, `db-respostas` e `db-login`), aplicando os scripts de `database/` na primeira subida.
3. **As APIs HTTP:**
   - `aluno` (MS6) em `http://localhost:8086`
   - `login` (MS7) em `http://localhost:8087`
4. **Os workers em segundo plano (modo headless)** dos serviços de CLI (`coordenador`, `salas`, `processo-seletivo` e `inscricao-processo-seletivo`), mantendo o consumo de eventos e o envio das outboxes ativos continuamente.

> **Nota sobre o MS5 (`monitor`):** o serviço `monitor` usa `profiles: ["terminal"]` no `docker-compose.yml` porque exige `MONITOR_ID` e sessão interativa. Ele não sobe com `docker compose up -d`; para pré-compilar também a imagem dele, execute:
>
> ```bash
> docker compose --profile terminal build
> ```

### 2.2. Verificar saúde e logs dos containers

Aguarde até que todos os bancos fiquem com status `healthy`:

```bash
docker compose ps
```

Para acompanhar os logs de todos os serviços (ou de serviços específicos):

```bash
docker compose logs -f
docker compose logs -f coordenador salas processo-seletivo inscricao-processo-seletivo aluno login
```

### 2.3. Acessar e operar cada microsserviço

#### Serviços interativos (CLI via `docker compose run`)

Abra cada menu interativo em um terminal próprio enquanto os containers de infraestrutura/workers permanecem rodando em segundo plano:

- **MS1 — Coordenador (gerenciar professores e alunos):**
  ```bash
  docker compose run --rm coordenador
  ```
- **MS2 — Salas (professor cria, renomeia e remove salas com alunos):**
  ```bash
  docker compose run --rm salas
  # Opcional: informar o ID do professor diretamente
  docker compose run --rm -e PROFESSOR_ID=1 salas
  ```
- **MS3 — Processo Seletivo e Monitores (professor publica processo e aceita monitores):**
  ```bash
  docker compose run --rm processo-seletivo
  # Opcional:
  docker compose run --rm -e PROFESSOR_ID=1 processo-seletivo
  ```
- **MS4 — Inscrição em Processo Seletivo (aluno consulta e se inscreve):**
  ```bash
  docker compose run --rm inscricao-processo-seletivo
  # Opcional:
  docker compose run --rm -e ALUNO_ID=11 inscricao-processo-seletivo
  ```
- **MS5 — Atividades e Correção (monitor cria atividades, corrige e gera ranking):**
  ```bash
  docker compose run --rm --build -e MONITOR_ID=10 monitor
  ```
  > Informe um `MONITOR_ID` positivo correspondente a um aluno já designado como monitor no MS3. Evite executar duas sessões simultâneas do `monitor` sobre a mesma outbox.

#### Serviços HTTP (APIs REST)

- **MS6 — Respostas de Atividades (`http://localhost:8086`):**
  ```bash
  curl http://localhost:8086/health
  curl http://localhost:8086/alunos/11/salas
  curl http://localhost:8086/alunos/11/salas/4/atividades
  curl http://localhost:8086/alunos/11/atividades/1
  ```
  Para enviar respostas:
  ```bash
  curl -X POST http://localhost:8086/alunos/11/atividades/1/respostas \
    -H "Content-Type: application/json" \
    -d '{"respostas":{"7":"Busca em largura","8":"Busca em profundidade"}}'
  ```
  *(No PowerShell do Windows, use `curl.exe`.)*

- **MS7 — Login (`http://localhost:8087`):**
  ```bash
  curl http://localhost:8087/health
  curl -X POST http://localhost:8087/login \
    -H "Content-Type: application/json" \
    -d '{"tipo":"ALUNO","login":"ana","senha":"senha-exemplo"}'
  ```
  Veja mais exemplos de requisições em [login-service/requisicoes.http](login-service/requisicoes.http).

#### Painel do RabbitMQ

- URL: `http://localhost:15672`
- Usuário / Senha padrão: `admin` / `admin`

### 2.4. Mapa de Portas

| Serviço | Porta no Host | Descrição |
| --- | --- | --- |
| `rabbitmq` | `5672` / `15672` | Broker AMQP / Painel de gerenciamento (`admin` / `admin`) |
| `aluno` (MS6) | `8086` | API HTTP de respostas de atividades |
| `login` (MS7) | `8087` | API HTTP de autenticação |
| `db-coordenador` | `3311` | MySQL 8.4 — `coordenador_db` (usuário `coordenador`) |
| `db-salas` | `3312` | MySQL 8.4 — `salas_db` (usuário `salas`) |
| `db-processo-seletivo` | `3313` | MySQL 8.4 — `processo_seletivo_db` (usuário `processo_seletivo`) |
| `db-inscricao-ps` | `3314` | MySQL 8.4 — `inscricao_ps_db` (usuário `inscricao`) |
| `db-atividades` | `3315` | MySQL 8.4 — `atividades_db` (usuário `atividades`) |
| `db-respostas` | `3316` | MySQL 8.4 — `respostas_db` (usuário `respostas`) |
| `db-login` | `3317` | MySQL 8.4 — `login_db` (usuário `login`) |

### 2.5. Parar, recriar do zero ou atualizar definições

- **Parar os containers preservando os dados:**
  ```bash
  docker compose down
  ```
- **Resetar tudo do zero (apaga containers e volumes de todos os bancos e RabbitMQ):**
  > Os scripts `.sql` de `database/` só executam na primeira inicialização de cada volume. Sempre que alterar algum schema SQL, recrie os volumes:
  ```bash
  docker compose down -v
  docker compose up -d --build
  ```
- **Reimportar a topologia do RabbitMQ sem apagar volumes:**
  ```bash
  docker compose exec rabbitmq rabbitmqctl import_definitions /etc/rabbitmq/definitions.json
  ```

---

## 3. Compilar, Testar e Rodar Localmente com Maven (Sem Docker)

Com **Java 21+** e **Maven 3.9+** instalados, execute os comandos abaixo na raiz do repositório.

### 3.1. Compilar e rodar todos os testes unitários

Executa o build multi-módulo do `pom.xml` raiz (`entidades`, `mensageria-simplificada`, MS1, MS2, MS3, MS4, MS6 e MS7) — mesmo comando validado no CI:

```bash
mvn -B test
```

### 3.2. Compilar e empacotar todos os módulos

Gera os JARs e copia as dependências de runtime para `target/dependency/` de cada serviço, instalando as bibliotecas compartilhadas (`entidades` e `mensageria-simplificada`) no repositório Maven local (`~/.m2`):

```bash
mvn -B clean install -DskipTests
```

Para compilar também o **MS5 (`realizacao-chamada-monitor`)**, que possui `pom.xml` próprio fora do agregador raiz:

```bash
mvn -B -pl mensageria-simplificada -am install -DskipTests
mvn -B -f realizacao-chamada-monitor-login/realizacao-chamada-monitor/pom.xml package -DskipTests
```

Para rodar o teste isolado das regras de correção do MS5:

```bash
javac -d target/monitor-teste \
  realizacao-chamada-monitor-login/realizacao-chamada-monitor/src/main/java/monitor/RegraCorrecao.java \
  realizacao-chamada-monitor-login/realizacao-chamada-monitor/tests/TesteRegraCorrecao.java
java -cp target/monitor-teste TesteRegraCorrecao
```

### 3.3. Compilar ou testar um módulo específico

```bash
mvn -B -pl <modulo> -am test
mvn -B -pl <modulo> -am package -DskipTests
```

Exemplos de `<modulo>`: `cordenador-gerenciamento-service`, `salas-service`, `processo-seletivo-service`, `inscricao-processo-seletivo-service`, `resposta-atividade-service`, `login-service`.

### 3.4. Executar um serviço diretamente no host (Java)

Suba apenas a infraestrutura (RabbitMQ e bancos MySQL) no Docker:

```bash
docker compose up -d rabbitmq db-coordenador db-salas db-processo-seletivo db-inscricao-ps db-atividades db-respostas db-login
```

Em seguida, configure as variáveis de ambiente apontando para `localhost` (`RABBITMQ_HOST=localhost` e `DB_URL` na porta correspondente da tabela da seção 2.4) e execute o JAR com as dependências copiadas. Use `:` como separador de classpath no Linux/macOS e `;` no Windows:

```bash
# Exemplo — MS6 (API de respostas) no Linux/macOS:
RABBITMQ_HOST=localhost \
DB_URL="jdbc:mysql://localhost:3316/respostas_db?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true" \
DB_USER=respostas DB_PASSWORD=senha \
java -cp "resposta-atividade-service/target/resposta-atividade-service-1.0.jar:resposta-atividade-service/target/dependency/*" respostas.Main
```

```powershell
# Exemplo — MS6 (API de respostas) no Windows PowerShell:
$env:RABBITMQ_HOST = "localhost"
$env:DB_URL = "jdbc:mysql://localhost:3316/respostas_db?connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true"
$env:DB_USER = "respostas"
$env:DB_PASSWORD = "senha"
java -cp "resposta-atividade-service/target/resposta-atividade-service-1.0.jar;resposta-atividade-service/target/dependency/*" respostas.Main
```

Classes principais (`Main`) e artefatos de cada serviço:

| Serviço | JAR em `target/` | Classe principal |
| --- | --- | --- |
| MS1 (`cordenador-gerenciamento-service`) | `cordenador-gerenciamento-service-1.0-SNAPSHOT.jar` | `Main` |
| MS2 (`salas-service`) | `salas-service-1.0.jar` | `salas.Main` |
| MS3 (`processo-seletivo-service`) | `processo-seletivo-service-1.0.jar` | `processoseletivo.Main` |
| MS4 (`inscricao-processo-seletivo-service`) | `inscricao-processo-seletivo-service-1.0.jar` | `inscricao.Main` |
| MS5 (`realizacao-chamada-monitor-login/realizacao-chamada-monitor`) | `realizacao-chamada-monitor-1.0-SNAPSHOT.jar` | `Main` |
| MS6 (`resposta-atividade-service`) | `resposta-atividade-service-1.0.jar` | `respostas.Main` |
| MS7 (`login-service`) | `login-service-1.0.jar` | `login.Main` |

---

## 4. Validação da Infraestrutura

- **Validar a sintaxe do `docker-compose.yml`:**
  ```bash
  docker compose config -q
  ```
- **Testar todos os bancos MySQL e schemas (Windows PowerShell):**
  ```powershell
  .\database\testar-bancos.ps1
  # Para parar e apagar os volumes ao final da verificação:
  .\database\testar-bancos.ps1 -Limpar
  ```

---

## Colaboração e Fluxo de Git

Antes de criar sua primeira branch ou abrir um Pull Request, leia o guia completo:

- [Fluxo de Git & Guia de Colaboração](docs/git-workflow.md)

### Resumo das regras

- Branches protegidas: `main` (entregas revisadas) e `dev` (integração contínua).
- Todo trabalho acontece em branches `<tipo>/<descricao-curta>` criadas a partir de `dev` e integradas via Pull Request com aprovação de review e CI verde.
- Commits e títulos de PR seguem **Conventional Commits** (`<tipo>(<escopo>): <resumo>`).
- **Documentação viva:** se um PR alterar decisões de arquitetura, contratos de mensageria/banco ou regras de fluxo, atualize a documentação correspondente no mesmo PR.
