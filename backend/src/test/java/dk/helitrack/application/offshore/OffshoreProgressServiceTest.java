package dk.helitrack.application.offshore;

import static dk.helitrack.domain.release.ReleaseLabel.RESTRICTED;
import static org.assertj.core.api.Assertions.assertThat;

import dk.helitrack.application.offshore.OffshoreProgressService.TrackCheck;
import dk.helitrack.application.traffic.InMemoryTrackStore;
import dk.helitrack.domain.model.Callsign;
import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.model.GroundSpeed;
import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.model.PositionReport;
import dk.helitrack.domain.model.ReportQuality;
import dk.helitrack.domain.model.SpeedUnit;
import dk.helitrack.domain.model.SurveillanceSource;
import dk.helitrack.domain.model.TrueTrack;
import dk.helitrack.domain.model.Wgs84Position;
import dk.helitrack.domain.offshore.AlertingRules;
import dk.helitrack.domain.offshore.FlightMonitor;
import dk.helitrack.domain.offshore.FlightPlan;
import dk.helitrack.domain.offshore.FlightReport;
import dk.helitrack.domain.offshore.MonitoringRules;
import dk.helitrack.domain.offshore.OffshoreFlight;
import dk.helitrack.domain.offshore.Place;
import dk.helitrack.domain.offshore.RouteStop;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Which aircraft of the air picture belongs to a flight (Sub-Task 3.5.2). */
class OffshoreProgressServiceTest {

  private static final Instant NOW = Instant.parse("2027-01-02T10:00:00Z");
  private static final SurveillanceSource SIMULATOR = SurveillanceSource.simulated("sim");
  private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

  private final InMemoryTrackStore tracks = new InMemoryTrackStore(CLOCK);
  private final OffshoreProgressService service =
      new OffshoreProgressService(
          tracks, new FlightMonitor(MonitoringRules.DENMARK), AlertingRules.DENMARK, CLOCK);
  private final OffshoreFlight planned =
      OffshoreFlight.file(
          new FlightPlan(
              Callsign.of("SIMSHU1"),
              DataProvenance.SIMULATED,
              NOW,
              new Place(Place.Kind.AERODROME, "EKEB", Wgs84Position.of(55.5259, 8.5534)),
              List.of(
                  stop(Place.Kind.HELIDECK, "Deck-A", 7.0, 30),
                  stop(Place.Kind.AERODROME, "Home", 8.5, 70)),
              200,
              12,
              120),
          "op-7",
          NOW);
  private final OffshoreFlight active =
      planned.depart(NOW.minusSeconds(600), "op-7", NOW);

  @Test
  @DisplayName("The estimate comes from the track with the same callsign")
  void matchingTrack() {
    see(SIMULATOR, "458801", "SIMSHU1", 130.0, 5);
    see(SIMULATOR, "458802", "OTHER", 130.0, 5);
    OffshoreProgressService.View view = service.view(active, RESTRICTED);
    assertThat(view.trackCheck()).isEqualTo(TrackCheck.ESTIMATED);
    assertThat(view.trackEstimate().eta()).isAfter(NOW);
    assertThat(view.untilCall()).hasMinutes(5); // 15 min after the take-off
    assertThat(view.pointOfNoReturn()).isNotNull();
  }

  @Test
  @DisplayName("Rule 6: a real aircraft with the same callsign says nothing about a simulated one")
  void otherProvenance() {
    see(SurveillanceSource.live("opensky"), "458801", "SIMSHU1", 130.0, 5);
    assertThat(service.view(active, RESTRICTED).trackCheck()).isEqualTo(TrackCheck.NO_TRACK);
  }

  @Test
  void unclearTracks() {
    assertThat(service.view(active, RESTRICTED).trackCheck()).isEqualTo(TrackCheck.NO_TRACK);
    see(SIMULATOR, "458801", "SIMSHU1", 130.0, 61);
    assertThat(service.view(active, RESTRICTED).trackCheck()).as("too old").isEqualTo(TrackCheck.NO_TRACK);
    see(SIMULATOR, "458801", "SIMSHU1", null, 2);
    assertThat(service.view(active, RESTRICTED).trackCheck())
        .as("no speed")
        .isEqualTo(TrackCheck.NOT_APPROACHING);
    see(SIMULATOR, "458801", "SIMSHU1", 130.0, 1);
    see(SIMULATOR, "458802", "SIMSHU1", 130.0, 1);
    assertThat(service.view(active, RESTRICTED).trackCheck())
        .as("two aircraft")
        .isEqualTo(TrackCheck.NO_TRACK);
  }

  @Test
  void onDeckAndOnTheGround() {
    see(SIMULATOR, "458801", "SIMSHU1", 130.0, 5);
    FlightReport landing =
        new FlightReport(FlightReport.Kind.LANDING, NOW.minusSeconds(10), 1, null);
    assertThat(service.view(active.report(landing, "op-7", NOW), RESTRICTED).trackCheck())
        .isEqualTo(TrackCheck.ON_DECK);
    assertThat(service.view(planned, RESTRICTED).nextCall()).isNull();
    assertThat(service.view(planned, RESTRICTED).pointOfNoReturn()).isNotNull();
  }

  private void see(
      SurveillanceSource source, String icao24, String callsign, Double knots, int secondsAgo) {
    Instant time = NOW.minusSeconds(secondsAgo);
    tracks.upsert(
        new PositionReport(
            Icao24.of(icao24),
            time,
            time,
            source,
            Wgs84Position.of(55.55, 8.0),
            null,
            null,
            Callsign.of(callsign),
            null,
            knots == null ? null : GroundSpeed.of(knots, SpeedUnit.KNOTS),
            TrueTrack.ofDegrees(280),
            null,
            ReportQuality.unknown(false)),
        null);
  }

  private static RouteStop stop(Place.Kind kind, String name, double longitude, int minutes) {
    return new RouteStop(new Place(kind, name, Wgs84Position.of(55.7, longitude)), minutes);
  }
}
