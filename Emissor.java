import java.io.File;
import java.io.FileInputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Emissor.java
 * ------------
 * Lado EMISSOR do protocolo Go-Back-N (GBN).
 *
 * Uso:
 *   java Emissor <arquivo_origem> <IP_destino>:<path_destino> <tamanho_janela> <prob_perda>
 *
 * Exemplo:
 *   java Emissor /home/alisson/foto.jpg 127.0.0.1:/tmp/foto_recebida.jpg 8 0.10
 *
 * Implementa a FSM do emissor GBN com janela deslizante de tamanho N:
 *   - "base"       = numero de sequencia do pacote mais antigo NAO confirmado.
 *   - "nextseqnum" = proximo numero de sequencia a ser usado.
 *   - Pode haver ate N pacotes em transito (nextseqnum < base + N).
 *   - Um UNICO temporizador acompanha o pacote "base".
 *   - Ao receber ACK cumulativo n: base = n + 1 (cancela/reinicia o timer).
 *   - Em timeout: retransmite TODOS os pacotes de base ate nextseqnum-1.
 *
 * Para isso usamos 3 fluxos concorrentes (como sugere o livro):
 *   - Thread principal : envia novos pacotes enquanto houver espaco na janela.
 *   - Thread de ACKs   : recebe ACKs e avanca a base.
 *   - Thread de timer  : detecta timeout e dispara a retransmissao.
 * As variaveis compartilhadas (base, nextseqnum, timer) sao protegidas pelo
 * objeto "lock" usando blocos synchronized.
 */
public class Emissor {

    static final int TIMEOUT_MS = 300; // tempo do temporizador

    // ---- Estado compartilhado entre as threads (protegido por "lock") ----
    static final Object lock = new Object();
    static int base = 0;
    static int nextseqnum = 0;
    static boolean timerLigado = false;
    static long timerInicio = 0;

    static byte[][] pacotes;       // pacotes enviados e
    static int total;              // total de pacotes
    static DatagramSocket socket;
    static InetAddress destino;
    static int portaDestino;
    static volatile boolean terminado = false;

    // ---- Estatisticas ----
    static int pacotesEnviados = 0;   // último primeiro envio
    static int retransmissoes = 0;    // reenvios por timeout
    static int acksRecebidos = 0;

