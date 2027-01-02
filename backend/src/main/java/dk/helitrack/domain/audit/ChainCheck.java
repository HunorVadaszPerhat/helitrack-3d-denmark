package dk.helitrack.domain.audit;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Objects;

/**
 * Follows the chain from the first record to the last, and compares it with the checkpoints
 * ({@code HT-SEC-03}). It goes on after a problem, so that an old one does not hide a new one.
 */
public final class ChainCheck {

  /** Who has changed thousands of records does not need thousands of messages. */
  static final int MAX_PROBLEMS = 20;

  private final Deque<AuditCheckpoint> checkpoints;
  private final List<String> problems = new ArrayList<>();
  private ChainPosition last = ChainPosition.START;
  private long records;
  private long problemCount;

  /**
   * @param checkpoints oldest first
   */
  public ChainCheck(List<AuditCheckpoint> checkpoints) {
    this.checkpoints = new ArrayDeque<>();
    for (AuditCheckpoint checkpoint : checkpoints) {
      if (!this.checkpoints.isEmpty()
          && checkpoint.position().sequence()
              < this.checkpoints.getLast().position().sequence()) {
        problem("The checkpoint of %s is for an older record than the one before", checkpoint.at());
      } else {
        this.checkpoints.add(checkpoint);
      }
    }
    if (this.checkpoints.isEmpty()) {
      problem("There is no checkpoint");
    } else {
      AuditCheckpoint first = this.checkpoints.getFirst();
      if (first.position().sequence() > 0) {
        problem(
            "The first checkpoint is for record %d. The older ones are missing",
            first.position().sequence());
      }
      compareWithCheckpoints(ChainPosition.START);
    }
  }

  /** The next record, by its number. */
  public void accept(AuditRecord record) {
    Objects.requireNonNull(record, "record must not be null");
    if (record.sequence() <= last.sequence()) {
      problem("Record %d does not belong here", record.sequence());
      return;
    }
    records++;
    boolean complete = record.sequence() == last.sequence() + 1;
    if (!complete) {
      missing(last.sequence() + 1, record.sequence() - 1);
    }
    if (!record.isConsistent()) {
      problem("Record %d has been changed", record.sequence());
    } else if (complete && !record.previousHash().equals(last.hash())) {
      problem(
          "Record %d does not follow record %d. One of them has been changed",
          record.sequence(), last.sequence());
    }
    last = record.position();
    compareWithCheckpoints(last);
  }

  /**
   * @param end where the chain has to end
   */
  public void finish(ChainPosition end) {
    if (last.sequence() < end.sequence()) {
      missing(last.sequence() + 1, end.sequence());
    } else if (!last.equals(end)) {
      problem("Record %d is not the last one that was written here", last.sequence());
    }
  }

  public void problem(String text, Object... values) {
    problemCount++;
    if (problems.size() < MAX_PROBLEMS) {
      problems.add(text.formatted(values));
    }
  }

  /** Empty if nothing was changed. */
  public List<String> problems() {
    List<String> all = new ArrayList<>(problems);
    if (problemCount > problems.size()) {
      all.add("And %d more".formatted(problemCount - problems.size()));
    }
    return List.copyOf(all);
  }

  public long records() {
    return records;
  }

  private void missing(long from, long to) {
    if (from == to) {
      problem("Record %d is missing", from);
    } else {
      problem("Records %d to %d are missing", from, to);
    }
  }

  private void compareWithCheckpoints(ChainPosition position) {
    while (!checkpoints.isEmpty()
        && checkpoints.getFirst().position().sequence() <= position.sequence()) {
      AuditCheckpoint checkpoint = checkpoints.removeFirst();
      // If the record is missing, that is reported already.
      if (checkpoint.position().sequence() == position.sequence()
          && !checkpoint.position().equals(position)) {
        problem(
            "Record %d is not the one that the checkpoint of %s is for",
            position.sequence(), checkpoint.at());
      }
    }
  }
}
