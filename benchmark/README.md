# Benchmark: resposta de atividade (MS6 → RabbitMQ → MS5)

Este benchmark corresponde ao item 4 da Entrega 2. Ele mede o caminho que uma resposta de aluno percorre no sistema, usando o código de produção sem nenhuma alteração.

```
aluno ──HTTP──► MS6 API (pool de 4 threads)
                 └─ grava resposta + evento na outbox (mesma transação)
                     └─ worker da outbox (1 thread, até 50 eventos a cada 2 s, confirmação por mensagem)
                         └─ RabbitMQ: exchange ajudanois.eventos, fila monitor.eventos
                             └─ worker de recepção do MS5 (1 thread, até 100 por ciclo de 1 s)
                                 └─ grava em respostas_recebidas
```

## Como rodar

Pré-requisitos: Docker e Python 3 (só a biblioteca padrão).

```powershell
python benchmark/benchmark.py
```

O script sobe uma pilha isolada ([docker-compose.benchmark.yml](docker-compose.benchmark.yml), projeto `ajudanois-bench`, sem `container_name`, sem porta fixa e sem volume nomeado). Ela não interfere na pilha principal. No fim o script derruba tudo com `down -v`. A rodada completa leva uns 15 minutos. `python benchmark/benchmark.py --help` mostra os parâmetros.

## Metodologia

**O que foi medido.** Em cada execução, N alunos enviam uma resposta para a mesma atividade (5 questões), com C clientes HTTP simultâneos. Os tempos são contados a partir do primeiro envio:

| Métrica | Quando termina |
|---|---|
| `t_api` | última resposta HTTP 202 recebida pelo cliente |
| `t_outbox` | todas as linhas da outbox do MS6 com status `PUBLICADO` (confirmadas pelo RabbitMQ) |
| `t_total` | todas as respostas gravadas em `respostas_recebidas` no banco do MS5 |

O script também registra a latência de cada requisição (p50 e p95) e, no experimento A, o uso de CPU de cada container (`docker stats`), inclusive com a pilha ociosa, como referência.

**Como.** Antes de medir, o script grava direto nos bancos do MS6 e do MS5 uma sala, 1000 alunos matriculados e a atividade. O benchmark não mede cadastro, só o envio de respostas. Antes de cada execução, ele apaga as respostas e as outboxes e espera 2,5 s, para que a execução comece em um ponto aleatório do ciclo de polling, como acontece em uso real. Os tempos de outbox e MS5 vêm de consultas aos bancos a cada 0,1 s. Cada consulta leva cerca de 0,2 s (`docker exec`), então esses tempos têm resolução de uns 0,3 s.

**Volume e configurações.**
- **Experimento A (volume):** N = 100, 500 e 1000 respostas, com C = 8 clientes.
- **Experimento B (concorrência na API):** N = 200 respostas, com C = 1, 2, 4, 8 e 16 clientes.

**Repetições.** São 6 execuções por configuração. A primeira é descartada como aquecimento (JIT da JVM, caches do MySQL, conexões). As tabelas mostram média ± desvio padrão (amostral) das outras 5. Os dados brutos estão em [resultados/resultados.json](resultados/resultados.json) e o log da rodada em [resultados/execucao.log](resultados/execucao.log).

**Ambiente.**

| Item | Valor |
|---|---|
| CPU | Intel Core Ultra 5 125H |
| RAM do host | 15,4 GB |
| Sistema operacional | Windows 11 (10.0.26200) |
| Docker | 29.7.2, Docker Desktop sobre WSL2 (kernel 6.18.58.1), 18 CPUs e 7,5 GB disponíveis para os containers |
| Imagens | `eclipse-temurin:21-jre` (MS5 e MS6), `mysql:8.4` (buffer pool de 32 MB, como no compose principal), `rabbitmq:4-management` |
| Cliente | Python 3.14.7 no host, `urllib` + `ThreadPoolExecutor` |
| Data | 30/11/2026 |

## Resultados

### Experimento A: volume (8 clientes simultâneos)

| Respostas (N) | t_api (s) | t_outbox (s) | t_total (s) | Vazão da API (resp/s) | Vazão fim a fim (resp/s) | Latência p50 / p95 (ms) |
|---:|---:|---:|---:|---:|---:|---:|
| 100 | 1,81 ± 0,37 | 7,81 ± 0,15 | 8,43 ± 0,18 | 56,9 ± 9,9 | 11,9 ± 0,3 | 138 / 198 |
| 500 | 6,70 ± 0,57 | 31,78 ± 1,06 | 32,15 ± 0,99 | 75,1 ± 7,0 | 15,6 ± 0,5 | 99 / 158 |
| 1000 | 13,44 ± 1,60 | 62,89 ± 1,12 | 63,40 ± 1,26 | 75,2 ± 7,9 | 15,8 ± 0,3 | 98 / 165 |

Uso médio de CPU por container (100% = 1 núcleo; o Docker tinha 18):

