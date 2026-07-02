#!/usr/bin/env python3
import csv, matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt

TMP = "/tmp/gbn_test"
OUT = "/root/gbn/experimentos"

def ler(path):
    with open(path) as f:
        return list(csv.DictReader(f))

# ---- Experimento N ----
dN = ler(f"{TMP}/exp_N.csv")
Ns   = [int(r["N"]) for r in dN]
tN   = [float(r["tempo_s"]) for r in dN]
rN   = [float(r["retransmissoes"]) for r in dN]

fig, ax1 = plt.subplots(figsize=(7,4.2))
ax1.set_xscale("log", base=2)
ax1.set_xticks(Ns); ax1.set_xticklabels(Ns)
ax1.plot(Ns, rN, "o-", color="#c0392b", label="Retransmissões")
ax1.set_xlabel("Tamanho da janela N (escala log2)")
ax1.set_ylabel("Retransmissões", color="#c0392b")
ax1.tick_params(axis="y", labelcolor="#c0392b")
ax2 = ax1.twinx()
ax2.plot(Ns, tN, "s--", color="#2471a3", label="Tempo (s)")
ax2.set_ylabel("Tempo de transferência (s)", color="#2471a3")
ax2.tick_params(axis="y", labelcolor="#2471a3")
plt.title("Impacto de N (arquivo 50 KB, perda p=0,10)")
fig.tight_layout()
plt.savefig(f"{OUT}/grafico_N.png", dpi=130)
plt.close()

# ---- Experimento p ----
dP = ler(f"{TMP}/exp_P.csv")
ps  = [float(r["p"]) for r in dP]
tP  = [float(r["tempo_s"]) for r in dP]
rP  = [float(r["retransmissoes"]) for r in dP]

fig, ax1 = plt.subplots(figsize=(7,4.2))
ax1.plot(ps, rP, "o-", color="#c0392b", label="Retransmissões")
ax1.set_xlabel("Probabilidade de perda p")
ax1.set_ylabel("Retransmissões", color="#c0392b")
ax1.tick_params(axis="y", labelcolor="#c0392b")
ax2 = ax1.twinx()
ax2.plot(ps, tP, "s--", color="#2471a3", label="Tempo (s)")
ax2.set_ylabel("Tempo de transferência (s)", color="#2471a3")
ax2.tick_params(axis="y", labelcolor="#2471a3")
plt.title("Impacto da perda p (arquivo 50 KB, janela N=8)")
fig.tight_layout()
plt.savefig(f"{OUT}/grafico_p.png", dpi=130)
plt.close()
print("graficos gerados")
