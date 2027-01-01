package dk.helitrack.adapter.in.web;

import dk.helitrack.adapter.in.opensky.OpenSkyPollResult;
import dk.helitrack.adapter.in.opensky.OpenSkyStateObservation;
import dk.helitrack.application.traffic.IdentityService;
import dk.helitrack.application.traffic.InMemoryTrackStore;
import dk.helitrack.application.traffic.TrackQueryService;
import dk.helitrack.application.traffic.TrackStore;
import dk.helitrack.domain.classification.AircraftClassification;
import dk.helitrack.domain.classification.HelicopterClassifier;
import java.time.Clock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Spring wiring for the traffic track store and query API (Sub-Task 1.5.1). */
@Configuration
public class TrafficApiConfiguration {

  @Bean
  @ConditionalOnMissingBean
  TrackStore trackStore(Clock clock) {
    return new InMemoryTrackStore(clock);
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
