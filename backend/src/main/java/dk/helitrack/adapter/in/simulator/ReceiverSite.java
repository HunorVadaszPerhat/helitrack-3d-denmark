package dk.helitrack.adapter.in.simulator;

import dk.helitrack.domain.model.Wgs84Position;
import java.util.List;

/**
 * A simulated 1090 MHz ground receiver (Sub-Task 1.4.3).
 *
 * @param id stable receiver name used in logs and test assertions
 * @param latitudeDegrees WGS-84 latitude of the antenna
 * @param longitudeDegrees WGS-84 longitude of the antenna
 * @param antennaHeightFeet antenna height above mean sea level in feet
 */
public record ReceiverSite(
    String id, double latitudeDegrees, double longitudeDegrees, double antennaHeightFeet) {

  /**
   * Invented coastal receiver network used by default. Positions are approximate Danish
   * aerodrome and coast locations; no real receiver sites are implied.
   */
  public static final List<ReceiverSite> DEFAULT_COASTAL_NETWORK =
      List.of(
          new ReceiverSite("esbjerg-coast", 55.5259, 8.5534, 100.0),
          new ReceiverSite("hvide-sande-coast", 56.0000, 8.1300, 100.0),
          new ReceiverSite("skrydstrup", 55.2256, 9.2639, 100.0),
          new ReceiverSite("billund", 55.7403, 9.1518, 100.0),
          new ReceiverSite("aalborg", 57.0928, 9.8492, 100.0),
          new ReceiverSite("skagen-coast", 57.7200, 10.5800, 100.0),
          new ReceiverSite("roskilde", 55.5856, 12.1314, 100.0),
          new ReceiverSite("kastrup", 55.6180, 12.6560, 100.0),
          new ReceiverSite("bornholm", 55.0633, 14.7596, 100.0));

  public ReceiverSite {
    if (id == null || id.isBlank()) {
      throw new IllegalArgumentException("receiver id must not be blank");
    }
    id = id.trim();
    // Validates latitude and longitude ranges eagerly.
    Wgs84Position.of(latitudeDegrees, longitudeDegrees);
    if (!Double.isFinite(antennaHeightFeet) || antennaHeightFeet < 0.0) {
      throw new IllegalArgumentException(
          "antennaHeightFeet must be finite and >= 0: " + antennaHeightFeet);
    }
  }

  public Wgs84Position position() {
    return Wgs84Position.of(latitudeDegrees, longitudeDegrees);
  }
}
