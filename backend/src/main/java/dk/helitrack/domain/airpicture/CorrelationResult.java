package dk.helitrack.domain.airpicture;

import java.util.OptionalInt;

/** What {@link TrackCorrelator} decided about one {@link SensorPlot} (Sub-Task 3.3.1). */
public record CorrelationResult(Outcome outcome, OptionalInt systemTrackNumber) {

  public enum Outcome {
    /** The plot's ICAO address already belongs to a system track. */
    MATCHED_BY_ADDRESS,
    /** Position, velocity and altitude fit exactly one system track. */
    MATCHED_BY_POSITION,
    /** The plot started a system track, or confirmed a tentative one, which now has a number. */
    NEW_TRACK,
    /** The plot has no address and is not confirmed by further plots yet, so it has no number. */
    TENTATIVE,
    /** Two explanations are almost equally likely. Nothing is updated: a guess could swap tracks. */
    AMBIGUOUS
  }

  static CorrelationResult of(Outcome outcome, int number) {
    return new CorrelationResult(outcome, OptionalInt.of(number));
  }

  static CorrelationResult withoutNumber(Outcome outcome) {
    return new CorrelationResult(outcome, OptionalInt.empty());
  }
}