    public static void main(String[] args) throws Exception {
        if (args.length != 4) {
            System.out.println("Uso: java Emissor <arquivo_origem> <IP>:<path_destino> <N> <prob_perda>");
            System.out.println("Ex.: java Emissor foto.jpg 127.0.0.1:/tmp/foto.jpg 8 0.10");
            return;
        }

        // leitura das informações de inicialização do programa
        String arquivoOrigem = args[0];
        String destinoCompleto = args[1];           // "IP:/caminho/arquivo"
        int N = Integer.parseInt(args[2]);          // tamanho da janela
        double probPerda = Double.parseDouble(args[3]);

        int doisPontos = destinoCompleto.indexOf(':');
        String ipDestino = destinoCompleto.substring(0, doisPontos);
        String caminhoDestino = destinoCompleto.substring(doisPontos + 1);

        // Porta UDP do receptor, fixada em 5000.
        portaDestino = 5000;
        destino = InetAddress.getByName(ipDestino);

        // segmenta o arquivo de 1MB para caber nos pacotes
        File f = new File(arquivoOrigem);
        long tamanhoArquivo = f.length();
        byte[] conteudo = new byte[(int) tamanhoArquivo];
        try (FileInputStream in = new FileInputStream(f)) {
            int lidos = 0;
            while (lidos < conteudo.length) {
                int n = in.read(conteudo, lidos, conteudo.length - lidos);
                if (n < 0) break;
                lidos += n;
            }
        }

        total = (int) Math.ceil((double) tamanhoArquivo / Pacote.PAYLOAD);
        pacotes = new byte[total][];
        for (int i = 0; i < total; i++) {
            int inicio = i * Pacote.PAYLOAD;
            int tam = Math.min(Pacote.PAYLOAD, conteudo.length - inicio);
            Pacote p = new Pacote(Pacote.DATA, i, 0, sub(conteudo, inicio, tam), tam);
            pacotes[i] = p.paraBytes();
        }

        // verificação de envio bem sucedida
        String md5Origem = md5(conteudo);

        socket = new DatagramSocket();
        System.out.println("[Emissor] Arquivo: " + arquivoOrigem + " (" + tamanhoArquivo + " bytes)");
        System.out.println("[Emissor] Pacotes a enviar: " + total + " | Janela N=" + N
                + " | prob_perda=" + probPerda);
        System.out.println("[Emissor] MD5 origem: " + md5Origem);

        // HANDSHAKE: envia parametros e espera o receptor confirmar
        fazerHandshake(probPerda, tamanhoArquivo, caminhoDestino);

        //ativa os controles de ACK e de timeout
        Thread threadAcks = new Thread(Emissor::receberAcks, "thread-acks");
        Thread threadTimer = new Thread(Emissor::loopTimer, "thread-timer");
        threadAcks.start();
        threadTimer.start();

        long inicioTransferencia = System.currentTimeMillis();
        int proximoMarcoProgresso = 0;

        //envio enquanto a janela permitir -----
        synchronized (lock) {
            while (base < total) {
                // Envia tudo o que couber na janela [base, base+N).
                while (nextseqnum < base + N && nextseqnum < total) {
                    enviarData(nextseqnum);
                    pacotesEnviados++;
                    if (base == nextseqnum) iniciarTimer(); // primeiro pacote da janela liga o timer
                    nextseqnum++;
                }
                // spera um ACK avancar a base ou o timer retransmitir.
                lock.wait();
            }
        }

        long fimTransferencia = System.currentTimeMillis();
        terminado = true;

        // Manda o sinal de fim  várias vezes pro receptor não ficar esperando à toa,  o UDP pode perder pacotes
        Pacote fin = new Pacote(Pacote.FIN, 0, 0, null, 0);
        for (int i = 0; i < 10; i++) {
            enviarPacote(fin);
            Thread.sleep(5);
        }

        socket.close(); // encerra o receive() bloqueado na thread de ACKs

        // ----- Estatisticas finais -----
        double segundos = (fimTransferencia - inicioTransferencia) / 1000.0;
        double throughputKbps = (segundos > 0)
                ? (tamanhoArquivo * 8.0 / 1000.0) / segundos : 0.0;

        System.out.println();
        System.out.println("========== ESTATISTICAS (EMISSOR) ==========");
        System.out.println("Pacotes DATA (1a vez)       : " + pacotesEnviados);
        System.out.println("Retransmissoes (por timeout): " + retransmissoes);
        System.out.println("Total de envios DATA        : " + (pacotesEnviados + retransmissoes));
        System.out.println("ACKs recebidos              : " + acksRecebidos);
        System.out.printf ("Tempo de transferencia      : %.3f s%n", segundos);
        System.out.printf ("Throughput estimado         : %.1f kbps%n", throughputKbps);
        System.out.println("MD5 origem                  : " + md5Origem);
        System.out.println("============================================");
    }

