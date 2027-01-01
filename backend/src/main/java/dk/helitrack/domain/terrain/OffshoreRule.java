package dk.helitrack.domain.terrain;

import dk.helitrack.domain.model.SpeedUnit;
import dk.helitrack.domain.model.VerticalRate;
import dk.helitrack.domain.terrain.TerrainRule.Kind;
import dk.helitrack.domain.terrain.TerrainRule.Level;
import dk.helitrack.domain.terrain.TerrainRule.Threat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Threats over open sea, where no ground rises ahead (Sub-Task 3.4.4). What remains is height, sink
 * rate and airspeed.
 *
 * <p>The limits for sink rate and height are those of CAP 1519 of the UK Civil Aviation Authority
 * (version 1.3), which were derived from recorded offshore flights. Its limit for airspeed needs the
 * torque of the engines, which no surveillance system sees, so that one is our own. See ADR-0018.
 */
final class OffshoreRule {

  /** Offshore Envelope 1, "sink rate": ft/min, and the height in ft below which it is too much. */
  static final Limit SINK_CAUTION = new Limit(new double[][] {{600, 0}, {1_000, 750}, {10_000, 1_000}});

  /** Offshore Envelope 1, "pull up". */
  static final Limit SINK_WARNING = new Limit(new double[][] {{700, 0}, {1_200, 500}, {10_000, 600}});

  /** Offshore Envelope 4B, "too low terrain": airspeed in kt, and the least height in ft. */
  static final Limit TOO_LOW = new Limit(new double[][] {{80, 0}, {120, 160}});

  /** Below this, a helicopter needs more power the slower it flies, and may sink into the sea. */
  static final double LOW_AIRSPEED_KNOTS = 45;

  /** The same before the final approach, where normal flights keep at least 60 kt. */
  static final double LOW_AIRSPEED_BEFORE_FINAL_KNOTS = 50;

  static final int AIRSPEED_CAUTION_SECONDS = 60;
  static final int AIRSPEED_WARNING_SECONDS = 20;

  /** Final approach. Every normal flight loses its airspeed here, while it sinks slowly. */
  static final double FINAL_METRES = 0.5 * 1_852;

  /** Within this distance a slow aircraft is taken to be on its way to the helideck. */
  static final double APPROACH_METRES = 10 * 1_852;

  /** An aircraft that is slow before the final approach should not sink at all. */
  static final double SINK_BEFORE_FINAL_FPM = 250;

  /** Elsewhere it may be about to hover, for example for a hoist. Normal flights stay below this. */
  static final double SINK_ELSEWHERE_FPM = 500;

  /** An aircraft that climbs faster than this is on its way out of danger. */
  private static final double CLIMB_FPM = 300;

  private static final double METRES_PER_FOOT = 0.3048;

  private OffshoreRule() {}

  /**
   * @param heightMetres above the sea
   * @param airspeedMps null if unknown. Only the sink rate can be judged then.
   * @param helideckMetres distance to the nearest known helideck; infinite if there is none
   */
  static List<Threat> assess(
      double heightMetres, VerticalRate rate, Double airspeedMps, double helideckMetres) {
    double feet = Math.max(0, heightMetres) / METRES_PER_FOOT;
    double sink = -rate.inFeetPerMinute();
    double secondsLeft = sink > 0 ? feet / sink * 60 : Double.POSITIVE_INFINITY;
    List<Threat> threats = new ArrayList<>();

    sinkRate(feet, sink)
        .ifPresent(
            level ->
                threats.add(
                    threat(
                        Kind.SINK_RATE,
                        level,
                        secondsLeft,
                        String.format(Locale.ROOT, "Sinking, only %.0f ft above the sea", feet),
                        heightMetres,
                        rate)));
    if (airspeedMps == null) {
      return threats;
    }
    double knots = SpeedUnit.METRES_PER_SECOND.toKnots(airspeedMps);
    boolean beforeFinal = helideckMetres > FINAL_METRES && helideckMetres <= APPROACH_METRES;
    if (knots < (beforeFinal ? LOW_AIRSPEED_BEFORE_FINAL_KNOTS : LOW_AIRSPEED_KNOTS)
        && sink >= (beforeFinal ? SINK_BEFORE_FINAL_FPM : SINK_ELSEWHERE_FPM)
        && secondsLeft <= AIRSPEED_CAUTION_SECONDS) {
      threats.add(
          threat(
              Kind.AIRSPEED,
              secondsLeft <= AIRSPEED_WARNING_SECONDS ? Level.WARNING : Level.CAUTION,
              secondsLeft,
              String.format(
                  Locale.ROOT,
                  "Airspeed only about %.0f kt, %.0f ft above the sea",
                  knots,
                  feet),
              heightMetres,
              rate));
    }
    if (sink > -CLIMB_FPM && feet < TOO_LOW.heightAt(knots)) {
      threats.add(
          threat(
              Kind.LOW_HEIGHT,
              Level.CAUTION,
              secondsLeft,
              String.format(
                  Locale.ROOT, "Only %.0f ft above the sea at about %.0f kt", feet, knots),
              heightMetres,
              rate));
    }
    return threats;
  }

  private static Optional<Level> sinkRate(double feet, double sink) {
    if (feet < SINK_WARNING.heightAt(sink)) {
      return Optional.of(Level.WARNING);
    }
    return feet < SINK_CAUTION.heightAt(sink) ? Optional.of(Level.CAUTION) : Optional.empty();
  }

  private static Threat threat(
      Kind kind, Level level, double left, String what, double height, VerticalRate rate) {
    return Double.isFinite(left)
        ? new Threat(kind, level, left, TerrainRule.sentence(what, left, height, rate))
        : new Threat(kind, level, null, TerrainRule.sentence(what, null, height, rate));
  }

  /** A line through points {x, height}. Left of the first there is no limit. */
  record Limit(double[][] points) {
    double heightAt(double x) {
      if (x < points[0][0]) {
        return Double.NEGATIVE_INFINITY;
      }
      for (int i = 1; i < points.length; i++) {
        if (x <= points[i][0]) {
          double share = (x - points[i - 1][0]) / (points[i][0] - points[i - 1][0]);
          return points[i - 1][1] + share * (points[i][1] - points[i - 1][1]);
        }
      }
      return points[points.length - 1][1];
    }
  }
}
