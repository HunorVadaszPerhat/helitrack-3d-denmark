package dk.helitrack.domain.terrain;

import dk.helitrack.domain.airpicture.FusedEstimate;
import dk.helitrack.domain.altimetry.Aerodrome;
import dk.helitrack.domain.model.SpeedUnit;
import dk.helitrack.domain.model.VerticalRate;
import dk.helitrack.domain.obstacle.Utm32Projection;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Decides whether an aircraft is about to hit the ground or an obstacle (Sub-Task 3.4.3).
 *
 * <p>It looks at one moment only. Everything is reduced to one number: the seconds that are left.
 * Below one limit there is a caution, below a lower one a warning ({@code HT-TWS-01}).
 *
 * <p>The problem is that nearly every flight ends on the ground, on purpose. So there are two
 * questions instead of one. Does the ground <em>rise</em> into the path? That is never intended,
 * and is asked far ahead. Does the aircraft sink too fast for its height above <em>level</em> ground?
 * That is asked for a short time only, and less strictly the more it looks like a landing. The
 * limits are this project's own, see ADR-0017. Over open sea {@link OffshoreRule} replaces the
 * second question.
 */
public final class TerrainRule {

  /** Flight phase, as far as it matters for the limits. */
  public enum Phase {
    /** Fast and away from aerodromes. */
    CRUISE(new Limits(40, 20), 30, 1.5),
    /** Slower, or near an aerodrome. */
    LANDING(new Limits(20, 10), 10, FAST_SINK_MPS),
    /** Hover and slow flight, often close to obstacles on purpose. Only the sink rate counts. */
    HOVER(new Limits(0, 0), 0, FAST_SINK_IN_HOVER_MPS);

    private final Limits ahead;
    private final double clearanceMetres;
    private final double leastSinkMps;

    Phase(Limits ahead, double clearanceMetres, double leastSinkMps) {
      this.ahead = ahead;
      this.clearanceMetres = clearanceMetres;
      this.leastSinkMps = leastSinkMps;
    }

    /** The limits in this phase for threats of this kind. */
    public Limits limits(Kind kind) {
      return kind == Kind.SINK_RATE ? SINK_LIMITS : ahead;
    }
  }

  /** At how many seconds left a caution and a warning are due. */
  public record Limits(int cautionSeconds, int warningSeconds) {}

  public enum Kind {
    /** Ground ahead rises into the path. */
    TERRAIN,
    /** The aircraft sinks too fast for its height. */
    SINK_RATE,
    /** An obstacle ahead stands in the path. */
    OBSTACLE,
    /** The aircraft has lost its airspeed and sinks. Only over open sea. */
    AIRSPEED,
    /** The aircraft is too low for its speed. Only over open sea, and never more than a caution. */
    LOW_HEIGHT
  }

  /** From harmless to dangerous. */
  public enum Level {
    CAUTION,
    WARNING
  }

  /**
   * What is known about the aircraft.
   *
   * @param heightMetres above mean sea level
   * @param verticalRate climb positive
   * @param heightTime when it was at that height
   * @param wind null if unknown
   */
  public record Aircraft(
      FusedEstimate estimate,
      double heightMetres,
      VerticalRate verticalRate,
      Instant heightTime,
      Wind wind) {

    double heightAt(Instant time) {
      double seconds = Duration.between(heightTime, time).toNanos() / 1e9;
      return heightMetres + verticalRate.metresPerSecond() * seconds;
    }
  }

  /** Something that stands on the ground or in the sea. Coordinates are UTM zone 32N. */
  public record Obstacle(
      String name, double eastMetres, double northMetres, double radiusMetres, double topMetres) {}

  /**
   * @param secondsLeft until the aircraft comes too close, counted from now. Null if it will not,
   *     as long as it goes on like this.
   * @param reason one sentence for the operator
   */
  public record Threat(Kind kind, Level level, Double secondsLeft, String reason) {}

