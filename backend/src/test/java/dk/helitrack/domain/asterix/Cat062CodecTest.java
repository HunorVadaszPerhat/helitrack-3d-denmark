package dk.helitrack.domain.asterix;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import dk.helitrack.gateway.SurveillanceGatewayMain;
import java.util.HexFormat;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Verification tests for Sub-Task 3.2.5 (Category 062 output, edition 1.21).
 *
 * <p>Done when: The 21-byte message below decodes correctly, and re-encoding it gives the same
 * bytes.
 */
class Cat062CodecTest {

  // Golden 21-byte ASTERIX Category 062 message from GEMINI.md Feature 3.2
  private static final String GOLDEN_HEX = "3E0015990C0001546000009E1C33002281D1002A00";
  private static final byte[] GOLDEN_BYTES = HexFormat.of().parseHex(GOLDEN_HEX);

  @Test
  @DisplayName(
      "3.2.5 Done-when: 21-byte golden Cat 062 message decodes to exact fields and re-encodes to identical bytes")
  void golden21ByteMessageDecodesAndReencodesIdentically() {
    assertThat(GOLDEN_BYTES).hasSize(21);

    AsterixDecoder decoder = SurveillanceGatewayMain.loadDefaultDecoder();
    AsterixParseResult parsed = decoder.decode(GOLDEN_BYTES);
    assertThat(parsed.malformedBlocks()).isZero();
    assertThat(parsed.records()).hasSize(1);

    Cat062TrackMessage track = Cat062Codec.decode(parsed.records().getFirst());

    // Exact field values specified in GEMINI.md Feature 3.2 table
    assertThat(track.sac()).isEqualTo(0);
    assertThat(track.sic()).isEqualTo(1);
    assertThat(track.timeOfTrackSec()).isEqualTo(43_200.0); // 12:00:00 UTC
    assertThat(track.latitudeDeg()).isCloseTo(55.5856, within(0.00005));
    assertThat(track.longitudeDeg()).isCloseTo(12.1314, within(0.00005));
    assertThat(track.trackNumber()).isEqualTo(42);
    assertThat(track.trackStatusPrimaryByte()).isEqualTo(0);

    // Re-encoding must produce the EXACT same 21 bytes
    byte[] reencoded = Cat062Codec.encodeBlock(track);
    assertThat(reencoded).hasSize(21);
    assertThat(HexFormat.of().withUpperCase().formatHex(reencoded)).isEqualTo(GOLDEN_HEX);
    assertThat(reencoded).containsExactly(GOLDEN_BYTES);
  }

  @Test
  @DisplayName("3.2.5: optional velocity (I062/185) and flight level (I062/136) round-trip cleanly")
  void optionalVelocityAndFlightLevelRoundTrip() {
    Cat062TrackMessage msg =
        new Cat062TrackMessage(45, 2, 28_800.0, 55.5259, 8.5534, 1001, 0, 1_500, 45.25, -12.50);

    byte[] encoded = Cat062Codec.encodeBlock(msg);
    AsterixDecoder decoder = SurveillanceGatewayMain.loadDefaultDecoder();
    AsterixParseResult parsed = decoder.decode(encoded);
    assertThat(parsed.malformedBlocks()).isZero();

    Cat062TrackMessage decoded = Cat062Codec.decode(parsed.records().getFirst());
    assertThat(decoded.sac()).isEqualTo(45);
    assertThat(decoded.sic()).isEqualTo(2);
    assertThat(decoded.timeOfTrackSec()).isEqualTo(28_800.0);
    assertThat(decoded.latitudeDeg()).isCloseTo(55.5259, within(0.00005));
    assertThat(decoded.longitudeDeg()).isCloseTo(8.5534, within(0.00005));
    assertThat(decoded.trackNumber()).isEqualTo(1001);
    assertThat(decoded.measuredFlightLevelFeet()).isEqualTo(1_500);
    assertThat(decoded.vxMetresPerSec()).isEqualTo(45.25);
    assertThat(decoded.vyMetresPerSec()).isEqualTo(-12.50);
  }
}
