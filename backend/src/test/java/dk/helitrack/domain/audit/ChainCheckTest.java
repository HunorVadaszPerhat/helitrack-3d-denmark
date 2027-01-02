package dk.helitrack.domain.audit;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ChainCheckTest {

  private static final Instant NOW = Instant.parse("2027-01-02T10:00:00.123456789Z");
  private static final Actor OPERATOR = new Actor("op-7", "OPERATOR");

  private final List<AuditRecord> chain = new ArrayList<>(chain("a", "b", "c", "d", "e", "f"));
  private final ChainPosition end = chain.getLast().position();

  @Test
  @DisplayName("3.6.4, HT-SEC-03: a chain that nobody has touched")
  void intact() {
    assertThat(problems(chain, checkpoint(0), checkpoint(3), checkpoint(6))).isEmpty();
    assertThat(problems(List.of(), ChainPosition.START, checkpoint(0))).isEmpty();
  }

  @Test
  @DisplayName("3.6.4, HT-SEC-03: every field of a record is covered by its hash")
  void everyField() {
    AuditRecord before = chain.get(2);
    AuditEntry entry = before.entry();
    for (AuditEntry changed :
        List.of(
            new AuditEntry(entry.at().plusNanos(1_000), OPERATOR, "VIEW", entry.target(), "c"),
            new AuditEntry(entry.at(), new Actor("op-8", "OPERATOR"), "VIEW", entry.target(), "c"),
            new AuditEntry(entry.at(), new Actor("op-7", "AUDITOR"), "VIEW", entry.target(), "c"),
            new AuditEntry(entry.at(), OPERATOR, "EXPORT", entry.target(), "c"),
            new AuditEntry(entry.at(), OPERATOR, "VIEW", "GET /y", "c"),
            new AuditEntry(entry.at(), OPERATOR, "VIEW", entry.target(), "C"),
            // The same letters, moved from one field to the next
            new AuditEntry(entry.at(), OPERATOR, "VIEW", entry.target() + "c", ""))) {
      chain.set(2, new AuditRecord(3, changed, before.previousHash(), before.hash()));
      assertThat(problems(chain, checkpoint(0))).containsExactly("Record 3 has been changed");
    }
    chain.set(2, new AuditRecord(3, entry, chain.get(3).hash(), before.hash()));
    assertThat(problems(chain, checkpoint(0))).containsExactly("Record 3 has been changed");
  }

  @Test
  @DisplayName("3.6.4, HT-SEC-03: a record that is gone, in the middle or at the end")
  void missing() {
    AuditRecord last = chain.remove(5);
    assertThat(problems(chain, checkpoint(0))).containsExactly("Record 6 is missing");
    chain.add(last);
    chain.remove(1);
    chain.remove(1);
    assertThat(problems(chain, checkpoint(0), checkpoint(3)))
        .containsExactly("Records 2 to 3 are missing");
    assertThat(problems(List.of(), checkpoint(0))).containsExactly("Records 1 to 6 are missing");
  }

  @Test
  @DisplayName("3.6.4, HT-SEC-03: a changed record with a new hash does not fit to the next one")
  void newHash() {
    AuditRecord forged = AuditRecord.after(chain.get(1).position(), entry("C"));
    chain.set(2, forged);
    assertThat(problems(chain, checkpoint(0)))
        .containsExactly("Record 4 does not follow record 3. One of them has been changed");
    chain.set(2, chain("a", "b", "c").get(2));
    chain.set(5, AuditRecord.after(chain.get(4).position(), entry("F")));
    assertThat(problems(chain, checkpoint(0)))
        .containsExactly("Record 6 is not the last one that was written here");
  }

  @Test
  @DisplayName("3.6.4, HT-SEC-03: only a checkpoint finds a chain that was calculated again")
  void allHashesNew() {
    List<AuditRecord> forged = chain("a", "b", "C", "d", "e", "f");
    ChainPosition newEnd = forged.getLast().position();
    assertThat(problems(forged, newEnd, checkpoint(0), checkpoint(2))).isEmpty();
    assertThat(problems(forged, newEnd, checkpoint(0), checkpoint(4)))
        .containsExactly("Record 4 is not the one that the checkpoint of " + NOW + " is for");
  }

  @Test
  @DisplayName("3.6.4: checkpoints that are gone")
  void checkpointsMissing() {
    assertThat(problems(chain)).containsExactly("There is no checkpoint");
    assertThat(problems(chain, checkpoint(4)))
        .containsExactly("The first checkpoint is for record 4. The older ones are missing");
    assertThat(problems(chain, checkpoint(0), checkpoint(4), checkpoint(2))).hasSize(1);
  }

  @Test
  @DisplayName("An old problem does not hide a new one, and thousands do not fill the memory")
  void manyProblems() {
    chain.remove(4);
    chain.remove(1);
    assertThat(problems(chain, checkpoint(0)))
        .containsExactly("Record 2 is missing", "Record 5 is missing");
    ChainCheck check = new ChainCheck(List.of(checkpoint(0)));
    for (AuditRecord record : chain) {
      for (int i = 0; i < 10; i++) {
        check.accept(record);
      }
    }
    assertThat(check.problems()).hasSize(ChainCheck.MAX_PROBLEMS + 1).endsWith("And 18 more");
  }

  @Test
  @DisplayName("An entry has only what a database gives back exactly")
  void storable() {
    AuditEntry entry =
        AuditEntry.now(
            NOW, new Actor("a\0b", "X"), AuditAction.CHANGE, "x\ny", "\ud83d" + "é".repeat(20_000));
    assertThat(entry.at()).isEqualTo("2027-01-02T10:00:00.123456Z");
    assertThat(entry.actor().userName()).isEqualTo("a b");
    assertThat(entry.target()).isEqualTo("x y");
    assertThat(entry.detail()).hasSize(AuditEntry.MAX_TEXT).startsWith("?é").endsWith("é [cut]");
  }

  private List<String> problems(List<AuditRecord> records, AuditCheckpoint... checkpoints) {
    return problems(records, end, checkpoints);
  }

  private static List<String> problems(
      List<AuditRecord> records, ChainPosition end, AuditCheckpoint... checkpoints) {
    ChainCheck check = new ChainCheck(List.of(checkpoints));
    records.forEach(check::accept);
    check.finish(end);
    return check.problems();
  }

  /** Of the chain as it was. */
  private static AuditCheckpoint checkpoint(int sequence) {
    return new AuditCheckpoint(
        sequence == 0
            ? ChainPosition.START
            : chain("a", "b", "c", "d", "e", "f").get(sequence - 1).position(),
        NOW);
  }

  private static List<AuditRecord> chain(String... details) {
    List<AuditRecord> records = new ArrayList<>();
    ChainPosition position = ChainPosition.START;
    for (String detail : details) {
      records.add(AuditRecord.after(position, entry(detail)));
      position = records.getLast().position();
    }
    return records;
  }

  private static AuditEntry entry(String detail) {
    return AuditEntry.now(NOW, OPERATOR, AuditAction.VIEW, "GET /x", detail);
  }
}
