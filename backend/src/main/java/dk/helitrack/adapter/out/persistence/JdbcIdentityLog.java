package dk.helitrack.adapter.out.persistence;

import dk.helitrack.application.traffic.IdentityLog;
import dk.helitrack.domain.airpicture.Identity;
import dk.helitrack.domain.airpicture.IdentityChange;
import dk.helitrack.domain.airpicture.TrackIdentity;
import dk.helitrack.domain.airpicture.TrackIdentity.SetBy;
import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.model.Icao24;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Identity changes in the append-only table {@code identity_change} (Sub-Task 3.3.3). */
@Repository
public class JdbcIdentityLog implements IdentityLog {

  private static final int BATCH_SIZE = 500;

  private final JdbcTemplate jdbcTemplate;

  public JdbcIdentityLog(JdbcTemplate jdbcTemplate) {
    this.jdbcTemplate = jdbcTemplate;
  }

  @Override
  @Transactional
  public void append(List<IdentityChange> changes) {
    jdbcTemplate.batchUpdate(
        """
        INSERT INTO identity_change (
          track_id, track_number, provenance, icao24,
          previous_identity, identity, set_by, reason, operator_id, changed_at
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        """,
        changes,
        BATCH_SIZE,
        (ps, change) -> {
          TrackIdentity current = change.current();
          ps.setObject(1, change.trackId());
          ps.setInt(2, change.trackNumber());
          ps.setString(3, change.provenance().name());
          ps.setString(4, change.icao24().hex());
          ps.setString(5, change.previous().name());
          ps.setString(6, current.identity().name());
          ps.setString(7, current.setBy().name());
          ps.setString(8, current.reason());
          ps.setString(9, current.operatorId());
          ps.setObject(10, OffsetDateTime.ofInstant(current.since(), ZoneOffset.UTC));
        });
  }

  @Override
  public List<IdentityChange> findByTrack(UUID trackId) {
    return jdbcTemplate.query(
        """
        SELECT track_number, provenance, icao24,
               previous_identity, identity, set_by, reason, operator_id, changed_at
        FROM identity_change
        WHERE track_id = ?
        ORDER BY id
        """,
        (rs, row) ->
            new IdentityChange(
                trackId,
                rs.getInt("track_number"),
                DataProvenance.valueOf(rs.getString("provenance")),
                Icao24.of(rs.getString("icao24")),
                Identity.valueOf(rs.getString("previous_identity")),
                new TrackIdentity(
                    Identity.valueOf(rs.getString("identity")),
                    SetBy.valueOf(rs.getString("set_by")),
                    rs.getString("reason"),
                    rs.getString("operator_id"),
                    rs.getObject("changed_at", OffsetDateTime.class).toInstant())),
        trackId);
  }
}