  /**
   * @param threats at most one of each kind, the nearest
   * @param groundKnown false if the height of the ground is unknown somewhere below or ahead. There
   *     may then be more threats than these.
   * @param airspeedKnown false if the airspeed matters here, but cannot be estimated without wind
   */
  public record Assessment(
      Phase phase, List<Threat> threats, boolean groundKnown, boolean airspeedKnown) {}

  /** A report older than this says too little about where the aircraft is now. */
  public static final Duration MAX_AGE = Duration.ofSeconds(20);

  static final double HOVER_BELOW_MPS = SpeedUnit.KNOTS.toMetresPerSecond(40);
  static final double CRUISE_FROM_MPS = SpeedUnit.KNOTS.toMetresPerSecond(80);

  /** About where a normal approach of 3 degrees passes 850 ft. */
  static final double NEAR_AERODROME_METRES = 5_000;

  /** Ground this much higher than the landing site or the ground below still counts as level. */
  static final double LEVEL_GROUND_METRES = 15;

  /** About 1,000 ft/min. Normal approaches stay below 800. */
  static final double FAST_SINK_MPS = 5;

  /**
   * About 1,500 ft/min. In a touchdown, the reported rate lags behind, and real flights often gave
   * a warning when they stood already (Sub-Task 3.4.5).
   */
  static final double FAST_SINK_IN_HOVER_MPS = 7.5;

  static final Limits SINK_LIMITS = new Limits(20, 10);

  /**
   * A descent is expected to go on for this long and then to level off. Without that, every normal
   * descent over hilly land would raise an alert. It has to be longer than any warning limit, or a
   * steep descent would give a warning without a caution ({@code HT-TWS-01}). 30 s gave more alerts
   * in real descents, and no more time in dangerous ones (Sub-Task 3.4.5).
   */
  static final int SINK_SECONDS = 25;

  /** Sea level stands in for the real height of the water, which changes with tide and waves. */
  private static final TerrainGrid.Ground SEA =
      new TerrainGrid.Ground(Optional.of(new TerrainGrid.Peak(0, 0, 0)), true);

  private static final double METRES_PER_FOOT = 0.3048;

  private TerrainRule() {}

  /** Judges the aircraft as it is {@code now}. Its data must not be older than {@link #MAX_AGE}. */
  public static Assessment assess(
      TerrainGrid terrain,
      List<Helideck> helidecks,
      Aircraft aircraft,
      List<Obstacle> obstacles,
      Instant now) {
    FusedEstimate estimate = aircraft.estimate();
    double age = Math.max(0, Duration.between(estimate.time(), now).toNanos() / 1e9);
    if (age > MAX_AGE.toSeconds()) {
      throw new IllegalArgumentException("The aircraft was last seen " + age + " s ago");
    }
    Utm32Projection.Utm32Point here = position(estimate);
    boolean atSea = OpenSea.contains(here.eastingMetres(), here.northingMetres());
    Optional<Aerodrome> aerodrome = nearestAerodrome(here);
    Phase phase = phase(estimate.groundSpeedMps(), aerodrome.isPresent());
    Situation situation =
        new Situation(
            aircraft,
            phase,
            age,
            aircraft.heightAt(estimate.time()),
            aircraft.heightAt(now),
            atSea ? SEA : groundBelow(terrain, here, estimate.uncertainty95Metres()));

    List<Threat> threats = new ArrayList<>();
    if (atSea) {
      threats.addAll(
          OffshoreRule.assess(
              situation.heightNow,
              aircraft.verticalRate(),
              aircraft.wind() == null ? null : aircraft.wind().airspeedMps(estimate),
              helidecks.stream()
                  .mapToDouble(
                      deck ->
                          Math.hypot(
                              deck.eastMetres() - here.eastingMetres(),
                              deck.northMetres() - here.northingMetres()))
                  .min()
                  .orElse(Double.POSITIVE_INFINITY)));
    } else {
      situation.sinkRate().ifPresent(threats::add);
    }
    boolean groundKnown = situation.below.complete();
    if (phase != Phase.HOVER) {
      int horizon =
          Math.clamp(
              (long) Math.ceil(phase.ahead.cautionSeconds + age),
              PathAhead.MIN_SECONDS,
              PathAhead.MAX_SECONDS);
      List<PathAhead.Section> path = PathAhead.of(estimate, horizon);
      List<PathAhead.Section> overLand =
          path.stream().filter(section -> !OpenSea.contains(section.area())).toList();
      if (!overLand.isEmpty()) {
        LookAhead ahead = LookAhead.search(terrain, overLand);
        groundKnown &= ahead.complete();
        situation.terrain(ahead, aerodrome).ifPresent(threats::add);
      }
      situation.obstacle(path, obstacles).ifPresent(threats::add);
    }
    return new Assessment(
        phase, List.copyOf(threats), groundKnown, !atSea || aircraft.wind() != null);
  }

