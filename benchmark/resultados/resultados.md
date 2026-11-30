## Ambiente

- **data_utc**: 2026-11-30T04:05:42+00:00
- **host_so**: Windows-11-10.0.26200-SP0
- **python**: 3.14.7
- **docker_versao**: 29.7.2
- **docker_cpus**: 18
- **docker_mem_gb**: 7.5
- **docker_so**: Docker Desktop (containerized) / kernel 6.18.58.1-microsoft-standard-WSL2
- **host_cpu**: Intel(R) Core(TM) Ultra 5 125H
- **host_ram_gb**: 15,4

## Experimento A: volume (8 clientes simultâneos)

| Envios (N) | t_api (s) | t_outbox (s) | t_total (s) | Vazão API (env/s) | Vazão fim a fim (env/s) | Latência p50 / p95 (ms) |
|---:|---:|---:|---:|---:|---:|---:|
| 100 | 1.81 ± 0.37 | 7.81 ± 0.15 | 8.43 ± 0.18 | 56.9 ± 9.9 | 11.9 ± 0.3 | 138 / 198 |
| 500 | 6.70 ± 0.57 | 31.78 ± 1.06 | 32.15 ± 0.99 | 75.1 ± 7.0 | 15.6 ± 0.5 | 99 / 158 |
| 1000 | 13.44 ± 1.60 | 62.89 ± 1.12 | 63.40 ± 1.26 | 75.2 ± 7.9 | 15.8 ± 0.3 | 98 / 165 |

### Uso médio de CPU por container durante o experimento A

| Envios (N) | aluno | db-atividades | db-respostas | monitor | rabbitmq |
|---:|---:|---:|---:|---:|---:|
| ocioso (sem carga) | 4.5% | 1.9% | 2.7% | 1.8% | 142.9% |
| 100 | 62.6% | 16.1% | 33.1% | 21.5% | 132.7% |
| 500 | 60.0% | 16.5% | 50.2% | 11.4% | 132.7% |
| 1000 | 47.7% | 17.7% | 54.5% | 11.0% | 141.5% |

## Experimento B: concorrência na API (N = 200)

| Clientes simultâneos | t_api (s) | Vazão API (env/s) | Latência p50 (ms) | Latência p95 (ms) | t_total (s) |
|---:|---:|---:|---:|---:|---:|
| 1 | 11.02 ± 0.78 | 18.2 ± 1.2 | 51.0 ± 3.4 | 81.5 ± 10.0 | 15.17 ± 0.76 |
| 2 | 5.37 ± 0.44 | 37.5 ± 3.1 | 50.1 ± 4.0 | 76.3 ± 12.2 | 14.35 ± 0.60 |
| 4 | 4.01 ± 1.70 | 55.9 ± 18.7 | 71.4 ± 28.5 | 142.5 ± 67.4 | 14.43 ± 1.39 |
| 8 | 3.45 ± 1.20 | 63.3 ± 19.4 | 121.0 ± 37.5 | 219.7 ± 119.3 | 14.91 ± 1.10 |
| 16 | 2.84 ± 0.45 | 71.7 ± 10.7 | 216.4 ± 38.3 | 312.8 ± 66.6 | 13.24 ± 0.86 |

Média ± desvio padrão de 5 execuções (a 1ª de cada configuração foi descartada).
