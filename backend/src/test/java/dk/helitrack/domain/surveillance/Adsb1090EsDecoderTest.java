package dk.helitrack.domain.surveillance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import dk.helitrack.domain.surveillance.Adsb1090EsDecoder.DecodedPosition;
import dk.helitrack.domain.surveillance.DecodedAdsbMessage.AirborneVelocityMessage;
import dk.helitrack.domain.surveillance.DecodedAdsbMessage.IdentificationMessage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Verification tests for Sub-Task 3.2.1 (1090ES DF17 decoder) and {@code HT-SUR-01} ("The gateway
 * shall reject a frame that fails its parity check").
 *
 * <p>Done when: The test frames listed with this feature decode to the position and callsign beside
 * them.
 */
class Adsb1090EsDecoderTest {

  // Golden test frames from GEMINI.md Feature 3.2
  private static final String GOLDEN_POS_EVEN = "8D40621D58C382D690C8AC2863A7";
  private static final String GOLDEN_POS_ODD = "8D40621D58C386435CC412692AD6";
  private static final String GOLDEN_CALLSIGN = "8D4840D6202CC371C32CE0576098";
  // Standard ICAO Mode S / pyModeS reference TC19 subtype-1 airborne velocity frame
  private static final String GOLDEN_VELOCITY_GS = "8D485020994409940838175B284F";

  private final Adsb1090EsDecoder decoder = new Adsb1090EsDecoder();

  @Test
  @DisplayName("3.2.1 Done-when: golden even+odd frames decode to 52.2572 N, 3.9194 E, 38,000 ft")
  void goldenAirbornePositionFramesDecodeGlobally() {
    byte[] even = Adsb1090EsDecoder.parseHexFrame(GOLDEN_POS_EVEN);
    byte[] odd = Adsb1090EsDecoder.parseHexFrame(GOLDEN_POS_ODD);

    DecodedPosition pos = decoder.decodeGlobalPosition(even, odd, false).orElseThrow();

    assertThat(pos.icao24()).isEqualTo("40621D");
    assertThat(pos.latitudeDeg()).isCloseTo(52.2572, within(0.001));
    assertThat(pos.longitudeDeg()).isCloseTo(3.9194, within(0.001));
    assertThat(pos.altitudeFeet()).isEqualTo(38_000);
    assertThat(pos.barometricAltitude()).isTrue();
  }

  @Test
  @DisplayName("3.2.1 Done-when: golden identification frame decodes to callsign KLM1023 and address 4840D6")
  void goldenCallsignFrameDecodesCorrectly() {
    DecodedAdsbMessage msg = decoder.decodeHex(GOLDEN_CALLSIGN);

    assertThat(msg).isInstanceOf(IdentificationMessage.class);
    IdentificationMessage id = (IdentificationMessage) msg;
    assertThat(id.icao24()).isEqualTo("4840D6");
    assertThat(id.callsign()).isEqualTo("KLM1023");
    assertThat(id.typeCode()).isEqualTo(4);
  }

  @Test
  @DisplayName("3.2.1: local CPR decodes a single even or odd frame against a reference position")
  void localCprDecodesSingleFrame() {
    byte[] even = Adsb1090EsDecoder.parseHexFrame(GOLDEN_POS_EVEN);
    byte[] odd = Adsb1090EsDecoder.parseHexFrame(GOLDEN_POS_ODD);

    DecodedPosition globalEven = decoder.decodeGlobalPosition(even, odd, false).orElseThrow();
    DecodedPosition globalOdd = decoder.decodeGlobalPosition(even, odd, true).orElseThrow();

    // Reference near Schiphol (52.31 N, 4.76 E)
    DecodedPosition fromEven = decoder.decodeLocalPosition(even, 52.31, 4.76);
    DecodedPosition fromOdd = decoder.decodeLocalPosition(odd, 52.31, 4.76);

    assertThat(fromEven.latitudeDeg()).isCloseTo(globalEven.latitudeDeg(), within(1e-5));
    assertThat(fromEven.longitudeDeg()).isCloseTo(globalEven.longitudeDeg(), within(1e-5));
    assertThat(fromEven.altitudeFeet()).isEqualTo(38_000);

    assertThat(fromOdd.latitudeDeg()).isCloseTo(globalOdd.latitudeDeg(), within(1e-5));
    assertThat(fromOdd.longitudeDeg()).isCloseTo(globalOdd.longitudeDeg(), within(1e-5));
    assertThat(fromOdd.altitudeFeet()).isEqualTo(38_000);
  }

  @Test
  @DisplayName("3.2.1: TC19 airborne velocity decodes ground speed, track, and vertical rate")
  void airborneVelocityDecodesGroundSpeedTrackAndVerticalRate() {
    DecodedAdsbMessage msg = decoder.decodeHex(GOLDEN_VELOCITY_GS);

    assertThat(msg).isInstanceOf(AirborneVelocityMessage.class);
    AirborneVelocityMessage vel = (AirborneVelocityMessage) msg;
    assertThat(vel.icao24()).isEqualTo("485020");
    assertThat(vel.subtype()).isEqualTo(1);
    assertThat(vel.isAirspeedHeading()).isFalse();
    assertThat(vel.speedKnots()).isCloseTo(159.2, within(0.5));
    assertThat(vel.trackOrHeadingDeg()).isCloseTo(182.88, within(0.2));
    assertThat(vel.verticalRateFpm()).isEqualTo(-832);
  }

  @Test
  @Tag("HT-SUR-01")
  @DisplayName("HT-SUR-01 / 3.2.1: rejects any DF17 frame failing its 24-bit CRC parity check")
  void rejectsFrameFailingParityCheck() {
    byte[] valid = Adsb1090EsDecoder.parseHexFrame(GOLDEN_CALLSIGN);
    assertThat(ModeSCrc.isValidDf17Parity(valid)).isTrue();

    // Flipping 1 bit in any byte of the 14-byte frame must be rejected
    for (int byteIdx = 0; byteIdx < valid.length; byteIdx++) {
      byte[] corrupted = valid.clone();
      corrupted[byteIdx] ^= 0x01;
      assertThat(ModeSCrc.isValidDf17Parity(corrupted)).isFalse();
      assertThatThrownBy(() -> decoder.decode(corrupted))
          .isInstanceOf(ModeSParityException.class)
          .hasMessageContaining("HT-SUR-01");
    }
  }
}
