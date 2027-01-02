package dk.helitrack.adapter.out.persistence;

import dk.helitrack.application.airspace.AirspaceRepository;
import dk.helitrack.domain.airspace.ActivitySchedule;
import dk.helitrack.domain.airspace.AirspaceClass;
import dk.helitrack.domain.airspace.AirspaceType;
import dk.helitrack.domain.airspace.AirspaceVolume;
import dk.helitrack.domain.airspace.PolygonRing;
import dk.helitrack.domain.airspace.ValidityWindow;
import dk.helitrack.domain.airspace.VerticalDatum;
import dk.helitrack.domain.airspace.VerticalLimit;
import dk.helitrack.domain.release.ReleaseLabel;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Time;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/**
 * PostGIS implementation of {@link AirspaceRepository} supporting AIRAC cycle pre-loading,
 * automatic effective-date cutover, and full historical retention (Sub-Task 2.5.2; {@code
 * HT-AIR-03}).
 */
public class PostGisAirspaceRepository implements AirspaceRepository {

  private static final String CLOSE_PRIOR_OPEN_VERSION_SQL =
      """
      UPDATE airspace_volume
      SET effective_until = ?
      WHERE designator = ?
        AND effective_from < ?
        AND (effective_until IS NULL OR effective_until > ?)
      """;

  private static final String UPSERT_VOLUME_SQL =
      """
      INSERT INTO airspace_volume (
        designator, name, airspace_type, airspace_class,
        boundary,
        lower_limit_value, lower_limit_datum,
        upper_limit_value, upper_limit_datum,
        always_active, active_from_utc, active_until_utc, active_days, activity_notes,
        airac_cycle, effective_from, effective_until, synthetic, label
      ) VALUES (
        ?, ?, ?, ?,
        ST_GeomFromText(?, 4326),
        ?, ?,
        ?, ?,
        ?, ?, ?, ?, ?,
        ?, ?, ?, ?, ?
      )
      ON CONFLICT (designator, airac_cycle) DO UPDATE SET
        name              = EXCLUDED.name,
        airspace_type     = EXCLUDED.airspace_type,
        airspace_class    = EXCLUDED.airspace_class,
        boundary          = EXCLUDED.boundary,
        lower_limit_value = EXCLUDED.lower_limit_value,
        lower_limit_datum = EXCLUDED.lower_limit_datum,
        upper_limit_value = EXCLUDED.upper_limit_value,
        upper_limit_datum = EXCLUDED.upper_limit_datum,
        always_active     = EXCLUDED.always_active,
        active_from_utc   = EXCLUDED.active_from_utc,
        active_until_utc  = EXCLUDED.active_until_utc,
        active_days       = EXCLUDED.active_days,
        activity_notes    = EXCLUDED.activity_notes,
        effective_from    = EXCLUDED.effective_from,
        effective_until   = EXCLUDED.effective_until,
        synthetic         = EXCLUDED.synthetic,
        label             = EXCLUDED.label
      """;

  private static final String SELECT_VALID_ON_SQL =
      """
      SELECT
        designator, name, airspace_type, airspace_class,
        ST_AsText(boundary) AS boundary_wkt,
        lower_limit_value, lower_limit_datum,
        upper_limit_value, upper_limit_datum,
        always_active, active_from_utc, active_until_utc, active_days, activity_notes,
        airac_cycle, effective_from, effective_until, synthetic, label
      FROM airspace_volume
      WHERE effective_from <= ?
        AND (effective_until IS NULL OR effective_until > ?)
        AND label = ANY (?)
      ORDER BY designator ASC
      """;

  private static final String SELECT_CYCLES_SQL =
      """
      SELECT airac_cycle
      FROM airspace_volume
      WHERE label = ANY (?)
      GROUP BY airac_cycle
      ORDER BY MIN(effective_from) ASC, airac_cycle ASC
      """;

  private final JdbcTemplate jdbcTemplate;

  public PostGisAirspaceRepository(JdbcTemplate jdbcTemplate) {
    this.jdbcTemplate = jdbcTemplate;
  }

