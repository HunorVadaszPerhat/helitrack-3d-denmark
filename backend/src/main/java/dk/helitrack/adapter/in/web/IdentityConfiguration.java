package dk.helitrack.adapter.in.web;

import dk.helitrack.application.traffic.IdentityLog;
import dk.helitrack.application.traffic.IdentityService;
import dk.helitrack.application.traffic.TrackStore;
import dk.helitrack.domain.airpicture.IdentityRules;
import dk.helitrack.domain.model.Icao24;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.stream.Collectors;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Wiring and timing of the identity rules (Sub-Task 3.3.3). */
@Configuration
public class IdentityConfiguration {

  @Bean
  IdentityService identityService(
      TrackStore trackStore,
      IdentityLog identityLog,
      Clock clock,
      @Value("${helitrack.identity.friendly-addresses:}") List<String> friendlyAddresses) {
    IdentityRules rules =
        new IdentityRules(
            friendlyAddresses.stream()
                .filter(address -> !address.isBlank())
                .map(address -> Icao24.of(address.strip()))
                .collect(Collectors.toSet()));
    return new IdentityService(trackStore, rules, identityLog, clock);
  }

  @Bean
  RuleTimer identityRuleTimer(IdentityService identityService) {
    return new RuleTimer(identityService);
  }

  /**
   * Runs the rules every second, and less often while the database is down.
   *
   * <p>It has a thread of its own. Spring's scheduled jobs share a small pool, and there a database
   * that does not answer would also hold up the traffic feeds.
   */
  static final class RuleTimer implements DisposableBean {

    private static final Duration INTERVAL = Duration.ofSeconds(1);
    private static final Duration INTERVAL_DURING_OUTAGE = Duration.ofSeconds(10);

    private final Thread thread;

    RuleTimer(IdentityService identityService) {
      thread =
          Thread.ofVirtual()
              .name("identity-rules")
              .start(
                  () -> {
                    try {
                      Thread.sleep(INTERVAL);
                      while (true) {
                        boolean recorded = identityService.applyRules();
                        Thread.sleep(recorded ? INTERVAL : INTERVAL_DURING_OUTAGE);
                      }
                    } catch (InterruptedException ex) {
                      // The application is stopping
                    }
                  });
    }

    @Override
    public void destroy() {
      thread.interrupt();
    }
  }
}
