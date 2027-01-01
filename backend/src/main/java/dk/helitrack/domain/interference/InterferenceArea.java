package dk.helitrack.domain.interference;

import dk.helitrack.domain.model.DataProvenance;
import java.time.Instant;

/**
 * A grid cell in which satellite navigation is probably disturbed (Sub-Task 3.3.4).
 *
 * @param integrityDrops aircraft in and next to the cell that lost their position integrity
 * @param positionJumps aircraft in and next to the cell that report an impossible position
 * @param since when the cell was flagged
 * @param lastSignAt when an aircraft last showed a sign of interference here
 */
public record InterferenceArea(
    DataProvenance provenance,
    GridCell cell,
    Suspicion suspicion,
    int integrityDrops,
    int positionJumps,
    Instant since,
    Instant lastSignAt) {

  /** What it looks like. Neither can be proven from what the aircraft report. */
  public enum Suspicion {
    /** Noise drowns the satellites: receivers know that they do not know where they are. */
    JAMMING,
    /** False satellite signals: receivers are sure of a position that is wrong. */
    SPOOFING
  }
}
