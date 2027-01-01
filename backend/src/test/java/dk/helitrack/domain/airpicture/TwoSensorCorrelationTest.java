package dk.helitrack.domain.airpicture;

import static org.assertj.core.api.Assertions.assertThat;

import dk.helitrack.domain.airpicture.TwoSensorTraffic.TruePlot;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * "Done when" check of Sub-Task 3.3.1: 200 aircraft on two sensors give no swapped track and at
 * most 1% duplicates ({@code HT-RAP-01}).
 *
 * <p>Every run lasts ten minutes of traffic. The radar may start before ADS-B, so that most tracks
 * are born without an address and have to learn it later, which is the harder case.
 */
@Execution(ExecutionMode.CONCURRENT)
class TwoSensorCorrelationTest {

  private static final Logger log = LoggerFactory.getLogger(TwoSensorCorrelationTest.class);

  private static final Instant START = Instant.parse("2027-01-01T10:00:00Z");
  private static final int AIRCRAFT = 200;
  private static final int SECONDS = 600;

  /**
   * A track that took this many plots of a second aircraft has followed it: a swap. It is the same
   * evidence that {@link TrackCorrelator} itself needs to believe in an aircraft.
   */
  private static final int SWAP_PLOTS = TrackCorrelator.PLOTS_TO_CONFIRM;

  @ParameterizedTest(name = "seed {0}, radar alone for {1} s")
  @CsvSource({
    "1, 0", "2, 0", "3, 0", "4, 0", "5, 0", "6, 0", "7, 0", "8, 0", "9, 0", "10, 0",
    "1, 30", "2, 30", "3, 30", "4, 30", "5, 30", "6, 30", "7, 30", "8, 30", "9, 30", "10, 30"
  })
  @DisplayName("3.3.1 HT-RAP-01: 200 aircraft on two sensors, no swapped track, at most 1% duplicates")
  void twoHundredAircraftOnTwoSensors(long seed, int radarAloneSeconds) {
    MutableClock clock = new MutableClock(START);
    TwoSensorTraffic traffic = new TwoSensorTraffic(AIRCRAFT, seed, START);
    TrackCorrelator correlator = new TrackCorrelator(clock, TwoSensorTraffic::profileOf);

    Map<Integer, Map<Integer, Integer>> plotsByAircraftByNumber = new TreeMap<>();
    Map<Integer, Integer> numberByAddressedAircraft = new HashMap<>();
    int plots = 0;
    int ambiguous = 0;

    for (int second = 0; second < SECONDS; second++) {
      clock.set(START.plusSeconds(second));
      List<List<TruePlot>> looks = new ArrayList<>();
      if (second % TwoSensorTraffic.RADAR_TURN_SECONDS == 0) {
        looks.add(traffic.radarPlots(second));
      }
      if (second >= radarAloneSeconds) {
        looks.add(traffic.adsbPlots(second));
      }
      for (List<TruePlot> look : looks) {
        List<CorrelationResult> results =
            correlator.correlate(look.stream().map(TruePlot::plot).toList());
        for (int i = 0; i < look.size(); i++) {
          plots++;
          TruePlot truth = look.get(i);
          CorrelationResult result = results.get(i);
          if (result.outcome() == CorrelationResult.Outcome.AMBIGUOUS) {
            ambiguous++;
          }
          if (result.systemTrackNumber().isPresent()) {
            int number = result.systemTrackNumber().getAsInt();
            plotsByAircraftByNumber
                .computeIfAbsent(number, key -> new HashMap<>())
                .merge(truth.aircraft(), 1, Integer::sum);
            if (truth.plot().icao24() != null) {
              Integer earlier = numberByAddressedAircraft.putIfAbsent(truth.aircraft(), number);
              assertThat(earlier == null || earlier == number)
                  .as("aircraft %d changed from number %s to %d", truth.aircraft(), earlier, number)
                  .isTrue();
            }
          }
        }
      }
      traffic.advance(1);
    }

    int wrongPlots = 0;
    int swapped = 0;
    for (Map<Integer, Integer> byAircraft : plotsByAircraftByNumber.values()) {
      int strangers = 0;
      int owner = byAircraft.values().stream().mapToInt(Integer::intValue).max().orElseThrow();
      for (int count : byAircraft.values()) {
        strangers += count;
      }
      strangers -= owner;
      wrongPlots += strangers;
      swapped += strangers >= SWAP_PLOTS ? 1 : 0;
    }
    int duplicates = plotsByAircraftByNumber.size() - AIRCRAFT;
    log.info(
        "3.3.1 seed {} radar alone {} s: {} plots, {} swapped tracks, {} duplicate numbers,"
            + " {} plots on a wrong track, {} held back as ambiguous",
        seed,
        radarAloneSeconds,
        plots,
        swapped,
        duplicates,
        wrongPlots,
        ambiguous);

    assertThat(swapped).as("swapped tracks").isZero();
    assertThat(duplicates).as("numbers issued beyond one per aircraft").isBetween(0, AIRCRAFT / 100);
    assertThat(wrongPlots).as("plots on a wrong track").isLessThan(SWAP_PLOTS);
    assertThat(correlator.tracks()).hasSizeBetween(AIRCRAFT, AIRCRAFT + AIRCRAFT / 100);
    assertThat(ambiguous).as("plots held back").isLessThan(plots / 1_000);
  }
}
