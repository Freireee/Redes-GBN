import java.nio.ByteBuffer;

/**
 * Pacote.java
 * -----------
 * Representa UM datagrama do nosso protocolo Go-Back-N.
 *
 * Tanto o Emissor quanto o Receptor usam esta mesma classe para MONTAR
 * (transformar campos -> bytes) e DESMONTAR (bytes -> campos) os pacotes.
 * Assim o "formato do datagrama" fica definido em um único lugar.
 *
 * Formato do cabecalho (11 bytes) + dados:
 *
 *   | tipo (1) | num_seq (4) | num_ack (4) | tam_dados (2) | dados (0..1024) |
 *
 * Usamos ByteBuffer para escrever/ler os campos de forma portavel
 * (mesma ordem de bytes - big-endian - em qualquer maquina).
 */
public class Pacote {

    // tipos de mensagem do protocolo
    public static final byte DATA      = 0; // carrega um pedaco do arquivo
    public static final byte ACK       = 1; // confirmacao enviada pelo receptor
    public static final byte HANDSHAKE = 2; // abertura da sessao (parametros)
    public static final byte FIN       = 3; // fim da transferencia

    // tamanhos
    public static final int PAYLOAD = 1024; // bytes maximos de dados por pacote
    public static final int HEADER  = 11;   // 1 + 4 + 4 + 2

    // campos do pacote
    public byte   tipo;
    public int    numSeq;      // numero de sequencia (pacotes DATA)
    public int    numAck;      // numero de confirmacao (pacotes ACK)
    public short  tamDados;    // quantos bytes de "dados" sao validos
    public byte[] dados;       // payload

    public Pacote() {
        this.dados = new byte[0];
    }

    // Cria um pacote ja com os campos preenchidos.
    public Pacote(byte tipo, int numSeq, int numAck, byte[] dados, int tam) {
        this.tipo = tipo;
        this.numSeq = numSeq;
        this.numAck = numAck;
        this.tamDados = (short) tam;
        this.dados = new byte[tam];
        if (tam > 0) System.arraycopy(dados, 0, this.dados, 0, tam);
    }


    //transforma os campos em um vetor de bytes pronto para
    //ser colocado dentro de um DatagramPacket e enviado pela rede.

    public byte[] paraBytes() {
        ByteBuffer bb = ByteBuffer.allocate(HEADER + tamDados);
        bb.put(tipo);
        bb.putInt(numSeq);
        bb.putInt(numAck);
        bb.putShort(tamDados);
        if (tamDados > 0) bb.put(dados, 0, tamDados);
        return bb.array();
    }

    //recebe os bytes que chegaram da rede e reconstroi
    //os campos "len" e quantos bytes uteis vieram no DatagramPacket.

    public static Pacote deBytes(byte[] buffer, int len) {
        ByteBuffer bb = ByteBuffer.wrap(buffer, 0, len);
        Pacote p = new Pacote();
        p.tipo     = bb.get();
        p.numSeq   = bb.getInt();
        p.numAck   = bb.getInt();
        p.tamDados = bb.getShort();
        p.dados    = new byte[p.tamDados];
        if (p.tamDados > 0) bb.get(p.dados, 0, p.tamDados);
        return p;
    }
}
