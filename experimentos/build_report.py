#!/usr/bin/env python3
# -*- coding: utf-8 -*-
from reportlab.lib.pagesizes import A4
from reportlab.lib.units import cm
from reportlab.lib import colors
from reportlab.lib.styles import getSampleStyleSheet, ParagraphStyle
from reportlab.lib.enums import TA_JUSTIFY, TA_CENTER
from reportlab.platypus import (SimpleDocTemplate, Paragraph, Spacer, Image,
                                Table, TableStyle, PageBreak)

OUT = "/root/gbn/experimentos"
PDF = "/root/gbn/RELATORIO.pdf"

styles = getSampleStyleSheet()
styles.add(ParagraphStyle("Just", parent=styles["Normal"], alignment=TA_JUSTIFY,
                          fontSize=10.5, leading=15, spaceAfter=6))
styles.add(ParagraphStyle("H1c", parent=styles["Heading1"], fontSize=15,
                          spaceBefore=10, spaceAfter=6, textColor=colors.HexColor("#1a3c5e")))
styles.add(ParagraphStyle("H2c", parent=styles["Heading2"], fontSize=12.5,
                          spaceBefore=8, spaceAfter=4, textColor=colors.HexColor("#21618c")))
styles.add(ParagraphStyle("TituloCapa", parent=styles["Title"], fontSize=20, leading=26))
styles.add(ParagraphStyle("Sub", parent=styles["Normal"], alignment=TA_CENTER,
                          fontSize=12, textColor=colors.HexColor("#555555")))
styles.add(ParagraphStyle("Cap", parent=styles["Normal"], alignment=TA_CENTER,
                          fontSize=9, textColor=colors.HexColor("#666666"), spaceAfter=10))
styles.add(ParagraphStyle("Cod", parent=styles["Code"], fontSize=8.5, leading=11,
                          backColor=colors.HexColor("#f4f4f4"), leftIndent=6))

S = styles
story = []

def P(t, st="Just"): story.append(Paragraph(t, S[st]))
def SP(h=8): story.append(Spacer(1, h))

# ===================== CAPA =====================
SP(60)
P("Transferência Confiável de Arquivos<br/>com o Protocolo Go-Back-N sobre UDP", "TituloCapa")
SP(10)
P("Relatório Técnico — Redes de Computadores", "Sub")
P("Implementação em Java baseada no Capítulo 3 de Kurose &amp; Ross", "Sub")
SP(30)
P("Resumo", "H2c")
P("Este trabalho implementa, em Java puro sobre sockets UDP, o protocolo de "
  "transferência confiável <b>Go-Back-N (GBN)</b>. Como o UDP não oferece garantias "
  "de entrega, ordenação ou controle de fluxo, toda a confiabilidade — números de "
  "sequência, ACKs cumulativos, temporizador único, janela deslizante e retransmissão "
  "em bloco — foi construída na camada de aplicação, seguindo fielmente as máquinas de "
  "estados finitos (FSMs) do emissor e do receptor apresentadas no livro. O sistema "
  "transfere arquivos binários arbitrários, simula perda de pacotes de forma controlada "
  "e verifica a integridade do arquivo recebido por hash MD5. São apresentados "
  "experimentos variando o tamanho da janela N e a probabilidade de perda p, com análise "
  "dos resultados.")
story.append(PageBreak())

# ===================== 1. INTRODUÇÃO =====================
P("1. Introdução e Objetivos", "H1c")
P("A transferência confiável de dados é um dos problemas centrais de redes de "
  "computadores. Sobre um canal não confiável como o UDP, pacotes podem ser perdidos, "
  "duplicados ou chegar fora de ordem. O protocolo Go-Back-N resolve isso permitindo que "
  "o emissor mantenha até <b>N</b> pacotes não confirmados em trânsito (a janela de "
  "transmissão), enquanto o receptor aceita apenas pacotes <b>em ordem</b> e confirma com "
  "ACKs cumulativos. O objetivo deste trabalho é levar esse modelo teórico para um "
  "programa funcional que transfere arquivos reais entre dois hosts.")
P("Os objetivos específicos foram: (i) implementar as FSMs do emissor e do receptor; "
  "(ii) garantir a transferência correta de arquivos binários de qualquer tipo; "
  "(iii) simular perda de pacotes para exercitar o mecanismo de retransmissão; "
  "(iv) coletar estatísticas e analisar o impacto de N e de p no desempenho.")

