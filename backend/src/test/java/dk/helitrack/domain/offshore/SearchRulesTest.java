package dk.helitrack.domain.offshore;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import dk.helitrack.domain.model.Wgs84Position;
import dk.helitrack.domain.offshore.SearchConditions.Current;
import dk.helitrack.domain.offshore.SearchConditions.Wind;
import dk.helitrack.domain.offshore.SearchRules.Circle;
import dk.helitrack.domain.offshore.SearchRules.Drift;
import dk.helitrack.domain.offshore.SearchRules.Leeway;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The worked example of docs/adr/0023-search-area.md, calculated by hand (Sub-Task 3.5.4). */
class SearchRulesTest {

  private static final Instant LAST = Instant.parse("2027-01-02T10:00:00Z");
  private static final Wind WIND = new Wind(270, 20);
  private static final Current CURRENT = new Current(0, 0.5);

  private static final SearchRules RULES =
      new SearchRules(
          Map.of(
              SearchObject.LIFE_RAFT, new Leeway(3.39, 1.49),
              SearchObject.PERSON_IN_WATER, new Leeway(0.96, 0.54)),
          2,
          46,
          1,
          30,
          0.1,
          1.1);

  @ParameterizedTest(name = "after {0} min")
  @DisplayName("3.5.4: the area matches the worked example at 10, 30 and 60 minutes")
  @CsvSource({
    "10, 0.1404, 1.7040, 56.00139, 7.00335",
    "30, 0.4212, 1.8085, 56.00416, 7.01006",
    "60, 0.8424, 1.9749, 56.00832, 7.02013",
  })
  void workedExample(int minutes, double drift, double radius, double latitude, double longitude) {
    Circle circle = circle(SearchObject.LIFE_RAFT, CURRENT, minutes);
    assertThat(circle.driftNm()).isCloseTo(drift, within(0.0001));
    assertThat(circle.radiusNm()).isCloseTo(radius, within(0.0001));
    assertThat(circle.centre().latitudeDegrees()).isCloseTo(latitude, within(0.00002));
    assertThat(circle.centre().longitudeDegrees()).isCloseTo(longitude, within(0.00002));
  }

  @ParameterizedTest(name = "after {0} min")
  @DisplayName("3.5.4: without a known current, the same example has a larger area")
  @CsvSource({"10, 0.1664, 1.7144", "30, 0.4991, 1.8995", "60, 0.9982, 2.3112"})
  void unknownCurrent(int minutes, double drift, double radius) {
    Circle circle = circle(SearchObject.LIFE_RAFT, null, minutes);
    assertThat(circle.driftNm()).isCloseTo(drift, within(0.0001));
    assertThat(circle.radiusNm()).isCloseTo(radius, within(0.0001));
  }

  @Test
  @DisplayName("The wind pushes away from where it comes from, the current takes along")
  void directions() {
    Drift raft = RULES.drift(SearchObject.LIFE_RAFT, WIND, CURRENT);
    assertThat(raft.towardsDegrees()).isCloseTo(53.59, within(0.01));
    assertThat(raft.knots()).isCloseTo(0.8424, within(0.0001));
    Drift person = RULES.drift(SearchObject.PERSON_IN_WATER, WIND, CURRENT);
    assertThat(person.towardsDegrees()).isCloseTo(21.01, within(0.01));
    assertThat(person.knots()).isCloseTo(0.5356, within(0.0001));
    // Without wind and without a current it stays. Who does not know the current cannot say that.
    Wind calm = new Wind(0, 0);
    assertThat(RULES.drift(SearchObject.LIFE_RAFT, calm, new Current(0, 0)).errorKnots()).isZero();
    assertThat(RULES.drift(SearchObject.LIFE_RAFT, calm, null).errorKnots()).isEqualTo(1);
  }

  @Test
  @DisplayName("At the time of the last position the circle is there, and it never shrinks")
  void grows() {
    assertThat(circle(SearchObject.LIFE_RAFT, null, 0).centre()).isEqualTo(last().position());
    assertThat(circle(SearchObject.LIFE_RAFT, null, -5))
        .usingRecursiveComparison()
        .ignoringFields("at")
        .isEqualTo(circle(SearchObject.LIFE_RAFT, null, 0));
    double before = 0;
    for (int minutes = 0; minutes <= 600; minutes++) {
      double radius = circle(SearchObject.LIFE_RAFT, null, minutes).radiusNm();
      assertThat(radius).isGreaterThan(before);
      before = radius;
    }
  }

  @Test
  void refusesNonsense() {
    assertThatThrownBy(() -> new Wind(361, 10)).hasMessageContaining("wind direction");
    assertThatThrownBy(() -> new Wind(10, Double.NaN)).hasMessageContaining("wind speed");
    assertThatThrownBy(() -> new Current(-1, 1)).hasMessageContaining("current");
    assertThatThrownBy(() -> new Current(1, 11)).hasMessageContaining("current");
    assertThatThrownBy(() -> new SearchConditions.Position(last().position(), LAST, -1))
        .hasMessageContaining("position error");
    assertThatThrownBy(
            () ->
                new SearchRules(
                    Map.of(SearchObject.LIFE_RAFT, new Leeway(1, 1)), 2, 46, 1, 30, 0.1, 1.1))
        .hasMessageContaining("leeway");
  }

  private static Circle circle(SearchObject object, Current current, int minutes) {
    return RULES.circle(
        last(), RULES.drift(object, WIND, current), LAST.plusSeconds(minutes * 60L));
  }

  private static LastPosition last() {
    return new LastPosition(
        LastPosition.Source.TRACK, Wgs84Position.of(56, 7), LAST, null, 140.0, 1.5);
  }
}
