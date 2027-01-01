package dk.helitrack.domain.interference;

import static org.assertj.core.api.Assertions.assertThat;

import dk.helitrack.domain.interference.InterferenceArea.Suspicion;
import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.model.GroundSpeed;
import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.model.PositionReport;
import dk.helitrack.domain.model.ReportQuality;
import dk.helitrack.domain.model.SpeedUnit;
import dk.helitrack.domain.model.SurveillanceSource;
import dk.helitrack.domain.model.Wgs84Position;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class InterferenceMonitorTest {

  private static final Instant START = Instant.parse("2027-01-01T10:00:00Z");
  private static final SurveillanceSource RECEIVER = SurveillanceSource.live("own-receiver");
  private static final ReportQuality GOOD = ReportQuality.of(8, 9, 3, false);
  private static final ReportQuality LOST = ReportQuality.of(0, 0, 3, false);
  private static final double LAT = 55.1;
  private static final double LON = 14.8;

  /** About 5 NM to the east at this latitude. */
  private static final double JUMPED = LON + 0.145;

  private final InterferenceMonitor monitor = new InterferenceMonitor();

  @Test
  @DisplayName("3.3.4: two aircraft that lose integrity together are suspected jamming")
  void jamming() {
    for (int t = 0; t <= 60; t++) {
      send(t, 1, LON, t < 20 ? GOOD : LOST);
      send(t, 2, LON, t < 20 ? GOOD : LOST);
      assertThat(evaluate(t)).hasSize(t < 30 ? 0 : 1);
    }
    InterferenceArea area = evaluate(60).getFirst();
    assertThat(area.suspicion()).isEqualTo(Suspicion.JAMMING);
    assertThat(area.cell()).isEqualTo(GridCell.of(Wgs84Position.of(LAT, LON)));
    assertThat(area.integrityDrops()).isEqualTo(2);
    assertThat(area.positionJumps()).isZero();
    assertThat(area.since()).isEqualTo(START.plusSeconds(30));
  }

  @Test
  @DisplayName("3.3.4: two aircraft that jump 5 NM are suspected spoofing, at the place they left")
  void spoofing() {
    for (int t = 0; t <= 60; t++) {
      send(t, 1, t < 20 ? LON : JUMPED, GOOD);
      send(t, 2, t < 20 ? LON : JUMPED, GOOD);
      assertThat(evaluate(t)).hasSize(t < 25 ? 0 : 1);
    }
    InterferenceArea area = evaluate(60).getFirst();
    assertThat(area.suspicion()).isEqualTo(Suspicion.SPOOFING);
    assertThat(area.cell()).isEqualTo(GridCell.of(Wgs84Position.of(LAT, LON)));
    assertThat(area.positionJumps()).isEqualTo(2);
  }

  @Test
  void oneAircraftAloneHasAFault() {
    for (int t = 0; t <= 120; t++) {
      send(t, 1, LON, t < 20 ? GOOD : LOST);
      send(t, 2, LON, GOOD);
      assertThat(evaluate(t)).isEmpty();
    }
  }

  @Test
  void oneAircraftHeardByTwoReceiversIsStillOne() {
    for (int t = 0; t <= 60; t++) {
      for (String receiver : List.of("first", "second")) {
        send(t, 1, LAT, LON, t < 20 ? GOOD : LOST, SurveillanceSource.live(receiver));
      }
      assertThat(evaluate(t)).isEmpty();
    }
  }

  @Test
  void twoFaultsAmongManyHealthyAircraftAreNotInterference() {
    for (int t = 0; t <= 60; t++) {
      for (int aircraft = 1; aircraft <= 11; aircraft++) {
        send(t, aircraft, LON, t >= 20 && aircraft <= 2 ? LOST : GOOD);
      }
      assertThat(evaluate(t)).isEmpty();
    }
  }

  @Test
  void aircraftFarApartDoNotSupportEachOther() {
    for (int t = 0; t <= 60; t++) {
      send(t, 1, LON, t < 20 ? GOOD : LOST);
      send(t, 2, 9.0, t < 20 ? GOOD : LOST);
      assertThat(evaluate(t)).isEmpty();
    }
  }

  @Test
  void aircraftOnBothSidesOfACellBorderSupportEachOther() {
    for (int t = 0; t <= 60; t++) {
      send(t, 1, 14.99, t < 20 ? GOOD : LOST);
      send(t, 2, 15.01, t < 20 ? GOOD : LOST);
    }
    assertThat(evaluate(60)).hasSize(2);
  }

  @Test
  @DisplayName("Design Rule 6: live and simulated aircraft do not support each other")
  void liveAndSimulatedStayApart() {
    for (int t = 0; t <= 60; t++) {
      ReportQuality quality = t < 20 ? GOOD : LOST;
      send(t, 1, LAT, LON, quality, RECEIVER);
      send(t, 2, LAT, LON, quality, SurveillanceSource.simulated("simulator"));
      assertThat(evaluate(t)).isEmpty();
    }
  }

  @Test
  void simulatedInterferenceIsMarkedSimulated() {
    for (int t = 0; t <= 60; t++) {
      ReportQuality quality = t < 20 ? GOOD : LOST;
      send(t, 1, LAT, LON, quality, RECEIVER);
      send(t, 2, LAT, LON, quality, SurveillanceSource.simulated("simulator"));
      send(t, 3, LAT, LON, quality, SurveillanceSource.simulated("simulator"));
    }
    assertThat(evaluate(60))
        .extracting(InterferenceArea::provenance)
        .containsExactly(DataProvenance.SIMULATED);
  }

  @Test
  void missingOrAlwaysBadIntegrityIsNoDrop() {
    for (int t = 0; t <= 60; t++) {
      send(t, 1, LON, t < 20 ? GOOD : ReportQuality.unknown(false));
      send(t, 2, LON, t < 20 ? GOOD : ReportQuality.unknown(false));
      send(t, 3, LON, LOST);
      send(t, 4, LON, LOST);
      assertThat(evaluate(t)).isEmpty();
    }
  }

  @Test
  void shortDisturbancesDoNotCount() {
    for (int t = 0; t <= 120; t++) {
      boolean frameIsDamaged = t % 20 == 10;
      boolean satellitesAreHidden = t % 20 < 5;
      for (int aircraft = 1; aircraft <= 2; aircraft++) {
        send(t, aircraft, frameIsDamaged ? JUMPED : LON, satellitesAreHidden ? LOST : GOOD);
      }
      assertThat(evaluate(t)).isEmpty();
    }
  }

  @Test
  void aircraftOnTheGroundDoNotCount() {
    for (int t = 0; t <= 60; t++) {
      ReportQuality quality = t < 20 ? GOOD : ReportQuality.of(0, 0, 3, true);
      send(t, 1, LON, quality);
      send(t, 2, LON, quality);
      assertThat(evaluate(t)).isEmpty();
    }
  }

  @Test
  @DisplayName("A gap in coverage is not a jump: the aircraft had time to fly there")
  void coverageGapIsNotAJump() {
    for (int t = 0; t <= 200; t++) {
      if (t <= 20 || t >= 140) {
        send(t, 1, t <= 20 ? LON : JUMPED, GOOD);
        send(t, 2, t <= 20 ? LON : JUMPED, GOOD);
      }
      assertThat(evaluate(t)).isEmpty();
    }
  }

  @Test
  void flagEndsFiveMinutesAfterTheLastSign() {
    for (int t = 0; t <= 400; t++) {
      boolean spoofed = t >= 20 && t < 60;
      send(t, 1, spoofed ? JUMPED : LON, GOOD);
      send(t, 2, spoofed ? JUMPED : LON, GOOD);
      // The last false position arrives at 59 s.
      assertThat(evaluate(t)).hasSize(t >= 25 && t <= 59 + 300 ? 1 : 0);
    }
  }

  private void send(int second, int aircraft, double longitude, ReportQuality quality) {
    send(second, aircraft, LAT, longitude, quality, RECEIVER);
  }

  private void send(
      int second,
      int aircraft,
      double latitude,
      double longitude,
      ReportQuality quality,
      SurveillanceSource source) {
    Instant time = START.plusSeconds(second);
    monitor.observe(
        new PositionReport(
            Icao24.of(String.format("4588%02d", aircraft)),
            time,
            time,
            source,
            Wgs84Position.of(latitude, longitude),
            null,
            null,
            null,
            null,
            GroundSpeed.of(0, SpeedUnit.KNOTS),
            null,
            null,
            quality),
        time);
  }

  private List<InterferenceArea> evaluate(int second) {
    return monitor.evaluate(START.plusSeconds(second));
  }
}
