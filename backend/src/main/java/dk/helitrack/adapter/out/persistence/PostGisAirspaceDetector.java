package dk.helitrack.adapter.out.persistence;

import dk.helitrack.application.airspace.AirspaceDetectionPort;
import dk.helitrack.application.airspace.TemporaryActivationRegistry;
import dk.helitrack.domain.airspace.ActivitySchedule;
import dk.helitrack.domain.airspace.AircraftVerticalState;
import dk.helitrack.domain.airspace.AirspaceClass;
import dk.helitrack.domain.airspace.AirspaceDetectionResult;
import dk.helitrack.domain.airspace.AirspaceProximity;
import dk.helitrack.domain.airspace.AirspaceType;
import dk.helitrack.domain.airspace.AirspaceVolume;
import dk.helitrack.domain.airspace.PolygonRing;
import dk.helitrack.domain.airspace.ValidityWindow;
import dk.helitrack.domain.airspace.VerticalDatum;
import dk.helitrack.domain.airspace.VerticalLimit;
import dk.helitrack.domain.airspace.VerticalLimitEvaluator;
import dk.helitrack.domain.airspace.VerticalRelation;
import dk.helitrack.domain.release.ReleaseLabel;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Time;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * PostGIS spatial detector implementing {@link AirspaceDetectionPort} (Sub-Task 2.5.3; {@code
 * HT-AIR-02}, ADR-0009).
 *
 * <p>Uses {@code ST_Intersects} on WGS-84 geometry for inside/edge containment, {@code ST_DWithin}
 * on {@code geography} for geodesic metre-accurate approach buffering (avoiding high-latitude
 * degree distortion at 55°–58° N), and {@link VerticalLimitEvaluator} for datum-accurate vertical
 * classification.
 */
public class PostGisAirspaceDetector implements AirspaceDetectionPort {

  private static final String DETECT_NEARBY_SQL =
      """
      WITH pt AS (
        SELECT ST_SetSRID(ST_MakePoint(?, ?), 4326) AS geom
      )
      SELECT
        v.designator, v.name, v.airspace_type, v.airspace_class,
        ST_AsText(v.boundary) AS boundary_wkt,
        v.lower_limit_value, v.lower_limit_datum,
        v.upper_limit_value, v.upper_limit_datum,
        v.always_active, v.active_from_utc, v.active_until_utc, v.active_days, v.activity_notes,
        v.airac_cycle, v.effective_from, v.effective_until, v.synthetic, v.label,
        ST_Intersects(v.boundary, pt.geom) AS is_inside,
        ST_DWithin(v.boundary::geography, pt.geom::geography, ?) AS is_approaching,
        ST_Distance(v.boundary::geography, pt.geom::geography) AS distance_m
      FROM airspace_volume v, pt
      WHERE v.effective_from <= ?
        AND (v.effective_until IS NULL OR v.effective_until > ?)
        AND ST_DWithin(v.boundary::geography, pt.geom::geography, ?)
      ORDER BY distance_m ASC, v.designator ASC
      """;

  private static final String DETECT_SINGLE_VOLUME_SQL =
      """
      WITH pt AS (
        SELECT ST_SetSRID(ST_MakePoint(?, ?), 4326) AS geom
      )
      SELECT
        v.designator, v.name, v.airspace_type, v.airspace_class,
        ST_AsText(v.boundary) AS boundary_wkt,
        v.lower_limit_value, v.lower_limit_datum,
        v.upper_limit_value, v.upper_limit_datum,
        v.always_active, v.active_from_utc, v.active_until_utc, v.active_days, v.activity_notes,
        v.airac_cycle, v.effective_from, v.effective_until, v.synthetic, v.label,
        ST_Intersects(v.boundary, pt.geom) AS is_inside,
        ST_DWithin(v.boundary::geography, pt.geom::geography, ?) AS is_approaching,
        ST_Distance(v.boundary::geography, pt.geom::geography) AS distance_m
      FROM airspace_volume v, pt
      WHERE v.designator = ?
        AND v.effective_from <= ?
        AND (v.effective_until IS NULL OR v.effective_until > ?)
      LIMIT 1
      """;

  private final JdbcTemplate jdbcTemplate;
  private final TemporaryActivationRegistry activationRegistry;

  public PostGisAirspaceDetector(JdbcTemplate jdbcTemplate) {
    this(jdbcTemplate, new TemporaryActivationRegistry());
  }