| Situação | MS6 (aluno) | MySQL MS6 | MS5 (monitor) | MySQL MS5 | RabbitMQ |
|---|---:|---:|---:|---:|---:|
| ociosa (sem carga) | 4,5% | 2,7% | 1,8% | 1,9% | 142,9% |
| N = 100 | 62,6% | 33,1% | 21,5% | 16,1% | 132,7% |
| N = 500 | 60,0% | 50,2% | 11,4% | 16,5% | 132,7% |
| N = 1000 | 47,7% | 54,5% | 11,0% | 17,7% | 141,5% |

### Experimento B: concorrência na API (N = 200)

| Clientes (C) | t_api (s) | Vazão da API (resp/s) | Latência p50 (ms) | Latência p95 (ms) | t_total (s) |
|---:|---:|---:|---:|---:|---:|
| 1 | 11,02 ± 0,78 | 18,2 ± 1,2 | 51,0 ± 3,4 | 81,5 ± 10,0 | 15,17 ± 0,76 |
| 2 | 5,37 ± 0,44 | 37,5 ± 3,1 | 50,1 ± 4,0 | 76,3 ± 12,2 | 14,35 ± 0,60 |
| 4 | 4,01 ± 1,70 | 55,9 ± 18,7 | 71,4 ± 28,5 | 142,5 ± 67,4 | 14,43 ± 1,39 |
| 8 | 3,45 ± 1,20 | 63,3 ± 19,4 | 121,0 ± 37,5 | 219,7 ± 119,3 | 14,91 ± 1,10 |
| 16 | 2,84 ± 0,45 | 71,7 ± 10,7 | 216,4 ± 38,3 | 312,8 ± 66,6 | 13,24 ± 0,86 |

## Interpretação: onde está o gargalo

**1. O gargalo fim a fim é o worker da outbox do MS6.** A API recebe cerca de 75 respostas/s, mas só cerca de 16 resp/s chegam ao MS5. A vazão fim a fim fica nesse patamar com qualquer volume: com 1000 respostas, 80% do tempo total (63,4 s) é a API já ociosa esperando a outbox esvaziar. Esse valor sai direto das decisões de projeto da outbox:

- ela publica no máximo 50 eventos por ciclo e espera 2 s entre ciclos (`scheduleWithFixedDelay`);
- os eventos saem um por vez, numa thread só. Cada publicação espera a confirmação do RabbitMQ (`waitForConfirmsOrDie`) e depois abre uma conexão JDBC nova só para marcar o evento como `PUBLICADO`.

Com 1000 respostas são 20 ciclos em 62,9 s, ou 3,1 s por ciclo: 2 s de espera mais uns 1,1 s para publicar 50 eventos (cerca de 23 ms por evento). O teto teórico com esses parâmetros é 50 / 3,1 ≈ 16 eventos/s, o mesmo valor medido.

**2. O MS5 e o RabbitMQ não são gargalo.** O MS5 grava a última resposta, em média, 0,5 s depois de a outbox terminar. O consumidor dele lê até 100 mensagens por ciclo de 1 s, o dobro do que a outbox entrega. O RabbitMQ usa a mesma CPU com e sem carga (cerca de 140%, gasta pelos schedulers do Erlang em espera ativa), então ele não está trabalhando no limite.

**3. A CPU não é o limite.** Nenhum container passa de 65% de um núcleo, e havia 18 disponíveis. As operações são leves (poucos SELECT/INSERT e um evento por resposta). O tempo vai em esperas fixas e em idas e voltas de rede, não em processamento. Isso contrasta com o item 3 (PBKDF2 no MS7), em que o trabalho é de CPU e por isso o paralelismo deu ganho quase linear.

**4. Na API, a vazão para de crescer por volta de 4 clientes, o tamanho do pool.** De 1 para 2 clientes a vazão dobra (18 → 38 resp/s) e a latência não muda (cerca de 50 ms), porque as requisições ainda não disputam nada. A partir de 4 clientes, o pool fixo de 4 threads da API (`Executors.newFixedThreadPool(4)`) e o banco passam a limitar: com 8 e 16 clientes a vazão sobe pouco (63 → 72 resp/s), mas a latência p50 dobra a cada passo (121 → 216 ms), porque as requisições esperam na fila do servidor HTTP. O desvio grande com 4 e 8 clientes também indica disputa por esse recurso. Cada requisição custa uns 50 ms mesmo sozinha, porque abre 3 conexões JDBC novas (o projeto não usa pool de conexões) e faz uma transação com `SELECT ... FOR UPDATE`.

**5. O t_total quase não muda com a concorrência.** No experimento B o tempo fim a fim fica em 13 a 15 s com qualquer número de clientes. Acelerar a API não adianta enquanto a outbox estiver limitada a cerca de 16 eventos/s.

**O que mudaria o resultado.** A primeira alavanca é a outbox: publicar o lote inteiro e esperar uma única confirmação no fim, reusar a conexão JDBC, encurtar ou eliminar a espera de 2 s quando ainda há pendências e aumentar o lote. Depois vêm o pool de conexões JDBC e o pool da API. Esse custo de latência é o preço consciente do padrão outbox: a resposta é aceita na hora (202), nunca se perde mesmo com o RabbitMQ fora e chega ao MS5 alguns segundos depois (consistência eventual).
