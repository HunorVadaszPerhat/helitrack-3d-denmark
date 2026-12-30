package dk.helitrack.domain.airspace;

/**
 * Complete vertical state of an aircraft across all three operational aviation datums (Sub-Task
 * 2.5.3; {@code HT-AIR-02}).
 *
 * <p>Holding pressure altitude ({@code 1013.25 hPa}), QNH-corrected altitude ({@code AMSL}), and
 * terrain-referenced height ({@code AGL}) explicitly allows every airspace limit to be evaluated in
 * the exact datum in which it was published.
 */
public record AircraftVerticalState(
    double pressureAltitudeFeet, double altitudeMslFeet, double heightAglFeet) {

  public AircraftVerticalState {
    if (!Double.isFinite(pressureAltitudeFeet)
        || !Double.isFinite(altitudeMslFeet)
        || !Double.isFinite(heightAglFeet)) {
      throw new IllegalArgumentException("All vertical state altitudes must be finite");
    }
  }
}
