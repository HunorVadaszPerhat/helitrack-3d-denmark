package dk.helitrack.adapter.in.web;

import dk.helitrack.application.offshore.OffshoreFlightLog;
import dk.helitrack.application.offshore.OffshoreFlightService;
import dk.helitrack.application.offshore.OffshoreProgressService;
import dk.helitrack.application.traffic.TrackStore;
import dk.helitrack.domain.offshore.FlightMonitor;
import dk.helitrack.domain.offshore.MonitoringRules;
import java.time.Clock;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Wiring of the offshore flights (Sub-Tasks 3.5.1 and 3.5.2). */
@Configuration
public class OffshoreFlightConfiguration {

  @Bean
  OffshoreFlightService offshoreFlightService(OffshoreFlightLog flights, Clock clock) {
    return new OffshoreFlightService(flights, clock);
  }

  @Bean
  OffshoreProgressService offshoreProgressService(
      TrackStore tracks,
      Clock clock,
      @Value("${helitrack.offshore.long-leg}") Duration longLeg,
      @Value("${helitrack.offshore.operations-normal-after}") Duration operationsNormalAfter,
      @Value("${helitrack.offshore.final-reserve}") Duration finalReserve,
      @Value("${helitrack.offshore.estimate-tolerance}") Duration estimateTolerance) {
    return new OffshoreProgressService(
        tracks,
        new FlightMonitor(
            new MonitoringRules(
                longLeg, operationsNormalAfter, finalReserve, estimateTolerance)),
        clock);
  }
}
