package dk.helitrack.adapter.out.persistence;

import dk.helitrack.application.audit.AuditStore;
import dk.helitrack.domain.audit.Actor;
import dk.helitrack.domain.audit.AuditEntry;
import dk.helitrack.domain.audit.AuditRecord;
import dk.helitrack.domain.audit.ChainPosition;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The table {@code audit_record} (Sub-Task 3.6.4). One role can only write it, and the other one
 * can only read it. Nobody has both, and nobody can change it.
 */
public class JdbcAuditStore implements AuditStore {

  private static final String SELECT =
      """
      SELECT sequence, at, user_name, role, action, target, detail, previous_hash, hash
      FROM audit_record
      """;

  private final JdbcTemplate writer;
  private final JdbcTemplate reader;

  public JdbcAuditStore(JdbcTemplate writer, JdbcTemplate reader) {
    this.writer = Objects.requireNonNull(writer, "writer must not be null");
    this.reader = Objects.requireNonNull(reader, "reader must not be null");
  }

  @Override
  public void append(AuditRecord record) {
    AuditEntry entry = record.entry();
    try {
      writer.update(
          """
          INSERT INTO audit_record (
            sequence, at, user_name, role, action, target, detail, previous_hash, hash
          ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
          """,
          record.sequence(),
          OffsetDateTime.ofInstant(entry.at(), ZoneOffset.UTC),
          entry.actor().userName(),
          entry.actor().role(),
          entry.action(),
          entry.target(),
          entry.detail(),
          record.previousHash(),
          record.hash());
    } catch (DuplicateKeyException ex) {
      // Was it this one, and only the answer got lost?
      if (!after(record.sequence() - 1, 1).equals(List.of(record))) {
        throw ex;
      }
    }
  }

  @Override
  public Optional<ChainPosition> last() {
    return before(Long.MAX_VALUE, null, null, 1).stream().findFirst().map(AuditRecord::position);
  }

  @Override
  public List<AuditRecord> after(long sequence, int limit) {
    return reader.query(
        SELECT + "WHERE sequence > ? ORDER BY sequence LIMIT ?",
        JdbcAuditStore::record,
        sequence,
        limit);
  }

  @Override
  public List<AuditRecord> before(long sequence, String userName, String role, int limit) {
    StringBuilder where = new StringBuilder("WHERE sequence < ?");
    List<Object> values = new ArrayList<>(List.of(sequence));
    if (userName != null) {
      where.append(" AND user_name = ?");
      values.add(userName);
    }
    if (role != null) {
      where.append(" AND role = ?");
      values.add(role);
    }
    values.add(limit);
    return reader.query(
        SELECT + where + " ORDER BY sequence DESC LIMIT ?",
        JdbcAuditStore::record,
        values.toArray());
  }

  private static AuditRecord record(ResultSet rs, int row) throws SQLException {
    return new AuditRecord(
        rs.getLong("sequence"),
        new AuditEntry(
            rs.getObject("at", OffsetDateTime.class).toInstant(),
            new Actor(text(rs, "user_name"), text(rs, "role")),
            text(rs, "action"),
            text(rs, "target"),
            text(rs, "detail")),
        text(rs, "previous_hash"),
        text(rs, "hash"));
  }

  /** The table has no empty columns. But whoever changes a record can change that, too. */
  private static String text(ResultSet rs, String column) throws SQLException {
    return Objects.requireNonNullElse(rs.getString(column), "(null)");
  }
}
