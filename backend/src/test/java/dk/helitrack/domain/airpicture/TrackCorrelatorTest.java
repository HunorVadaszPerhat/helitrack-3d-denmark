package dk.helitrack.domain.airpicture;

import static org.assertj.core.api.Assertions.assertThat;

import dk.helitrack.domain.airpicture.CorrelationResult.Outcome;
import dk.helitrack.domain.model.AltitudeUnit;
import dk.helitrack.domain.model.GroundSpeed;
import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.model.PressureAltitude;
import dk.helitrack.domain.model.SpeedUnit;
import dk.helitrack.domain.model.SurveillanceSource;
import dk.helitrack.domain.model.TrueTrack;
import dk.helitrack.domain.model.Wgs84Position;
import dk.helitrack.domain.prediction.Wgs84Ellipsoid;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Rules of {@link TrackCorrelator}, one aircraft or one pair at a time (Sub-Task 3.3.1). */
class TrackCorrelatorTest {

  private static final Instant START = Instant.parse("2027-01-01T10:00:00Z");
  private static final SurveillanceSource ADSB = SurveillanceSource.live("adsb");
  private static final SurveillanceSource RADAR = SurveillanceSource.live("radar");
  private static final Icao24 ADDRESS = Icao24.of("458801");
  private static final double METRES_PER_SECOND = 60.0;

  private final MutableClock clock = new MutableClock(START);
  private final TrackCorrelator correlator = new TrackCorrelator(clock);

  @Test
  @DisplayName("HT-RAP-01: radar alone keeps the number while ADS-B is silent, and back again")
  void numberSurvivesWhileOneSensorStillSeesTheAircraft() {
    int number = send(adsb(0)).systemTrackNumber().orElseThrow();
    for (int t = 4; t <= 600; t += 4) { // Ten minutes: far longer than any drop time
      CorrelationResult result = send(radar(t, 0, 1_500));
      assertThat(result.outcome()).isEqualTo(Outcome.MATCHED_BY_POSITION);
      assertThat(result.systemTrackNumber()).hasValue(number);
    }
    assertThat(send(adsb(601)).systemTrackNumber()).hasValue(number);
    assertThat(correlator.tracks()).hasSize(1);
  }

  @Test
  @DisplayName("HT-RAP-01, HT-SUR-03: a radar track learns its address, keeps its number, names both sensors")
  void radarTrackLearnsItsAddress() {
    assertThat(send(radar(0, 0, 1_500)).outcome()).isEqualTo(Outcome.TENTATIVE);
    assertThat(send(radar(4, 0, 1_500)).outcome()).isEqualTo(Outcome.TENTATIVE);
    CorrelationResult confirmed = send(radar(8, 0, 1_500));
    assertThat(confirmed.outcome()).isEqualTo(Outcome.NEW_TRACK);

    CorrelationResult identified = send(adsb(9));

    assertThat(identified.outcome()).isEqualTo(Outcome.MATCHED_BY_POSITION);
    assertThat(identified.systemTrackNumber()).isEqualTo(confirmed.systemTrackNumber());
    SystemTrack track = correlator.tracks().getFirst();
    assertThat(track.icao24()).contains(ADDRESS);
    assertThat(track.sensors()).containsExactlyInAnyOrder(ADSB, RADAR);

    for (int t = 10; t <= 80; t++) { // The radar goes silent, so it no longer contributes.
      send(adsb(t));
    }
    assertThat(correlator.tracks().getFirst().sensors()).containsExactly(ADSB);
  }

  @Test
  void falseEchoNeverGetsANumber() {
    send(radar(0, 0, 1_500));
    clock.set(START.plusSeconds(31));
    assertThat(correlator.tracks()).isEmpty();
    assertThat(send(adsb(40)).systemTrackNumber()).as("no number was used up").hasValue(1);
  }

  @Test
  void addressIsRememberedForFiveMinutes() {
    assertThat(send(adsb(0)).systemTrackNumber()).hasValue(1);
    assertThat(send(adsb(300)).systemTrackNumber()).hasValue(1);
    assertThat(send(adsb(601)).systemTrackNumber()).hasValue(2);
  }

  @Test
  void altitudeTellsApartWhatPositionCannot() {
    for (int t = 0; t <= 12; t += 4) {
      at(t);
      List<CorrelationResult> results =
          correlator.correlate(List.of(radar(t, 0, 1_500), radar(t, 100, 2_500)));
      if (t >= 8) {
        // Found without an address, so the numbers are from the other series (Sub-Task 3.6.3).
        assertThat(results.get(0).systemTrackNumber()).hasValue(32_768);
        assertThat(results.get(1).systemTrackNumber()).hasValue(32_769);
      }
    }
  }

  @Test
  @DisplayName("Two equally likely tracks: the plot is held back and starts nothing")
  void ambiguousPlotIsHeldBack() {
    at(0);
    correlator.correlate(
        List.of(adsb(0, ADDRESS, 0), adsb(0, Icao24.of("458802"), 200)));

    CorrelationResult result = send(radar(4, 100, 1_500));

    assertThat(result).isEqualTo(CorrelationResult.withoutNumber(Outcome.AMBIGUOUS));
    assertThat(correlator.tracks()).hasSize(2);
  }

  @Test
  @DisplayName("S5: ADS-B jumps 5 NM; the number stays and the radar keeps the position")
  void jumpingPositionIsNotBelievedWhileTheRadarDisagrees() {
    for (int t = 0; t <= 120; t++) {
      boolean spoofed = t > 20;
      assertThat(send(adsb(t, ADDRESS, spoofed ? 9_260 : 0)).systemTrackNumber()).hasValue(1);
      if (t % 4 == 0) {
        assertThat(send(radar(t, 0, 1_500)).systemTrackNumber()).hasValue(1);
      }
    }
    SystemTrack track = correlator.tracks().getFirst();
    Wgs84Position real = position(120, 0);
    assertThat(
            Wgs84Ellipsoid.distanceMetres(
                track.estimate().latitudeDegrees(),
                track.estimate().longitudeDegrees(),
                real.latitudeDegrees(),
                real.longitudeDegrees()))
        .isLessThan(400);
  }

