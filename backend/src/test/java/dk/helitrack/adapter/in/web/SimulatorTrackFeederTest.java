package dk.helitrack.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import dk.helitrack.adapter.in.opensky.OpenSkyFeedHealthMonitor;
import dk.helitrack.adapter.in.opensky.OpenSkyPollResult;
import dk.helitrack.adapter.in.opensky.OpenSkyStateClient;
import dk.helitrack.application.traffic.InMemoryTrackStore;
import dk.helitrack.domain.model.DomainValidationException;
import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.model.RejectionCause;
import dk.helitrack.domain.release.AircraftLabels;
import dk.helitrack.domain.release.ReleaseLabel;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class SimulatorTrackFeederTest {

  private static final Instant NOW = Instant.parse("2027-01-02T10:00:00Z");

  @Test
  @DisplayName("3.6.3: an empty sky is no fault, so the feed does not tell whether there is somebody")
  void emptySky() {
    Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    OpenSkyFeedHealthMonitor health =
        new OpenSkyFeedHealthMonitor(
            "simulator", 3, Duration.ofSeconds(30), new SimpleMeterRegistry(), clock);
    OpenSkyStateClient simulator = mock(OpenSkyStateClient.class);
    SimulatorTrackFeeder feeder =
        new SimulatorTrackFeeder(
            simulator,
            new TrafficApiConfiguration.PollResultTrackIngestor(
                new InMemoryTrackStore(clock), null),
            health);

    when(simulator.fetchStates(any())).thenReturn(result(Map.of(RejectionCause.values()[0], 1L)));
    feeder.pollSimulator();
    assertThat(health.snapshot().totalSuccesses()).as("nothing valid").isZero();

    when(simulator.fetchStates(any())).thenReturn(result(Map.of()));
    feeder.pollSimulator();
    assertThat(health.snapshot().totalSuccesses()).isEqualTo(1);
  }

  @Test
  @DisplayName("3.6.3: a wrong address in the list of restricted aircraft stops the backend")
  void restrictedAddresses() {
    TrafficApiConfiguration configuration = new TrafficApiConfiguration();
    AircraftLabels labels = configuration.aircraftLabels(List.of(" 4588aa", "", "458807 "));
    assertThat(labels.of(Icao24.of("4588AA"))).isEqualTo(ReleaseLabel.RESTRICTED);
    assertThat(labels.of(Icao24.of("458807"))).isEqualTo(ReleaseLabel.RESTRICTED);
    assertThat(labels.of(Icao24.of("458808"))).isEqualTo(ReleaseLabel.OPEN);
    assertThatThrownBy(() -> configuration.aircraftLabels(List.of("458807", "OY-HEL")))
        .isInstanceOf(DomainValidationException.class);
  }

  private static OpenSkyPollResult result(Map<RejectionCause, Long> rejected) {
    return new OpenSkyPollResult(NOW, NOW, List.of(), rejected, OptionalInt.empty());
  }
}
