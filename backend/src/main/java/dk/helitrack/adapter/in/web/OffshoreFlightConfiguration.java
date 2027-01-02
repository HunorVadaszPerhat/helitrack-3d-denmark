package dk.helitrack.adapter.in.web;

import dk.helitrack.application.alert.AlertLifecycleService;
import dk.helitrack.application.altimetry.RegionalAltimetryService;
import dk.helitrack.application.offshore.OffshoreAlertingService;
import dk.helitrack.application.offshore.OffshoreFlightLog;
import dk.helitrack.application.offshore.OffshoreFlightService;
import dk.helitrack.application.offshore.OffshoreProgressService;
import dk.helitrack.application.offshore.OffshoreSearchService;
import dk.helitrack.application.offshore.SearchLog;
import dk.helitrack.application.offshore.ShiftLog;
import dk.helitrack.application.offshore.ShiftLogService;
import dk.helitrack.application.traffic.TrackStore;
import dk.helitrack.domain.offshore.AlertingRules;
import dk.helitrack.domain.offshore.AlertingRules.PhaseTimes;
import dk.helitrack.domain.offshore.FlightMonitor;
import dk.helitrack.domain.offshore.MonitoringRules;
import dk.helitrack.domain.offshore.SearchObject;
import dk.helitrack.domain.offshore.SearchRules;
import dk.helitrack.domain.offshore.SearchRules.Leeway;
import dk.helitrack.domain.release.AircraftLabels;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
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
  ShiftLogService shiftLogService(ShiftLog shiftLog, OffshoreFlightLog flights, Clock clock) {
    return new ShiftLogService(shiftLog, flights, clock);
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

  @Bean
  SearchRules offshoreSearchRules(
      @Value("${helitrack.offshore.search.life-raft.downwind-percent}") double raftDownwind,
      @Value("${helitrack.offshore.search.life-raft.crosswind-percent}") double raftCrosswind,
      @Value("${helitrack.offshore.search.person.downwind-percent}") double personDownwind,
      @Value("${helitrack.offshore.search.person.crosswind-percent}") double personCrosswind,
      @Value("${helitrack.offshore.search.wind-current-percent}") double windCurrentPercent,
      @Value("${helitrack.offshore.search.wind-current-degrees}") double windCurrentDegrees,
      @Value("${helitrack.offshore.search.unknown-current-kt}") double unknownCurrent,
      @Value("${helitrack.offshore.search.drift-error-percent}") double driftError,
      @Value("${helitrack.offshore.search.searcher-error-nm}") double searcherError,
      @Value("${helitrack.offshore.search.first-search-factor}") double firstSearchFactor) {
    return new SearchRules(
        Map.of(
            SearchObject.LIFE_RAFT, new Leeway(raftDownwind, raftCrosswind),
            SearchObject.PERSON_IN_WATER, new Leeway(personDownwind, personCrosswind)),
        windCurrentPercent,
        windCurrentDegrees,
        unknownCurrent,
        driftError,
        searcherError,
        firstSearchFactor);
  }

  @Bean
  OffshoreSearchService offshoreSearchService(
      OffshoreAlertingService alerting,
      OffshoreFlightLog flights,
      SearchLog searches,
      TrackStore tracks,
      AircraftLabels labels,
      RegionalAltimetryService weather,
      SearchRules rules,
      @Value("${helitrack.offshore.search.tracked-error-nm}") double trackedError,
      @Value("${helitrack.offshore.search.reported-error-nm}") double reportedError,
      @Value("${helitrack.offshore.search.helicopter-kt}") double helicopterKnots,
      @Value("${helitrack.offshore.search.helicopter-range}") Duration helicopterRange,
      Clock clock) {
    return new OffshoreSearchService(
        alerting,
        flights,
        searches,
        tracks,
        labels,
        weather,
        rules,
        new OffshoreSearchService.Settings(
            trackedError, reportedError, helicopterKnots, helicopterRange),
        clock);
  }
}
