package dk.helitrack.domain.terrain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.assertj.core.api.Assertions.within;

import dk.helitrack.domain.airpicture.FlightPhase;
import dk.helitrack.domain.airpicture.FusedEstimate;
import dk.helitrack.domain.airpicture.GridNorth;
import dk.helitrack.domain.obstacle.Utm32Projection;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PathAheadTest {

  @Test
  @DisplayName("The sections follow each other without a gap, up to the asked time")
  void sections() {
    assertThat(PathAhead.of(estimate(60, 90, 0, 0, 0), 32))
        .extracting(PathAhead.Section::fromSeconds, PathAhead.Section::toSeconds)
        .startsWith(tuple(0, 5))
        .endsWith(tuple(25, 30), tuple(30, 32))
        .hasSize(7);
  }

  @Test
  @DisplayName("Straight flight: 60 m/s to the east covers 3,600 m, and widens with time")
  void straightFlight() {
    List<PathAhead.Section> path = PathAhead.of(estimate(60, 90, 0, 20, 2), 60);
    double east = start().eastingMetres();
    double north = start().northingMetres();

    GroundArea first = path.getFirst().area();
    GroundArea last = path.getLast().area();
    assertThat(last.contains(east + 3_600, north)).isTrue();
    assertThat(last.contains(east + 2_900, north)).isFalse(); // 55 s are 3,300 m
    // 20 m position, 2 m/s for 60 s, and small movements: 2.45 * 0.3 * sqrt(60^3 / 3) = 197 m
    assertThat(last.north() - north).isCloseTo(20 + 120 + 197, within(1.0));
    assertThat(first.north() - north).isCloseTo(20 + 10 + 4.7, within(1.0));
  }

  @Test
  @DisplayName("The direction is corrected from true north to grid north, 4.9 degrees at Bornholm")
  void correctsGridNorth() {
    FusedEstimate north =
        new FusedEstimate(
            55.1, 14.9, 60, 0, 0, 0, 0, 0, Map.of(FlightPhase.CRUISE, 1.0), Instant.EPOCH);
    Utm32Projection.Utm32Point there =
        Utm32Projection.wgs84ToUtm32(55.1 + 3_600 / 111_350.0, 14.9);
    GroundArea last = PathAhead.of(north, 60).getLast().area();
    double middle = (last.west() + last.east()) / 2;
    assertThat(middle).isCloseTo(there.eastingMetres(), within(20.0));
  }

  @Test
  @DisplayName("A turn may begin and end at any moment, or be slower, and the aircraft is inside")
  void coversEveryTurn() {
    Random random = new Random(3);
    for (int i = 0; i < 2_000; i++) {
      double speed = random.nextDouble() * 90;
      double track = random.nextDouble() * 360;
      double turnRate = random.nextGaussian() * (i % 10 == 0 ? 20 : 3);
      // No uncertainty at all, so only the shape itself can be right or wrong.
      List<PathAhead.Section> path = PathAhead.of(estimate(speed, track, turnRate, 0, 0), 60);

      double heading = Math.toRadians(track - convergence());
      double east = start().eastingMetres();
      double north = start().northingMetres();
      double turnBegins = Math.max(0, random.nextDouble() * 80 - 40);
      double turnEnds = turnBegins + random.nextDouble() * 70;
      double realRate = Math.toRadians(turnRate) * Math.min(1, random.nextDouble() * 2);
      int stepsPerSecond = 50;
      for (int step = 1; step <= 60 * stepsPerSecond; step++) {
        double time = (double) step / stepsPerSecond;
        double change = 
            time > turnBegins && time <= turnEnds ? realRate / stepsPerSecond : 0;
        east += speed / stepsPerSecond * Math.sin(heading + change / 2);
        north += speed / stepsPerSecond * Math.cos(heading + change / 2);
        heading += change;
        PathAhead.Section section = path.get((step - 1) / (5 * stepsPerSecond));
        assertThat(section.area().contains(east, north))
            .as("flight %s, after %s s of %s m/s and %s deg/s", i, time, speed, turnRate)
            .isTrue();
      }
    }
  }

  @Test
  @DisplayName("A steady turn does not cover the side that the aircraft turns away from")
  void looksIntoTheTurn() {
    GroundArea last = PathAhead.of(estimate(60, 0, 3, 20, 2), 30).getLast().area();
    double east = start().eastingMetres();
    double north = start().northingMetres();
    assertThat(last.contains(east + 1_146, north + 1_146)).isTrue();
    assertThat(last.contains(east - 600, north + 1_500)).isFalse();
  }

  @Test
  @DisplayName("Doubt about the turn rate widens a turn, but not a straight flight")
  void doubtAboutTheTurnRate() {
    double sureTurn = width(1.0, 0);
    double unsureTurn = width(1.0, 1);
    double sureCruise = width(0.0, 0);
    double unsureCruise = width(0.0, 1);
    assertThat(unsureTurn).isGreaterThan(sureTurn + 1_000);
    assertThat(unsureCruise).isEqualTo(sureCruise);
  }

  private static double width(double turnProbability, double turnRateUncertainty) {
    FusedEstimate estimate =
        new FusedEstimate(
            55.6,
            12.1,
            60,
            0,
            0,
            20,
            2,
            turnRateUncertainty,
            Map.of(FlightPhase.TURN, turnProbability, FlightPhase.CRUISE, 1 - turnProbability),
            Instant.EPOCH);
    GroundArea last = PathAhead.of(estimate, 60).getLast().area();
    return last.east() - last.west();
  }

  @Test
  @DisplayName("Only 30 to 60 s are allowed")
  void limits() {
    FusedEstimate estimate = estimate(60, 0, 0, 0, 0);
    assertThatThrownBy(() -> PathAhead.of(estimate, 29))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> PathAhead.of(estimate, 61))
        .isInstanceOf(IllegalArgumentException.class);
  }

  private static Utm32Projection.Utm32Point start() {
    return Utm32Projection.wgs84ToUtm32(55.6, 12.1);
  }

  private static double convergence() {
    return GridNorth.convergenceDegrees(55.6, 12.1);
  }

  private static FusedEstimate estimate(
      double speed, double track, double turnRate, double uncertainty, double speedUncertainty) {
    // The straight flight test is easier to read if 90 degrees is along the map grid.
    double trueTrack = track == 90 ? 90 + convergence() : track;
    return new FusedEstimate(
        55.6,
        12.1,
        speed,
        trueTrack,
        turnRate,
        uncertainty,
        speedUncertainty,
        0,
        Map.of(FlightPhase.CRUISE, 1.0),
        Instant.EPOCH);
  }
}