# ===================== 2. ARQUITETURA =====================
P("2. Arquitetura e Decisões de Projeto", "H1c")
P("O sistema é composto por três classes Java, sem nenhuma biblioteca externa além do "
  "JDK padrão:", "Just")
P("<b>Pacote.java</b> — define o formato do datagrama e concentra a montagem "
  "(campos → bytes) e a desmontagem (bytes → campos) usando <font face='Courier'>ByteBuffer</font>. "
  "Centralizar o formato em uma única classe evita divergências entre emissor e receptor.")
P("<b>Emissor.java</b> — implementa a FSM do emissor com janela deslizante. "
  "<b>Receptor.java</b> — implementa a FSM do receptor e a simulação de perda.")

P("2.1 Formato do datagrama", "H2c")
tabela_fmt = [
    ["Campo", "Tamanho", "Descrição"],
    ["tipo", "1 byte", "0=DATA, 1=ACK, 2=HANDSHAKE, 3=FIN"],
    ["num_seq", "4 bytes (int)", "número de sequência (pacotes DATA)"],
    ["num_ack", "4 bytes (int)", "número de confirmação (pacotes ACK)"],
    ["tam_dados", "2 bytes (short)", "bytes válidos no payload"],
    ["dados", "até 1024 bytes", "payload (bytes do arquivo)"],
]
t = Table(tabela_fmt, colWidths=[3*cm, 3.2*cm, 9.3*cm])
t.setStyle(TableStyle([
    ("BACKGROUND", (0,0), (-1,0), colors.HexColor("#1a3c5e")),
    ("TEXTCOLOR", (0,0), (-1,0), colors.white),
    ("FONTSIZE", (0,0), (-1,-1), 9),
    ("GRID", (0,0), (-1,-1), 0.4, colors.grey),
    ("ROWBACKGROUNDS", (0,1), (-1,-1), [colors.white, colors.HexColor("#eef3f8")]),
    ("VALIGN", (0,0), (-1,-1), "MIDDLE"),
    ("FONTNAME", (0,1), (0,-1), "Courier"),
]))
story.append(t)
P("Tabela 1 — Cabeçalho fixo de 11 bytes mais o payload.", "Cap")

P("2.2 Variáveis do protocolo", "H2c")
P("No emissor: <b>base</b> (número de sequência do pacote mais antigo não confirmado), "
  "<b>nextseqnum</b> (próximo número a ser usado) e <b>N</b> (tamanho da janela). "
  "No receptor: <b>expectedseqnum</b> (próximo número esperado, sempre em ordem). "
  "A condição para enviar um novo pacote é <font face='Courier'>nextseqnum &lt; base + N</font>.")

P("2.3 Concorrência (fiel à FSM do emissor)", "H2c")
P("A FSM do emissor reage a três eventos que são naturalmente concorrentes: chamada da "
  "camada de aplicação (enviar novo pacote), chegada de ACK e timeout. Por isso o emissor "
  "usa três fluxos: a <b>thread principal</b> envia novos pacotes enquanto há espaço na "
  "janela; a <b>thread de ACKs</b> recebe confirmações e avança a base; e a <b>thread de "
  "timer</b> detecta o timeout e dispara a retransmissão. As variáveis compartilhadas "
  "(base, nextseqnum e o temporizador) são protegidas por um objeto de lock com blocos "
  "<font face='Courier'>synchronized</font>, e <font face='Courier'>wait()/notifyAll()</font> "
  "evitam espera ocupada (busy-wait).")

P("2.4 Temporizador único", "H2c")
P("Como manda o GBN, há um único temporizador associado ao pacote <b>base</b>. Ele é "
  "iniciado quando o primeiro pacote da janela é enviado, reiniciado quando um ACK avança "
  "a base mas ainda há pendências, e cancelado quando não há mais pacotes não confirmados "
  "(base == nextseqnum). Em um timeout, <b>todos</b> os pacotes de base até nextseqnum−1 "
  "são retransmitidos — o comportamento que dá nome ao protocolo.")

story.append(PageBreak())

