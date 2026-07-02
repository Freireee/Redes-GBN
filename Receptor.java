import java.io.FileOutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Random;

/**
 * Receptor.java
 * -------------
 * Lado RECEPTOR do protocolo Go-Back-N (GBN).
 *
 * Deve ser iniciado ANTES do Emissor. Fica escutando em uma porta UDP
 * (padrao 5000) e:
 *
 *   1) Espera um pacote de HANDSHAKE com os parametros da sessao
 *      (probabilidade de perda, tamanho do arquivo e caminho de destino).
 *   2) Recebe os pacotes DATA. Pela regra do GBN, so aceita o pacote
 *      cujo numero de sequencia == expectedseqnum (em ordem).
 *      Pacotes fora de ordem sao descartados e o ULTIMO ACK e reenviado.
 *   3) Simula perda: para cada pacote correto em ordem, sorteia r em [0,1).
 *      Se r < p, descarta silenciosamente (nao envia ACK) -> forca o
 *      emissor a sofrer timeout e retransmitir (Go-Back-N).
 *   4) Ao receber FIN (ou completar o arquivo), salva, mostra estatisticas
 *      e o hash MD5 do arquivo recebido.
 *
 * Uso:
 *   java Receptor            (escuta na porta 5000)
 *   java Receptor 6000       (escuta na porta 6000)
 */
public class Receptor {

