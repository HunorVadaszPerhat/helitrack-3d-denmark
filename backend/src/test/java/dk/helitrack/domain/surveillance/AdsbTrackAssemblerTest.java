package dk.helitrack.domain.surveillance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.model.DomainValidationException;
import dk.helitrack.domain.model.PositionReport;
import dk.helitrack.domain.model.SurveillanceSource;
import dk.helitrack.domain.surveillance.AdsbTrackAssembler.AssembledReport;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Tests for joining single 1090ES messages into position reports (Sub-Task 3.2.6).
 *
 * <p>The frames of aircraft 458F01 were generated with an encoder that is independent of the
 * production decoder and that reproduces the golden frames of Feature 3.2 byte for byte.
 */
class AdsbTrackAssemblerTest {

  // Golden position pair from the roadmap: 52.2572 N, 3.9194 E, 38,000 ft
  private static final String GOLDEN_EVEN = "8D40621D58C382D690C8AC2863A7";
  private static final String GOLDEN_ODD = "8D40621D58C386435CC412692AD6";

  private static final String EVEN = "8D458F01580D410E9C395E79B233"; // 55.5856 N 12.1314 E 1,500 ft
  private static final String ODD = "8D458F01580D44709028245BFD8E"; // 55.5860 N 12.1320 E 1,500 ft
  private static final String LATER_EVEN = "8D458F01580D510F5C39C5FA6119"; // 55.5900 N 12.1400 E
  private static final String EVEN_ALTITUDE_UNAVAILABLE = "8D458F015800010E9C395E33B74F";
  private static final String EVEN_GNSS_500_M = "8D458F01A01F410E9C395EB52C1B"; // type code 20
  private static final String IDENT_ROTORCRAFT = "8D458F01274C93520D6C31C9E17A"; // SIMRCV01
  private static final String VELOCITY_120_KT_060 = "8D458F0199106907B004002A01EA";
  private static final String SINKING_832_FPM = "8D458F0199106907B83800D265EB";
  private static final String VERTICAL_RATE_UNKNOWN = "8D458F0199106907B000001237EA";
  private static final String VELOCITY_UNKNOWN = "8D458F0199100000100400EE3D29";
  private static final String VELOCITY_HOVER = "8D458F0199100100300400A84BCE";
  private static final String AIRSPEED_ONLY = "8D458F019B106907B004006D000D";
  private static final String STATUS_NACP9_SIL3 = "8D458F01F8000000004930E95696";
  private static final String STATUS_VERSION_0 = "8D458F01F800000000093095DE84";
  private static final String STATUS_RESERVED_NACP = "8D458F01F8000000004F30CD7B96";
  private static final String ADDRESS_ZERO = "8D000000580D410E9C395EDB2992";

  private static final Instant T0 = Instant.parse("2027-01-01T12:00:00Z");

  private final Adsb1090EsDecoder decoder = new Adsb1090EsDecoder();
  private final AdsbTrackAssembler assembler =
      new AdsbTrackAssembler(SurveillanceSource.live("own-receiver"));

  @Test
  @Tag("HT-SUR-03")
  @DisplayName("3.2.6 / HT-SUR-03: golden even+odd frames become one LIVE report that names its sensor")
  void goldenPairBecomesReportNamingItsSensor() {
    assertThat(accept(GOLDEN_ODD, 0)).isEmpty(); // Half a CPR position is no position.

    PositionReport report = accept(GOLDEN_EVEN, 1).orElseThrow().report();

    assertThat(report.icao24().hex()).isEqualTo("40621D");
    assertThat(report.position().latitudeDegrees()).isCloseTo(52.2572, within(0.001));
    assertThat(report.position().longitudeDegrees()).isCloseTo(3.9194, within(0.001));
    assertThat(report.pressureAltitude().inFeet()).isEqualTo(38_000.0);
    assertThat(report.timeOfApplicability()).isEqualTo(T0.plusSeconds(1));
    assertThat(report.source().sourceId()).isEqualTo("own-receiver");
    assertThat(report.source().provenance()).isEqualTo(DataProvenance.LIVE);
  }

  @Test
  @DisplayName("3.2.6: callsign, category, velocity and integrity travel with the next position")
  void joinsSeparateMessagesIntoOneReport() {
    accept(IDENT_ROTORCRAFT, 0);
    accept(VELOCITY_120_KT_060, 0);
    accept(STATUS_NACP9_SIL3, 0);
    accept(EVEN, 0);

    AssembledReport assembled = accept(ODD, 1).orElseThrow();
    PositionReport report = assembled.report();

    assertThat(assembled.emitterCategory()).isEqualTo(8); // OpenSky numbering: rotorcraft
    assertThat(report.callsign().value()).isEqualTo("SIMRCV01");
    assertThat(report.groundSpeed().inKnots()).isCloseTo(120.0, within(0.5));
    assertThat(report.trueTrack().inDegrees()).isCloseTo(60.0, within(0.5));
    assertThat(report.quality().nic()).isEqualTo(8);
    assertThat(report.quality().nacP()).isEqualTo(9);
    assertThat(report.quality().sil()).isEqualTo(3);
    assertThat(report.position().latitudeDegrees()).isCloseTo(55.5860, within(0.0001));
    assertThat(report.position().longitudeDegrees()).isCloseTo(12.1320, within(0.0001));
  }

