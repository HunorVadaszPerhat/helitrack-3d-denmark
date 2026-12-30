package dk.helitrack.application.replay;

import dk.helitrack.domain.prediction.Wgs84Ellipsoid;
import dk.helitrack.domain.replay.DistanceMeasurement;
import dk.helitrack.domain.replay.InvestigationCase;
import java.time.Instant;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;

/**
 * Application service backing the investigator's replay workspace: WGS-84 point-to-point distance
 * & bearing measurements, and lossless case save/reopen (Sub-Task 3.1.4).
 */
public final class InvestigationWorkspaceService {

  private static final double METRES_PER_NAUTICAL_MILE = 1852.0;

  private final InvestigationCaseRepository repository;

  public InvestigationWorkspaceService(InvestigationCaseRepository repository) {
    this.repository = Objects.requireNonNull(repository, "repository must not be null");
  }

  /**
   * Measures true WGS-84 ellipsoidal horizontal distance (NM & metres), initial true bearing
   * (degrees), and vertical separation (feet) between two 3D points.
   */
  public DistanceMeasurement measureDistance(
      String id,
      Instant timestamp,
      String label,
      double fromLatDeg,
      double fromLonDeg,
      double fromAltFt,
      double toLatDeg,
      double toLonDeg,
      double toAltFt) {
    double metres = Wgs84Ellipsoid.distanceMetres(fromLatDeg, fromLonDeg, toLatDeg, toLonDeg);
    double nm = metres / METRES_PER_NAUTICAL_MILE;
    double verticalFt = Math.abs(toAltFt - fromAltFt);
    double bearingDeg = initialBearingDegrees(fromLatDeg, fromLonDeg, toLatDeg, toLonDeg);
    return new DistanceMeasurement(
        id,
        timestamp,
        label,
        fromLatDeg,
        fromLonDeg,
        fromAltFt,
        toLatDeg,
        toLonDeg,
        toAltFt,
        nm,
        metres,
        verticalFt,
        bearingDeg);
  }

  /** Saves an investigation case snapshot. */
  public InvestigationCase saveCase(InvestigationCase investigationCase) {
    Objects.requireNonNull(investigationCase, "investigationCase must not be null");
    return repository.save(investigationCase);
  }

  /** Reopens a previously saved investigation case identically as saved. */
  public InvestigationCase reopenCase(String caseId) {
    if (caseId == null || caseId.isBlank()) {
      throw new IllegalArgumentException("caseId must not be blank");
    }
    return repository
        .findById(caseId)
        .orElseThrow(() -> new NoSuchElementException("Investigation case not found: " + caseId));
  }

  public List<InvestigationCase> listCases() {
    return repository.findAll();
  }

  private static double initialBearingDegrees(
      double lat1Deg, double lon1Deg, double lat2Deg, double lon2Deg) {
    if (Math.abs(lat1Deg - lat2Deg) < 1e-12 && Math.abs(lon1Deg - lon2Deg) < 1e-12) {
      return 0.0;
    }
    double phi1 = Math.toRadians(lat1Deg);
    double phi2 = Math.toRadians(lat2Deg);
    double deltaLambda = Math.toRadians(lon2Deg - lon1Deg);
    double y = Math.sin(deltaLambda) * Math.cos(phi2);
    double x =
        Math.cos(phi1) * Math.sin(phi2)
            - Math.sin(phi1) * Math.cos(phi2) * Math.cos(deltaLambda);
    double deg = Math.toDegrees(Math.atan2(y, x));
    return (deg + 360.0) % 360.0;
  }
}