# ===================== 3. SIMULAÇÃO DE PERDA =====================
P("3. Simulação de Perda de Pacotes", "H1c")
P("Como os testes ocorrem em uma rede local (ou em localhost), a perda real é "
  "praticamente nula. Para exercitar o GBN, o <b>receptor</b> simula perdas: para cada "
  "pacote recebido <b>correto e em ordem</b>, sorteia um número r ∈ [0,1); se "
  "<font face='Courier'>r &lt; p</font>, o pacote é descartado em silêncio (sem enviar "
  "ACK), como se nunca tivesse chegado. O emissor então sofre timeout e retransmite.")
P("Um ponto importante de projeto: a simulação atua <b>somente</b> sobre pacotes que "
  "chegariam corretamente em ordem. Pacotes que já chegam fora de ordem são descartados "
  "pela própria lógica do GBN e <b>não</b> entram na contabilidade de perda simulada. "
  "Assim, pela Lei dos Grandes Números, a taxa de perda efetiva tende a p à medida que "
  "o número de pacotes cresce — o que foi confirmado nos testes (ex.: p=0,20 configurado "
  "resultou em taxa efetiva ≈ 0,187 numa transferência de ~196 pacotes).")

# ===================== 4. TESTES =====================
P("4. Testes Realizados", "H1c")
P("A validação foi incremental. Primeiro, com <b>p = 0,0</b>, confirmou-se a "
  "transferência básica: o arquivo recebido é idêntico ao original (mesmo MD5, "
  "<font face='Courier'>cmp</font> sem diferenças) e nenhuma retransmissão ocorre. "
  "Em seguida, ativou-se a perda e verificou-se que, mesmo com 20%–30% de pacotes "
  "descartados, o arquivo final continua <b>bit a bit idêntico</b> ao original, "
  "comprovando a correção do mecanismo de retransmissão. Os testes usaram arquivos "
  "binários gerados aleatoriamente (/dev/urandom), o caso mais exigente de integridade.")
P("Em <b>todas</b> as configurações testadas a integridade foi preservada (MD5 do "
  "emissor igual ao do receptor). A seguir, os experimentos quantitativos.")

P("4.1 Impacto do tamanho da janela N", "H2c")
P("Arquivo de 50 KB (≈ 49 pacotes), perda fixa p = 0,10, média de 3 execuções por ponto.")
tabela_N = [
    ["N", "Tempo médio (s)", "Retransmissões (média)", "Integridade"],
    ["1", "1,873", "6,0", "OK"],
    ["2", "2,263", "14,7", "OK"],
    ["4", "1,766", "21,3", "OK"],
    ["8", "2,143", "54,0", "OK"],
    ["16", "1,789", "59,0", "OK"],
    ["32", "1,465", "90,0", "OK"],
]
tN = Table(tabela_N, colWidths=[2*cm, 4.5*cm, 5.5*cm, 3.5*cm])
tN.setStyle(TableStyle([
    ("BACKGROUND", (0,0), (-1,0), colors.HexColor("#1a3c5e")),
    ("TEXTCOLOR", (0,0), (-1,0), colors.white),
    ("FONTSIZE", (0,0), (-1,-1), 9),
    ("ALIGN", (0,0), (-1,-1), "CENTER"),
    ("GRID", (0,0), (-1,-1), 0.4, colors.grey),
    ("ROWBACKGROUNDS", (0,1), (-1,-1), [colors.white, colors.HexColor("#eef3f8")]),
]))
story.append(tN)
P("Tabela 2 — Variação de N com p = 0,10.", "Cap")
story.append(Image(f"{OUT}/grafico_N.png", width=15*cm, height=9*cm))
P("Figura 1 — Retransmissões e tempo em função de N.", "Cap")

story.append(PageBreak())

P("4.2 Impacto da probabilidade de perda p", "H2c")
P("Arquivo de 50 KB, janela fixa N = 8, média de 3 execuções por ponto.")
tabela_P = [
    ["p", "Tempo médio (s)", "Retransmissões (média)", "Integridade"],
    ["0,00", "0,040", "0,0", "OK"],
    ["0,05", "0,738", "15,3", "OK"],
    ["0,10", "1,952", "48,0", "OK"],
    ["0,20", "2,362", "58,3", "OK"],
    ["0,30", "6,720", "171,3", "OK"],
]
tP = Table(tabela_P, colWidths=[2*cm, 4.5*cm, 5.5*cm, 3.5*cm])
tP.setStyle(TableStyle([
    ("BACKGROUND", (0,0), (-1,0), colors.HexColor("#1a3c5e")),
    ("TEXTCOLOR", (0,0), (-1,0), colors.white),
    ("FONTSIZE", (0,0), (-1,-1), 9),
    ("ALIGN", (0,0), (-1,-1), "CENTER"),
    ("GRID", (0,0), (-1,-1), 0.4, colors.grey),
    ("ROWBACKGROUNDS", (0,1), (-1,-1), [colors.white, colors.HexColor("#eef3f8")]),
]))
story.append(tP)
P("Tabela 3 — Variação de p com N = 8.", "Cap")
story.append(Image(f"{OUT}/grafico_p.png", width=15*cm, height=9*cm))
P("Figura 2 — Retransmissões e tempo em função de p.", "Cap")

