package dk.helitrack.adapter.in.web;

import dk.helitrack.application.alert.AlertLifecycleService;
import dk.helitrack.application.offshore.OffshoreAlertingService;
import dk.helitrack.application.offshore.OffshoreFlightLog;
import dk.helitrack.application.offshore.OffshoreFlightService;
import dk.helitrack.application.offshore.OffshoreProgressService;
import dk.helitrack.application.traffic.TrackStore;
import dk.helitrack.domain.offshore.AlertingRules;
import dk.helitrack.domain.offshore.AlertingRules.PhaseTimes;
import dk.helitrack.domain.offshore.FlightMonitor;
import dk.helitrack.domain.offshore.MonitoringRules;
import java.time.Clock;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Wiring of the offshore flights (Feature 3.5). */
@Configuration
public class OffshoreFlightConfiguration {

  @Bean
  FlightMonitor offshoreFlightMonitor(
      @Value("${helitrack.offshore.long-leg}") Duration longLeg,
      @Value("${helitrack.offshore.operations-normal-after}") Duration operationsNormalAfter,
      @Value("${helitrack.offshore.final-reserve}") Duration finalReserve,
      @Value("${helitrack.offshore.estimate-tolerance}") Duration estimateTolerance) {
    return new FlightMonitor(
        new MonitoringRules(longLeg, operationsNormalAfter, finalReserve, estimateTolerance));
  }

  @Bean
  AlertingRules offshoreAlertingRules(
      @Value("${helitrack.offshore.en-route.uncertainty-after}") Duration enRouteUncertainty,
      @Value("${helitrack.offshore.en-route.alert-after}") Duration enRouteAlert,
      @Value("${helitrack.offshore.en-route.distress-after}") Duration enRouteDistress,
      @Value("${helitrack.offshore.landing.uncertainty-after}") Duration landingUncertainty,
      @Value("${helitrack.offshore.landing.alert-after}") Duration landingAlert,
      @Value("${helitrack.offshore.landing.distress-after}") Duration landingDistress) {
    return new AlertingRules(
        new PhaseTimes(enRouteUncertainty, enRouteAlert, enRouteDistress),
        new PhaseTimes(landingUncertainty, landingAlert, landingDistress));
  }

  @Bean
  OffshoreFlightService offshoreFlightService(
      OffshoreFlightLog flights, FlightMonitor monitor, Clock clock) {
    return new OffshoreFlightService(flights, monitor, clock);
  }

  @Bean
  OffshoreProgressService offshoreProgressService(
      TrackStore tracks, FlightMonitor monitor, AlertingRules rules, Clock clock) {
    return new OffshoreProgressService(tracks, monitor, rules, clock);
  }

  @Bean
  OffshoreAlertingService offshoreAlertingService(
      OffshoreFlightLog flights,
      FlightMonitor monitor,
      AlertingRules rules,
      AlertLifecycleService alerts,
      Clock clock) {
    return new OffshoreAlertingService(flights, monitor, rules, alerts, clock);
  }
}
