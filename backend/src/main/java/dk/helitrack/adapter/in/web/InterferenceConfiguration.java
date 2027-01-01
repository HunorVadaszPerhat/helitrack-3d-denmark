package dk.helitrack.adapter.in.web;

import dk.helitrack.application.interference.InterferenceService;
import dk.helitrack.application.traffic.TrackStore;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** Wiring and timing of the interference monitor (Sub-Task 3.3.4). */
@Configuration
@EnableScheduling
public class InterferenceConfiguration {

  @Bean
  InterferenceService interferenceService(TrackStore trackStore, Clock clock) {
    return new InterferenceService(trackStore, clock);
  }

  @Bean
  InterferenceTimer interferenceTimer(InterferenceService interferenceService) {
    return new InterferenceTimer(interferenceService);
  }

  record InterferenceTimer(InterferenceService interferenceService) {

    /** Works in memory only, so it may share Spring's small pool of scheduler threads. */
    @Scheduled(fixedDelayString = "PT1S")
    void update() {
      interferenceService.update();
    }
  }
}