# ===================== 5. ANÁLISE =====================
P("5. Análise dos Resultados", "H1c")
P("<b>Efeito de p (Tabela 3, Figura 2):</b> tanto o tempo quanto o número de "
  "retransmissões crescem rapidamente com a probabilidade de perda. Com p = 0 não há "
  "retransmissão e a transferência é quase instantânea; com p = 0,30 o tempo cresce mais "
  "de 150× e as retransmissões disparam. Isso é esperado, pois cada pacote perdido obriga "
  "o emissor a reenviar toda a janela a partir da base.")
P("<b>Efeito de N (Tabela 2, Figura 1):</b> o resultado mais instrutivo é que, sob perda, "
  "<b>aumentar N aumenta o número de retransmissões</b>. Isso evidencia a principal "
  "fraqueza do Go-Back-N: quando um pacote se perde, todos os pacotes seguintes da janela "
  "(mesmo os que chegaram bem) são descartados pelo receptor e precisam ser reenviados. "
  "Quanto maior a janela, mais pacotes são desperdiçados a cada perda. O tempo total, "
  "porém, varia pouco com N neste cenário, porque em localhost não há atraso de propagação "
  "para a janela maior 'esconder' — o ganho de pipelining é pequeno e o desperdício de "
  "retransmissão o anula. É justamente esse desperdício que motiva o protocolo Selective "
  "Repeat, que retransmite apenas os pacotes efetivamente perdidos.")
P("<b>Integridade:</b> em 100% das execuções o arquivo recebido foi idêntico ao original "
  "(MD5 coincidente), inclusive sob 30% de perda — o que confirma a correção do protocolo.")

# ===================== 6. DIFICULDADES =====================
P("6. Dificuldades Encontradas", "H1c")
P("A principal dificuldade foi a <b>sincronização entre as threads</b> do emissor: a "
  "thread de ACKs e a thread de timer alteram as mesmas variáveis (base, nextseqnum, "
  "temporizador) que a thread principal lê. A solução foi proteger todo acesso com um "
  "único objeto de lock e usar <font face='Courier'>wait()/notifyAll()</font> para a "
  "thread principal dormir quando a janela está cheia e ser acordada quando um ACK a "
  "esvazia. Outro cuidado foi <b>encerrar o programa</b> de forma limpa: o "
  "<font face='Courier'>receive()</font> da thread de ACKs fica bloqueado, e fechar o "
  "socket ao final gera a exceção que termina a thread naturalmente. Por fim, como o UDP "
  "não garante a entrega nem do FIN, ele é enviado algumas vezes; o receptor também "
  "encerra ao completar o número de bytes esperado, tornando o fim robusto.")

# ===================== 7. CONCLUSÃO =====================
P("7. Conclusão", "H1c")
P("O trabalho implementou com sucesso o Go-Back-N sobre UDP, fiel às FSMs de Kurose &amp; "
  "Ross, transferindo arquivos binários de qualquer tipo com integridade garantida por "
  "MD5. A simulação de perda permitiu validar a retransmissão e medir o comportamento do "
  "protocolo. Os experimentos confirmaram dois pontos teóricos centrais: o custo cresce "
  "com a perda, e janelas maiores ampliam o desperdício de retransmissão característico do "
  "GBN — limitação que o Selective Repeat resolve. O código, organizado em três classes "
  "comentadas, atende a todos os requisitos obrigatórios e aos desejáveis (verificação "
  "por hash e análise de N).")

doc = SimpleDocTemplate(PDF, pagesize=A4,
                        leftMargin=2*cm, rightMargin=2*cm,
                        topMargin=1.8*cm, bottomMargin=1.8*cm,
                        title="Relatorio GBN sobre UDP")
doc.build(story)
print("PDF gerado:", PDF)
