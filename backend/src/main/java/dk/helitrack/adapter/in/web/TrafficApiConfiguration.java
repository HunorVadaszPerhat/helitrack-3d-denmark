package dk.helitrack.adapter.in.web;

import dk.helitrack.adapter.in.opensky.OpenSkyPollResult;
import dk.helitrack.adapter.in.opensky.OpenSkyStateObservation;
import dk.helitrack.application.traffic.IdentityService;
import dk.helitrack.application.traffic.InMemoryTrackStore;
import dk.helitrack.application.traffic.TrackQueryService;
import dk.helitrack.application.traffic.TrackStore;
import dk.helitrack.domain.classification.AircraftClassification;
import dk.helitrack.domain.classification.HelicopterClassifier;
import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.release.AircraftLabels;
import java.time.Clock;
import java.util.List;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Spring wiring for the traffic track store and query API (Sub-Task 1.5.1). */
@Configuration
public class TrafficApiConfiguration {

  /** A wrong address stops the backend: somebody believes that this aircraft is protected. */
  @Bean
  AircraftLabels aircraftLabels(
      @Value("${helitrack.labels.restricted-addresses}") List<String> restrictedAddresses) {
    return new AircraftLabels(
        restrictedAddresses.stream()
            .filter(address -> !address.isBlank())
            .map(address -> Icao24.of(address.strip()))
            .collect(Collectors.toSet()));
  }

  @Bean
  @ConditionalOnMissingBean
  TrackStore trackStore(Clock clock, AircraftLabels labels) {
    return new InMemoryTrackStore(clock, labels);
  }

  @Bean
  TrackQueryService trackQueryService(
      TrackStore trackStore, IdentityService identityService, Clock clock) {
    return new TrackQueryService(trackStore, identityService, clock);
  }

  /**
   * Helper bridging validated {@link OpenSkyPollResult} batches (live or simulated) into the active
   * {@link TrackStore} with rotorcraft classification applied.
   */
  @Bean
  PollResultTrackIngestor pollResultTrackIngestor(
      TrackStore trackStore, HelicopterClassifier helicopterClassifier) {
    return new PollResultTrackIngestor(trackStore, helicopterClassifier);
  }

  public static final class PollResultTrackIngestor {

    private final TrackStore trackStore;
    private final HelicopterClassifier classifier;

    public PollResultTrackIngestor(TrackStore trackStore, HelicopterClassifier classifier) {
      this.trackStore = trackStore;
      this.classifier = classifier;
    }

    public int ingest(OpenSkyPollResult pollResult) {
      int count = 0;
      for (OpenSkyStateObservation obs : pollResult.observations()) {
        AircraftClassification classification =
            classifier.classify(obs.report().icao24(), obs.emitterCategory());
        trackStore.upsert(obs.report(), classification);
        count++;
      }
      return count;
    }
  }
}
