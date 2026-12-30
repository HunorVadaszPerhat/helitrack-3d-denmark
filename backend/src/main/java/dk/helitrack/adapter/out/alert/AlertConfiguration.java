package dk.helitrack.adapter.out.alert;

import dk.helitrack.application.alert.AlertLifecycleService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Spring configuration wiring {@link AlertLifecycleService} (Sub-Task 2.7.5). */
@Configuration
public class AlertConfiguration {

  @Bean
  AlertLifecycleService alertLifecycleService() {
    return new AlertLifecycleService();
  }
}
