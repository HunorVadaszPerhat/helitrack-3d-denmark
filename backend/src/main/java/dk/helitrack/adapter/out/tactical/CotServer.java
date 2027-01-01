package dk.helitrack.adapter.out.tactical;

import dk.helitrack.application.tactical.ReleasedTrack;
import dk.helitrack.application.tactical.TacticalExchangeService;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A minimal TAK server: clients connect over TCP, and both sides send Cursor on Target events as XML
 * (Sub-Task 3.3.5).
 *
 * <p>It listens on this computer only. The protocol has no sign-in and no encryption, so opening it
 * to a network has to wait for Feature 3.6. What one client sends is not passed on to the others.
 */
public final class CotServer implements AutoCloseable {

  static final int MAX_CLIENTS = 8;

  private static final Logger log = LoggerFactory.getLogger(CotServer.class);

  private final TacticalExchangeService exchange;
  private final Clock clock;
  private final Duration interval;
  private final ServerSocket server;
  private final Set<Socket> clients = ConcurrentHashMap.newKeySet();

  /**
   * Starts to listen.
   *
   * @param port 0 picks a free one
   * @param interval time between two updates of the tracks
   */
  public CotServer(TacticalExchangeService exchange, Clock clock, int port, Duration interval)
      throws IOException {
    this.exchange = exchange;
    this.clock = clock;
    this.interval = interval;
    this.server = new ServerSocket(port, MAX_CLIENTS, InetAddress.getLoopbackAddress());
    // Which aircraft are withheld may be sensitive, so the log only says how many.
    log.info(
        "Tactical exchange listens on {}, releases {} tracks with identity {}, withholds {} aircraft",
        server.getLocalSocketAddress(),
        exchange.policy().provenance(),
        exchange.policy().identities(),
        exchange.policy().withheld().size());
    Thread.ofVirtual().name("cot-accept").start(this::acceptClients);
  }

  int port() {
    return server.getLocalPort();
  }

  private void acceptClients() {
    while (!server.isClosed()) {
      try {
        Socket client = server.accept();
        if (clients.size() >= MAX_CLIENTS) {
          log.warn("Refused tactical client {}: too many clients", client.getRemoteSocketAddress());
          client.close();
          continue;
        }
        clients.add(client);
        Thread.ofVirtual().name("cot-client").start(() -> serve(client));
      } catch (IOException ex) {
        if (!server.isClosed()) {
          log.warn("Cannot accept a tactical client: {}", ex.getMessage());
        }
      }
    }
  }

  /** Receives on this thread and sends on another, so that a slow client delays only itself. */
  private void serve(Socket client) {
    String name = client.getRemoteSocketAddress().toString();
    AtomicBoolean pinged = new AtomicBoolean();
    exchange.clientConnected(name);
    log.info("Tactical client {} connected", name);
    Thread sender = Thread.ofVirtual().name("cot-send").start(() -> send(client, name, pinged));
    try (client) {
      receive(client, name, pinged);
    } catch (IOException ex) {
      log.info("Tactical client {}: {}", name, ex.getMessage());
    } finally {
      sender.interrupt();
      clients.remove(client);
      exchange.clientDisconnected(name);
      log.info("Tactical client {} disconnected", name);
    }
  }

  private void send(Socket client, String name, AtomicBoolean pinged) {
    Set<String> shown = new HashSet<>();
    try (client) {
      OutputStream out = client.getOutputStream();
      while (true) {
        StringBuilder events = new StringBuilder();
        Instant now = clock.instant();
        Set<String> released = new HashSet<>();
        for (ReleasedTrack track : exchange.releasedTracks()) {
          String uid = CotEncoder.uid(track);
          released.add(uid);
          if (shown.add(uid)) {
            log.info("Tactical client {}: {} released as {}", name, uid, track.identity());
          }
          events.append(CotEncoder.track(track, now)).append('\n');
        }
        for (String uid : Set.copyOf(shown)) {
          if (!released.contains(uid)) {
            shown.remove(uid);
            log.info("Tactical client {}: {} withdrawn", name, uid);
            events.append(CotEncoder.removal(uid, now)).append('\n');
          }
        }
        if (pinged.getAndSet(false)) {
          events.append(CotEncoder.pong(now)).append('\n');
        }
        out.write(events.toString().getBytes(StandardCharsets.UTF_8));
        out.flush();
        Thread.sleep(interval);
      }
    } catch (IOException | InterruptedException ex) {
      // The client is gone, or we are stopping. The receiving side logs it.
    } catch (RuntimeException ex) {
      log.error("Tactical client {}: cannot send", name, ex);
    }
  }

  private void receive(Socket client, String name, AtomicBoolean pinged) throws IOException {
    BufferedInputStream in = new BufferedInputStream(client.getInputStream());
    boolean warned = false;
    String event;
    while ((event = CotReader.nextEvent(in)) != null) {
      String problem = null;
      try {
        switch (CotReader.read(event, exchange.policy().provenance(), clock.instant())) {
          case CotReader.Message.Ping ping -> pinged.set(true);
          case CotReader.Message.Contact(var contact) ->
              problem = exchange.receive(contact) ? null : "too many contacts";
          case CotReader.Message.Other other -> {
            // Nothing that we use.
          }
        }
      } catch (IllegalArgumentException ex) {
        problem = ex.getMessage();
      }
      if (problem != null && !warned) {
        warned = true; // Once per connection, or a faulty client fills the log.
        log.warn("Tactical client {}: event ignored, {}", name, problem);
      }
    }
  }

  @Override
  public void close() throws IOException {
    server.close();
    for (Socket client : clients) {
      client.close();
    }
  }
}