  @Test
  @DisplayName("3.2.6: an even/odd pair more than 10 s apart gives no first position")
  void oldPairIsNotCombined() {
    accept(EVEN, 0);
    assertThat(accept(ODD, 11)).isEmpty();
  }

  @Test
  @DisplayName("3.2.6: after a fix, a single frame is enough until the aircraft is silent for 60 s")
  void singleFrameUsesLastFixUntilSilence() {
    accept(EVEN, 0);
    accept(ODD, 1);

    PositionReport local = accept(LATER_EVEN, 50).orElseThrow().report();
    assertThat(local.position().latitudeDegrees()).isCloseTo(55.5900, within(0.0001));
    assertThat(local.position().longitudeDegrees()).isCloseTo(12.1400, within(0.0001));

    assertThat(accept(LATER_EVEN, 111)).isEmpty();
  }

  @Test
  @DisplayName("3.4.3: the sink rate travels along; an unknown one is not taken for level flight")
  void verticalRate() {
    accept(ODD, 0);
    accept(VERTICAL_RATE_UNKNOWN, 0);
    assertThat(accept(EVEN, 1).orElseThrow().report().verticalRate()).isNull();

    accept(SINKING_832_FPM, 1);
    PositionReport sinking = accept(EVEN, 2).orElseThrow().report();
    assertThat(sinking.verticalRate().inFeetPerMinute()).isCloseTo(-832, within(0.01));

    accept(AIRSPEED_ONLY, 3); // Has a vertical rate (0), although it has no ground speed.
    assertThat(accept(EVEN, 3).orElseThrow().report().verticalRate().inFeetPerMinute()).isZero();
    assertThat(accept(EVEN, 14).orElseThrow().report().verticalRate()).isNull();
  }

  @Test
  @DisplayName("3.2.6: missing values stay missing instead of becoming a wrong number")
  void missingValuesStayMissing() {
    accept(ODD, 0);

    PositionReport noAltitude = accept(EVEN_ALTITUDE_UNAVAILABLE, 1).orElseThrow().report();
    assertThat(noAltitude.pressureAltitude()).isNull();
    assertThat(noAltitude.geometricAltitude()).isNull();
    assertThat(noAltitude.groundSpeed()).isNull();
    assertThat(noAltitude.callsign()).isNull();
    assertThat(noAltitude.quality().sil()).isNull();

    accept(AIRSPEED_ONLY, 2);
    assertThat(accept(EVEN, 2).orElseThrow().report().groundSpeed()).isNull();

    accept(VELOCITY_UNKNOWN, 2); // "No information" is not the same as 0 kt (Sub-Task 3.3.2).
    assertThat(accept(EVEN, 2).orElseThrow().report().groundSpeed()).isNull();

    accept(VELOCITY_HOVER, 3);
    PositionReport hover = accept(EVEN, 3).orElseThrow().report();
    assertThat(hover.groundSpeed().inKnots()).isZero();
    assertThat(hover.trueTrack()).isNull();

    // The velocity from t=3 s is too old at t=14 s.
    assertThat(accept(EVEN, 14).orElseThrow().report().groundSpeed()).isNull();
  }

  @Test
  @DisplayName("3.2.6: satellite height is kept as height above the ellipsoid, not as pressure altitude")
  void gnssHeightIsGeometric() {
    accept(ODD, 0);
    PositionReport report = accept(EVEN_GNSS_500_M, 1).orElseThrow().report();
    assertThat(report.pressureAltitude()).isNull();
    assertThat(report.geometricAltitude().inMetres()).isCloseTo(500.0, within(0.5));
  }

  @Test
  @DisplayName("3.2.6: undefined quality bits (ADS-B version 0, reserved NACp) count as not reported")
  void undefinedQualityIsNotReported() {
    accept(ODD, 0);
    accept(STATUS_VERSION_0, 0);
    assertThat(accept(EVEN, 1).orElseThrow().report().quality().sil()).isNull();

    accept(STATUS_RESERVED_NACP, 2);
    PositionReport report = accept(EVEN, 2).orElseThrow().report();
    assertThat(report.quality().nacP()).isNull();
    assertThat(report.quality().sil()).isEqualTo(3);
  }

  @Test
  @DisplayName("3.2.6: a reserved address is rejected and the number of remembered aircraft is bounded")
  void rejectsReservedAddressAndBoundsMemory() {
    assertThatThrownBy(() -> accept(ADDRESS_ZERO, 0)).isInstanceOf(DomainValidationException.class);

    AdsbTrackAssembler small =
        new AdsbTrackAssembler(SurveillanceSource.live("own-receiver"), 1);
    small.accept(decoder.decodeHex(EVEN), T0);
    small.accept(decoder.decodeHex(GOLDEN_EVEN), T0);
    assertThat(small.aircraftCount()).isEqualTo(1);
    assertThat(small.accept(decoder.decodeHex(ODD), T0)).isEmpty(); // 458F01 was forgotten.
  }

  private Optional<AssembledReport> accept(String hex, long second) {
    return assembler.accept(decoder.decodeHex(hex), T0.plusSeconds(second));
  }
}
