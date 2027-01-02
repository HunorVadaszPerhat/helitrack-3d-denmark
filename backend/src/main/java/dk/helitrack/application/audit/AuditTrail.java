package dk.helitrack.application.audit;

import dk.helitrack.application.audit.CheckpointStore.Checkpoints;
import dk.helitrack.domain.audit.Actor;
import dk.helitrack.domain.audit.AuditAction;
import dk.helitrack.domain.audit.AuditCheckpoint;
import dk.helitrack.domain.audit.AuditEntry;
import dk.helitrack.domain.audit.AuditRecord;
import dk.helitrack.domain.audit.ChainCheck;
import dk.helitrack.domain.audit.ChainPosition;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Records who looked at restricted data, changed it or took it out (Sub-Task 3.6.4, {@code
 * HT-SEC-02}), and finds out if somebody has changed a record ({@code HT-SEC-03}).
 *
 * <p>It is the only one that writes the chain, and keeps its end in memory. So each check also sees
 * if the database has another end.
 *
 * <p>If the database does not answer, the records wait here. An operator must not lose the air
 * picture because of it. If this service stops as well, they are lost, but not unnoticed: the
 * checkpoints know how many there were.
 */
public class AuditTrail {

  private static final Logger log = LoggerFactory.getLogger(AuditTrail.class);

  /** Pages ask again every second. Looking at the same thing is recorded again after this time. */
  public static final Duration SAME_VIEW = Duration.ofMinutes(5);

  /** More cannot wait. Then nobody gets restricted data any more. */
  public static final int MAX_WAITING = 10_000;

  private static final int MAX_REMEMBERED_VIEWS = 10_000;
  private static final int PAGE = 5_000;

  private record View(Actor actor, String target) {}

  private final AuditStore store;
  private final CheckpointStore checkpoints;
  private final Clock clock;

  private final Map<View, Instant> views = new HashMap<>();
  private final Deque<AuditRecord> waiting = new ArrayDeque<>();

  /** The end of the chain, with those that wait. Null until the first use. */
  private ChainPosition end;

  /** The end of the chain in the database. */
  private ChainPosition stored;

  private AuditCheckpoint newestCheckpoint;