  public PostGisAirspaceDetector(
      JdbcTemplate jdbcTemplate, TemporaryActivationRegistry activationRegistry) {
    this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate, "jdbcTemplate must not be null");
    this.activationRegistry =
        Objects.requireNonNull(activationRegistry, "activationRegistry must not be null");
  }

  @Override
  public List<AirspaceDetectionResult> evaluatePoint(
      double latitude,
      double longitude,
      AircraftVerticalState verticalState,
      Instant at,
      double approachBufferMetres) {
    validateInputs(latitude, longitude, verticalState, at, approachBufferMetres);
    LocalDate date = at.atZone(ZoneOffset.UTC).toLocalDate();
    Date sqlDate = Date.valueOf(date);
    return jdbcTemplate.query(
        DETECT_NEARBY_SQL,
        (rs, rowNum) -> mapResult(rs, verticalState, at, activationRegistry),
        longitude,
        latitude,
        approachBufferMetres,
        sqlDate,
        sqlDate,
        approachBufferMetres);
  }

  @Override
  public AirspaceDetectionResult evaluateVolume(
      String designator,
      double latitude,
      double longitude,
      AircraftVerticalState verticalState,
      Instant at,
      double approachBufferMetres) {
    if (designator == null || designator.isBlank()) {
      throw new IllegalArgumentException("designator must not be blank");
    }
    validateInputs(latitude, longitude, verticalState, at, approachBufferMetres);
    LocalDate date = at.atZone(ZoneOffset.UTC).toLocalDate();
    Date sqlDate = Date.valueOf(date);
    List<AirspaceDetectionResult> results =
        jdbcTemplate.query(
            DETECT_SINGLE_VOLUME_SQL,
            (rs, rowNum) -> mapResult(rs, verticalState, at, activationRegistry),
            longitude,
            latitude,
            approachBufferMetres,
            designator,
            sqlDate,
            sqlDate);
    if (results.isEmpty()) {
      throw new IllegalArgumentException(
          "No airspace volume found for designator '" + designator + "' on " + date);
    }
    return results.getFirst();
  }

  private static void validateInputs(
      double latitude,
      double longitude,
      AircraftVerticalState verticalState,
      Instant at,
      double approachBufferMetres) {
    if (!Double.isFinite(latitude) || latitude < -90.0 || latitude > 90.0) {
      throw new IllegalArgumentException("latitude out of range: " + latitude);
    }
    if (!Double.isFinite(longitude) || longitude < -180.0 || longitude > 180.0) {
      throw new IllegalArgumentException("longitude out of range: " + longitude);
    }
    Objects.requireNonNull(verticalState, "verticalState must not be null");
    Objects.requireNonNull(at, "at must not be null");
    if (!Double.isFinite(approachBufferMetres) || approachBufferMetres < 0.0) {
      throw new IllegalArgumentException(
          "approachBufferMetres must be finite and >= 0: " + approachBufferMetres);
    }
  }

  private static AirspaceDetectionResult mapResult(
      ResultSet rs,
      AircraftVerticalState verticalState,
      Instant at,
      TemporaryActivationRegistry activationRegistry)
      throws SQLException {
    AirspaceVolume volume = mapVolume(rs);
    boolean inside = rs.getBoolean("is_inside");
    boolean approaching = rs.getBoolean("is_approaching");
    double distanceMetres = Math.max(0.0, rs.getDouble("distance_m"));
    VerticalRelation vertical =
        VerticalLimitEvaluator.evaluate(verticalState, volume.lowerLimit(), volume.upperLimit());

    AirspaceProximity proximity;
    if (inside) {
      proximity =
          switch (vertical) {
            case INSIDE -> AirspaceProximity.INSIDE;
            case ABOVE -> AirspaceProximity.ABOVE;
            case BELOW -> AirspaceProximity.BELOW;
          };
    } else if (approaching && vertical == VerticalRelation.INSIDE) {
      proximity = AirspaceProximity.APPROACHING;
    } else {
      proximity = AirspaceProximity.OUTSIDE;
    }

    boolean active =
        volume.activity().isActiveAt(at)
            || activationRegistry.isTemporarilyActive(volume.designator(), at);
    return new AirspaceDetectionResult(
        volume, proximity, inside, approaching && !inside, distanceMetres, vertical, active);
  }

  private static AirspaceVolume mapVolume(ResultSet rs) throws SQLException {
    String designator = rs.getString("designator");
    String name = rs.getString("name");
    AirspaceType type = AirspaceType.valueOf(rs.getString("airspace_type"));
    AirspaceClass airspaceClass = AirspaceClass.valueOf(rs.getString("airspace_class"));
    PolygonRing boundary = PostGisAirspaceRepository.parseWktPolygon(rs.getString("boundary_wkt"));

    VerticalLimit lowerLimit =
        new VerticalLimit(
            rs.getDouble("lower_limit_value"),
            VerticalDatum.valueOf(rs.getString("lower_limit_datum")));
    VerticalLimit upperLimit =
        new VerticalLimit(
            rs.getDouble("upper_limit_value"),
            VerticalDatum.valueOf(rs.getString("upper_limit_datum")));

    boolean alwaysActive = rs.getBoolean("always_active");
    Time fromTime = rs.getTime("active_from_utc");
    Time untilTime = rs.getTime("active_until_utc");
    LocalTime activeFrom = fromTime != null ? fromTime.toLocalTime() : null;
    LocalTime activeUntil = untilTime != null ? untilTime.toLocalTime() : null;
    Set<DayOfWeek> activeDays = parseDays(rs.getString("active_days"));
    ActivitySchedule activity =
        new ActivitySchedule(
            alwaysActive, activeFrom, activeUntil, activeDays, rs.getString("activity_notes"));

    Date effFrom = rs.getDate("effective_from");
    Date effUntil = rs.getDate("effective_until");
    ValidityWindow validity =
        new ValidityWindow(
            rs.getString("airac_cycle"),
            effFrom.toLocalDate(),
            effUntil != null ? effUntil.toLocalDate() : null);

    return new AirspaceVolume(
        designator,
        name,
        type,
        airspaceClass,
        boundary,
        lowerLimit,
        upperLimit,
        activity,
        validity,
        rs.getBoolean("synthetic"),
        ReleaseLabel.valueOf(rs.getString("label")));
  }

  private static Set<DayOfWeek> parseDays(String csv) {
    if (csv == null || csv.isBlank()) {
      return Set.of();
    }
    Set<DayOfWeek> days = EnumSet.noneOf(DayOfWeek.class);
    Arrays.stream(csv.split(","))
        .map(String::trim)
        .filter(s -> !s.isEmpty())
        .map(DayOfWeek::valueOf)
        .forEach(days::add);
    return days;
  }
}
