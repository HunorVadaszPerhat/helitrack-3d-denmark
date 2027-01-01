package dk.helitrack.gateway;

import dk.helitrack.domain.asterix.AsterixCategoryDefinition;
import dk.helitrack.domain.asterix.AsterixDecoder;
import dk.helitrack.domain.asterix.AsterixParseResult;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Isolated surveillance gateway process entry point (Sub-Task 3.2.3; {@code HT-SUR-02}).
 *
 * <p>Runs independently of the core Spring Boot backend so untrusted binary 1090ES and ASTERIX UDP
 * multicast packets are decoded inside a dedicated process boundary.
 */
public final class SurveillanceGatewayMain {

  private static final List<String> BUILTIN_DEFINITIONS =
      List.of(
          "/asterix/definitions/cat021-ed2.7.def",
          "/asterix/definitions/cat048-ed1.32.def",
          "/asterix/definitions/cat062-ed1.21.def");

  private final AsterixDecoder decoder;

  public SurveillanceGatewayMain(AsterixDecoder decoder) {
    this.decoder = decoder;
  }

  /** Loads built-in machine-readable ASTERIX category definitions from the classpath. */
  public static AsterixDecoder loadDefaultDecoder() {
    List<AsterixCategoryDefinition> defs = new ArrayList<>();
    for (String resource : BUILTIN_DEFINITIONS) {
      try (InputStream is = SurveillanceGatewayMain.class.getResourceAsStream(resource)) {
        if (is != null) {
          String text = new String(is.readAllBytes(), StandardCharsets.UTF_8);
          defs.add(AsterixCategoryDefinition.parseDefinition(text));
        }
      } catch (IOException e) {
        throw new IllegalStateException("Failed to load ASTERIX definition " + resource, e);
      }
    }
    return new AsterixDecoder(defs);
  }

  /** Safely decodes a single raw datagram without propagating malformed-input exceptions. */
  public AsterixParseResult handleDatagram(byte[] datagram) {
    return decoder.decode(datagram);
  }

  /**
   * Starts the gateway. Without arguments it only checks that the decoders load; {@code
   * --self-check} also decodes a malformed packet; {@code --receiver} reads your own 1090 MHz
   * receiver until the process is stopped (Sub-Task 3.2.6).
   */
  public static void main(String[] args) {
    if (args.length > 0 && "--receiver".equals(args[0])) {
      ReceiverGateway.run(System.getenv());
      return;
    }
    AsterixDecoder decoder = loadDefaultDecoder();
    SurveillanceGatewayMain gateway = new SurveillanceGatewayMain(decoder);
    System.out.println(
        "HeliTrack Surveillance Gateway initialized (isolated process, definition-driven ASTERIX decoder ready).");
    if (args.length > 0 && "--self-check".equals(args[0])) {
      byte[] malformed = new byte[] {(byte) 0xFF, 0x00, 0x01};
      AsterixParseResult res = gateway.handleDatagram(malformed);
      System.out.println("Self-check malformedBlocks=" + res.malformedBlocks());
    }
  }
}
