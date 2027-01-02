package dk.helitrack.adapter.out.persistence;

import static dk.helitrack.adapter.out.persistence.JdbcOffshoreFlightLog.instant;
import static dk.helitrack.adapter.out.persistence.JdbcOffshoreFlightLog.utc;

import dk.helitrack.application.emergency.EmergencyAccessLog;
import dk.helitrack.domain.emergency.EmergencyAccess;
import dk.helitrack.domain.emergency.EmergencyAccess.Review;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Three append-only tables, read as one (Sub-Task 3.6.5). */
@Repository
public class JdbcEmergencyAccessLog implements EmergencyAccessLog {

  private static final String SELECT =
      """
      SELECT * FROM emergency_access
      LEFT JOIN emergency_access_end USING (number)
      LEFT JOIN emergency_access_review USING (number)
      """;

  private final JdbcTemplate jdbcTemplate;

  public JdbcEmergencyAccessLog(JdbcTemplate jdbcTemplate) {
    this.jdbcTemplate = jdbcTemplate;
  }

  @Override
  public long start(EmergencyAccess access) {
    return Objects.requireNonNull(
        jdbcTemplate.queryForObject(
            """
            INSERT INTO emergency_access (user_name, role, working_as, reason, started_at, ends_at)
            VALUES (?, ?, ?, ?, ?, ?) RETURNING number
            """,
            Long.class,
            access.userName(),
            access.role(),
            access.workingAs(),
            access.reason(),
            utc(access.startedAt()),
            utc(access.endsAt())));
  }

  @Override
  public void end(long number, Instant at) {
    jdbcTemplate.update(
        "INSERT INTO emergency_access_end (number, ended_at) VALUES (?, ?)", number, utc(at));
  }

  @Override
  public boolean review(long number, Review review) {
    try {
      jdbcTemplate.update(
          """
          INSERT INTO emergency_access_review (
            number, reviewed_at, reviewed_by, justified, review_comment
          ) VALUES (?, ?, ?, ?, ?)
          """,
          number,
          utc(review.at()),
          review.by(),
          review.justified(),
          review.comment());
      return true;
    } catch (DuplicateKeyException ex) {
      return false;
    }
  }

  @Override
  public Optional<EmergencyAccess> find(long number) {
    return query("WHERE number = ?", number).stream().findFirst();
  }

  @Override
  public List<EmergencyAccess> activeAt(Instant now) {
    return query("WHERE ended_at IS NULL AND ends_at > ? ORDER BY number", utc(now));
  }

  @Override
  public List<EmergencyAccess> notReviewed(int limit) {
    return query("WHERE reviewed_at IS NULL ORDER BY number LIMIT ?", limit);
  }

  @Override
  public List<EmergencyAccess> reviewed(int limit) {
    return query("WHERE reviewed_at IS NOT NULL ORDER BY number DESC LIMIT ?", limit);
  }

  private List<EmergencyAccess> query(String which, Object... values) {
    return jdbcTemplate.query(SELECT + which, JdbcEmergencyAccessLog::access, values);
  }

  private static EmergencyAccess access(ResultSet rs, int row) throws SQLException {
    Instant reviewedAt = instant(rs, "reviewed_at");
    return new EmergencyAccess(
        rs.getLong("number"),
        rs.getString("user_name"),
        rs.getString("role"),
        rs.getString("working_as"),
        rs.getString("reason"),
        instant(rs, "started_at"),
        instant(rs, "ends_at"),
        instant(rs, "ended_at"),
        reviewedAt == null
            ? null
            : new Review(
                reviewedAt,
                rs.getString("reviewed_by"),
                rs.getBoolean("justified"),
                rs.getString("review_comment")));
  }
}
