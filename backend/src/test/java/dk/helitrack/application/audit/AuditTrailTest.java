package dk.helitrack.application.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dk.helitrack.domain.audit.Actor;
import dk.helitrack.domain.audit.AuditCheckpoint;
import dk.helitrack.domain.audit.AuditRecord;
import dk.helitrack.domain.audit.ChainPosition;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** What happens while the database is away, and after a crash (Sub-Task 3.6.4). */
class AuditTrailTest {

  private static final Actor OPERATOR = new Actor("op-7", "OPERATOR");
  private static final Actor INVESTIGATOR = new Actor("inv-1", "INVESTIGATOR");

  private final Database database = new Database();
  private final Outside outside = new Outside();
  private final MovingClock clock = new MovingClock();
  private AuditTrail trail = new AuditTrail(database, outside, clock);

  @Test
  @DisplayName("3.6.4, HT-SEC-02: the first look is recorded, and again after five minutes")
  void views() {
    trail.view(OPERATOR, "GET /a");
    trail.view(OPERATOR, "GET /a");
    trail.view(OPERATOR, "GET /b");
    trail.view(INVESTIGATOR, "GET /a");
    trail.view(new Actor("op-7", "SUPERVISOR"), "GET /a");
    assertThat(database.records).hasSize(4);
    clock.now = clock.now.plus(AuditTrail.SAME_VIEW).minusSeconds(1);
    trail.view(OPERATOR, "GET /a");
    assertThat(database.records).hasSize(4);
    clock.now = clock.now.plusSeconds(1);
    trail.view(OPERATOR, "GET /a");
    assertThat(database.records).hasSize(5);
    trail.export(OPERATOR, "GET /pdf");
    trail.export(OPERATOR, "GET /pdf");
    assertThat(database.records).as("Each file counts").hasSize(7);
  }

  @Test
  @DisplayName("3.6.4: records wait for the database in their order, and nobody loses the picture")
  void outage() {
    trail.view(OPERATOR, "GET /a");
    database.away = true;
    long change = trail.change(OPERATOR, "POST /b", "{}");
    trail.result(OPERATOR, "POST /b", change, 200);
    trail.storeWaiting();
    assertThat(database.records).hasSize(1);
    assertThatThrownBy(trail::check).isInstanceOf(AuditUnavailableException.class);
    database.away = false;
    assertThat(trail.check().waiting()).isEqualTo(2);
    assertThat(trail.check().problems()).isEmpty();
    trail.view(OPERATOR, "GET /c");
    assertThat(database.records).as("It does not overtake the others").hasSize(1);
    trail.storeWaiting();
    assertThat(database.records).hasSize(4);
    assertThat(database.records.get(2).entry().detail()).isEqualTo("Status 200 for record 2");
    trail.view(OPERATOR, "GET /d");
    assertThat(trail.check().problems()).isEmpty();
    assertThat(trail.check().records()).isEqualTo(5);
  }

  @Test
  @DisplayName("3.6.4: not without limit. Then there is nothing to see any more")
  void tooManyWaiting() {
    trail.view(OPERATOR, "GET /a");
    database.away = true;
    for (int i = 0; i < AuditTrail.MAX_WAITING; i++) {
      trail.export(OPERATOR, "GET /" + i);
    }
    assertThatThrownBy(() -> trail.export(OPERATOR, "GET /x"))
        .isInstanceOf(AuditUnavailableException.class);
    database.away = false;
    trail.storeWaiting();
    trail.export(OPERATOR, "GET /x");
    assertThat(trail.check().problems()).isEmpty();
  }

