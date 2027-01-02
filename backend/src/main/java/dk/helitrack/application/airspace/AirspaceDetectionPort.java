package dk.helitrack.application.airspace;

import dk.helitrack.domain.airspace.AircraftVerticalState;
import dk.helitrack.domain.airspace.AirspaceDetectionResult;
import java.time.Instant;
import java.util.List;

/**
 * Outbound port for 3D airspace geofence detection using horizontal intersection, geography-based
 * approach proximity, and datum-accurate vertical checks (Sub-Task 2.5.3; {@code HT-AIR-02}).
 *
 * <p>For the system itself, so it knows all volumes. Whoever shows a result to a person has to look
 * at the label of its volume, and at that of the aircraft (Sub-Task 3.6.3).
 */
public interface AirspaceDetectionPort {

  /**
   * Evaluates a single aircraft point against all airspace volumes valid at {@code at} that either
   * intersect the point or lie within {@code approachBufferMetres} (geodesic metres on WGS-84).
   */
  List<AirspaceDetectionResult> evaluatePoint(
      double latitude,
      double longitude,
      AircraftVerticalState verticalState,
      Instant at,
      double approachBufferMetres);

  /**
   * Evaluates a single aircraft point against a specific airspace volume designator valid at {@code
   * at}, returning {@link dk.helitrack.domain.airspace.AirspaceProximity#OUTSIDE} if outside both
   * polygon and approach buffer.
   */
  AirspaceDetectionResult evaluateVolume(
      String designator,
      double latitude,
      double longitude,
      AircraftVerticalState verticalState,
      Instant at,
      double approachBufferMetres);
}
