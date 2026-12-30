package dk.helitrack.application.weather;

import dk.helitrack.domain.weather.WeatherObservation;
import java.util.Map;

/**
 * Outbound port for ingesting surface weather observations (Sub-Task 2.4.1).
 *
 * <p>Every external data source sits behind a port so live DMI Open Data and the offline local
 * stand-in can be swapped without changing domain or application logic.
 */
public interface WeatherObservationPort {

  /**
   * Fetches the latest observation per synoptic station ID (e.g. {@code "06180"} for EKCH Kastrup).
   */
  Map<String, WeatherObservation> fetchLatestObservations();
}
