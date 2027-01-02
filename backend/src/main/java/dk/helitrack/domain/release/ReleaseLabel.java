package dk.helitrack.domain.release;

import java.util.Collection;
import java.util.Comparator;
import java.util.Objects;

/**
 * Who may have a piece of data (Sub-Task 3.6.3). Invented for training. It has nothing to do with
 * real classifications, or with airspace of the type "restricted".
 *
 * <p>The same scale says what a person may see: everything up to their clearance. Each label is
 * higher than the one before.
 */
public enum ReleaseLabel {
  /** For everybody with access to the kind of data. */
  OPEN,
  /** Only for those who need it for their work. */
  RESTRICTED;

  public boolean isReleasedTo(ReleaseLabel clearance) {
    return compareTo(Objects.requireNonNull(clearance, "clearance must not be null")) <= 0;
  }

  /** The label of a whole that has these parts. */
  public static ReleaseLabel highest(Collection<ReleaseLabel> parts) {
    return parts.stream().max(Comparator.naturalOrder()).orElse(OPEN);
  }
}
