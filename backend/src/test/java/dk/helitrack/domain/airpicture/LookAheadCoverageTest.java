package dk.helitrack.domain.airpicture;

import static org.assertj.core.api.Assertions.assertThat;

import dk.helitrack.domain.terrain.PathAhead;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Measures how often a helicopter really stays inside the volume of Sub-Task 3.4.2. The results are
 * in {@code docs/verification/look-ahead-coverage.md}.
 *
 * <p>Invented helicopters fly straight, turn, and change speed at random. Every second the real
 * fusion filter estimates them from noisy reports, and the volume is made from that estimate.
 */
class LookAheadCoverageTest {

  private static final Logger log = LoggerFactory.getLogger(LookAheadCoverageTest.class);

  private static final Instant START = Instant.parse("2027-01-01T10:00:00Z");
  private static final int[] SECONDS_AHEAD = {10, 20, 30, 45, 60};
  private static final int FLIGHTS = 60;
  private static final int FLIGHT_SECONDS = 1_800;
  private static final int WARM_UP_SECONDS = 30;

  enum Case {
    STRAIGHT,
    TURNS_ALL_THE_TIME,
    TURN_ENDS,
    SPEED_CHANGES,
    TURN_BEGINS
  }

  /** What the pilot does for a while. */
  private record Manoeuvre(double turnRate, double acceleration) {
    boolean turns() {
      return turnRate != 0;
    }

    boolean straight() {
      return turnRate == 0 && acceleration == 0;
    }
  }

  private record Truth(double east, double north, double ve, double vn, int number, int since, Manoeuvre now) {}

  @ParameterizedTest
  @CsvSource({"12, 1, 3", "60, 4, 10"})
  @DisplayName("3.4.2: a helicopter stays inside the volume, unless it begins a turn")
  void coverage(double positionSigma, int interval, double largestStraight) {
    Map<Case, int[][]> counts = new EnumMap<>(Case.class);
    for (Case c : Case.values()) {
      counts.put(c, new int[SECONDS_AHEAD.length][2]);
    }
    Map<Boolean, List<Double>> sizes = Map.of(true, new ArrayList<>(), false, new ArrayList<>());
    for (int flight = 0; flight < FLIGHTS; flight++) {
      fly(new Random(flight), positionSigma, interval, counts, sizes);
    }

    for (Case c : Case.values()) {
      StringBuilder line = new StringBuilder();
      for (int i = 0; i < SECONDS_AHEAD.length; i++) {
        int[] count = counts.get(c)[i];
        assertThat(count[1]).as("number of samples").isGreaterThan(300);
        double inside = (double) count[0] / count[1];
        line.append(" | ").append(Math.round(1_000 * inside) / 10.0).append(" %");
        boolean promised =
            switch (c) {
              case STRAIGHT, TURNS_ALL_THE_TIME, TURN_ENDS -> true;
              case SPEED_CHANGES -> SECONDS_AHEAD[i] <= 45;
              case TURN_BEGINS -> false; // Nobody can know. The table shows how often it happens.
            };
        if (promised) {
          assertThat(inside).as("%s, %s s", c, SECONDS_AHEAD[i]).isGreaterThan(0.95);
        }
      }
      log.info("3.4.2 reports of {} m every {} s, {}{}", positionSigma, interval, c, line);
    }

    // Without a limit on the size, a volume over the whole country would pass.
    double straight = average(sizes.get(false));
    log.info(
        "3.4.2 reports of {} m every {} s, 60 s ahead: straight {} km2, turning {} km2",
        positionSigma,
        interval,
        Math.round(10 * straight) / 10.0,
        Math.round(10 * average(sizes.get(true))) / 10.0);
    assertThat(straight).isLessThan(largestStraight);
  }

  private static double average(List<Double> values) {
    return values.stream().mapToDouble(Double::doubleValue).average().orElseThrow();
  }

  private static double squareKilometres(List<PathAhead.Section> path, Truth start) {
    int inside = 0;
    for (double east = -6_000; east < 6_000; east += 100) {
      for (double north = -6_000; north < 6_000; north += 100) {
        for (PathAhead.Section section : path) {
          if (section.area().contains(start.east + east, start.north + north)) {
            inside++;
            break;
          }
        }
      }
    }
    return inside * 0.01;
  }

