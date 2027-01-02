package dk.helitrack.adapter.in.web;

import dk.helitrack.adapter.in.opensky.GeoBoundingBox;
import dk.helitrack.adapter.in.opensky.OpenSkyFeedHealthMonitor;
import dk.helitrack.adapter.in.opensky.OpenSkyPollResult;
import dk.helitrack.adapter.in.opensky.OpenSkyStateClient;
import java.util.Objects;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Periodically polls the simulated traffic source into {@link
 * dk.helitrack.application.traffic.TrackStore} when running in simulator mode so {@code GET
 * /api/v1/tracks} and the 3D globe immediately display active Danish helicopter scenarios
 * (Sub-Task 1.7.5).
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(
    prefix = "helitrack.traffic",
    name = "source",
    havingValue = "simulator",
    matchIfMissing = true)
@ConditionalOnProperty(
    prefix = "helitrack.simulator.feeder",
    name = "enabled",
    havingValue = "true",
    matchIfMissing = true)
public class SimulatorTrackFeeder {

  /** Covers Denmark and North Sea offshore helidecks (Tyra East, Horns Rev). */
  private static final GeoBoundingBox DENMARK_AND_NORTH_SEA =
      new GeoBoundingBox(53.0, 58.0, 4.0, 15.3);

  private final OpenSkyStateClient stateClient;
  private final TrafficApiConfiguration.PollResultTrackIngestor ingestor;
  private final OpenSkyFeedHealthMonitor feedHealthMonitor;

  public SimulatorTrackFeeder(
      OpenSkyStateClient stateClient,
      TrafficApiConfiguration.PollResultTrackIngestor ingestor,
      OpenSkyFeedHealthMonitor feedHealthMonitor) {
    this.stateClient = Objects.requireNonNull(stateClient, "stateClient must not be null");
    this.ingestor = Objects.requireNonNull(ingestor, "ingestor must not be null");
    this.feedHealthMonitor =
        Objects.requireNonNull(feedHealthMonitor, "feedHealthMonitor must not be null");
  }

  @Scheduled(fixedDelayString = "${helitrack.simulator.feeder.interval-ms:1000}")
  public void pollSimulator() {
    OpenSkyPollResult result = stateClient.fetchStates(DENMARK_AND_NORTH_SEA);
    ingestor.ingest(result);
    // An empty sky is no fault. And if all aircraft were restricted, the state of the feed would
    // tell everybody that there are some (Sub-Task 3.6.3).
    if (result.acceptedCount() > 0 || result.rejectedCount() == 0) {
      feedHealthMonitor.recordSuccess(result.receivedAt());
    }
  }
}
