#!/usr/bin/env python3
"""Benchmark do fluxo "responder atividade" do AjudaNois.

Caminho medido (código de produção, sem alterações):
  cliente HTTP -> MS6 POST /alunos/{id}/atividades/{id}/respostas (grava resposta + outbox)
               -> worker da outbox do MS6 publica resposta.enviada no RabbitMQ
               -> worker de recepção do MS5 grava em respostas_recebidas

Para cada execução são registrados três instantes, todos contados a partir do 1º envio:
  t_api    : última resposta HTTP 202 recebida
  t_outbox : todas as linhas da outbox do MS6 com status PUBLICADO
  t_total  : todas as respostas gravadas no banco do MS5

Só usa a biblioteca padrão do Python e o Docker. Sobe a pilha isolada em
benchmark/docker-compose.benchmark.yml (projeto compose "ajudanois-bench") e a derruba no fim.
"""
import argparse
import json
import platform
import statistics
import subprocess
import sys
import threading
import time
import urllib.error
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timezone
from pathlib import Path

RAIZ = Path(__file__).resolve().parent
COMPOSE = RAIZ / "docker-compose.benchmark.yml"
PROJETO = "ajudanois-bench"
ATIVIDADE = 1
SALA = 1
MONITOR = 9000
QUESTOES = [1, 2, 3, 4, 5]
MAX_ALUNOS = 1000
INTERVALO_POLL = 0.1
TIMEOUT_EXECUCAO = 900


# ---------------------------------------------------------------- docker / mysql

def compose(*args, capturar=True, verificar=True):
    cmd = ["docker", "compose", "-p", PROJETO, "-f", str(COMPOSE), *args]
    r = subprocess.run(cmd, capture_output=capturar, text=True, encoding="utf-8", errors="replace")
    if verificar and r.returncode != 0:
        raise RuntimeError(f"falhou: {' '.join(cmd)}\n{r.stdout}\n{r.stderr}")
    return r.stdout if capturar else ""


def sql(servico, banco, consulta):
    saida = compose("exec", "-T", servico, "mysql", "-uroot", "-proot_senha",
                    "-N", "-B", banco, "-e", consulta)
    return saida.strip()


def ms6(consulta):
    return sql("db-respostas", "respostas_db", consulta)


def ms5(consulta):
    return sql("db-atividades", "atividades_db", consulta)


# ---------------------------------------------------------------- preparação

def semear():
    """Cria sala, 1000 alunos matriculados e uma atividade com 5 questões nos dois bancos.

    Os dados chegam direto no banco (em vez de pelos eventos de cadastro) porque o objeto
    do benchmark é só o envio de respostas.
    """
    seq = (f"SET SESSION cte_max_recursion_depth = {MAX_ALUNOS + 10}; "
           f"INSERT INTO {{t}} WITH RECURSIVE seq(n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM seq "
           f"WHERE n < {MAX_ALUNOS}) SELECT {{cols}} FROM seq;")
    questoes6 = ", ".join(f"({q}, {ATIVIDADE}, 'Questão {q}', 1.00)" for q in QUESTOES)
    ms6(f"INSERT INTO salas (id, nome, ativo) VALUES ({SALA}, 'Sala benchmark', TRUE);"
        + seq.format(t="alunos (id, nome, ativo)", cols="n, CONCAT('Aluno ', n), TRUE")
        + seq.format(t="matriculas (aluno_id, sala_id)", cols=f"n, {SALA}")
        + f"INSERT INTO atividades (id, sala_id) VALUES ({ATIVIDADE}, {SALA});"
        + f"INSERT INTO questoes (id, atividade_id, enunciado, pontuacao) VALUES {questoes6};")
    questoes5 = ", ".join(f"({q}, {ATIVIDADE}, 'Questão {q}', 'a', 1.00)" for q in QUESTOES)
    ms5(f"INSERT INTO salas (id, nome, ativo) VALUES ({SALA}, 'Sala benchmark', TRUE);"
        f"INSERT INTO monitores (aluno_id, sala_id, ativo) VALUES ({MONITOR}, {SALA}, TRUE);"
        f"INSERT INTO atividades (id, sala_id, monitor_id, status) VALUES ({ATIVIDADE}, {SALA}, {MONITOR}, 'ABERTA');"
        f"INSERT INTO questoes (id, atividade_id, enunciado, resposta, pontuacao) VALUES {questoes5};")


