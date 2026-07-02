# Transferência Confiável de Arquivos com Go-Back-N sobre UDP

Implementação em Java (apenas o JDK, sem bibliotecas externas) do
protocolo de transferência confiável **Go-Back-N (GBN)**, construído sobre
sockets UDP (`DatagramSocket` / `DatagramPacket`).

Como o UDP não garante entrega nem ordem, toda a confiabilidade — números de
sequência, ACKs cumulativos, janela deslizante, temporizador único e
retransmissão — é implementada pela própria aplicação.

## Estrutura do projeto

```
GBN/
├── Pacote.java       # formato do datagrama (monta/desmonta os bytes)
├── Emissor.java      # lado emissor (janela deslizante, timer, retransmissão)
├── Receptor.java     # lado receptor (aceita em ordem + simulação de perda)
├── experimentos/     # scripts e gráficos usados no relatório
└── Relatório - Transferência Confiável de Arquivos com o Protocolo GBN.pdf
```

## Requisitos

- **JDK 8 ou superior** (`javac` e `java`). Nenhuma biblioteca externa.

Pode ser verificado com:

```bash
javac -version
```

Se aparecer "command not found", instale o JDK (Ubuntu/Debian):

```bash
sudo apt install default-jdk
```

## Compilação

Na pasta do projeto, compile os três arquivos:

```bash
javac Pacote.java Receptor.java Emissor.java
```

Se nenhuma mensagem de erro aparecer, a compilação funcionou (serão gerados os
arquivos `.class`).

## Execução

São necessários **dois terminais**. Inicie sempre o Receptor primeiro,
ele fica escutando e só então o Emissor consegue fazer o handshake.

> **Atenção:** o Receptor atende a uma transferência por execução. Ao
> terminar, ele imprime as estatísticas e encerra. Para enviar outro arquivo,
> execute `java Receptor` novamente.

### Terminal 1 — Receptor

```bash
java Receptor [porta]
```

- A `porta` é opcional; o padrão é **5000**.
- Ele imprime `[Receptor] Aguardando na porta UDP 5000 ...` e fica
   esperando.

### Terminal 2 — Emissor

```bash
java Emissor <arquivo_origem> <IP_destino>:<path_destino> <N> <prob_perda>
```

| Argumento        | Significado                                                          |
|------------------|----------------------------------------------------------------------|
| `arquivo_origem` | arquivo a enviar (qualquer tipo: imagem, PDF, binário...)            |
| `IP_destino`     | IP onde o Receptor está rodando (`127.0.0.1` na mesma máquina)       |
| `path_destino`   | caminho onde o Receptor vai **salvar** o arquivo                     |
| `N`              | tamanho da janela: pacotes que podem ficar sem ACK ao mesmo tempo    |
| `prob_perda`     | probabilidade de perda simulada, entre `0.0` e `1.0`                 |

> A porta de destino é **fixada em 5000** dentro do `Emissor.java`
> (variável `portaDestino`). Se rodar o Receptor em outra porta, altere esse
> valor no código e recompile.

## Exemplo de uso:

**1. Crie um arquivo de teste de 1 MB:**

```bash
head -c 1M /dev/urandom > /tmp/teste.bin
```

**2. Terminal 1 — suba o Receptor:**

```bash
java Receptor 5000
```

**3. Terminal 2 — envie sem perda primeiro (validação básica):**

```bash
java Emissor /tmp/teste.bin 127.0.0.1:/tmp/recebido.bin 8 0.0
```

Sem perda, a transferência conclui com **0 retransmissões**.

**4. Teste com perda (o GBN em ação):**

Suba o Receptor de novo no Terminal 1 e, no Terminal 2:

```bash
java Emissor /tmp/teste.bin 127.0.0.1:/tmp/recebido.bin 8 0.10
```

Com 10% de perda simulada, o Emissor mostra as retransmissões por timeout e
o Receptor mostra os pacotes descartados (perda simulada) e fora de ordem.

**5. Confira a integridade:**

```bash
md5sum /tmp/teste.bin /tmp/recebido.bin
```

Os dois hashes devem ser iguais. Os programas também imprimem o MD5 de
cada lado nas estatísticas finais, eles devem bater.

**6. Varie N para observar o efeito da janela:**

Reiniciando o Receptor a cada envio, compare tempo e retransmissões:

```bash
java Emissor /tmp/teste.bin 127.0.0.1:/tmp/recebido.bin 1  0.10
java Emissor /tmp/teste.bin 127.0.0.1:/tmp/recebido.bin 16 0.10
java Emissor /tmp/teste.bin 127.0.0.1:/tmp/recebido.bin 32 0.10
```

A análise completa da variação de `N` e de `p` está no relatório em PDF e
pode ser reproduzida com os scripts da pasta `experimentos/`.

## Como funciona

**Emissor**
- Divide o arquivo em pacotes de até **1024 bytes** de payload, numerados em sequência.
- Envia um **HANDSHAKE** com os parâmetros da sessão (perda, tamanho, destino) e espera confirmação.
- Mantém a janela deslizante `[base, base+N)` com **um único temporizador** (associado ao pacote `base`).
- Ao receber um **ACK cumulativo** `n`, avança `base = n + 1`.
- Em **timeout**, retransmite **todos** os pacotes de `base` a `nextseqnum − 1` — daí o nome *Go-Back-N*.
- Ao final, envia **FIN** (repetido algumas vezes, já que o UDP pode perdê-lo) e imprime as estatísticas: envios, retransmissões, ACKs, tempo, throughput e MD5.

**Receptor**
- Espera o HANDSHAKE e inicia a sessão.
- Aceita **apenas pacotes em ordem** (`seqnum == expectedseqnum`); fora de ordem são descartados e o **último ACK é reenviado**.
- **Simula perda**: para cada pacote correto em ordem, sorteia `r ∈ [0,1)`; se `r < p`, descarta em silêncio (sem ACK), forçando o timeout e a retransmissão no Emissor.
- Salva o arquivo no caminho recebido e imprime as estatísticas: aceitos, descartados por perda, fora de ordem, taxa de perda efetiva, tempo e MD5.

## Formato do datagrama

Cabeçalho fixo de **11 bytes** seguido do payload (montagem em `Pacote.java`,
com `ByteBuffer` em ordem big-endian):

| Campo       | Tamanho         | Descrição                              |
|-------------|-----------------|-----------------------------------------|
| `tipo`      | 1 byte          | 0=DATA, 1=ACK, 2=HANDSHAKE, 3=FIN      |
| `num_seq`   | 4 bytes (int)   | número de sequência (pacotes DATA)     |
| `num_ack`   | 4 bytes (int)   | número de confirmação (pacotes ACK)    |
| `tam_dados` | 2 bytes (short) | bytes válidos no payload               |
| `dados`     | até 1024 bytes  | payload (bytes do arquivo)             |

## Problemas comuns

- **"Address already in use":** ficou um Receptor antigo segurando a porta.
  Encerre-o (`pkill -f 'java Receptor'`) e suba um novo.
- **O Emissor não recebe resposta ao handshake:** confirme que o Receptor
  foi iniciado **antes** do Emissor e está na porta **5000**.