  /** True if the ground there is certainly the sea. */
  public static boolean isOpenSea(double latitudeDegrees, double longitudeDegrees) {
    Utm32Projection.Utm32Point place =
        Utm32Projection.wgs84ToUtm32(latitudeDegrees, longitudeDegrees);
    return OpenSea.contains(place.eastingMetres(), place.northingMetres());
  }

  private static Phase phase(double speed, boolean nearAerodrome) {
    if (speed < HOVER_BELOW_MPS) {
      return Phase.HOVER;
    }
    return speed < CRUISE_FROM_MPS || nearAerodrome ? Phase.LANDING : Phase.CRUISE;
  }

  private static Optional<Aerodrome> nearestAerodrome(Utm32Projection.Utm32Point here) {
    return Aerodrome.DANISH.stream()
        .filter(
            aerodrome -> {
              Utm32Projection.Utm32Point there =
                  Utm32Projection.wgs84ToUtm32(
                      aerodrome.latitudeDegrees(), aerodrome.longitudeDegrees());
              return Math.hypot(
                      there.eastingMetres() - here.eastingMetres(),
                      there.northingMetres() - here.northingMetres())
                  <= NEAR_AERODROME_METRES;
            })
        .findFirst(); // No two of them are so close that both could match.
  }

  private static TerrainGrid.Ground groundBelow(
      TerrainGrid terrain, Utm32Projection.Utm32Point here, double uncertaintyMetres) {
    return terrain.highestIn(
        GroundArea.around(
            List.of(new GroundArea.Point(here.eastingMetres(), here.northingMetres())),
            uncertaintyMetres));
  }

  private static Utm32Projection.Utm32Point position(FusedEstimate estimate) {
    return Utm32Projection.wgs84ToUtm32(
        estimate.latitudeDegrees(), estimate.longitudeDegrees());
  }

