package dk.helitrack.adapter.in.web;

import dk.helitrack.application.emergency.EmergencyAccessLog;
import dk.helitrack.application.emergency.EmergencyAccessService;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Wiring of the emergency access (Sub-Task 3.6.5). */
@Configuration
public class EmergencyAccessConfiguration {

  @Bean
  EmergencyAccessService emergencyAccessService(EmergencyAccessLog record, Clock clock) {
    return new EmergencyAccessService(record, clock);
  }
}