  public AuditTrail(AuditStore store, CheckpointStore checkpoints, Clock clock) {
    this.store = Objects.requireNonNull(store, "store must not be null");
    this.checkpoints = Objects.requireNonNull(checkpoints, "checkpoints must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  /** Call this before somebody gets to see restricted data. */
  public synchronized void view(Actor actor, String target) {
    Instant now = clock.instant();
    View view = new View(actor, target);
    Instant before = views.get(view);
    if (before != null && now.isBefore(before.plus(SAME_VIEW))) {
      return;
    }
    append(AuditEntry.now(now, actor, AuditAction.VIEW, target, ""));
    if (views.size() >= MAX_REMEMBERED_VIEWS) {
      views.values().removeIf(at -> !now.isBefore(at.plus(SAME_VIEW)));
    }
    if (views.size() < MAX_REMEMBERED_VIEWS) {
      views.put(view, now);
    }
  }

  /** Call this before somebody gets a file. */
  public synchronized void export(Actor actor, String target) {
    append(AuditEntry.now(clock.instant(), actor, AuditAction.EXPORT, target, ""));
  }

  /**
   * Call this before the change.
   *
   * @param sent what the change is
   * @return the number of the record, for {@link #result}
   */
  public synchronized long change(Actor actor, String target, String sent) {
    return append(AuditEntry.now(clock.instant(), actor, AuditAction.CHANGE, target, sent));
  }

  /** What came out of a change. Without this record, nobody knows. */
  public synchronized void result(Actor actor, String target, long change, int status) {
    append(
        AuditEntry.now(
            clock.instant(),
            actor,
            AuditAction.RESULT,
            target,
            "Status %d for record %d".formatted(status, change)));
  }

  private long append(AuditEntry entry) {
    open();
    if (waiting.size() >= MAX_WAITING) {
      throw new AuditUnavailableException("Too many records are waiting for the database", null);
    }
    AuditRecord record = AuditRecord.after(end, entry);
    if (waiting.isEmpty()) {
      try {
        store.append(record);
        stored = record.position();
      } catch (RuntimeException ex) {
        log.error("The audit trail cannot be stored. Records wait in memory from now on", ex);
        waiting.add(record);
      }
    } else {
      waiting.add(record);
    }
    end = record.position();
    return record.sequence();
  }

  /** Continues the chain where it ended, or where the newest checkpoint says that it ended. */
  private void open() {
    if (end != null) {
      return;
    }
    try {
      ChainPosition inDatabase = store.last().orElse(ChainPosition.START);
      List<AuditCheckpoint> genuine = checkpoints.read().genuine();
      if (!genuine.isEmpty()) {
        newestCheckpoint = genuine.getLast();
      } else if (inDatabase.equals(ChainPosition.START)) {
        // A file that begins later has lost its beginning.
        writeCheckpoint(ChainPosition.START);
      }
      boolean lost =
          newestCheckpoint != null
              && newestCheckpoint.position().sequence() > inDatabase.sequence();
      if (lost) {
        // Leaves the gap as it is. With the old numbers again, new records would hide it.
        log.error(
            "The audit trail ends with record {}, but there were {}",
            inDatabase.sequence(),
            newestCheckpoint.position().sequence());
      }
      stored = lost ? newestCheckpoint.position() : inDatabase;
      end = stored;
    } catch (RuntimeException ex) {
      throw new AuditUnavailableException("The audit trail cannot be read", ex);
    }
  }

  /** Stores the records that wait. They keep their order. */
  public void storeWaiting() {
    for (int count = 0; ; count++) {
      AuditRecord next;
      synchronized (this) {
        next = waiting.peek();
      }
      if (next == null) {
        if (count > 0) {
          log.info("{} audit records that were waiting are stored now", count);
        }
        return;
      }
      try {
        // Without the lock, because a database that does not answer takes seconds to say so.
        store.append(next);
      } catch (RuntimeException ex) {
        log.error("The audit trail can still not be stored: {}", ex.getMessage());
        return;
      }
      synchronized (this) {
        waiting.remove();
        stored = next.position();
      }
    }
  }

  /** Writes a checkpoint, if there is something new since the last one. */
  public synchronized void checkpoint() {
    open();
    if (newestCheckpoint == null || !newestCheckpoint.position().equals(end)) {
      writeCheckpoint(end);
    }
  }

  /** The last one of this run. Does not ask the database if nobody has used this trail. */
  public void close() {
    storeWaiting();
    synchronized (this) {
      if (end != null) {
        checkpoint();
      }
    }
  }

  private void writeCheckpoint(ChainPosition position) {
    AuditCheckpoint checkpoint = new AuditCheckpoint(position, clock.instant());
    checkpoints.append(checkpoint);
    newestCheckpoint = checkpoint;
  }

  /** Looks at every record. */
  public AuditCheck check() {
    Instant now = clock.instant();
    ChainPosition expected;
    int notStored;
    AuditCheckpoint newest;
    boolean tooMany;
    try {
      // First, and without the lock: if the database does not answer, nobody else has to wait.
      long last = store.last().orElse(ChainPosition.START).sequence();
      synchronized (this) {
        open();
        expected = stored;
        notStored = waiting.size();
        newest = newestCheckpoint;
        // One that waits can be there already, if only the answer got lost.
        tooMany = last > expected.sequence() && notStored == 0;
      }
      Checkpoints outside = checkpoints.read();
      ChainCheck chain = new ChainCheck(outside.genuine());
      outside.problems().forEach(problem -> chain.problem("%s", problem));
      if (newest != null && !outside.genuine().contains(newest)) {
        chain.problem(
            "The newest checkpoint, for record %d, is missing", newest.position().sequence());
      }
      if (tooMany) {
        chain.problem("There are records after %d that were not written here", expected.sequence());
      }
      // Also below 1, where nothing belongs.
      long next = Long.MIN_VALUE;
      while (next < expected.sequence()) {
        List<AuditRecord> page = store.after(next, PAGE);
        for (AuditRecord record : page) {
          if (record.sequence() <= expected.sequence()) {
            chain.accept(record);
          }
        }
        next = page.isEmpty() ? expected.sequence() : page.getLast().sequence();
      }
      chain.finish(expected);
      AuditCheck result =
          new AuditCheck(now, chain.records(), notStored, newest, chain.problems());
      if (!result.intact()) {
        log.error("The audit trail has been changed: {}", result.problems());
      }
      return result;
    } catch (AuditUnavailableException ex) {
      throw ex;
    } catch (RuntimeException ex) {
      throw new AuditUnavailableException("The audit trail cannot be read", ex);
    }
  }

  /**
   * Newest first. Records that wait for the database are not among them.
   *
   * @param userName null for all users
   * @param role as it is in the records, null for all
   */
  public List<AuditRecord> before(long sequence, String userName, String role, int limit) {
    try {
      return store.before(sequence, userName, role, limit);
    } catch (RuntimeException ex) {
      throw new AuditUnavailableException("The audit trail cannot be read", ex);
    }
  }
}