def limpar():
    ms6("DELETE FROM itens_resposta; DELETE FROM respostas; DELETE FROM eventos_outbox;")
    ms5("DELETE FROM respostas_recebidas; DELETE FROM eventos_recebidos;")


def contar_ms6():
    publicados, total = ms6("SELECT COALESCE(SUM(status = 'PUBLICADO'), 0), COUNT(*) FROM eventos_outbox;").split()
    return int(publicados), int(total)


def contar_ms5():
    return int(ms5("SELECT COUNT(*) FROM respostas_recebidas;"))


# ---------------------------------------------------------------- carga HTTP

def enviar(base, aluno):
    corpo = json.dumps({"respostas": {str(q): "a" for q in QUESTOES}}).encode()
    req = urllib.request.Request(f"{base}/alunos/{aluno}/atividades/{ATIVIDADE}/respostas",
                                 data=corpo, method="POST",
                                 headers={"Content-Type": "application/json"})
    inicio = time.perf_counter()
    try:
        with urllib.request.urlopen(req, timeout=60) as r:
            r.read()
            status = r.status
    except urllib.error.HTTPError as e:
        status = e.code
    return status, time.perf_counter() - inicio


class AmostradorCPU(threading.Thread):
    """Lê `docker stats` em laço enquanto a execução roda (uso de CPU por container)."""

    def __init__(self):
        super().__init__(daemon=True)
        self.parar = threading.Event()
        self.amostras = {}

    def run(self):
        while not self.parar.is_set():
            r = subprocess.run(["docker", "stats", "--no-stream", "--format", "{{.Name}};{{.CPUPerc}}"],
                               capture_output=True, text=True)
            for linha in r.stdout.splitlines():
                nome, _, cpu = linha.partition(";")
                if nome.startswith(PROJETO + "-"):
                    servico = nome[len(PROJETO) + 1:].rsplit("-", 1)[0]
                    try:
                        self.amostras.setdefault(servico, []).append(float(cpu.rstrip("%")))
                    except ValueError:
                        pass


