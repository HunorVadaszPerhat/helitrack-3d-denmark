package dk.helitrack.adapter.out.persistence;

import dk.helitrack.application.surveillance.PositionReportBatchStore;
import dk.helitrack.domain.model.AltitudeReference;
import dk.helitrack.domain.model.PositionReport;
import dk.helitrack.domain.model.SurveillanceSource;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * PostgreSQL / PostGIS implementation of {@link PositionReportBatchStore} enforcing one stored row
 * per {@code (icao24, source_id, time_of_applicability)} via {@code ON CONFLICT DO NOTHING} inside
 * a single atomic transaction per Kafka batch (Sub-Task 2.1.3, HT-EVT-02).
 */
@Repository
public class JdbcPositionReportBatchStore implements PositionReportBatchStore {

  private static final String UPSERT_SOURCE_SQL =
      """
      INSERT INTO surveillance_source (source_id, provenance, description, created_at)
      VALUES (?, ?, ?, ?)
      ON CONFLICT (source_id) DO NOTHING
      """;

  private static final String UPSERT_AIRCRAFT_SQL =
      """
      INSERT INTO aircraft (icao24, last_callsign, first_seen_at, last_seen_at)
      VALUES (?, ?, ?, ?)
      ON CONFLICT (icao24) DO UPDATE
        SET last_callsign = COALESCE(EXCLUDED.last_callsign, aircraft.last_callsign),
            first_seen_at = LEAST(aircraft.first_seen_at, EXCLUDED.first_seen_at),
            last_seen_at  = GREATEST(aircraft.last_seen_at, EXCLUDED.last_seen_at)
      """;

  private static final String INSERT_POSITION_SQL =
      """
      INSERT INTO position_report (
        icao24,
        source_id,
        time_of_applicability,
        time_of_receipt,
        position,
        position_z_reference,
        pressure_altitude_value,
        pressure_altitude_unit,
        pressure_altitude_reference,
        geometric_altitude_value,
        geometric_altitude_unit,
        geometric_altitude_reference,
        callsign,
        squawk,
        ground_speed_knots,
        true_track_deg,
        nic,
        nac_p,
        sil,
        on_ground
      )
      VALUES (
        ?, ?, ?, ?,
        ST_SetSRID(ST_MakePoint(?, ?, ?), 4326),
        ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?
      )
      ON CONFLICT (icao24, source_id, time_of_applicability) DO NOTHING
      """;

  private final JdbcTemplate jdbcTemplate;
  private final TransactionTemplate transactionTemplate;