  /**
   * @param age seconds from the estimate until now
   * @param height at the time of the estimate
   */
  private record Situation(
      Aircraft aircraft,
      Phase phase,
      double age,
      double height,
      double heightNow,
      TerrainGrid.Ground below) {

    Optional<Threat> sinkRate() {
      double sink = -aircraft.verticalRate().metresPerSecond();
      if (sink < phase.leastSinkMps || below.highest().isEmpty()) {
        return Optional.empty();
      }
      double aboveGround =
          Math.max(0, heightNow - below.highest().orElseThrow().heightMetres());
      // In cruise it is still too low when it is above the ground, but not in a landing.
      double clearance =
          phase == Phase.CRUISE ? Math.min(phase.clearanceMetres, aboveGround / 2) : 0;
      return threat(
          Kind.SINK_RATE,
          (aboveGround - clearance) / sink,
          String.format(
              Locale.ROOT, "Sinking, only %.0f ft above the ground", feet(aboveGround)));
    }

    Optional<Threat> terrain(LookAhead ahead, Optional<Aerodrome> aerodrome) {
      double unknown = Double.NEGATIVE_INFINITY;
      double levelGround =
          LEVEL_GROUND_METRES
              + Math.max(
                  below.highest().map(TerrainGrid.Peak::heightMetres).orElse(unknown),
                  aerodrome.map(Aerodrome::elevationMetres).orElse(unknown));
      for (LookAhead.Section section : ahead.sections()) {
        double ground =
            section.ground().highest().map(TerrainGrid.Peak::heightMetres).orElse(unknown);
        if (ground <= levelGround) {
          continue;
        }
        double tooLowAt =
            tooLowAt(section.fromSeconds(), section.toSeconds(), ground + clearance());
        if (!Double.isNaN(tooLowAt)) {
          return threat(
              Kind.TERRAIN,
              tooLowAt - age,
              String.format(Locale.ROOT, "Ground of %.0f ft ahead", feet(ground)));
        }
      }
      return Optional.empty();
    }

    Optional<Threat> obstacle(List<PathAhead.Section> path, List<Obstacle> obstacles) {
      double first = Double.POSITIVE_INFINITY;
      Obstacle nearest = null;
      for (Obstacle obstacle : obstacles) {
        for (PathAhead.Section section : path) {
          if (!section
              .area()
              .reaches(
                  obstacle.eastMetres(), obstacle.northMetres(), obstacle.radiusMetres())) {
            continue;
          }
          double tooLowAt =
              tooLowAt(
                  section.fromSeconds(),
                  section.toSeconds(),
                  obstacle.topMetres() + phase.clearanceMetres);
          if (tooLowAt < first) {
            first = tooLowAt;
            nearest = obstacle;
          }
        }
      }
      if (nearest == null) {
        return Optional.empty();
      }
      return threat(
          Kind.OBSTACLE,
          first - age,
          String.format(
              Locale.ROOT, "%s ahead, top at %.0f ft", nearest.name(), feet(nearest.topMetres())));
    }

    /**
     * How far above the ground ahead the aircraft has to stay. One that is low already, for example
     * after take-off, needs to keep only half of the height that it has. Otherwise all low flying
     * over flat land would raise an alert.
     */
    private double clearance() {
      return below
          .highest()
          .map(peak -> Math.clamp((height - peak.heightMetres()) / 2, 0, phase.clearanceMetres))
          .orElse(phase.clearanceMetres);
    }

    /** First moment of the section at which the aircraft is below {@code safe}, or NaN. */
    private double tooLowAt(int from, int to, double safe) {
      if (heightAfter(from) < safe) {
        return from;
      }
      double rate = aircraft.verticalRate().metresPerSecond();
      return heightAfter(to) < safe ? (safe - height) / rate : Double.NaN;
    }

    private double heightAfter(double seconds) {
      double rate = aircraft.verticalRate().metresPerSecond();
      return height + rate * (rate < 0 ? Math.min(seconds, age + SINK_SECONDS) : seconds);
    }

    private Optional<Threat> threat(Kind kind, double seconds, String what) {
      Limits limits = phase.limits(kind);
      double left = Math.max(0, seconds);
      if (left > limits.cautionSeconds()) {
        return Optional.empty();
      }
      Level level = left <= limits.warningSeconds() ? Level.WARNING : Level.CAUTION;
      return Optional.of(
          new Threat(
              kind,
              level,
              left,
              sentence(what, left, heightNow, aircraft.verticalRate())));
    }
  }

  static String sentence(String what, Double secondsLeft, double height, VerticalRate rate) {
    long feetPerMinute = Math.round(rate.inFeetPerMinute() / 100) * 100;
    String movement =
        feetPerMinute == 0
            ? "level"
            : (feetPerMinute < 0 ? "sinking " : "climbing ")
                + Math.abs(feetPerMinute)
                + " ft/min";
    return what
        + (secondsLeft == null ? "" : String.format(Locale.ROOT, ", %.0f s left", secondsLeft))
        + String.format(Locale.ROOT, ". Aircraft at %.0f ft, %s.", feet(height), movement);
  }

  private static double feet(double metres) {
    return metres / METRES_PER_FOOT;
  }
}
