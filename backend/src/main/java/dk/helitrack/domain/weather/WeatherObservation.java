package dk.helitrack.domain.weather;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * Surface meteorological observation for a Danish synoptic station (Sub-Task 2.4.1).
 *
 * <p>Sea-level pressure ({@code pressureHpa}) from DMI Open Data serves as a close stand-in for
 * aerodrome QNH at Danish elevations (typically 0–50 m MSL). Observations older than {@link
 * #PRESSURE_MAX_AGE} (60 minutes) are flagged stale so downstream altimetry marks derived altitudes
 * as uncorrected (HT-ALT-03).
 */
public record WeatherObservation(
    String stationId,
    String stationName,
    double latitude,
    double longitude,
    double pressureHpa,
    Double windSpeedKnots,
    Double windDirectionDeg,
    Double visibilityMetres,
    Double cloudCoverPercent,
    Double temperatureCelsius,
    Instant observedAt,
    Instant ingestedAt,
    String source,
    boolean simulated) {

  public static final double MIN_PRESSURE_HPA = 850.0;
  public static final double MAX_PRESSURE_HPA = 1085.0;
  public static final Duration PRESSURE_MAX_AGE = Duration.ofMinutes(60);

  public WeatherObservation {
    if (stationId == null || stationId.isBlank()) {
      throw new IllegalArgumentException("stationId must not be blank");
    }
    if (stationName == null || stationName.isBlank()) {
      throw new IllegalArgumentException("stationName must not be blank");
    }
    if (!Double.isFinite(latitude) || latitude < -90.0 || latitude > 90.0) {
      throw new IllegalArgumentException("latitude out of range: " + latitude);
    }
    if (!Double.isFinite(longitude) || longitude < -180.0 || longitude > 180.0) {
      throw new IllegalArgumentException("longitude out of range: " + longitude);
    }
    if (!Double.isFinite(pressureHpa)
        || pressureHpa < MIN_PRESSURE_HPA
        || pressureHpa > MAX_PRESSURE_HPA) {
      throw new IllegalArgumentException(
          "pressureHpa out of physical range [850, 1085]: " + pressureHpa);
    }
    if (windSpeedKnots != null && (!Double.isFinite(windSpeedKnots) || windSpeedKnots < 0.0)) {
      throw new IllegalArgumentException("windSpeedKnots must be finite and >= 0");
    }
    if (windDirectionDeg != null
        && (!Double.isFinite(windDirectionDeg)
            || windDirectionDeg < 0.0
            || windDirectionDeg > 360.0)) {
      throw new IllegalArgumentException("windDirectionDeg must be in [0, 360]");
    }
    if (visibilityMetres != null
        && (!Double.isFinite(visibilityMetres) || visibilityMetres < 0.0)) {
      throw new IllegalArgumentException("visibilityMetres must be finite and >= 0");
    }
    if (cloudCoverPercent != null
        && (!Double.isFinite(cloudCoverPercent)
            || cloudCoverPercent < 0.0
            || cloudCoverPercent > 100.0)) {
      throw new IllegalArgumentException("cloudCoverPercent must be in [0, 100]");
    }
    if (temperatureCelsius != null && !Double.isFinite(temperatureCelsius)) {
      throw new IllegalArgumentException("temperatureCelsius must be finite");
    }
    Objects.requireNonNull(observedAt, "observedAt must not be null");
    Objects.requireNonNull(ingestedAt, "ingestedAt must not be null");
    if (source == null || source.isBlank()) {
      throw new IllegalArgumentException("source must not be blank");
    }
  }

  /** Returns non-negative observation age in whole seconds relative to {@code now}. */
  public long ageSeconds(Instant now) {
    Objects.requireNonNull(now, "now must not be null");
    return Math.max(0L, Duration.between(observedAt, now).toSeconds());
  }

  /**
   * Returns {@code true} when pressure data is older than 60 minutes ({@code HT-ALT-03}).
   */
  public boolean isPressureStale(Instant now) {
    Objects.requireNonNull(now, "now must not be null");
    return Duration.between(observedAt, now).compareTo(PRESSURE_MAX_AGE) > 0;
  }
}
