package dk.helitrack.adapter.in.opensky;

import dk.helitrack.domain.model.PositionReport;
import java.util.Objects;

/**
 * A validated domain {@link PositionReport} paired with OpenSky-specific supplementary fields
 * carried forward to downstream rotorcraft classification (1.3.4) and operator telemetry.
 */
public record OpenSkyStateObservation(
    PositionReport report,
    String originCountry,
    Double verticalRateMetersPerSecond,
    boolean specialPurposeIndicator,
    OpenSkyPositionSource positionSource,
    Integer emitterCategory) {

  /** OpenSky / ADS-B emitter category code for Rotorcraft (index 17 when {@code extended=1}). */
  public static final int EMITTER_CATEGORY_ROTORCRAFT = 8;

  public OpenSkyStateObservation {
    Objects.requireNonNull(report, "report must not be null");
    positionSource = positionSource != null ? positionSource : OpenSkyPositionSource.UNKNOWN;
  }

  /**
   * Returns {@code true} when this observation carries an ICAO special emergency transponder code
   * ({@code 7500} hijack, {@code 7600} radio failure, or {@code 7700} emergency; HT-ING-03).
   */
  public boolean hasEmergencySquawk() {
    return report.squawk() != null && report.squawk().isSpecialEmergencyCode();
  }

  /** Returns {@code true} if OpenSky reported ADS-B emitter category 8 (Rotorcraft). */
  public boolean isReportedRotorcraft() {
    return emitterCategory != null && emitterCategory == EMITTER_CATEGORY_ROTORCRAFT;
  }
}
