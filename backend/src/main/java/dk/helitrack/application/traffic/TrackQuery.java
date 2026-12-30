package dk.helitrack.application.traffic;

import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.model.TrackFreshness;
import dk.helitrack.domain.model.Wgs84Position;

/**
 * Validated filter criteria for {@code GET /api/v1/tracks} (Sub-Task 1.5.1, HT-HMI-03).
 *
 * <p>Bounding box parameters are all-or-nothing: providing only a subset raises {@link
 * ApiErrorCode#HT_INCOMPLETE_BOUNDING_BOX}; inverted or out-of-range coordinates raise {@link
 * ApiErrorCode#HT_INVALID_BOUNDING_BOX}.
 */
public record TrackQuery(
    Double minLat,
    Double maxLat,
    Double minLon,
    Double maxLon,
    DataProvenance provenance,
    String sourceId,
    TrackFreshness freshness) {

  public TrackQuery {
    boolean anyBox = minLat != null || maxLat != null || minLon != null || maxLon != null;
    boolean allBox = minLat != null && maxLat != null && minLon != null && maxLon != null;
    if (anyBox && !allBox) {
      throw new InvalidTrackQueryException(
          ApiErrorCode.HT_INCOMPLETE_BOUNDING_BOX,
          "Bounding box requires all four parameters: minLat, maxLat, minLon, and maxLon");
    }
    if (allBox) {
      if (!Double.isFinite(minLat)
          || !Double.isFinite(maxLat)
          || !Double.isFinite(minLon)
          || !Double.isFinite(maxLon)) {
        throw new InvalidTrackQueryException(
            ApiErrorCode.HT_INVALID_BOUNDING_BOX, "Bounding box coordinates must be finite numbers");
      }
      if (minLat < Wgs84Position.MIN_LATITUDE
          || maxLat > Wgs84Position.MAX_LATITUDE
          || minLat >= maxLat) {
        throw new InvalidTrackQueryException(
            ApiErrorCode.HT_INVALID_BOUNDING_BOX,
            String.format(
                "Invalid latitude bounds [minLat=%.4f, maxLat=%.4f]; require -90 <= minLat < maxLat <= 90",
                minLat, maxLat));
      }
      if (minLon < Wgs84Position.MIN_LONGITUDE
          || maxLon > Wgs84Position.MAX_LONGITUDE
          || minLon >= maxLon) {
        throw new InvalidTrackQueryException(
            ApiErrorCode.HT_INVALID_BOUNDING_BOX,
            String.format(
                "Invalid longitude bounds [minLon=%.4f, maxLon=%.4f]; require -180 <= minLon < maxLon <= 180",
                minLon, maxLon));
      }
    }
    sourceId = (sourceId == null || sourceId.isBlank()) ? null : sourceId.trim();
  }

  public boolean hasBoundingBox() {
    return minLat != null;
  }

  public boolean contains(Wgs84Position position) {
    if (!hasBoundingBox()) {
      return true;
    }
    double lat = position.latitudeDegrees();
    double lon = position.longitudeDegrees();
    return lat >= minLat && lat <= maxLat && lon >= minLon && lon <= maxLon;
  }
}