    //  HANDSHAKE
    private static void fazerHandshake(double prob, long tamanho, String caminho) throws Exception {
        // Monta o payload do handshake: prob(8) + tamanho(8) + tamCaminho(4) + caminho.
        byte[] caminhoBytes = caminho.getBytes(StandardCharsets.UTF_8);
        ByteBuffer bb = ByteBuffer.allocate(8 + 8 + 4 + caminhoBytes.length);
        bb.putDouble(prob);
        bb.putLong(tamanho);
        bb.putInt(caminhoBytes.length);
        bb.put(caminhoBytes);
        byte[] payload = bb.array();

        Pacote hs = new Pacote(Pacote.HANDSHAKE, 0, 0, payload, payload.length);

        byte[] buffer = new byte[Pacote.HEADER + Pacote.PAYLOAD];
        socket.setSoTimeout(500); // espera no maximo 500ms pela resposta

        for (int tentativa = 1; tentativa <= 20; tentativa++) {
            enviarPacote(hs);
            try {
                DatagramPacket dp = new DatagramPacket(buffer, buffer.length);
                socket.receive(dp);
                Pacote resp = Pacote.deBytes(dp.getData(), dp.getLength());
                if (resp.tipo == Pacote.HANDSHAKE) {
                    System.out.println("[Emissor] Handshake confirmado pelo receptor.");
                    socket.setSoTimeout(0); // a partir daqui, receive sem timeout
                    return;
                }
            } catch (SocketTimeoutException e) {
                System.out.println("[Emissor] Handshake sem resposta, tentando de novo (" + tentativa + ")...");
            }
        }
        socket.close();
        throw new RuntimeException("Receptor nao respondeu ao handshake. Ele esta rodando?");
    }


    //  THREAD DE ACKs: recebe confirmacoes e avanca a base da janela

    private static void receberAcks() {
        byte[] buffer = new byte[Pacote.HEADER + Pacote.PAYLOAD];
        try {
            while (!terminado) {
                DatagramPacket dp = new DatagramPacket(buffer, buffer.length);
                socket.receive(dp); // bloqueia ate chegar um ACK
                Pacote p = Pacote.deBytes(dp.getData(), dp.getLength());
                if (p.tipo != Pacote.ACK) continue;

                synchronized (lock) {
                    acksRecebidos++;
                    // Confirma o pacote atual e todos os anteriores
                    if (p.numAck >= base) {
                        base = p.numAck + 1;
                        if (base == nextseqnum) {
                            pararTimer();
                        } else {
                            reiniciarTimer();  // ainda ha pendentes: reinicia
                        }
                        lock.notifyAll();      // Avisa a thread principal para reavaliar a janela
                    }
                }
            }
        } catch (Exception e) {
            // socket.close() no fim gera excecao aqui; e o termino normal.
        }
    }


    // detector do timeout e retransmite a janela inteira

    private static void loopTimer() {
        try {
            while (!terminado) {
                Thread.sleep(10); // Pausa curta para aliviar o uso de CPU
                synchronized (lock) {
                    if (timerLigado && (System.currentTimeMillis() - timerInicio) >= TIMEOUT_MS) {
                        // TIMEOUT ativou
                        for (int i = base; i < nextseqnum; i++) {
                            enviarData(i);
                            retransmissoes++;
                        }
                        timerInicio = System.currentTimeMillis(); // reinicia o timer
                    }
                }
            }
        } catch (Exception e) {
            // termino normal
        }
    }


    //  Funcoes auxiliares do temporizador
    //  chamadas com "lock" preso

    private static void iniciarTimer() {
        timerLigado = true;
        timerInicio = System.currentTimeMillis();
    }
    private static void reiniciarTimer() {
        timerLigado = true;
        timerInicio = System.currentTimeMillis();
    }
    private static void pararTimer() {
        timerLigado = false;
    }


    //  Envio de pacotes

    private static void enviarData(int seq) throws Exception {
        byte[] bytes = pacotes[seq];
        socket.send(new DatagramPacket(bytes, bytes.length, destino, portaDestino));
    }
    private static void enviarPacote(Pacote p) throws Exception {
        byte[] bytes = p.paraBytes();
        socket.send(new DatagramPacket(bytes, bytes.length, destino, portaDestino));
    }


    //  Utilitarios

    private static byte[] sub(byte[] origem, int inicio, int tam) {
        byte[] r = new byte[tam];
        System.arraycopy(origem, inicio, r, 0, tam);
        return r;
    }
    private static String md5(byte[] dados) throws Exception {
        MessageDigest md = MessageDigest.getInstance("MD5");
        byte[] d = md.digest(dados);
        StringBuilder sb = new StringBuilder();
        for (byte b : d) sb.append(String.format("%02x", b));
        return sb.toString();
    }
}