def executar(base, n, clientes, medir_cpu=False):
    limpar()
    time.sleep(2.5)  # deixa os workers ociosos; a fase do polling no início fica aleatória, como em uso real
    cpu = AmostradorCPU() if medir_cpu else None
    if cpu:
        cpu.start()
    t0 = time.perf_counter()
    with ThreadPoolExecutor(max_workers=clientes) as pool:
        resultados = list(pool.map(lambda a: enviar(base, a), range(1, n + 1)))
    t_api = time.perf_counter() - t0
    falhas = [s for s, _ in resultados if s != 202]
    if falhas:
        raise RuntimeError(f"{len(falhas)} envios falharam (status {sorted(set(falhas))})")

    t_outbox = t_total = None
    while t_total is None:
        agora = time.perf_counter() - t0
        if agora > TIMEOUT_EXECUCAO:
            raise RuntimeError(f"timeout: outbox={contar_ms6()} ms5={contar_ms5()} de {n}")
        if t_outbox is None:
            publicados, total = contar_ms6()
            if total == n and publicados == n:
                t_outbox = time.perf_counter() - t0
        if contar_ms5() == n:
            t_total = time.perf_counter() - t0
            if t_outbox is None:  # MS5 só recebe o que foi publicado
                t_outbox = t_total
        else:
            time.sleep(INTERVALO_POLL)
    if cpu:
        cpu.parar.set()
        cpu.join()
    latencias = sorted(l for _, l in resultados)
    return {
        "n": n, "clientes": clientes,
        "t_api": t_api, "t_outbox": t_outbox, "t_total": t_total,
        "vazao_api": n / t_api, "vazao_total": n / t_total,
        "lat_p50_ms": 1000 * latencias[len(latencias) // 2],
        "lat_p95_ms": 1000 * latencias[min(len(latencias) - 1, int(0.95 * len(latencias)))],
        "cpu_medio": {k: statistics.mean(v) for k, v in (cpu.amostras.items() if cpu else [])},
    }


# ---------------------------------------------------------------- ambiente / relatório

def ambiente():
    def rodar(cmd):
        r = subprocess.run(cmd, capture_output=True, text=True)
        return r.stdout.strip()
    info = {
        "data_utc": datetime.now(timezone.utc).isoformat(timespec="seconds"),
        "host_so": platform.platform(),
        "python": platform.python_version(),
        "docker_versao": rodar(["docker", "version", "--format", "{{.Server.Version}}"]),
        "docker_cpus": rodar(["docker", "info", "--format", "{{.NCPU}}"]),
        "docker_mem_gb": round(int(rodar(["docker", "info", "--format", "{{.MemTotal}}"]) or 0) / 2**30, 1),
        "docker_so": rodar(["docker", "info", "--format", "{{.OperatingSystem}} / kernel {{.KernelVersion}}"]),
    }
    if sys.platform == "win32":
        info["host_cpu"] = rodar(["powershell", "-NoProfile", "-Command",
                                  "(Get-CimInstance Win32_Processor).Name"])
        info["host_ram_gb"] = rodar(["powershell", "-NoProfile", "-Command",
                                     "[math]::Round((Get-CimInstance Win32_ComputerSystem).TotalPhysicalMemory/1GB,1)"])
    else:
        info["host_cpu"] = platform.processor()
    return info


def resumo(execucoes, chave):
    valores = [e[chave] for e in execucoes]
    return statistics.mean(valores), (statistics.stdev(valores) if len(valores) > 1 else 0.0)


def fmt(execucoes, chave, casas=2):
    m, d = resumo(execucoes, chave)
    return f"{m:.{casas}f} ± {d:.{casas}f}"


def tabela_volume(grupos):
    linhas = ["| Envios (N) | t_api (s) | t_outbox (s) | t_total (s) | Vazão API (env/s) | Vazão fim a fim (env/s) | Latência p50 / p95 (ms) |",
              "|---:|---:|---:|---:|---:|---:|---:|"]
    for g in grupos:
        ex = g["validas"]
        linhas.append(f"| {g['n']} | {fmt(ex, 't_api')} | {fmt(ex, 't_outbox')} | {fmt(ex, 't_total')} | "
                      f"{fmt(ex, 'vazao_api', 1)} | {fmt(ex, 'vazao_total', 1)} | "
                      f"{resumo(ex, 'lat_p50_ms')[0]:.0f} / {resumo(ex, 'lat_p95_ms')[0]:.0f} |")
    return "\n".join(linhas)


def tabela_concorrencia(grupos):
    linhas = ["| Clientes simultâneos | t_api (s) | Vazão API (env/s) | Latência p50 (ms) | Latência p95 (ms) | t_total (s) |",
              "|---:|---:|---:|---:|---:|---:|"]
    for g in grupos:
        ex = g["validas"]
        linhas.append(f"| {g['clientes']} | {fmt(ex, 't_api')} | {fmt(ex, 'vazao_api', 1)} | "
                      f"{fmt(ex, 'lat_p50_ms', 1)} | {fmt(ex, 'lat_p95_ms', 1)} | {fmt(ex, 't_total')} |")
    return "\n".join(linhas)


def tabela_cpu(grupos, ocioso):
    servicos = sorted({s for g in grupos for e in g["validas"] for s in e["cpu_medio"]})
    if not servicos:
        return ""
    linhas = ["| Envios (N) | " + " | ".join(servicos) + " |", "|---:|" + "---:|" * len(servicos)]
    linhas.append("| ocioso (sem carga) | " + " | ".join(
        f"{ocioso[s]:.1f}%" if s in ocioso else "-" for s in servicos) + " |")
    for g in grupos:
        cel = []
        for s in servicos:
            vals = [e["cpu_medio"][s] for e in g["validas"] if s in e["cpu_medio"]]
            cel.append(f"{statistics.mean(vals):.1f}%" if vals else "-")
        linhas.append(f"| {g['n']} | " + " | ".join(cel) + " |")
    return "\n".join(linhas)


# ---------------------------------------------------------------- principal

def rodar_grupo(base, n, clientes, reps, medir_cpu):
    execucoes = []
    for r in range(1, reps + 1):
        e = executar(base, n, clientes, medir_cpu)
        e["repeticao"] = r
        execucoes.append(e)
        marca = " (aquecimento, descartada)" if r == 1 else ""
        print(f"  N={n:5d} C={clientes:3d} rep {r}: api={e['t_api']:.2f}s outbox={e['t_outbox']:.2f}s "
              f"total={e['t_total']:.2f}s{marca}", flush=True)
    return {"n": n, "clientes": clientes, "execucoes": execucoes, "validas": execucoes[1:]}


def main():
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--repeticoes", type=int, default=6, help="por configuração; a 1ª é descartada (padrão 6)")
    p.add_argument("--volumes", default="100,500,1000", help="experimento A: quantidades de envios")
    p.add_argument("--clientes", type=int, default=8, help="experimento A: clientes HTTP simultâneos")
    p.add_argument("--volume-concorrencia", type=int, default=200, help="experimento B: envios por execução")
    p.add_argument("--concorrencias", default="1,2,4,8,16", help="experimento B: clientes simultâneos")
    p.add_argument("--saida", default=str(RAIZ / "resultados"), help="pasta para resultados.json e resultados.md")
    p.add_argument("--manter-pilha", action="store_true", help="não derruba a pilha no fim")
    args = p.parse_args()
    volumes = [int(v) for v in args.volumes.split(",")]
    concorrencias = [int(c) for c in args.concorrencias.split(",")]
    if max(volumes + [args.volume_concorrencia]) > MAX_ALUNOS:
        sys.exit(f"volume máximo é {MAX_ALUNOS} (um envio por aluno semeado)")

    print("Subindo pilha isolada...", flush=True)
    compose("down", "-v", "--remove-orphans", verificar=False)
    compose("up", "-d", "--build", "--wait", "rabbitmq", "db-respostas", "db-atividades")
    compose("up", "-d", "--build", "aluno", "monitor")
    try:
        porta = compose("port", "aluno", "8086").strip().rsplit(":", 1)[1]
        base = f"http://127.0.0.1:{porta}"
        for _ in range(120):
            try:
                with urllib.request.urlopen(base + "/health", timeout=2):
                    break
            except Exception:
                time.sleep(1)
        else:
            raise RuntimeError("MS6 não respondeu /health")
        semear()
        print("Teste de fumaça (1 envio de ponta a ponta)...", flush=True)
        executar(base, 1, 1)

        info = ambiente()
        print("Medindo CPU com a pilha ociosa (20 s)...", flush=True)
        limpar()
        amostra = AmostradorCPU()
        amostra.start()
        time.sleep(20)
        amostra.parar.set()
        amostra.join()
        ocioso = {k: statistics.mean(v) for k, v in amostra.amostras.items()}
        print("Experimento A: volume", flush=True)
        exp_a = [rodar_grupo(base, n, args.clientes, args.repeticoes, True) for n in volumes]
        print("Experimento B: concorrência na API", flush=True)
        exp_b = [rodar_grupo(base, args.volume_concorrencia, c, args.repeticoes, False) for c in concorrencias]
    finally:
        if not args.manter_pilha:
            print("Derrubando pilha...", flush=True)
            compose("down", "-v", "--remove-orphans", verificar=False)

    saida = Path(args.saida)
    saida.mkdir(parents=True, exist_ok=True)
    bruto = {"ambiente": info, "parametros": vars(args), "cpu_ocioso": ocioso,
             "experimento_a": [{k: v for k, v in g.items() if k != "validas"} for g in exp_a],
             "experimento_b": [{k: v for k, v in g.items() if k != "validas"} for g in exp_b]}
    (saida / "resultados.json").write_text(json.dumps(bruto, indent=2, ensure_ascii=False), encoding="utf-8")
    md = "\n\n".join([
        "## Ambiente\n\n" + "\n".join(f"- **{k}**: {v}" for k, v in info.items()),
        f"## Experimento A: volume ({args.clientes} clientes simultâneos)\n\n" + tabela_volume(exp_a),
        "### Uso médio de CPU por container durante o experimento A\n\n" + tabela_cpu(exp_a, ocioso),
        f"## Experimento B: concorrência na API (N = {args.volume_concorrencia})\n\n" + tabela_concorrencia(exp_b),
        f"Média ± desvio padrão de {args.repeticoes - 1} execuções (a 1ª de cada configuração foi descartada).",
    ])
    (saida / "resultados.md").write_text(md + "\n", encoding="utf-8")
    print("\n" + md)


if __name__ == "__main__":
    main()
