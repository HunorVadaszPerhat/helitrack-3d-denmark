package dk.helitrack.domain.prediction;

/**
 * Configurable Short-Term Conflict Alert (STCA) separation thresholds and look-ahead horizon
 * (Sub-Task 2.7.4; {@code HT-PRD-02}).
 */
public record ConflictParameters(
    double horizontalSeparationMetres,
    double verticalSeparationMetres,
    double lookAheadSeconds) {

  /** 1.0 NM default tactical helicopter horizontal separation (1,852 m). */
  public static final double DEFAULT_HORIZONTAL_SEPARATION_M = 1852.0;

  /** 500 ft default tactical helicopter vertical separation (152.4 m). */
  public static final double DEFAULT_VERTICAL_SEPARATION_M = 152.4;

  /** 120 s STCA look-ahead horizon (ensures >= 30 s warning per HT-PRD-02). */
  public static final double DEFAULT_LOOK_AHEAD_SECONDS = 120.0;

  public ConflictParameters {
    if (!Double.isFinite(horizontalSeparationMetres) || horizontalSeparationMetres <= 0.0) {
      throw new IllegalArgumentException(
          "horizontalSeparationMetres must be finite and > 0: " + horizontalSeparationMetres);
    }
    if (!Double.isFinite(verticalSeparationMetres) || verticalSeparationMetres <= 0.0) {
      throw new IllegalArgumentException(
          "verticalSeparationMetres must be finite and > 0: " + verticalSeparationMetres);
    }
    if (!Double.isFinite(lookAheadSeconds) || lookAheadSeconds <= 0.0) {
      throw new IllegalArgumentException(
          "lookAheadSeconds must be finite and > 0: " + lookAheadSeconds);
    }
  }

  public static ConflictParameters defaultOffshore() {
    return new ConflictParameters(
        DEFAULT_HORIZONTAL_SEPARATION_M,
        DEFAULT_VERTICAL_SEPARATION_M,
        DEFAULT_LOOK_AHEAD_SECONDS);
  }
}
