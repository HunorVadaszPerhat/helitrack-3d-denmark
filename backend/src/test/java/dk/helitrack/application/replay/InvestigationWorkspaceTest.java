package dk.helitrack.application.replay;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import dk.helitrack.domain.replay.DistanceMeasurement;
import dk.helitrack.domain.replay.InvestigationBookmark;
import dk.helitrack.domain.replay.InvestigationCase;
import dk.helitrack.domain.replay.InvestigationNote;
import dk.helitrack.domain.replay.ReplayMode;
import dk.helitrack.domain.replay.TelemetrySample;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Verification tests for Sub-Task 3.1.4 (Investigation workspace: bookmarks, notes, distance tool,
 * altitude and speed over time, and lossless case save/reopen).
 *
 * <p>Done when: A case reopens exactly as it was saved.
 */
class InvestigationWorkspaceTest {

  private static final Instant T0 = Instant.parse("2026-12-29T09:00:00Z");

  @Test
  @DisplayName("3.1.4: WGS-84 distance tool measures Roskilde (EKRK) to Kastrup (EKCH) accurately")
  void distanceToolMeasuresRoskildeToKastrup() {
    InvestigationWorkspaceService service =
        new InvestigationWorkspaceService(new InMemoryCaseRepository());

    // EKRK (55.5856 N, 12.1314 E, 1450 ft) -> EKCH (55.6180 N, 12.6508 E, 1150 ft)
    DistanceMeasurement m =
        service.measureDistance(
            "dist-1",
            T0.plusSeconds(120),
            "EKRK to EKCH CTR boundary",
            55.5856,
            12.1314,
            1450.0,
            55.6180,
            12.6508,
            1150.0);

    // ~17.75 NM (matches roadmap Scenario S3 ~18 NM) and roughly East (083 deg)
    assertThat(m.horizontalNm()).isCloseTo(17.75, within(0.25));
    assertThat(m.horizontalMetres()).isCloseTo(m.horizontalNm() * 1852.0, within(0.01));
    assertThat(m.verticalFeet()).isEqualTo(300.0);
    assertThat(m.initialBearingDeg()).isCloseTo(83.5, within(1.5));
  }

  @Test
  @DisplayName("3.1.4 Done-when: a saved investigation case reopens with every field identical")
  void savedCaseReopensExactlyAsSaved() {
    InMemoryCaseRepository repo = new InMemoryCaseRepository();
    InvestigationWorkspaceService service = new InvestigationWorkspaceService(repo);

    DistanceMeasurement dist =
        service.measureDistance(
            "m-1",
            T0.plusSeconds(120),
            "Distance to EKCH CTR",
            55.6050,
            12.4800,
            1250.0,
            55.6180,
            12.6508,
            1150.0);

    InvestigationCase original =
        new InvestigationCase(
            "CASE-2026-001",
            "S6: Entry at Kastrup (990 hPa QNH day)",
            "rpl-s6-kastrup",
            T0,
            T0.plus(Duration.ofMinutes(30)),
            T0.plusSeconds(180),
            2.0,
            ReplayMode.AS_RECOMPUTED,
            "458101",
            List.of(
                new InvestigationBookmark(
                    "bm-1", T0.plusSeconds(120), "Approaching EKCH CTR", "458101", "ALERT"),
                new InvestigationBookmark(
                    "bm-2", T0.plusSeconds(180), "CTR penetration", "458101", "INCIDENT")),
            List.of(
                new InvestigationNote(
                    "note-1",
                    T0.plusSeconds(185),
                    "investigator-dk",
                    "QNH 990 hPa shifted barometric altitude 630 ft below standard 1013.25 hPa.",
                    "bm-2")),
            List.of(dist),
            Map.of(
                "458101",
                List.of(
                    new TelemetrySample(T0, 1450.0, 118.0),
                    new TelemetrySample(T0.plusSeconds(60), 1300.0, 115.0),
                    new TelemetrySample(T0.plusSeconds(120), 1250.0, 112.0),
                    new TelemetrySample(T0.plusSeconds(180), 1150.0, 108.0))),
            T0.plus(Duration.ofHours(1)));

    service.saveCase(original);

    // Reopen through a fresh service instance backed by the same store
    InvestigationWorkspaceService reopenedService = new InvestigationWorkspaceService(repo);
    InvestigationCase reopened = reopenedService.reopenCase("CASE-2026-001");

    assertThat(reopened).isEqualTo(original);
    assertThat(reopened.bookmarks()).containsExactlyElementsOf(original.bookmarks());
    assertThat(reopened.notes()).containsExactlyElementsOf(original.notes());
    assertThat(reopened.measurements()).containsExactlyElementsOf(original.measurements());
    assertThat(reopened.telemetryBySubject().get("458101"))
        .containsExactlyElementsOf(original.telemetryBySubject().get("458101"));
    assertThat(reopened.savedClockTime()).isEqualTo(T0.plusSeconds(180));
    assertThat(reopened.savedPlaybackSpeed()).isEqualTo(2.0);
    assertThat(reopened.replayMode()).isEqualTo(ReplayMode.AS_RECOMPUTED);

    assertThatThrownBy(() -> reopenedService.reopenCase("CASE-UNKNOWN"))
        .isInstanceOf(NoSuchElementException.class);
  }

  private static final class InMemoryCaseRepository implements InvestigationCaseRepository {
    private final Map<String, InvestigationCase> store = new ConcurrentHashMap<>();

    @Override
    public InvestigationCase save(InvestigationCase investigationCase) {
      store.put(investigationCase.caseId(), investigationCase);
      return investigationCase;
    }

    @Override
    public Optional<InvestigationCase> findById(String caseId) {
      return Optional.ofNullable(store.get(caseId));
    }

    @Override
    public List<InvestigationCase> findAll() {
      return List.copyOf(store.values());
    }
  }
}
