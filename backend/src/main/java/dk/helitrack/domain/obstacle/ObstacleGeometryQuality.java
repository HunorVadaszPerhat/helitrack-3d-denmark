package dk.helitrack.domain.obstacle;

/**
 * Data completeness flag for computed offshore wind turbine obstacle geometry (Sub-Task 2.6.2).
 */
public enum ObstacleGeometryQuality {
  /** Foundation top, hub height, and rotor diameter are all known; MSL tip height is exact. */
  COMPLETE,
  /**
   * Foundation top height is missing (or coded as DEA's {@code 0.1 m} unknown sentinel). Exact MSL
   * tip height cannot be asserted and foundation height is NEVER assumed to be zero.
   */
  MISSING_FOUNDATION_HEIGHT
}
