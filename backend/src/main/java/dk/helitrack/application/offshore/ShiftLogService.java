package dk.helitrack.application.offshore;

import dk.helitrack.application.traffic.ApiErrorCode;
import dk.helitrack.domain.offshore.Handover;
import dk.helitrack.domain.offshore.ShiftNote;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The log of the operations room, and the handover to the next shift (Sub-Task 3.5.6).
 *
 * <p>A report is not kept. Each time somebody asks for it, it is made from the log.
 */
public final class ShiftLogService {

  private static final Logger log = LoggerFactory.getLogger(ShiftLogService.class);

  static final int SHOWN_HANDOVERS = 20;

  /** Before the first handover. */
  public static final Duration FIRST_PERIOD = Duration.ofHours(24);

  /**
   * @param since end of the last handover
   * @param report what the next handover would say if it were now
   * @param handovers newest first
   */
  public record RunningShift(Instant since, ShiftReport report, List<Handover> handovers) {}

  public record HandoverReport(Handover handover, ShiftReport report) {}

  private final ShiftLog shiftLog;
  private final OffshoreFlightLog flights;
  private final Clock clock;

  public ShiftLogService(ShiftLog shiftLog, OffshoreFlightLog flights, Clock clock) {
    this.shiftLog = Objects.requireNonNull(shiftLog, "shiftLog must not be null");
    this.flights = Objects.requireNonNull(flights, "flights must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  public RunningShift running() {
    return database(
        "The log cannot be read",
        () -> {
          List<Handover> handovers = shiftLog.newestHandovers(SHOWN_HANDOVERS);
          Instant now = clock.instant();
          Instant since =
              handovers.isEmpty() ? now.minus(FIRST_PERIOD) : handovers.getFirst().until();
          // The clock of the database may be a little ahead.
          Instant until = now.plus(FIRST_PERIOD);
          return new RunningShift(
              since, ShiftReport.of(shiftLog.read(since, until, null), since), handovers);
        });
  }

  /**
   * @param flightId null for a note that is not about one flight
   */
  public void note(UUID flightId, String text, String operator) {
    ShiftNote note =
        valid(
            () ->
                new ShiftNote(
                    flightId, text, operator, clock.instant().truncatedTo(ChronoUnit.MICROS)));
    database(
        "The note could not be recorded",
        () -> {
          if (flightId != null && flights.findNewest(flightId).isEmpty()) {
            throw new OffshoreFlightException(
                ApiErrorCode.HT_FLIGHT_NOT_FOUND, "There is no such flight", null);
          }
          shiftLog.append(note);
          return null;
        });
  }

  /**
   * @param last number of the last handover on the operator's screen, 0 if there is none. So two
   *     operators cannot both hand over the same shift
   */
  public Handover handOver(int last, String by, String to, String remarks) {
    Instant now = clock.instant();
    // Checked here, because the database must not be locked for an input that is refused.
    Handover input =
        valid(() -> new Handover(last + 1, now.minus(FIRST_PERIOD), now, by, to, remarks));
    Handover handover =
        database(
                "The handover could not be recorded, so it was not made",
                () ->
                    shiftLog.handOver(
                        input.number(),
                        input.handedOverBy(),
                        input.takenOverBy(),
                        input.remarks()))
            .orElseThrow(
                () ->
                    new OffshoreFlightException(
                        ApiErrorCode.HT_HANDOVER_CHANGED,
                        "Somebody else has handed over in the meantime. Look at the log again",
                        null));
    log.info(
        "Handover {} from {} to {}",
        handover.number(),
        handover.handedOverBy(),
        handover.takenOverBy());
    return handover;
  }

  /** The same report every time, also after a restart, and whatever has happened since. */
  public HandoverReport report(int number) {
    return database(
        "The log cannot be read",
        () -> {
          Handover handover =
              shiftLog
                  .findHandover(number)
                  .orElseThrow(
                      () ->
                          new OffshoreFlightException(
                              ApiErrorCode.HT_HANDOVER_NOT_FOUND,
                              "There is no handover " + number,
                              null));
          return new HandoverReport(
              handover,
              ShiftReport.of(
                  shiftLog.read(handover.from(), handover.until(), number), handover.from()));
        });
  }

  private static <T> T valid(Supplier<T> input) {
    try {
      return input.get();
    } catch (IllegalArgumentException ex) {
      throw new OffshoreFlightException(
          ApiErrorCode.HT_INVALID_LOG_ENTRY, ex.getMessage(), ex);
    }
  }

  private static <T> T database(String failed, Supplier<T> query) {
    try {
      return query.get();
    } catch (OffshoreFlightException ex) {
      throw ex;
    } catch (RuntimeException ex) {
      throw new OffshoreFlightException(ApiErrorCode.HT_FLIGHT_LOG_UNAVAILABLE, failed, ex);
    }
  }
}
