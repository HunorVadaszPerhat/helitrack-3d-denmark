package dk.helitrack.adapter.out.tactical;

import dk.helitrack.application.tactical.ReleasePolicy;
import dk.helitrack.application.tactical.TacticalExchangeService;
import dk.helitrack.application.traffic.TrackQueryService;
import dk.helitrack.domain.model.Icao24;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.util.stream.Collectors;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Wiring of the tactical exchange (Sub-Task 3.3.5). An invalid setting stops the backend. */
@Configuration
@EnableConfigurationProperties(TacticalProperties.class)
public class TacticalConfiguration {

  private static final Duration INTERVAL = Duration.ofSeconds(2);

  @Bean
  TacticalExchangeService tacticalExchangeService(
      TrackQueryService trackQueryService, TacticalProperties properties, Clock clock) {
    ReleasePolicy policy =
        new ReleasePolicy(
            properties.provenance(),
            properties.releaseIdentities(),
            properties.withheldAddresses().stream()
                .map(address -> Icao24.of(address.strip()))
                .collect(Collectors.toSet()));
    return new TacticalExchangeService(trackQueryService, policy, properties.enabled(), clock);
  }

  @Bean
  @ConditionalOnBooleanProperty("helitrack.tactical.enabled")
  CotServer cotServer(
      TacticalExchangeService exchange, TacticalProperties properties, Clock clock)
      throws IOException {
    return new CotServer(exchange, clock, properties.port(), INTERVAL);
  }
}
