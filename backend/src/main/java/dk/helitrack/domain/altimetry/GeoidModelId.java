package dk.helitrack.domain.altimetry;

/**
 * Geoid undulation model identifier (Sub-Task 2.4.3).
 *
 * <p>{@link #DVR90} is the official Danish Vertical Reference 1990 grid covering {@code 7° E} to
 * {@code 17° E} ({@code 54° N} to {@code 58° N}). Offshore North Sea positions west of {@code 7° E}
 * (such as Tyra East, Halfdan, and Siri) fall back to {@link #EGM2008}.
 */
public enum GeoidModelId {
  DVR90("DVR90 (Danish Vertical Reference 1990, 7°–17° E)"),
  EGM2008("EGM2008 (Earth Gravitational Model 2008 global fallback)");

  private final String description;

  GeoidModelId(String description) {
    this.description = description;
  }

  public String description() {
    return description;
  }
}