  @Test
  void jumpIsAcceptedWhenNothingContradictsIt() {
    for (int t = 0; t <= 60; t++) {
      send(adsb(t, ADDRESS, t > 20 ? 9_260 : 0));
    }
    SystemTrack track = correlator.tracks().getFirst();
    Wgs84Position reported = position(60, 9_260);
    assertThat(
            Wgs84Ellipsoid.distanceMetres(
                track.estimate().latitudeDegrees(),
                track.estimate().longitudeDegrees(),
                reported.latitudeDegrees(),
                reported.longitudeDegrees()))
        .isLessThan(50);
  }

  @Test
  @DisplayName("Design Rule 6: simulated plots never join a live track")
  void liveAndSimulatedTrafficStayApart() {
    send(adsb(0));
    SensorPlot live = adsb(0);
    SensorPlot simulated =
        new SensorPlot(
            SurveillanceSource.simulated("adsb"),
            live.time(),
            live.position(),
            live.statedSigmaMetres(),
            live.pressureAltitude(),
            live.groundSpeed(),
            live.trueTrack(),
            live.icao24());
    assertThat(send(simulated).systemTrackNumber()).hasValue(2);
    assertThat(correlator.tracks()).hasSize(2);
  }

  @Test
  void plotsWithoutAltitudeOrVelocityStillMatch() {
    send(adsb(0));
    SensorPlot bare =
        new SensorPlot(
            RADAR, START.plusSeconds(4), position(4, 0), 150.0, null, null, null, null);
    assertThat(send(bare).systemTrackNumber()).hasValue(1);
  }

  @Test
  @DisplayName("HT-SUR-02: nonsense positions anywhere on Earth do no harm")
  void extremePositionsAreHandled() {
    int second = 0;
    for (double latitude : new double[] {-90, 0, 55, 90}) {
      for (double longitude : new double[] {-180, -81, 9, 99, 180}) {
        for (Icao24 address : new Icao24[] {ADDRESS, null}) {
          second += 20;
          send(
              new SensorPlot(
                  ADSB,
                  START.plusSeconds(second),
                  Wgs84Position.of(latitude, longitude),
                  15.0,
                  null,
                  null,
                  null,
                  address));
        }
      }
    }
    assertThat(send(adsb(second + 20)).systemTrackNumber()).hasValue(1);
  }

  @Test
  void numbersWrapAroundAndSkipThoseInUse() {
    assertThat(send(adsb(0)).systemTrackNumber()).hasValue(1);
    SensorPlot other = adsb(0, Icao24.of("458802"), 50_000);
    int last = 1;
    for (int i = 1; i <= TrackCorrelator.LAST_OPEN_NUMBER; i++) {
      // Keep number 1 alive, and let the other aircraft be forgotten each time.
      clock.set(clock.instant().plusSeconds(200));
      correlator.correlate(adsb(0));
      clock.set(clock.instant().plusSeconds(200));
      correlator.correlate(adsb(0));
      last = correlator.correlate(other).systemTrackNumber().orElseThrow();
    }
    assertThat(last).as("1 is in use, so 32,767 is followed by 2").isEqualTo(2);
  }

  @Test
  @DisplayName("HT-RAP-02: the same plot sent again does not improve the position quality")
  void repeatedPlotIsNotNewEvidence() {
    send(adsb(0));
    send(adsb(1));
    FusedEstimate once = correlator.tracks().getFirst().estimate();
    for (int i = 0; i < 1_000; i++) {
      send(adsb(1));
    }
    assertThat(correlator.tracks().getFirst().estimate()).isEqualTo(once);
  }

  private CorrelationResult send(SensorPlot plot) {
    clock.set(plot.time());
    return correlator.correlate(plot);
  }

  private void at(int second) {
    clock.set(START.plusSeconds(second));
  }

  private static SensorPlot adsb(int second) {
    return adsb(second, ADDRESS, 0);
  }

  private static SensorPlot adsb(int second, Icao24 address, double metresEast) {
    return plot(ADSB, second, metresEast, 15.0, 1_500, address);
  }

  private static SensorPlot radar(int second, double metresEast, double altitudeFeet) {
    return plot(RADAR, second, metresEast, 150.0, altitudeFeet, null);
  }

  /** An aircraft that flies north from Roskilde at 60 m/s (117 kt), moved sideways if asked. */
  private static SensorPlot plot(
      SurveillanceSource sensor,
      int second,
      double metresEast,
      Double sigma,
      double altitudeFeet,
      Icao24 address) {
    return new SensorPlot(
        sensor,
        START.plusSeconds(second),
        position(second, metresEast),
        sigma,
        PressureAltitude.of(altitudeFeet, AltitudeUnit.FEET),
        GroundSpeed.of(METRES_PER_SECOND, SpeedUnit.METRES_PER_SECOND),
        TrueTrack.ofDegrees(0),
        address);
  }

  private static Wgs84Position position(int second, double metresEast) {
    Wgs84Ellipsoid.DirectResult north =
        Wgs84Ellipsoid.direct(55.5856, 12.1314, 0, METRES_PER_SECOND * second);
    Wgs84Ellipsoid.DirectResult point =
        Wgs84Ellipsoid.direct(
            north.latitudeDegrees(), north.longitudeDegrees(), 90, metresEast);
    return Wgs84Position.of(point.latitudeDegrees(), point.longitudeDegrees());
  }
}
