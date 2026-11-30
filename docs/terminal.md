# Comandos do terminal

Todos os comandos rodam na pasta do projeto. Cada menu abre numa aba nova do terminal.

## Subir o projeto

```powershell
docker compose up -d --build
```

Ver se está tudo no ar:

```powershell
docker compose ps
```

Recomeçar do zero (apaga os dados dos bancos):

```powershell
docker compose down -v
```

## MS1 — Coordenador

```powershell
docker compose run --rm coordenador
```

- `1` Criar professor
- `2` Atualizar professor
- `3` Deletar professor
- `4` Listar professores
- `5` Criar aluno
- `6` Atualizar aluno
- `7` Deletar aluno
- `8` Listar alunos
- `0` Sair

## MS2 — Salas

```powershell
docker compose run --rm salas
```

Pede o ID do professor.

- `1` Criar sala (pede os IDs dos alunos, separados por vírgula)
- `2` Renomear sala
- `3` Remover sala
- `4` Listar minhas salas
- `5` Trocar de professor
- `0` Sair

## MS3 — Processo seletivo

```powershell
docker compose run --rm processo-seletivo
```

Pede o ID do professor.

- `1` Listar minhas salas
- `2` Publicar processo seletivo
- `3` Listar meus processos
- `4` Ver inscritos de um processo
- `5` Aceitar aluno como monitor
- `6` Remover monitor
- `7` Encerrar processo
- `8` Trocar de professor
- `0` Sair

## MS4 — Inscrição

```powershell
docker compose run --rm -e ALUNO_ID=11 inscricao-processo-seletivo
```

Troque o `11` pelo ID do aluno.

- `1` Listar processos abertos
- `2` Inscrever em um processo
- `3` Cancelar inscrição
- `4` Ver minhas inscrições
- `5` Ver inscritos de um processo
- `6` Popular dados de exemplo
- `7` Cadastro manual local
- `8` Status da outbox
- `9` Simular inscrições simultâneas (teste de consistência)
- `0` Sair

## MS5 — Monitor

```powershell
docker compose run --rm -e MONITOR_ID=12 monitor
```

Troque o `12` pelo ID do aluno aceito como monitor. Escolha a sala pelo ID. Deixe a aba aberta uns segundos depois de cada ação, porque os eventos do MS5 só saem com ela aberta.

Na sala:

- `1` Criar e enviar atividade
- `2` Ver atividades / corrigir
- `3` Status da mensageria
- `0` Voltar

Dentro de uma atividade:

- `1` Ver questões e gabarito
- `2` Corrigir respostas pendentes
- `3` Ver correções / pódio
- `4` Finalizar atividade
- `0` Voltar

## MS6 — Respostas do aluno (API)

Salas do aluno:

```powershell
Invoke-RestMethod http://localhost:8086/alunos/11/salas
```

Atividades de uma sala:

```powershell
Invoke-RestMethod http://localhost:8086/alunos/11/salas/1/atividades
```

Questões e resultado de uma atividade:

```powershell
Invoke-RestMethod http://localhost:8086/alunos/11/atividades/1
```

Enviar resposta:

```powershell
Invoke-RestMethod -Method Post -Uri http://localhost:8086/alunos/11/atividades/1/respostas -ContentType 'application/json' -Body '{"respostas":{"1":"a","2":"b"}}'
```

## MS7 — Login (API)

```powershell
Invoke-RestMethod -Method Post -Uri http://localhost:8087/login -ContentType 'application/json' -Body '{"tipo":"ALUNO","login":"bruno","senha":"123"}'
```

`tipo` pode ser `ALUNO`, `PROFESSOR` ou `COORDENADOR`. O coordenador é `coordenacao` / `coordenacao`.

## RabbitMQ

Painel: http://localhost:15672 (usuário `admin`, senha `admin`).

Ver as filas:

```powershell
docker compose exec rabbitmq rabbitmqctl list_queues name messages
```

## Teste de falha

Derrubar e religar o RabbitMQ:

```powershell
docker compose stop rabbitmq
```

```powershell
docker compose start rabbitmq
```

Derrubar e religar o login:

```powershell
docker compose stop login
```

```powershell
docker compose start login
```

Ver o log de um serviço:

```powershell
docker compose logs --tail 30 salas
```

Ver a outbox das salas:

```powershell
docker compose exec db-salas mysql -usalas -psenha salas_db -e "SELECT id, routing_key, status, tentativas FROM eventos_outbox ORDER BY id DESC LIMIT 5;"
```

## Paralelismo

```powershell
docker compose exec -T login java -cp "app.jar:lib/*" login.BenchmarkParalelismo 32 5
```

## Benchmark

Versão rápida (uns 3 minutos):

```powershell
python benchmark/benchmark.py --repeticoes 2 --volumes 100 --concorrencias 1,4 --saida benchmark/demo
```

Versão completa (uns 15 minutos):

```powershell
python benchmark/benchmark.py --saida benchmark/demo
```

## Testes automatizados

```powershell
docker run --rm -v "${PWD}:/projeto" -w /projeto maven:3.9-eclipse-temurin-21 mvn -B -q test
```
