package dk.helitrack.domain.airspace;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dk.helitrack.adapter.out.airspace.AirspaceDatasetLoader;
import dk.helitrack.domain.release.ReleaseLabel;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Verifies Sub-Task 2.5.1 ("Polygon, lower and upper limit, a datum for each limit, class, activity
 * times and validity dates. Done when: Control, terminal, restricted, danger, military and
 * helicopter zones load. A limit without a datum is refused.").
 */
class AirspaceModelTest {

  private final AirspaceDatasetLoader loader = new AirspaceDatasetLoader();

  @Test
  void loadsAllSixZoneTypesWithExplicitDatumsSchedulesAndValidity() {
    List<AirspaceVolume> volumes = loader.loadDefaultSyntheticDataset();
    assertThat(volumes).hasSize(6);

    Set<AirspaceType> loadedTypes =
        volumes.stream().map(AirspaceVolume::type).collect(Collectors.toSet());
    assertThat(loadedTypes)
        .containsExactlyInAnyOrder(
            AirspaceType.CTR,
            AirspaceType.TMA,
            AirspaceType.RESTRICTED,
            AirspaceType.DANGER,
            AirspaceType.MILITARY,
            AirspaceType.HELICOPTER_ZONE);

    // Every volume is clearly marked synthetic (invented public geometry), valid on 2026-12-30,
    // and produces valid PostGIS WKT.
    assertThat(volumes)
        .allSatisfy(
            v -> {
              assertThat(v.synthetic()).isTrue();
              assertThat(v.lowerLimit().datum()).isNotNull();
              assertThat(v.upperLimit().datum()).isNotNull();
              assertThat(v.validity().isValidOn(LocalDate.of(2026, 12, 30))).isTrue();
              assertThat(v.boundary().toWkt()).startsWith("POLYGON((").endsWith("))");
            });

    // Scheduled weekday restricted zone is active Wed 10:00 UTC and inactive Sun 10:00 UTC.
    AirspaceVolume restricted =
        volumes.stream()
            .filter(v -> v.type() == AirspaceType.RESTRICTED)
            .findFirst()
            .orElseThrow();
    assertThat(restricted.activity().isActiveAt(Instant.parse("2026-12-30T10:00:00Z"))).isTrue();
    assertThat(restricted.activity().isActiveAt(Instant.parse("2026-12-27T10:00:00Z"))).isFalse();
    assertThat(restricted.activity().isActiveAt(Instant.parse("2026-12-30T19:00:00Z"))).isFalse();
  }

  @Test
  void refusesAnyVerticalLimitWithoutDatum() {
    // Domain constructor refuses null datum.
    assertThatThrownBy(() -> new VerticalLimit(1500.0, null))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("datum");

    // JSON loader refuses volume whose upperLimit omits datum.
    String missingDatumJson =
        """
        {
          "airacCycle": "2026-13",
          "effectiveFrom": "2026-12-24",
          "volumes": [
            {
              "designator": "EK-BAD-01",
              "name": "Invalid Zone Missing Datum",
              "type": "CTR",
              "airspaceClass": "D",
              "lowerLimit": { "value": 0, "datum": "SFC" },
              "upperLimit": { "value": 1500 },
              "activity": { "alwaysActive": true, "notes": "H24" },
              "polygon": [
                [55.5, 12.4], [55.5, 12.8], [55.7, 12.8], [55.7, 12.4], [55.5, 12.4]
              ]
            }
          ]
        }
        """;

    assertThatThrownBy(() -> loader.parseString(missingDatumJson))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("datum");
  }

  @Test
  @DisplayName("3.6.3: a dataset that does not say who may see it is refused")
  void refusesVolumeWithoutLabel() {
    String dataset =
        """
        {"airacCycle": "2026-13", "effectiveFrom": "2026-12-24", "synthetic": true, %s "volumes": [
          {"designator": "EKX-TEST", "name": "Invented", "type": "RESTRICTED",
           "airspaceClass": "UNCLASSIFIED", %s
           "lowerLimit": {"value": 0, "datum": "SFC"}, "upperLimit": {"value": 1500, "datum": "AMSL"},
           "activity": {"alwaysActive": true, "notes": "H24"},
           "polygon": [[55.5, 12.4], [55.5, 12.8], [55.7, 12.8], [55.7, 12.4], [55.5, 12.4]]}]}
        """;
    String open = "\"label\": \"OPEN\",";
    String restricted = "\"label\": \"RESTRICTED\",";
    assertThatThrownBy(() -> loader.parseString(dataset.formatted("", "")))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("EKX-TEST.label is missing. Expected one of [OPEN, RESTRICTED]");
    assertThatThrownBy(() -> loader.parseString(dataset.formatted(open, "\"label\": \"x\",")))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("EKX-TEST.label is invalid: 'x'");
    assertThat(loader.parseString(dataset.formatted("", open)))
        .extracting(AirspaceVolume::label)
        .containsExactly(ReleaseLabel.OPEN);
    // The more exact one counts.
    assertThat(loader.parseString(dataset.formatted(open, restricted)))
        .extracting(AirspaceVolume::label)
        .containsExactly(ReleaseLabel.RESTRICTED);
  }
}
