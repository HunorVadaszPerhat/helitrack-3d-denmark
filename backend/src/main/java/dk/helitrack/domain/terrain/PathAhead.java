package dk.helitrack.domain.terrain;

import dk.helitrack.domain.airpicture.FlightPhase;
import dk.helitrack.domain.airpicture.FusedEstimate;
import dk.helitrack.domain.airpicture.GridNorth;
import dk.helitrack.domain.obstacle.Utm32Projection;
import java.util.ArrayList;
import java.util.List;

/**
 * Where an aircraft may be during the next seconds, seen from above (Sub-Task 3.4.2).
 *
 * <p>The path is divided into sections of {@value #SECTION_SECONDS} seconds. An aircraft in a turn
 * may stop turning at any moment, and may turn faster or slower than we think. Each section
 * therefore covers everything from straight on to the sharpest likely turn.
 *
 * <p>Around that comes a margin for what we do not know: the position, the speed, and small
 * movements that the pilot has yet to make. It grows with time. A turn that has not begun is
 * <em>not</em> included: the area would be so wide that every hill in the county were in it. It
 * appears as soon as the filter notices the turn.
 */
public final class PathAhead {

  public static final int MIN_SECONDS = 30;
  public static final int MAX_SECONDS = 60;
  public static final int SECTION_SECONDS = 5;

  /** Small unplanned accelerations, m/s² (1 sigma), the same as in cruise in the fusion filter. */
  private static final double ACCELERATION = 0.3;

  /** In two dimensions 95% of a normal distribution lies within 2.45 sigma. */
  private static final double SIGMAS_95 = 2.4477;

  /** At most this much turn between two of the possible paths, in radians. */
  private static final double TURN_STEP = Math.toRadians(15);

  private static final int MAX_TURN_STEPS = 24;

  /**
   * Part of the path.
   *
   * @param fromSeconds time from the estimate to the start of the section
   * @param toSeconds time from the estimate to its end
   * @param area where the aircraft may be between these two
   */
  public record Section(int fromSeconds, int toSeconds, GroundArea area) {}

  private PathAhead() {}

  /** Returns the sections in order of time, starting at the time of the estimate. */
  public static List<Section> of(FusedEstimate estimate, int seconds) {
    if (seconds < MIN_SECONDS || seconds > MAX_SECONDS) {
      throw new IllegalArgumentException("Look-ahead must be 30 to 60 s: " + seconds);
    }
    // The map grid stretches distances by up to 0.14% in Denmark, 5 m in 60 s. The margin has
    // plenty of room for that.
    Utm32Projection.Utm32Point start =
        Utm32Projection.wgs84ToUtm32(estimate.latitudeDegrees(), estimate.longitudeDegrees());
    double heading =
        Math.toRadians(
            estimate.trueTrackDegrees()
                - GridNorth.convergenceDegrees(
                    estimate.latitudeDegrees(), estimate.longitudeDegrees()));
    Motion motion =
        new Motion(
            start.eastingMetres(),
            start.northingMetres(),
            estimate.groundSpeedMps(),
            heading);

    // How wrong the turn rate may be matters only as far as the aircraft is in a turn at all.
    // Counting it fully in straight flight too would make the area four times as large.
    double likely = estimate.turnRateDegreesPerSecond();
    double unsure =
        estimate.turnRateUncertainty95()
            * estimate.phaseProbabilities().getOrDefault(FlightPhase.TURN, 0.0);
    double left = Math.toRadians(Math.min(0, likely - unsure));
    double right = Math.toRadians(Math.max(0, likely + unsure));

    List<Section> sections = new ArrayList<>();
    for (int from = 0; from < seconds; from += SECTION_SECONDS) {
      int to = Math.min(seconds, from + SECTION_SECONDS);
      List<GroundArea.Point> points = new ArrayList<>();
      double gap = 0;
      for (double turnRate : new double[] {left, right}) {
        gap = Math.max(gap, motion.addPositions(turnRate, from, points));
        gap = Math.max(gap, motion.addPositions(turnRate, to, points));
      }
      double unknown =
          estimate.uncertainty95Metres()
              + estimate.velocityUncertainty95Mps() * to
              + SIGMAS_95 * ACCELERATION * Math.sqrt(Math.pow(to, 3) / 3);
      double margin = unknown + gap + motion.bulge(Math.max(-left, right), to - from);
      sections.add(new Section(from, to, GroundArea.around(points, margin)));
    }
    return sections;
  }

  /** Angles in radians, clockwise from grid north. */
  private record Motion(double east, double north, double speed, double heading) {

    /**
     * Adds where the aircraft may be after the given time, one position for each of several
     * moments at which the turn may end.
     *
     * @return how far a position for a moment in between can lie from the line between two others
     */
    double addPositions(double turnRate, double time, List<GroundArea.Point> points) {
      double turn = Math.abs(turnRate) * time;
      int steps = Math.clamp((long) Math.ceil(turn / TURN_STEP), 1, MAX_TURN_STEPS);
      for (int i = 0; i <= steps; i++) {
        points.add(position(turnRate, time, time * i / steps));
      }
      // For a curve this is at most its second derivative times the step squared over eight.
      double step = time / steps;
      return speed * Math.abs(turnRate) * (1 + turn) * step * step / 8;
    }

    /** Position after {@code time}, if the aircraft turns for a while and then flies straight on. */
    private GroundArea.Point position(double turnRate, double time, double turning) {
      double halfTurn = turnRate * turning / 2;
      double chord =
          speed * turning * (Math.abs(halfTurn) < 1e-6 ? 1 : Math.sin(halfTurn) / halfTurn);
      double straight = speed * (time - turning);
      double newHeading = heading + 2 * halfTurn;
      return new GroundArea.Point(
          east + chord * Math.sin(heading + halfTurn) + straight * Math.sin(newHeading),
          north + chord * Math.cos(heading + halfTurn) + straight * Math.cos(newHeading));
    }

    /** How far a circular path leaves the straight line between its ends. */
    double bulge(double turnRate, double time) {
      return speed * turnRate * time * time / 8;
    }
  }
}
