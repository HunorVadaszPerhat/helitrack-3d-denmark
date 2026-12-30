package dk.helitrack.gateway;

import dk.helitrack.domain.asterix.AsterixDataRecord;
import dk.helitrack.domain.asterix.AsterixDecoder;
import dk.helitrack.domain.asterix.AsterixParseResult;
import dk.helitrack.domain.asterix.AsterixSourceTable;
import dk.helitrack.domain.asterix.Cat021Decoder;
import dk.helitrack.domain.asterix.Cat021Decoder.DecodedCat021Report;
import dk.helitrack.domain.asterix.Cat048Decoder;
import dk.helitrack.domain.asterix.Cat048Decoder.DecodedCat048Report;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * UDP / UDP multicast receiver for ASTERIX Category 021 (ADS-B) and Category 048 (Monoradar)
 * datagrams running inside the isolated surveillance gateway (Sub-Task 3.2.4; {@code HT-SUR-02},
 * {@code HT-SUR-03}).
 */
public final class UdpMulticastAsterixReceiver implements AutoCloseable {

  private final DatagramSocket socket;
  private final AsterixDecoder decoder;
  private final AsterixSourceTable sourceTable;
  private final byte[] receiveBuffer = new byte[65_535];

  private UdpMulticastAsterixReceiver(
      DatagramSocket socket, AsterixDecoder decoder, AsterixSourceTable sourceTable) {
    this.socket = socket;
    this.decoder = Objects.requireNonNull(decoder, "decoder must not be null");
    this.sourceTable = Objects.requireNonNull(sourceTable, "sourceTable must not be null");
  }

  /** Opens a UDP multicast receiver joined to {@code multicastGroup:port}. */
  public static UdpMulticastAsterixReceiver openMulticast(
      String multicastGroup,
      int port,
      NetworkInterface networkInterface,
      AsterixDecoder decoder,
      AsterixSourceTable sourceTable)
      throws IOException {
    MulticastSocket ms = new MulticastSocket(port);
    ms.setReuseAddress(true);
    InetSocketAddress groupAddr = new InetSocketAddress(InetAddress.getByName(multicastGroup), port);
    ms.joinGroup(groupAddr, networkInterface);
    return new UdpMulticastAsterixReceiver(ms, decoder, sourceTable);
  }

  /** Opens a localhost-bound UDP receiver (port 0 = ephemeral) for local replay and testing. */
  public static UdpMulticastAsterixReceiver openLoopback(
      int port, AsterixDecoder decoder, AsterixSourceTable sourceTable) throws IOException {
    DatagramSocket ds = new DatagramSocket(new InetSocketAddress(InetAddress.getLoopbackAddress(), port));
    return new UdpMulticastAsterixReceiver(ds, decoder, sourceTable);
  }

  public int localPort() {
    return socket.getLocalPort();
  }

  /**
   * Receives one UDP datagram (with timeout {@code timeoutMs}) and dispatches decoded Cat 021 and
   * Cat 048 reports without crashing on malformed input ({@code HT-SUR-02}).
   */
  public AsterixParseResult receiveOne(
      int timeoutMs,
      Consumer<DecodedCat021Report> onCat021,
      Consumer<DecodedCat048Report> onCat048)
      throws IOException {
    socket.setSoTimeout(timeoutMs);
    DatagramPacket packet = new DatagramPacket(receiveBuffer, receiveBuffer.length);
    socket.receive(packet);
    AsterixParseResult result = decoder.decode(packet.getData(), packet.getOffset(), packet.getLength());
    for (AsterixDataRecord rec : result.records()) {
      if (rec.category() == 21 && onCat021 != null) {
        onCat021.accept(Cat021Decoder.decode(rec, sourceTable));
      } else if (rec.category() == 48 && onCat048 != null) {
        onCat048.accept(Cat048Decoder.decode(rec, sourceTable));
      }
    }
    return result;
  }

  @Override
  public void close() {
    socket.close();
  }
}
