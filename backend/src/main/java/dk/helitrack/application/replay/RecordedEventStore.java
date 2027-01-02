package dk.helitrack.application.replay;

import dk.helitrack.domain.replay.RecordedSurveillanceEvent;
import java.time.Instant;
import java.util.List;

/** Outbound port reading recorded historical surveillance and alert events by time range (3.1.1). */
public interface RecordedEventStore {

  /** Persists a recorded event into the historical log. */
  void record(RecordedSurveillanceEvent event);

  /**
   * Returns all recorded events with {@code occurredAt} in {@code [fromInclusive, toExclusive)},
   * strictly ordered by {@code occurredAt ASC, eventId ASC}. {@link ReplayEngineService} takes out
   * what is not for the person who asks.
   */
  List<RecordedSurveillanceEvent> findByTimeRange(Instant fromInclusive, Instant toExclusive);
}
