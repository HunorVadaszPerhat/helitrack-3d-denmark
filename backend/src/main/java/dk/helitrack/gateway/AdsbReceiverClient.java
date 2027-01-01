package dk.helitrack.gateway;

import dk.helitrack.domain.model.DomainValidationException;
import dk.helitrack.domain.model.RejectionCounter;
import dk.helitrack.domain.model.SurveillanceSource;
import dk.helitrack.domain.surveillance.Adsb1090EsDecoder;
import dk.helitrack.domain.surveillance.AdsbTrackAssembler;
import dk.helitrack.domain.surveillance.AdsbTrackAssembler.AssembledReport;
import dk.helitrack.domain.surveillance.ModeSParityException;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Connects to your own 1090 MHz receiver and turns its raw frames into position reports (Sub-Task
 * 3.2.6; {@code HT-SUR-01}, {@code HT-SUR-02}, {@code HT-SUR-03}).
 *
 * <p>The USB radio itself is driven by {@code readsb} or {@code dump1090}; this client only reads
 * their TCP output. A bad frame is counted and skipped, and a lost connection is retried with
 * increasing delay, so neither stops the gateway.
 */
public final class AdsbReceiverClient implements Runnable, AutoCloseable {

  /**
   * {@code readsb} and {@code dump1090} send a heartbeat line every 60 s. Silence beyond this means
   * that the connection is dead, even if TCP has not noticed.
   */
  static final Duration READ_TIMEOUT = Duration.ofSeconds(90);

  private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
  private static final Duration MAX_RECONNECT_DELAY = Duration.ofSeconds(30);
  private static final int EXTENDED_SQUITTER_BYTES = 14;
  private static final int DOWNLINK_FORMAT_17 = 17;

  private static final Logger log = LoggerFactory.getLogger(AdsbReceiverClient.class);

  private final InetSocketAddress address;
  private final Duration initialReconnectDelay;
  private final Clock clock;
  private final Consumer<AssembledReport> sink;
  private final Adsb1090EsDecoder decoder = new Adsb1090EsDecoder();
  private final AdsbTrackAssembler assembler;

  private final LongAdder framesReceived = new LongAdder();
  private final LongAdder framesIgnored = new LongAdder();
  private final LongAdder parityRejected = new LongAdder();
  private final LongAdder malformed = new LongAdder();
  private final LongAdder reportsEmitted = new LongAdder();
  private final RejectionCounter domainRejections = new RejectionCounter();

  private volatile boolean closed;
  private volatile Socket socket;

  public AdsbReceiverClient(
      InetSocketAddress address,
      SurveillanceSource source,
      Clock clock,
      Consumer<AssembledReport> sink) {
    this(address, source, Duration.ofSeconds(1), clock, sink);
  }

  AdsbReceiverClient(
      InetSocketAddress address,
      SurveillanceSource source,
      Duration initialReconnectDelay,
      Clock clock,
      Consumer<AssembledReport> sink) {
    this.address = Objects.requireNonNull(address, "address must not be null");
    this.initialReconnectDelay =
        Objects.requireNonNull(initialReconnectDelay, "initialReconnectDelay must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.sink = Objects.requireNonNull(sink, "sink must not be null");
    this.assembler = new AdsbTrackAssembler(source);
  }

  /** Reads frames until {@link #close()} or an interrupt, reconnecting whenever the link drops. */
  @Override
  public void run() {
    Duration delay = initialReconnectDelay;
    while (!closed) {
      long linesBefore = framesReceived.sum();
      try {
        readUntilDisconnected();
        log.warn("Receiver {} closed the connection", address);
      } catch (IOException ex) {
        if (closed) {
          return;
        }
        log.warn("Link to receiver {} failed: {}", address, ex.toString());
      }
      // Start again from the short delay only if the connection delivered something.
      if (framesReceived.sum() > linesBefore) {
        delay = initialReconnectDelay;
      }
      try {
        Thread.sleep(delay);
      } catch (InterruptedException ex) {
        Thread.currentThread().interrupt();
        return;
      }
      Duration doubled = delay.multipliedBy(2);
      delay = doubled.compareTo(MAX_RECONNECT_DELAY) > 0 ? MAX_RECONNECT_DELAY : doubled;
    }
  }

  private void readUntilDisconnected() throws IOException {
    try (Socket connection = new Socket()) {
      socket = connection;
      if (closed) {
        return;
      }
      // Resolve the host name on every attempt: a receiver on a home network may change address.
      connection.connect(
          new InetSocketAddress(address.getHostString(), address.getPort()),
          Math.toIntExact(CONNECT_TIMEOUT.toMillis()));
      connection.setSoTimeout(Math.toIntExact(READ_TIMEOUT.toMillis()));
      log.info("Connected to receiver {}", address);

      AvrFrameReader reader = new AvrFrameReader(new BufferedInputStream(connection.getInputStream()));
      String line;
      while ((line = reader.readLine()) != null) {
        handleLine(line, clock.instant());
      }
    }
  }

  /** Decodes one line. No input can make this method throw ({@code HT-SUR-02}). */
  private void handleLine(String line, Instant receivedAt) {
    framesReceived.increment();
    decode(line, receivedAt)
        .ifPresent(
            report -> {
              reportsEmitted.increment();
              sink.accept(report);
            });
  }

  private Optional<AssembledReport> decode(String line, Instant receivedAt) {
    Optional<byte[]> frame = AvrFrameReader.parse(line);
    if (frame.isEmpty()) {
      malformed.increment();
      return Optional.empty();
    }
    byte[] bytes = frame.get();
    if (bytes.length != EXTENDED_SQUITTER_BYTES
        || ((bytes[0] >>> 3) & 0x1F) != DOWNLINK_FORMAT_17) {
      // Heartbeats and the other Mode S replies on 1090 MHz are normal traffic, not errors.
      framesIgnored.increment();
      return Optional.empty();
    }
    try {
      return assembler.accept(decoder.decode(bytes), receivedAt);
    } catch (ModeSParityException ex) {
      parityRejected.increment();
    } catch (DomainValidationException ex) {
      domainRejections.record(ex.rejectionCause());
    } catch (IllegalArgumentException ex) {
      malformed.increment();
    }
    return Optional.empty();
  }

  public Stats stats() {
    return new Stats(
        framesReceived.sum(),
        framesIgnored.sum(),
        parityRejected.sum(),
        malformed.sum(),
        domainRejections.total(),
        reportsEmitted.sum());
  }

  @Override
  public void close() {
    closed = true;
    Socket current = socket;
    if (current != null) {
      try {
        current.close(); // Unblocks a pending read.
      } catch (IOException ex) {
        log.debug("Closing the receiver socket failed", ex);
      }
    }
  }

  /** Counters that answer "is my antenna working?" and "why is there no track?". */
  public record Stats(
      long framesReceived,
      long framesIgnored,
      long parityRejected,
      long malformed,
      long domainRejected,
      long reportsEmitted) {}
}
