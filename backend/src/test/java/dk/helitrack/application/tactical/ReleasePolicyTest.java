package dk.helitrack.application.tactical;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dk.helitrack.application.traffic.TrackQueryService.TrackSnapshot;
import dk.helitrack.domain.airpicture.FlightPhase;
import dk.helitrack.domain.airpicture.FusedEstimate;
import dk.helitrack.domain.airpicture.Identity;
import dk.helitrack.domain.airpicture.SystemTrack;
import dk.helitrack.domain.airpicture.TrackIdentity;
import dk.helitrack.domain.classification.AircraftClass;
import dk.helitrack.domain.classification.ClassificationConfidence;
import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.model.TrackFreshness;
import dk.helitrack.domain.release.ReleaseLabel;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ReleasePolicyTest {

  private static final Instant NOW = Instant.parse("2027-01-01T10:00:00Z");

  @Test
  @DisplayName("HT-RAP-03: of all combinations, only those that the rule allows are released")
  void onlyAllowedCombinationsAreReleased() {
    ReleasePolicy policy =
        new ReleasePolicy(
            DataProvenance.LIVE,
            Set.of(Identity.FRIEND, Identity.NEUTRAL),
            Set.of(Icao24.of("458802")));
    List<TrackSnapshot> all = new ArrayList<>();
    List<Integer> expected = new ArrayList<>();
    int number = 0;
    for (DataProvenance provenance : DataProvenance.values()) {
      for (Identity identity : Identity.values()) {
        for (String address : List.of("458801", "458802")) {
          for (TrackFreshness freshness : TrackFreshness.values()) {
            for (boolean assessed : new boolean[] {true, false}) {
              for (boolean tracked : new boolean[] {true, false}) {
                number++;
                all.add(
                    track(number, provenance, identity, address, freshness, assessed, tracked, 1));
                if (provenance == DataProvenance.LIVE
                    && (identity == Identity.FRIEND || identity == Identity.NEUTRAL)
                    && address.equals("458801")
                    && freshness == TrackFreshness.FRESH
                    && assessed
                    && tracked) {
                  expected.add(number);
                }
              }
            }
          }
        }
      }
    }

    assertThat(expected).hasSize(2);
    assertThat(policy.release(all))
        .extracting(ReleasedTrack::systemTrackNumber)
        .containsExactlyElementsOf(expected);
  }

  @Test
  @DisplayName("HT-RAP-03: without a rule, nothing is released")
  void nothingIsReleasedByDefault() {
    for (Identity identity : Identity.values()) {
      assertThat(
              new ReleasePolicy(DataProvenance.LIVE, Set.of(), Set.of())
                  .release(List.of(live(1, identity, 1))))
          .isEmpty();
    }
  }

  @Test
  void anAircraftSeenByTwoSensorsIsReleasedOnce() {
    ReleasePolicy policy =
        new ReleasePolicy(DataProvenance.LIVE, Set.of(Identity.NEUTRAL), Set.of());
    List<ReleasedTrack> released =
        policy.release(
            List.of(
                live(7, Identity.NEUTRAL, 20),
                live(7, Identity.NEUTRAL, 2),
                live(3, Identity.NEUTRAL, 5)));
    assertThat(released).extracting(ReleasedTrack::systemTrackNumber).containsExactly(3, 7);
    assertThat(released.get(1).callsign()).isEqualTo("AGE2");
  }

  @Test
  @DisplayName("Design Rule 6: replay can never be released")
  void replayIsRefused() {
    assertThatThrownBy(
            () -> new ReleasePolicy(DataProvenance.REPLAY, Set.of(Identity.NEUTRAL), Set.of()))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  @DisplayName("3.6.3, HT-RAP-03: a restricted track is never released, whatever else allows it")
  void restrictedIsRefused() {
    ReleasePolicy policy =
        new ReleasePolicy(DataProvenance.LIVE, Set.of(Identity.values()), Set.of());
    TrackSnapshot open = live(1, Identity.FRIEND, 1);
    TrackSnapshot restricted =
        track(
            2,
            DataProvenance.LIVE,
            Identity.FRIEND,
            "458806",
            TrackFreshness.FRESH,
            true,
            true,
            1,
            ReleaseLabel.RESTRICTED);
    assertThat(policy.release(List.of(open, restricted)))
        .extracting(ReleasedTrack::systemTrackNumber)
        .containsExactly(1);
  }

  private static TrackSnapshot live(int number, Identity identity, long age) {
    return track(
        number, DataProvenance.LIVE, identity, "458801", TrackFreshness.FRESH, true, true, age);
  }

  private static TrackSnapshot track(
      int number,
      DataProvenance provenance,
      Identity identity,
      String address,
      TrackFreshness freshness,
      boolean assessed,
      boolean tracked,
      long age) {
    return track(
        number, provenance, identity, address, freshness, assessed, tracked, age, ReleaseLabel.OPEN);
  }

  private static TrackSnapshot track(
      int number,
      DataProvenance provenance,
      Identity identity,
      String address,
      TrackFreshness freshness,
      boolean assessed,
      boolean tracked,
      long age,
      ReleaseLabel label) {
    FusedEstimate estimate =
        new FusedEstimate(55, 12, 50, 90, 0, 20, 2, 0, Map.of(FlightPhase.values()[0], 1.0), NOW);
    return new TrackSnapshot(
        number,
        address,
        "AGE" + age,
        null,
        false,
        AircraftClass.HELICOPTER,
        ClassificationConfidence.HIGH,
        "sensor",
        provenance,
        55,
        12,
        null,
        null,
        null,
        null,
        false,
        NOW,
        NOW,
        age,
        freshness,
        tracked
            ? new SystemTrack(number, Optional.of(Icao24.of(address)), Set.of(), estimate, false)
            : null,
        new TrackIdentity(
            identity, TrackIdentity.SetBy.RULE, "test", null, assessed ? NOW : null),
        label);
  }
}
