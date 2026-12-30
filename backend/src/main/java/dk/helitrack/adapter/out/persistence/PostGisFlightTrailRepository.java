package dk.helitrack.adapter.out.persistence;

import dk.helitrack.domain.model.AltitudeReference;
import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.trail.FlightTrailBuilder;
import dk.helitrack.domain.trail.TrailSegment;
import dk.helitrack.domain.trail.TrailVertex;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Builds and persists 3D {@code geometry(LineStringZ, 4326)} flight-leg trails in PostGIS from
 * time-partitioned {@code position_report} rows (Sub-Task 2.2.2, {@code HT-TRL-02}).
 */
@Repository
public class PostGisFlightTrailRepository {

  private static final String LOAD_POSITIONS_SQL =
      """
      SELECT
        ST_X(position) AS lon,
        ST_Y(position) AS lat,
        ST_Z(position) AS alt_m,
        time_of_applicability,
        position_z_reference
      FROM position_report
      WHERE icao24 = ?
        AND source_id = ?
        AND time_of_applicability >= ?
        AND time_of_applicability <= ?
      ORDER BY time_of_applicability ASC
      """;

  private static final String INSERT_TRAIL_SQL =
      """
      INSERT INTO flight_trail (
        icao24,
        source_id,
        started_at,
        ended_at,
        point_count,
        vertical_reference,
        geom
      )
      VALUES (?, ?, ?, ?, ?, ?, ST_GeomFromText(?, 4326))
      ON CONFLICT (icao24, source_id, started_at, ended_at) DO NOTHING
      """;

  private static final String QUERY_TRAILS_SQL =
      """
      SELECT
        id,
        icao24,
        source_id,
        started_at,
        ended_at,
        point_count,
        vertical_reference,
        ST_GeometryType(geom) AS geom_type,
        ST_CoordDim(geom) AS coord_dim,
        ST_SRID(geom) AS srid,
        ST_NPoints(geom) AS n_points,
        ST_AsText(geom) AS wkt
      FROM flight_trail
      WHERE icao24 = ?
        AND ended_at >= ?
        AND started_at <= ?
      ORDER BY started_at ASC
      """;

  private final JdbcTemplate jdbcTemplate;
  private final TransactionTemplate transactionTemplate;
  private final Duration defaultMaxGap;

  public PostGisFlightTrailRepository(
      JdbcTemplate jdbcTemplate,
      TransactionTemplate transactionTemplate,
      @Value("${helitrack.trails.max-gap:PT2M}") Duration defaultMaxGap) {
    this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate, "jdbcTemplate must not be null");
    this.transactionTemplate =
        Objects.requireNonNull(transactionTemplate, "transactionTemplate must not be null");
    this.defaultMaxGap = Objects.requireNonNull(defaultMaxGap, "defaultMaxGap must not be null");
  }

  /**
   * Queries {@code position_report} for one aircraft/source within {@code [from, to]}, splits
   * across any dropout longer than {@code maxGap}, and stores each leg as a PostGIS {@code
   * LineStringZ}.
   */
  public List<TrailSegment> buildAndStoreTrails(
      Icao24 icao24, String sourceId, Instant fromInclusive, Instant toInclusive, Duration maxGap) {
    Objects.requireNonNull(icao24, "icao24 must not be null");
    Objects.requireNonNull(sourceId, "sourceId must not be null");
    Objects.requireNonNull(fromInclusive, "fromInclusive must not be null");
    Objects.requireNonNull(toInclusive, "toInclusive must not be null");
    Duration effectiveMaxGap = maxGap != null ? maxGap : defaultMaxGap;

    List<LoadedPoint> loaded =
        jdbcTemplate.query(
            LOAD_POSITIONS_SQL,
            (rs, rowNum) ->
                new LoadedPoint(
                    new TrailVertex(
                        rs.getDouble("lon"),
                        rs.getDouble("lat"),
                        rs.getDouble("alt_m"),
                        rs.getTimestamp("time_of_applicability").toInstant()),
                    AltitudeReference.valueOf(rs.getString("position_z_reference"))),
            icao24.hex(),
            sourceId,
            Timestamp.from(fromInclusive),
            Timestamp.from(toInclusive));

    if (loaded.size() < 2) {
      return List.of();
    }

    AltitudeReference verticalReference = loaded.getFirst().reference();
    List<TrailVertex> vertices = loaded.stream().map(LoadedPoint::vertex).toList();
    List<TrailSegment> segments =
        FlightTrailBuilder.buildSegments(
            icao24, sourceId, verticalReference, vertices, effectiveMaxGap);

    if (segments.isEmpty()) {
      return List.of();
    }

    transactionTemplate.executeWithoutResult(
        status -> {
          for (TrailSegment segment : segments) {
            jdbcTemplate.update(
                INSERT_TRAIL_SQL,
                segment.icao24().hex(),
                segment.sourceId(),
                Timestamp.from(segment.startedAt()),
                Timestamp.from(segment.endedAt()),
                segment.pointCount(),
                segment.verticalReference().name(),
                toLineStringZWkt(segment.vertices()));
          }
        });

    return segments;
  }

  /** Convenience overload using the configured {@code helitrack.trails.max-gap}. */
  public List<TrailSegment> buildAndStoreTrails(
      Icao24 icao24, String sourceId, Instant fromInclusive, Instant toInclusive) {
    return buildAndStoreTrails(icao24, sourceId, fromInclusive, toInclusive, defaultMaxGap);
  }

  /** Queries stored PostGIS {@code LineStringZ} trail rows for an aircraft in a time window. */
  public List<StoredTrailRow> findStoredTrails(
      Icao24 icao24, Instant fromInclusive, Instant toInclusive) {
    return jdbcTemplate.query(
        QUERY_TRAILS_SQL,
        (rs, rowNum) ->
            new StoredTrailRow(
                rs.getLong("id"),
                Icao24.of(rs.getString("icao24")),
                rs.getString("source_id"),
                rs.getTimestamp("started_at").toInstant(),
                rs.getTimestamp("ended_at").toInstant(),
                rs.getInt("point_count"),
                AltitudeReference.valueOf(rs.getString("vertical_reference")),
                rs.getString("geom_type"),
                rs.getInt("coord_dim"),
                rs.getInt("srid"),
                rs.getInt("n_points"),
                rs.getString("wkt")),
        icao24.hex(),
        Timestamp.from(fromInclusive),
        Timestamp.from(toInclusive));
  }

  static String toLineStringZWkt(List<TrailVertex> vertices) {
    StringBuilder sb = new StringBuilder("LINESTRING Z (");
    for (int i = 0; i < vertices.size(); i++) {
      if (i > 0) {
        sb.append(", ");
      }
      TrailVertex v = vertices.get(i);
      sb.append(
          String.format(
              Locale.ROOT, "%.7f %.7f %.3f", v.longitudeDeg(), v.latitudeDeg(), v.altitudeMetres()));
    }
    sb.append(')');
    return sb.toString();
  }

  private record LoadedPoint(TrailVertex vertex, AltitudeReference reference) {}

  public record StoredTrailRow(
      long id,
      Icao24 icao24,
      String sourceId,
      Instant startedAt,
      Instant endedAt,
      int pointCount,
      AltitudeReference verticalReference,
      String geometryType,
      int coordinateDimension,
      int srid,
      int postGisPointCount,
      String wkt) {}
}