  public JdbcPositionReportBatchStore(
      JdbcTemplate jdbcTemplate, TransactionTemplate transactionTemplate) {
    this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate, "jdbcTemplate must not be null");
    this.transactionTemplate =
        Objects.requireNonNull(transactionTemplate, "transactionTemplate must not be null");
  }

  @Override
  public BatchPersistResult persistBatch(List<PositionReport> reports) {
    Objects.requireNonNull(reports, "reports must not be null");
    if (reports.isEmpty()) {
      return BatchPersistResult.EMPTY;
    }

    return transactionTemplate.execute(
        status -> {
          upsertSources(reports);
          upsertAircraft(reports);

          int inserted = 0;
          for (PositionReport report : reports) {
            inserted += insertSinglePositionIdempotently(report);
          }
          int attempted = reports.size();
          int deduplicated = attempted - inserted;
          return new BatchPersistResult(attempted, inserted, deduplicated);
        });
  }

  private void upsertSources(List<PositionReport> reports) {
    Map<String, SurveillanceSource> distinctSources = new LinkedHashMap<>();
    for (PositionReport report : reports) {
      distinctSources.putIfAbsent(report.source().sourceId(), report.source());
    }
    Timestamp now = Timestamp.from(Instant.now());
    for (SurveillanceSource source : distinctSources.values()) {
      jdbcTemplate.update(
          UPSERT_SOURCE_SQL,
          source.sourceId(),
          source.provenance().name(),
          "Auto-registered surveillance source",
          now);
    }
  }

  private void upsertAircraft(List<PositionReport> reports) {
    Map<String, AircraftSummary> summaries = new LinkedHashMap<>();
    for (PositionReport report : reports) {
      String icao = report.icao24().hex();
      String callsign = report.callsign() != null ? report.callsign().value() : null;
      Instant ts = report.timeOfApplicability();
      summaries.merge(
          icao,
          new AircraftSummary(callsign, ts, ts),
          (existing, incoming) ->
              new AircraftSummary(
                  incoming.callsign() != null ? incoming.callsign() : existing.callsign(),
                  incoming.firstSeen().isBefore(existing.firstSeen())
                      ? incoming.firstSeen()
                      : existing.firstSeen(),
                  incoming.lastSeen().isAfter(existing.lastSeen())
                      ? incoming.lastSeen()
                      : existing.lastSeen()));
    }
    for (Map.Entry<String, AircraftSummary> entry : summaries.entrySet()) {
      AircraftSummary summary = entry.getValue();
      jdbcTemplate.update(
          UPSERT_AIRCRAFT_SQL,
          entry.getKey(),
          summary.callsign(),
          Timestamp.from(summary.firstSeen()),
          Timestamp.from(summary.lastSeen()));
    }
  }

  private int insertSinglePositionIdempotently(PositionReport report) {
    double zMetres;
    AltitudeReference zReference;
    if (report.geometricAltitude() != null) {
      zMetres = report.geometricAltitude().inMetres();
      zReference = report.geometricAltitude().reference();
    } else if (report.pressureAltitude() != null) {
      zMetres = report.pressureAltitude().inMetres();
      zReference = AltitudeReference.STANDARD_PRESSURE_1013_25_HPA;
    } else {
      zMetres = 0.0;
      zReference = AltitudeReference.WGS84_ELLIPSOID;
    }

    return jdbcTemplate.update(
        con -> {
          var ps = con.prepareStatement(INSERT_POSITION_SQL);
          int i = 1;
          ps.setString(i++, report.icao24().hex());
          ps.setString(i++, report.source().sourceId());
          ps.setTimestamp(i++, Timestamp.from(report.timeOfApplicability()));
          ps.setTimestamp(i++, Timestamp.from(report.timeOfReceipt()));
          ps.setDouble(i++, report.position().longitudeDegrees());
          ps.setDouble(i++, report.position().latitudeDegrees());
          ps.setDouble(i++, zMetres);
          ps.setString(i++, zReference.name());

          if (report.pressureAltitude() != null) {
            ps.setDouble(i++, report.pressureAltitude().value());
            ps.setString(i++, report.pressureAltitude().unit().name());
            ps.setString(i++, report.pressureAltitude().reference().name());
          } else {
            ps.setNull(i++, Types.DOUBLE);
            ps.setNull(i++, Types.VARCHAR);
            ps.setNull(i++, Types.VARCHAR);
          }

          if (report.geometricAltitude() != null) {
            ps.setDouble(i++, report.geometricAltitude().value());
            ps.setString(i++, report.geometricAltitude().unit().name());
            ps.setString(i++, report.geometricAltitude().reference().name());
          } else {
            ps.setNull(i++, Types.DOUBLE);
            ps.setNull(i++, Types.VARCHAR);
            ps.setNull(i++, Types.VARCHAR);
          }

          if (report.callsign() != null) {
            ps.setString(i++, report.callsign().value());
          } else {
            ps.setNull(i++, Types.VARCHAR);
          }

          if (report.squawk() != null) {
            ps.setString(i++, report.squawk().code());
          } else {
            ps.setNull(i++, Types.VARCHAR);
          }

          if (report.groundSpeed() != null) {
            ps.setDouble(i++, report.groundSpeed().inKnots());
          } else {
            ps.setNull(i++, Types.DOUBLE);
          }

          if (report.trueTrack() != null) {
            ps.setDouble(i++, report.trueTrack().inDegrees());
          } else {
            ps.setNull(i++, Types.DOUBLE);
          }

          if (report.quality().nic() != null) {
            ps.setShort(i++, report.quality().nic().shortValue());
          } else {
            ps.setNull(i++, Types.SMALLINT);
          }

          if (report.quality().nacP() != null) {
            ps.setShort(i++, report.quality().nacP().shortValue());
          } else {
            ps.setNull(i++, Types.SMALLINT);
          }

          if (report.quality().sil() != null) {
            ps.setShort(i++, report.quality().sil().shortValue());
          } else {
            ps.setNull(i++, Types.SMALLINT);
          }

          ps.setBoolean(i, report.quality().onGround());
          return ps;
        });
  }

  private record AircraftSummary(String callsign, Instant firstSeen, Instant lastSeen) {}
}
