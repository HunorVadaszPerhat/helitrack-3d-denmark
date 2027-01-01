package dk.helitrack.gateway;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Stands in for {@code readsb}: serves the same AVR lines to every client that connects, one every
 * {@code lineInterval} milliseconds, then closes the connection.
 */
final class FakeReceiver implements AutoCloseable {

  private final ServerSocket server;

  FakeReceiver(List<String> lines, long lineInterval) throws IOException {
    server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
    Thread.ofVirtual().start(() -> serve(lines, lineInterval));
  }

  static List<String> simulatedRoskildeFlight() {
    try (var in =
        FakeReceiver.class.getResourceAsStream("/adsb/simulated-roskilde-flight.avr")) {
      return new String(in.readAllBytes(), StandardCharsets.US_ASCII).lines().toList();
    } catch (IOException ex) {
      throw new UncheckedIOException(ex);
    }
  }

  InetSocketAddress address() {
    return (InetSocketAddress) server.getLocalSocketAddress();
  }

  private void serve(List<String> lines, long lineInterval) {
    while (!server.isClosed()) {
      try (Socket client = server.accept()) {
        OutputStream out = client.getOutputStream();
        for (String line : lines) {
          out.write((line + "\n").getBytes(StandardCharsets.ISO_8859_1));
          out.flush();
          if (lineInterval > 0) {
            Thread.sleep(lineInterval);
          }
        }
      } catch (IOException ex) {
        // The client went away or the test closed the server; wait for the next client.
      } catch (InterruptedException ex) {
        return;
      }
    }
  }

  @Override
  public void close() throws IOException {
    server.close();
  }
}
