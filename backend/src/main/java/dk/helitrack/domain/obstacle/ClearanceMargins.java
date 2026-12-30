package dk.helitrack.domain.obstacle;

/**
 * Separate horizontal and vertical safety margins for offshore wind turbine obstacle clearance
 * (Sub-Task 2.6.3; {@code HT-OBS-01}).
 *
 * <p>Horizontal clearance is measured outside the swept rotor disc ({@code centerDistance -
 * rotorRadius}). Vertical clearance is measured above the turbine's MSL tip height.
 */
public record ClearanceMargins(
    double horizontalMarginMetres,
    double verticalMarginMetres,
    double searchRadiusMetres,
    double conservativeMissingFoundationAllowanceMetres) {

  public static final double DEFAULT_HORIZONTAL_MARGIN_METRES = 500.0;
  public static final double DEFAULT_VERTICAL_MARGIN_METRES = 150.0;
  public static final double DEFAULT_SEARCH_RADIUS_METRES = 3000.0;
  public static final double DEFAULT_MISSING_FOUNDATION_ALLOWANCE_METRES = 25.0;

  public ClearanceMargins {
    if (!Double.isFinite(horizontalMarginMetres) || horizontalMarginMetres <= 0.0) {
      throw new IllegalArgumentException(
          "horizontalMarginMetres must be finite and > 0: " + horizontalMarginMetres);
    }
    if (!Double.isFinite(verticalMarginMetres) || verticalMarginMetres <= 0.0) {
      throw new IllegalArgumentException(
          "verticalMarginMetres must be finite and > 0: " + verticalMarginMetres);
    }
    if (!Double.isFinite(searchRadiusMetres) || searchRadiusMetres < horizontalMarginMetres) {
      throw new IllegalArgumentException(
          "searchRadiusMetres must be finite and >= horizontalMarginMetres: " + searchRadiusMetres);
    }
    if (!Double.isFinite(conservativeMissingFoundationAllowanceMetres)
        || conservativeMissingFoundationAllowanceMetres <= 0.0) {
      throw new IllegalArgumentException(
          "conservativeMissingFoundationAllowanceMetres must be finite and > 0");
    }
  }

  /** Default offshore helicopter margins: 500 m horizontal from rotor tip, 150 m (~500 ft) vertical. */
  public static ClearanceMargins defaultOffshore() {
    return new ClearanceMargins(
        DEFAULT_HORIZONTAL_MARGIN_METRES,
        DEFAULT_VERTICAL_MARGIN_METRES,
        DEFAULT_SEARCH_RADIUS_METRES,
        DEFAULT_MISSING_FOUNDATION_ALLOWANCE_METRES);
  }
}