  @Test
  @DisplayName("3.6.4, HT-SEC-03: what a crash has lost is missed, also later")
  void crashDuringOutage() {
    trail.view(OPERATOR, "GET /a");
    database.away = true;
    trail.view(OPERATOR, "GET /b");
    trail.view(OPERATOR, "GET /c");
    trail.checkpoint();
    database.away = false;
    trail = new AuditTrail(database, outside, clock);
    assertThat(trail.check().problems()).containsExactly("Records 2 to 3 are missing");
    trail.view(OPERATOR, "GET /d");
    assertThat(database.records.getLast().sequence()).isEqualTo(4);
    trail.checkpoint();
    trail = new AuditTrail(database, outside, clock);
    assertThat(trail.check().problems()).containsExactly("Records 2 to 3 are missing");
  }

  @Test
  @DisplayName("3.6.4, HT-SEC-03: also an end that was cut off while the service was stopped")
  void cutOffWhileStopped() {
    trail.view(OPERATOR, "GET /a");
    trail.view(OPERATOR, "GET /b");
    trail.checkpoint();
    database.records.removeLast();
    trail = new AuditTrail(database, outside, clock);
    assertThat(trail.check().problems()).containsExactly("Record 2 is missing");
  }

  @Test
  @DisplayName("3.6.4: a checkpoint only if there is something new. The first one is for nothing")
  void checkpoints() {
    trail.checkpoint();
    trail.checkpoint();
    assertThat(outside.checkpoints)
        .extracting(each -> each.position().sequence())
        .containsExactly(0L);
    trail.view(OPERATOR, "GET /a");
    trail.checkpoint();
    trail.checkpoint();
    assertThat(outside.checkpoints)
        .extracting(each -> each.position().sequence())
        .containsExactly(0L, 1L);
    outside.checkpoints.removeLast();
    assertThat(trail.check().problems())
        .containsExactly("The newest checkpoint, for record 1, is missing");
    outside.checkpoints.clear();
    trail = new AuditTrail(database, outside, clock);
    assertThat(trail.check().problems()).containsExactly("There is no checkpoint");
  }

  @Test
  @DisplayName("3.6.4: the last checkpoint at the end, also if records are lost with it")
  void close() {
    trail.view(OPERATOR, "GET /a");
    database.away = true;
    trail.view(OPERATOR, "GET /b");
    trail.close();
    assertThat(outside.checkpoints.getLast().position().sequence()).isEqualTo(2);
    new AuditTrail(database, outside, clock).close();
    assertThat(outside.checkpoints).as("Nobody has used this one").hasSize(2);
  }

  @Test
  @DisplayName("3.6.4: a database that does not answer at the start means no restricted data")
  void noStart() {
    database.away = true;
    assertThatThrownBy(() -> trail.view(OPERATOR, "GET /a"))
        .isInstanceOf(AuditUnavailableException.class);
    database.away = false;
    trail.view(OPERATOR, "GET /a");
    assertThat(database.records).hasSize(1);
  }

  private static final class Database implements AuditStore {
    private final List<AuditRecord> records = new ArrayList<>();
    private boolean away;

    @Override
    public void append(AuditRecord record) {
      answer();
      records.add(record);
    }

    @Override
    public Optional<ChainPosition> last() {
      answer();
      return records.isEmpty() ? Optional.empty() : Optional.of(records.getLast().position());
    }

    @Override
    public List<AuditRecord> after(long sequence, int limit) {
      answer();
      return records.stream().filter(each -> each.sequence() > sequence).limit(limit).toList();
    }

    @Override
    public List<AuditRecord> before(long sequence, String userName, String role, int limit) {
      throw new UnsupportedOperationException();
    }

    private void answer() {
      if (away) {
        throw new IllegalStateException("The database is away");
      }
    }
  }

  private static final class Outside implements CheckpointStore {
    private final List<AuditCheckpoint> checkpoints = new ArrayList<>();

    @Override
    public void append(AuditCheckpoint checkpoint) {
      checkpoints.add(checkpoint);
    }

    @Override
    public Checkpoints read() {
      return new Checkpoints(List.copyOf(checkpoints), List.of());
    }
  }

  private static final class MovingClock extends Clock {
    private Instant now = Instant.parse("2027-01-02T10:00:00Z");

    @Override
    public Instant instant() {
      return now;
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }
  }
}
