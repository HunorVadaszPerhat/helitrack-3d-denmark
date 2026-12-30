package dk.helitrack.domain.obstacle;

import java.time.LocalDate;
import java.util.Objects;

/**
 * Validated wind turbine obstacle record imported from the Danish Energy Agency (Energistyrelsen)
 * turbine register (Sub-Task 2.6.1; {@code HT-OBS-02}).
 *
 * <p>Stores both WGS-84 geographic coordinates ({@code EPSG:4326}) and ETRS89 / UTM zone 32N
 * projected coordinates ({@code EPSG:25832}) in metres. {@code foundationTopMetres} is nullable: a
 * missing or DEA {@code 0.1 m} sentinel foundation height is preserved as {@code null} and never
 * coerced to zero (required by Sub-Task 2.6.2).
 */
public record WindTurbine(
    String gsrnId,
    String windFarmName,
    boolean offshore,
    double latitude,
    double longitude,
    double utm32EastingMetres,
    double utm32NorthingMetres,
    double hubHeightMetres,
    double rotorDiameterMetres,
    Double foundationTopMetres,
    String source,
    LocalDate registerDate) {

  /** Danish Energy Agency register sentinel value for an unknown height/dimension (0.1 m). */
  public static final double DEA_UNKNOWN_SENTINEL_METRES = 0.1;

  public WindTurbine {
    if (gsrnId == null || gsrnId.isBlank()) {
      throw new IllegalArgumentException("gsrnId must not be blank");
    }
    gsrnId = gsrnId.trim();
    if (windFarmName == null || windFarmName.isBlank()) {
      throw new IllegalArgumentException("windFarmName must not be blank");
    }
    windFarmName = windFarmName.trim();
    if (!Double.isFinite(latitude) || latitude < -90.0 || latitude > 90.0) {
      throw new IllegalArgumentException("latitude out of range: " + latitude);
    }
    if (!Double.isFinite(longitude) || longitude < -180.0 || longitude > 180.0) {
      throw new IllegalArgumentException("longitude out of range: " + longitude);
    }
    if (!Double.isFinite(utm32EastingMetres) || !Double.isFinite(utm32NorthingMetres)) {
      throw new IllegalArgumentException("UTM32 coordinates must be finite");
    }
    if (!Double.isFinite(hubHeightMetres) || hubHeightMetres <= DEA_UNKNOWN_SENTINEL_METRES) {
      throw new IllegalArgumentException(
          "hubHeightMetres must be finite and > 0.1 m (DEA unknown sentinel): " + hubHeightMetres);
    }
    if (!Double.isFinite(rotorDiameterMetres)
        || rotorDiameterMetres <= DEA_UNKNOWN_SENTINEL_METRES) {
      throw new IllegalArgumentException(
          "rotorDiameterMetres must be finite and > 0.1 m (DEA unknown sentinel): "
              + rotorDiameterMetres);
    }
    if (foundationTopMetres != null
        && (!Double.isFinite(foundationTopMetres)
            || foundationTopMetres <= DEA_UNKNOWN_SENTINEL_METRES)) {
      throw new IllegalArgumentException(
          "foundationTopMetres must be null or > 0.1 m (DEA unknown sentinel): "
              + foundationTopMetres);
    }
    if (source == null || source.isBlank()) {
      throw new IllegalArgumentException("source must not be blank");
    }
    Objects.requireNonNull(registerDate, "registerDate must not be null");
  }
}
