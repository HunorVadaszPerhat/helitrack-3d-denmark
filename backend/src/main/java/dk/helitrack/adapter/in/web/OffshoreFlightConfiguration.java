package dk.helitrack.adapter.in.web;

import dk.helitrack.application.offshore.OffshoreFlightLog;
import dk.helitrack.application.offshore.OffshoreFlightService;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Wiring of the offshore flights (Sub-Task 3.5.1). */
@Configuration
public class OffshoreFlightConfiguration {

  @Bean
  OffshoreFlightService offshoreFlightService(OffshoreFlightLog flights, Clock clock) {
    return new OffshoreFlightService(flights, clock);
  }
}
