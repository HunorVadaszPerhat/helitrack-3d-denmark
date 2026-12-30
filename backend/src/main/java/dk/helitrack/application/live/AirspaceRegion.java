package dk.helitrack.application.live;

import java.util.Arrays;
import java.util.Locale;

/**
 * Operational Danish and North Sea airspace regions for STOMP topic partitioning (Sub-Task 2.3.1,
 * ADR-0008). Each region maps to {@code /app/airspace.{id}/snapshot} and {@code
 * /topic/airspace.{id}}.
 */
public enum AirspaceRegion {
  DENMARK("denmark", 53.0, 58.0, 3.0, 15.5),
  NORTH_SEA("north-sea", 54.5, 57.5, 3.0, 9.0),
  ZEALAND("zealand", 54.5, 56.5, 10.8, 15.5),
  JUTLAND("jutland", 54.5, 57.9, 7.8, 11.2);

  private final String id;
  private final double minLat;
  private final double maxLat;
  private final double minLon;
  private final double maxLon;

  AirspaceRegion(String id, double minLat, double maxLat, double minLon, double maxLon) {
    this.id = id;
    this.minLat = minLat;
    this.maxLat = maxLat;
    this.minLon = minLon;
    this.maxLon = maxLon;
  }

  public String id() {
    return id;
  }

  public boolean contains(double latitude, double longitude) {
    return latitude >= minLat && latitude <= maxLat && longitude >= minLon && longitude <= maxLon;
  }

  public static AirspaceRegion fromId(String rawId) {
    if (rawId == null || rawId.isBlank()) {
      throw new IllegalArgumentException("Airspace region id must not be blank");
    }
    String normalized = rawId.trim().toLowerCase(Locale.ROOT);
    return Arrays.stream(values())
        .filter(r -> r.id.equals(normalized))
        .findFirst()
        .orElseThrow(
            () ->
                new IllegalArgumentException(
                    "Unknown airspace region '"
                        + rawId
                        + "'; expected one of: denmark, north-sea, zealand, jutland"));
  }
}
