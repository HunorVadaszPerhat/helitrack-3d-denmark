package dk.helitrack.domain.airpicture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import dk.helitrack.domain.airpicture.FusionFilter.Measurement;
import dk.helitrack.domain.airpicture.FusionFilter.State;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Behaviour of {@link FusionFilter} without noise, so that every number can be checked by hand. */
class FusionFilterTest {

  private static final Instant START = Instant.parse("2027-01-01T10:00:00Z");
  private static final double SPEED = 60.0;

  @Test
  @DisplayName("3.3.2: the phase follows the flight from cruise through a turn to a hover")
  void recognisesTheFlightPhase() {
    FusionFilter filter = new FusionFilter(plot(0, 0, 0, SPEED, 0));
    for (int t = 1; t <= 40; t++) {
      filter.update(plot(t, SPEED * t, 0, SPEED, 0));
    }
    assertThat(phase(filter)).isEqualTo(FlightPhase.CRUISE);

    double east = SPEED * 40;
    double radius = SPEED / Math.toRadians(3);
    for (int t = 1; t <= 30; t++) { // Rate one to the right, from east to south
      double angle = Math.toRadians(3 * t);
      filter.update(
          plot(
              40 + t,
              east + radius * Math.sin(angle),
              -radius * (1 - Math.cos(angle)),
              SPEED * Math.cos(angle),
              -SPEED * Math.sin(angle)));
    }
    assertThat(phase(filter)).isEqualTo(FlightPhase.TURN);

    FusionFilter hovering = new FusionFilter(plot(0, 0, 0, 0, 0));
    for (int t = 1; t <= 20; t++) {
      hovering.update(plot(t, 0, 0, 0, 0));
    }
    assertThat(phase(hovering)).isEqualTo(FlightPhase.HOVER);
  }

  @Test
  @DisplayName("3.3.2: a radar plot that arrives 3 s late gives the same result as one in time")
  void latePlotCountsAtItsOwnTime() {
    FusionFilter inTime = new FusionFilter(plot(0, 0, 0, SPEED, 0));
    FusionFilter late = new FusionFilter(plot(0, 0, 0, SPEED, 0));
    Measurement radar = plot(5, SPEED * 5 + 8, 6, SPEED, 0);
    for (int t = 1; t <= 8; t++) {
      Measurement adsb = plot(t, SPEED * t, 0, SPEED, 0);
      inTime.update(adsb);
      if (t == 5) {
        inTime.update(radar);
      }
      late.update(adsb);
    }
    assertThat(late.update(radar)).isTrue();

    State expected = inTime.stateAt(inTime.time());
    State actual = late.stateAt(late.time());
    assertThat(late.time()).isEqualTo(START.plusSeconds(8));
    assertThat(actual.east()).isCloseTo(expected.east(), within(1e-6));
    assertThat(actual.north()).isCloseTo(expected.north(), within(1e-6));
    assertThat(actual.north()).as("the radar plot did count").isGreaterThan(0.1);

    for (int t = 9; t <= 30; t++) {
      late.update(plot(t, SPEED * t, 0, SPEED, 0));
    }
    assertThat(late.update(radar)).as("25 s late").isFalse();
  }

  @Test
  @DisplayName("HT-RAP-02: an unknown bias does not average out, and a second sensor pushes it out")
  void biasStaysInTheQuality() {
    Covariance2 bias = Covariance2.circular(50);
    FusionFilter filter = new FusionFilter(radarPlot(0, bias));
    for (int t = 4; t <= 400; t += 4) {
      filter.update(radarPlot(t, bias));
    }
    assertThat(filter.stateAt(filter.time()).position().largestSigma()).isGreaterThan(50);

    for (int t = 401; t <= 460; t++) {
      filter.update(plot(t, 0, 0, 0, 0));
    }
    assertThat(filter.stateAt(filter.time()).position().largestSigma()).isLessThan(5);
  }

  @Test
  @DisplayName("HT-RAP-02: quality gets worse while no sensor sees the aircraft")
  void qualityDecaysWithoutPlots() {
    FusionFilter filter = new FusionFilter(plot(0, 0, 0, SPEED, 0));
    filter.update(plot(1, SPEED, 0, SPEED, 0));
    double now = filter.stateAt(START.plusSeconds(1)).position().largestSigma();
    double later = filter.stateAt(START.plusSeconds(31)).position().largestSigma();
    assertThat(later).isGreaterThan(10 * now);
  }

  private static FlightPhase phase(FusionFilter filter) {
    return FusedEstimate.from(filter.stateAt(filter.time())).phase();
  }

  private static Measurement plot(
      int seconds, double east, double north, double eastSpeed, double northSpeed) {
    return new Measurement(
        START.plus(Duration.ofSeconds(seconds)),
        500_000 + east,
        6_170_000 + north,
        Covariance2.circular(10),
        Covariance2.ZERO,
        eastSpeed,
        northSpeed,
        Covariance2.circular(2));
  }

  private static Measurement radarPlot(int seconds, Covariance2 bias) {
    return new Measurement(
        START.plusSeconds(seconds), 500_050, 6_170_000, Covariance2.circular(30), bias, 0, 0, null);
  }
}
