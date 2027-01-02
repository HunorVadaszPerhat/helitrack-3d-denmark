package dk.helitrack.application.traffic;

import static org.assertj.core.api.Assertions.assertThat;

import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.model.PositionReport;
import dk.helitrack.domain.model.ReportQuality;
import dk.helitrack.domain.model.SurveillanceSource;
import dk.helitrack.domain.model.Wgs84Position;
import dk.helitrack.domain.release.AircraftLabels;
import dk.helitrack.domain.release.ReleaseLabel;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The track store gives one number to one aircraft, whoever reports it (Sub-Task 3.3.1). */
class SystemTrackNumberTest {

  private static final Instant NOW = Instant.parse("2027-01-01T10:00:00Z");

  private final InMemoryTrackStore store =
      new InMemoryTrackStore(
          Clock.fixed(NOW, ZoneOffset.UTC), new AircraftLabels(Set.of(Icao24.of("458806"))));

  @Test
  @DisplayName("HT-RAP-01: two live sources share a number; simulated traffic gets its own")
  void oneNumberPerAircraft() {
    SurveillanceSource openSky = SurveillanceSource.live("opensky-live");
    SurveillanceSource receiver = SurveillanceSource.live("own-receiver");
    SurveillanceSource simulator = SurveillanceSource.simulated("helitrack-simulator");

    report(openSky, "458801", NOW.minusSeconds(5));
    report(receiver, "458801", NOW.minusSeconds(4));
    report(openSky, "458802", NOW.minusSeconds(4));
    report(simulator, "458801", NOW.minusSeconds(4));
    report(openSky, "458801", NOW.minusSeconds(9)); // Late: rejected, and the number stays

    assertThat(number(openSky, "458801")).isEqualTo(number(receiver, "458801"));
    assertThat(
            Set.of(
                number(openSky, "458801"),
                number(openSky, "458802"),
                number(simulator, "458801")))
        .hasSize(3);
  }

  @Test
  @DisplayName("3.6.3: a restricted aircraft leaves no gap in the numbers that others see")
  void restrictedNumbers() {
    SurveillanceSource simulator = SurveillanceSource.simulated("helitrack-simulator");
    report(simulator, "458801", NOW);
    report(simulator, "458806", NOW);
    report(simulator, "458802", NOW);

    assertThat(number(simulator, "458801")).isEqualTo(1);
    assertThat(number(simulator, "458802")).isEqualTo(2);
    assertThat(number(simulator, "458806")).isEqualTo(32_768);
    for (ReleaseLabel clearance : ReleaseLabel.values()) {
      int all = clearance == ReleaseLabel.OPEN ? 2 : 3;
      assertThat(store.findAll(clearance)).hasSize(all);
      assertThat(store.systemTracks(clearance)).hasSize(all);
    }
  }

  private void report(SurveillanceSource source, String address, Instant time) {
    store.upsert(
        new PositionReport(
            Icao24.of(address),
            time,
            NOW,
            source,
            Wgs84Position.of(55.5856, 12.1314),
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            ReportQuality.unknown(false)),
        null);
  }

  private int number(SurveillanceSource source, String address) {
    return store.findAll(ReleaseLabel.RESTRICTED).stream()
        .filter(
            track ->
                track.trackState().source().equals(source)
                    && track.trackState().icao24().hex().equals(address))
        .findFirst()
        .orElseThrow()
        .systemTrackNumber();
  }
}