    public static void main(String[] args) throws Exception {
        int porta = (args.length >= 1) ? Integer.parseInt(args[0]) : 5000;

        // Socket UDP escutando na porta escolhida.
        DatagramSocket socket = new DatagramSocket(porta);
        System.out.println("[Receptor] Aguardando na porta UDP " + porta + " ...");

        // Buffer de recepcao: cabecalho + maior payload possivel.
        byte[] buffer = new byte[Pacote.HEADER + Pacote.PAYLOAD];

        //  HANDSHAKE
        // Bloqueia ate chegar o primeiro datagrama.

        DatagramPacket dp = new DatagramPacket(buffer, buffer.length);
        socket.receive(dp);

        InetAddress enderecoEmissor = dp.getAddress(); // de quem veio
        int portaEmissor = dp.getPort();               // para responder

        Pacote hs = Pacote.deBytes(dp.getData(), dp.getLength());
        if (hs.tipo != Pacote.HANDSHAKE) {
            System.out.println("[Receptor] Esperava HANDSHAKE, abortando.");
            socket.close();
            return;
        }

        // Pega os dados do arquivo e da rede enviados no handshake
        ByteBuffer bbHs = ByteBuffer.wrap(hs.dados);
        double probPerda = bbHs.getDouble();
        long tamanhoArquivo = bbHs.getLong();
        int tamCaminho = bbHs.getInt();
        byte[] caminhoBytes = new byte[tamCaminho];
        bbHs.get(caminhoBytes);
        String caminhoDestino = new String(caminhoBytes, StandardCharsets.UTF_8);

        System.out.println("[Receptor] HANDSHAKE recebido:");
        System.out.println("           prob_perda      = " + probPerda);
        System.out.println("           tamanho_arquivo = " + tamanhoArquivo + " bytes");
        System.out.println("           destino         = " + caminhoDestino);

        // Responde o handshake com um ACK do tipo HANDSHAKE

        Pacote ackHs = new Pacote(Pacote.HANDSHAKE, 0, 0, null, 0);
        enviar(socket, ackHs, enderecoEmissor, portaEmissor);


        //RECEPCAO DOS DADOS

        FileOutputStream saida = new FileOutputStream(caminhoDestino);
        MessageDigest md5 = MessageDigest.getInstance("MD5");
        Random sorteio = new Random();

        int expectedseqnum = 0; // proximo numero de sequencia esperado
        long bytesRecebidos = 0;

        // Estatisticas
        int totalDataAceitos = 0;     // pacotes em ordem efetivamente gravados
        int totalDescartadosPerda = 0;// descartados pela SIMULACAO de perda
        int totalForaDeOrdem = 0;     // descartados por estarem fora de ordem

        long inicio = System.currentTimeMillis();
        boolean terminou = false;

        while (!terminou) {
            dp = new DatagramPacket(buffer, buffer.length);
            socket.receive(dp);
            Pacote p = Pacote.deBytes(dp.getData(), dp.getLength());

            if (p.tipo == Pacote.FIN) {
                // emissor sinalizou fim da transmissao.
                terminou = true;
                continue;
            }

            if (p.tipo != Pacote.DATA) {
                continue; // Filtra apenas os pacotes de dados
            }

            // Checa se o pacote veio na ordem certa
            if (p.numSeq == expectedseqnum) {

                // SIMULACAO DE PERDA: so atua em pacote correto e em ordem.
                if (sorteio.nextDouble() < probPerda) {
                    totalDescartadosPerda++;
                    // Descarta em silencio: nao envia ACK
                    // O emissor vai sofrer timeout e retransmitir
                    continue;
                }

                // grava no arquivo, atualiza hash e avanca.
                saida.write(p.dados, 0, p.tamDados);
                md5.update(p.dados, 0, p.tamDados);
                bytesRecebidos += p.tamDados;
                totalDataAceitos++;

                // envia ACK cumulativo do pacote recem aceito.
                Pacote ack = new Pacote(Pacote.ACK, 0, expectedseqnum, null, 0);
                enviar(socket, ack, enderecoEmissor, portaEmissor);

                expectedseqnum++;

                // Se ja recebeu o arquivo inteiro, encerra
                if (bytesRecebidos >= tamanhoArquivo) {
                    terminou = true;
                }

            } else {
                // fora de ordem
                // Regra do GBN: descarta e REENVIA o ultimo ACK enviado,
                // confirma o ultimo pacote recebido em ordem
                totalForaDeOrdem++;
                Pacote ack = new Pacote(Pacote.ACK, 0, expectedseqnum - 1, null, 0);
                enviar(socket, ack, enderecoEmissor, portaEmissor);
            }
        }

        long fim = System.currentTimeMillis();
        saida.close();


        // FASE 3: ESTATISTICAS

        int totalEnvolvidos = totalDataAceitos + totalDescartadosPerda;
        double taxaPerdaEfetiva =
                (totalEnvolvidos == 0) ? 0.0 : (double) totalDescartadosPerda / totalEnvolvidos;

        System.out.println();
        System.out.println("========== ESTATISTICAS (RECEPTOR) ==========");
        System.out.println("Pacotes DATA aceitos (gravados)      : " + totalDataAceitos);
        System.out.println("Pacotes descartados (perda simulada) : " + totalDescartadosPerda);
        System.out.println("Pacotes fora de ordem (descartados)  : " + totalForaDeOrdem);
        System.out.printf ("Taxa de perda efetiva                : %.4f (configurada: %.4f)%n",
                taxaPerdaEfetiva, probPerda);
        System.out.println("Bytes gravados                       : " + bytesRecebidos);
        System.out.println("Tempo de recepcao                    : " + (fim - inicio) + " ms");
        System.out.println("MD5 do arquivo recebido              : " + paraHex(md5.digest()));
        System.out.println("Arquivo salvo em                     : " + caminhoDestino);
        System.out.println("=============================================");

        socket.close();
    }

    /** Envia um Pacote para o endereco/porta informados. */
    private static void enviar(DatagramSocket socket, Pacote p,
                               InetAddress endereco, int porta) throws Exception {
        byte[] bytes = p.paraBytes();
        DatagramPacket dp = new DatagramPacket(bytes, bytes.length, endereco, porta);
        socket.send(dp);
    }

    /** Converte o resumo (digest) em texto hexadecimal legivel. */
    private static String paraHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) sb.append(String.format("%02x", b));
        return sb.toString();
    }
}