  private static void fly(
      Random random,
      double positionSigma,
      int interval,
      Map<Case, int[][]> counts,
      Map<Boolean, List<Double>> sizes) {
    List<Truth> truth = truth(random);
    FusionFilter filter = null;
    for (int second = 0; second + 60 < FLIGHT_SECONDS; second++) {
      Instant now = START.plusSeconds(second);
      if (second % interval == 0) {
        FusionFilter.Measurement report = report(truth.get(second), now, positionSigma, random);
        if (filter == null) {
          filter = new FusionFilter(report);
        } else {
          filter.update(report);
        }
      }
      if (second < WARM_UP_SECONDS) {
        continue;
      }
      List<PathAhead.Section> path =
          PathAhead.of(FusedEstimate.from(filter.stateAt(now)), PathAhead.MAX_SECONDS);
      if (second % 97 == 0) {
        Manoeuvre manoeuvre = truth.get(second).now;
        if (manoeuvre.straight() || manoeuvre.turns()) {
          sizes.get(manoeuvre.turns()).add(squareKilometres(path, truth.get(second)));
        }
      }
      for (int i = 0; i < SECONDS_AHEAD.length; i++) {
        int ahead = SECONDS_AHEAD[i];
        Truth there = truth.get(second + ahead);
        Case c = classify(truth.get(second), there);
        if (c == null) {
          continue;
        }
        // Any section counts: the ground there has then been searched, if for another moment.
        boolean inside =
            path.stream()
                .anyMatch(section -> section.area().contains(there.east, there.north));
        int[] count = counts.get(c)[i];
        count[0] += inside ? 1 : 0;
        count[1]++;
      }
    }
  }

  /** Returns null if the pilot changes what they do more than once. */
  private static Case classify(Truth now, Truth then) {
    if (now.now.turns() && now.since < 10) {
      return Case.TURN_BEGINS; // The filter needs a few seconds to notice.
    }
    if (now.number == then.number) {
      return now.now.straight()
          ? Case.STRAIGHT
          : now.now.turns() ? Case.TURNS_ALL_THE_TIME : Case.SPEED_CHANGES;
    }
    if (now.number + 1 != then.number) {
      return null;
    }
    return now.now.turns()
        ? Case.TURN_ENDS
        : then.now.turns() ? Case.TURN_BEGINS : Case.SPEED_CHANGES;
  }

  private static List<Truth> truth(Random random) {
    List<Truth> truth = new ArrayList<>();
    double east = 600_000;
    double north = 6_150_000;
    double speed = 60;
    double heading = random.nextDouble() * 2 * Math.PI;
    Manoeuvre now = new Manoeuvre(0, 0);
    int number = 0;
    int since = 0;
    int left = 60;
    for (int second = 0; second < FLIGHT_SECONDS; second++) {
      if (left-- == 0) {
        number++;
        since = 0;
        now = now.straight() ? somethingElse(random, speed) : new Manoeuvre(0, 0);
        left =
            now.straight()
                ? 20 + random.nextInt(100)
                : now.turns() ? 20 + random.nextInt(120) : 10;
      }
      truth.add(
          new Truth(
              east,
              north,
              speed * Math.sin(heading),
              speed * Math.cos(heading),
              number,
              since++,
              now));
      for (int step = 0; step < 20; step++) {
        // Nobody flies perfectly straight: the heading sways by 2 degrees.
        double sway = Math.toRadians(2) * Math.sin(second / 9.0);
        heading += now.turnRate / 20;
        speed += now.acceleration / 20;
        east += speed * Math.sin(heading + sway) / 20;
        north += speed * Math.cos(heading + sway) / 20;
      }
    }
    return truth;
  }

  private static Manoeuvre somethingElse(Random random, double speed) {
    if (random.nextInt(3) == 0) {
      return new Manoeuvre(0, speed > 45 ? -2 : 2); // Between 60 and 40 m/s, in 10 s
    }
    double turnRate = Math.toRadians(1 + 2 * random.nextDouble());
    return new Manoeuvre(random.nextBoolean() ? turnRate : -turnRate, 0);
  }

  private static FusionFilter.Measurement report(
      Truth truth, Instant time, double sigma, Random random) {
    return new FusionFilter.Measurement(
        time,
        truth.east + random.nextGaussian() * sigma,
        truth.north + random.nextGaussian() * sigma,
        Covariance2.circular(sigma),
        Covariance2.ZERO,
        truth.ve + random.nextGaussian(),
        truth.vn + random.nextGaussian(),
        Covariance2.circular(1));
  }
}
