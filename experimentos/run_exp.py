#!/usr/bin/env python3
import subprocess, time, re, os, statistics, csv, signal

SRC = os.path.expanduser("~/gbn/src")
TMP = "/tmp/gbn_test"
ARQ = f"{TMP}/exp.bin"
REPS = 3

def roda(N, p):
    out = f"{TMP}/out_run.bin"
    r = subprocess.Popen(["java", "Receptor", "5000"], cwd=SRC,
                         stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    time.sleep(0.6)
    e = subprocess.run(["java", "Emissor", ARQ, f"127.0.0.1:{out}", str(N), str(p)],
                       cwd=SRC, capture_output=True, text=True)
    time.sleep(0.3)
    try: r.wait(timeout=3)
    except Exception: r.kill()
    txt = e.stdout
    tempo = float(re.search(r"Tempo de transferencia\s*:\s*([0-9.]+)", txt).group(1))
    retr = int(re.search(r"Retransmissoes \(por timeout\):\s*(\d+)", txt).group(1))
    # integridade
    ok = subprocess.run(["cmp", "-s", ARQ, out]).returncode == 0
    return tempo, retr, ok

def media(N, p):
    ts, rs, oks = [], [], []
    for _ in range(REPS):
        t, r, ok = roda(N, p)
        ts.append(t); rs.append(r); oks.append(ok)
    return statistics.mean(ts), statistics.mean(rs), all(oks)

# Experimento 1: varia N com p fixo
with open(f"{TMP}/exp_N.csv", "w", newline="") as f:
    w = csv.writer(f); w.writerow(["N","p","tempo_s","retransmissoes","integridade"])
    for N in [1,2,4,8,16,32]:
        t, r, ok = media(N, 0.10)
        w.writerow([N, 0.10, round(t,3), round(r,1), "OK" if ok else "FALHA"])
        print(f"N={N:2d} p=0.10 -> tempo={t:.3f}s retr={r:.1f} {'OK' if ok else 'FALHA'}")

# Experimento 2: varia p com N fixo
with open(f"{TMP}/exp_P.csv", "w", newline="") as f:
    w = csv.writer(f); w.writerow(["N","p","tempo_s","retransmissoes","integridade"])
    for p in [0.0,0.05,0.10,0.20,0.30]:
        t, r, ok = media(8, p)
        w.writerow([8, p, round(t,3), round(r,1), "OK" if ok else "FALHA"])
        print(f"N=8 p={p:.2f} -> tempo={t:.3f}s retr={r:.1f} {'OK' if ok else 'FALHA'}")

print("Concluido.")