  @Override
  @Transactional
  public int loadCycle(List<AirspaceVolume> volumes) {
    int count = 0;
    for (AirspaceVolume v : volumes) {
      Date effectiveFrom = Date.valueOf(v.validity().effectiveFrom());
      Date effectiveUntil =
          v.validity().effectiveUntil() != null ? Date.valueOf(v.validity().effectiveUntil()) : null;

      // Close out any earlier open-ended version of this designator on the new effective date,
      // keeping the historical row intact for past-time queries (HT-AIR-03).
      jdbcTemplate.update(
          CLOSE_PRIOR_OPEN_VERSION_SQL,
          effectiveFrom,
          v.designator(),
          effectiveFrom,
          effectiveFrom);

      String activeDaysCsv =
          v.activity().activeDays().isEmpty()
              ? null
              : v.activity().activeDays().stream()
                  .map(DayOfWeek::name)
                  .sorted()
                  .collect(Collectors.joining(","));

      jdbcTemplate.update(
          UPSERT_VOLUME_SQL,
          v.designator(),
          v.name(),
          v.type().name(),
          v.airspaceClass().name(),
          v.boundary().toWkt(),
          v.lowerLimit().value(),
          v.lowerLimit().datum().name(),
          v.upperLimit().value(),
          v.upperLimit().datum().name(),
          v.activity().alwaysActive(),
          v.activity().activeFromUtc() != null ? Time.valueOf(v.activity().activeFromUtc()) : null,
          v.activity().activeUntilUtc() != null ? Time.valueOf(v.activity().activeUntilUtc()) : null,
          activeDaysCsv,
          v.activity().notes(),
          v.validity().airacCycle(),
          effectiveFrom,
          effectiveUntil,
          v.synthetic(),
          v.label().name());
      count++;
    }
    return count;
  }

  @Override
  public List<AirspaceVolume> findValidOn(LocalDate date, ReleaseLabel clearance) {
    Date sqlDate = Date.valueOf(date);
    return jdbcTemplate.query(
        SELECT_VALID_ON_SQL,
        PostGisAirspaceRepository::mapRow,
        sqlDate,
        sqlDate,
        releasedTo(clearance));
  }

  @Override
  public List<String> listLoadedCycles(ReleaseLabel clearance) {
    return jdbcTemplate.queryForList(
        SELECT_CYCLES_SQL, String.class, (Object) releasedTo(clearance));
  }

  private static String[] releasedTo(ReleaseLabel clearance) {
    return Arrays.stream(ReleaseLabel.values())
        .filter(label -> label.isReleasedTo(clearance))
        .map(Enum::name)
        .toArray(String[]::new);
  }

  private static AirspaceVolume mapRow(ResultSet rs, int rowNum) throws SQLException {
    String designator = rs.getString("designator");
    String name = rs.getString("name");
    AirspaceType type = AirspaceType.valueOf(rs.getString("airspace_type"));
    AirspaceClass airspaceClass = AirspaceClass.valueOf(rs.getString("airspace_class"));
    PolygonRing boundary = parseWktPolygon(rs.getString("boundary_wkt"));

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
    String activityNotes = rs.getString("activity_notes");
    ActivitySchedule activity =
        new ActivitySchedule(alwaysActive, activeFrom, activeUntil, activeDays, activityNotes);

    Date effFrom = rs.getDate("effective_from");
    Date effUntil = rs.getDate("effective_until");
    ValidityWindow validity =
        new ValidityWindow(
            rs.getString("airac_cycle"),
            effFrom.toLocalDate(),
            effUntil != null ? effUntil.toLocalDate() : null);

    boolean synthetic = rs.getBoolean("synthetic");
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
        synthetic,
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

  static PolygonRing parseWktPolygon(String wkt) {
    int start = wkt.indexOf("((");
    int end = wkt.lastIndexOf("))");
    if (start < 0 || end <= start) {
      throw new IllegalArgumentException("Invalid WKT polygon: " + wkt);
    }
    String body = wkt.substring(start + 2, end).trim();
    String[] pairs = body.split(",");
    List<PolygonRing.Vertex> vertices = new ArrayList<>(pairs.length);
    for (String pair : pairs) {
      String[] parts = pair.trim().split("\\s+");
      double lon = Double.parseDouble(parts[0]);
      double lat = Double.parseDouble(parts[1]);
      vertices.add(new PolygonRing.Vertex(lat, lon));
    }
    return new PolygonRing(vertices);
  }
}
