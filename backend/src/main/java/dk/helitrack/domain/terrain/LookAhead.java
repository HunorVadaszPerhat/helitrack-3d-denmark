package dk.helitrack.domain.terrain;

import dk.helitrack.domain.airpicture.FusedEstimate;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * The highest ground that an aircraft may fly over during the next seconds (Sub-Task 3.4.2).
 *
 * <p>It says nothing about danger. For that, {@link TerrainRule} compares each section with the
 * height of the aircraft at that time.
 */
public record LookAhead(List<Section> sections) {

  /**
   * @param fromSeconds time from the estimate to the start of the section
   * @param toSeconds time from the estimate to its end
   */
  public record Section(int fromSeconds, int toSeconds, TerrainGrid.Ground ground) {}

  public LookAhead {
    sections = List.copyOf(sections);
  }

  /**
   * Searches the ground ahead.
   *
   * @param seconds how far to look, from 30 to 60 s
   */
  public static LookAhead search(TerrainGrid terrain, FusedEstimate estimate, int seconds) {
    return search(terrain, PathAhead.of(estimate, seconds));
  }

  /** Searches the ground under a path that is already known. */
  static LookAhead search(TerrainGrid terrain, List<PathAhead.Section> path) {
    return new LookAhead(
        path.stream()
            .map(
                section ->
                    new Section(
                        section.fromSeconds(),
                        section.toSeconds(),
                        terrain.highestIn(section.area())))
            .toList());
  }

  /** The highest ground in all sections, or empty if no height is known. */
  public Optional<TerrainGrid.Peak> highest() {
    return sections.stream()
        .flatMap(section -> section.ground().highest().stream())
        .max(Comparator.comparingDouble(TerrainGrid.Peak::heightMetres));
  }

  /** False if the height is unknown somewhere ahead, so that the ground may be higher. */
  public boolean complete() {
    return sections.stream().allMatch(section -> section.ground().complete());
  }
}
