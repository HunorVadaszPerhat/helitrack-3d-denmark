package dk.helitrack.domain.obstacle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dk.helitrack.application.obstacle.HoistExceptionRegistry;
import dk.helitrack.application.obstacle.ObstacleClearanceService;
import dk.helitrack.application.obstacle.ObstacleRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Verification tests for Sub-Task 2.6.4 (Hoist exceptions, Scenario S2 — Hoist at Horns Rev, and
 * {@code HT-OBS-03}: an approved exception ends by itself and never covers a second aircraft or
 * obstacle).
 */
class HoistExceptionTest {

  private static final String SOURCE = "Danish Energy Agency (Energistyrelsen)";
  private static final LocalDate DATE = LocalDate.of(2026, 5, 15);

  private static final WindTurbine HORNS_REV_T1 = buildTurbine("570715000000001001", 426_520, 6_150_120);
  private static final WindTurbine HORNS_REV_T2 = buildTurbine("570715000000001002", 427_080, 6_150_120);

  @Test
  @Tag("HT-OBS-03")
  @DisplayName(
      "HT-OBS-03 / Scenario S2: hoist exception mutes ONLY target turbine for ONE aircraft and auto-expires")
  void hoistAtHornsRevMutesTargetOnlyAndExpiresAutomatically() {
    HoistExceptionRegistry registry = new HoistExceptionRegistry();
    ObstacleClearanceService clearanceService =
        new ObstacleClearanceService(inMemoryRepo(List.of(HORNS_REV_T1, HORNS_REV_T2)), registry);
    clearanceService.refreshIndex();

    Instant start = Instant.parse("2026-12-30T10:00:00Z");
    Instant end = Instant.parse("2026-12-30T10:30:00Z");
    HoistException exception =
        registry.approve(
            "458101",
            HORNS_REV_T1.gsrnId(),
            start,
            end,
            "esbjerg-follower-1",
            "Lowering two technicians onto Horns Rev 1 T1");

    // Position between T1 (E=426520) and T2 (E=427080) at E=426700, N=6150120, alt=110 m MSL:
    // - 180 m from T1 center (140 m outside 40 m rotor -> < 500 m margin)
    // - 380 m from T2 center (340 m outside 40 m rotor -> < 500 m margin)
    // - 110 m MSL is below both 119.5 m MSL tip heights -> vertical clearance -9.5 m (< 150 m margin)
    Utm32Projection.Wgs84Point hoverPt = Utm32Projection.utm32ToWgs84(426_700, 6_150_120);
    ClearanceMargins margins = ClearanceMargins.defaultOffshore();
    Instant duringHoist = Instant.parse("2026-12-30T10:12:00Z");

    // 1. Approved aircraft (458101) during hoist window:
    //    - Target T1 is SILENT (mutedByHoistException = true, alertActive = false)
    //    - Neighbour T2 STILL ALERTS (mutedByHoistException = false, alertActive = true)
    List<AircraftObstacleClearance> approvedResults =
        clearanceService.evaluateTrackForAircraft(
            "458101", hoverPt.latitudeDegrees(), hoverPt.longitudeDegrees(), 110.0, duringHoist, margins);

    AircraftObstacleClearance t1 = findByGsrn(approvedResults, HORNS_REV_T1.gsrnId());
    AircraftObstacleClearance t2 = findByGsrn(approvedResults, HORNS_REV_T2.gsrnId());

    assertThat(t1.clearance().breached()).isTrue();
    assertThat(t1.mutedByHoistException()).isTrue();
    assertThat(t1.alertActive()).isFalse();
    assertThat(t1.hoistExceptionId()).isEqualTo(exception.id());

    assertThat(t2.clearance().breached()).isTrue();
    assertThat(t2.mutedByHoistException()).isFalse();
    assertThat(t2.alertActive()).isTrue();
    assertThat(t2.hoistExceptionId()).isNull();

    // 2. Second aircraft (458202) at the exact same target turbine T1 during the same window:
    //    Exception NEVER covers a second aircraft -> BOTH T1 and T2 alert!
    List<AircraftObstacleClearance> otherAircraftResults =
        clearanceService.evaluateTrackForAircraft(
            "458202", hoverPt.latitudeDegrees(), hoverPt.longitudeDegrees(), 110.0, duringHoist, margins);
    AircraftObstacleClearance otherAtT1 = findByGsrn(otherAircraftResults, HORNS_REV_T1.gsrnId());
    assertThat(otherAtT1.mutedByHoistException()).isFalse();
    assertThat(otherAtT1.alertActive()).isTrue();

    // 3. Automatic expiry at 10:30:00Z (half-open window):
    //    Approved aircraft 458101 at T1 now alerts again without manual revocation.
    List<AircraftObstacleClearance> afterExpiryResults =
        clearanceService.evaluateTrackForAircraft(
            "458101", hoverPt.latitudeDegrees(), hoverPt.longitudeDegrees(), 110.0, end, margins);
    AircraftObstacleClearance expiredAtT1 = findByGsrn(afterExpiryResults, HORNS_REV_T1.gsrnId());
    assertThat(expiredAtT1.mutedByHoistException()).isFalse();
    assertThat(expiredAtT1.alertActive()).isTrue();
  }

  @Test
  @Tag("HT-OBS-03")
  @DisplayName("HT-OBS-03: refuses wildcards, multi-target lists, and unbounded durations")
  void refusesWildcardsAndUnboundedDurations() {
    Instant start = Instant.parse("2026-12-30T10:00:00Z");
    Instant thirtyMinLater = Instant.parse("2026-12-30T10:30:00Z");
    Instant threeHoursLater = Instant.parse("2026-12-30T13:00:00Z");

    assertThatThrownBy(
            () ->
                new HoistException(
                    "H1", "*", HORNS_REV_T1.gsrnId(), start, thirtyMinLater, "ops", "wildcard"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () ->
                new HoistException(
                    "H2", "458101,458202", HORNS_REV_T1.gsrnId(), start, thirtyMinLater, "ops", "list"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () ->
                new HoistException(
                    "H3", "458101", "*", start, thirtyMinLater, "ops", "all turbines"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () ->
                new HoistException(
                    "H4", "458101", HORNS_REV_T1.gsrnId(), start, threeHoursLater, "ops", "too long"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("exceeds maximum");
  }

  private static WindTurbine buildTurbine(String gsrn, double easting, double northing) {
    Utm32Projection.Wgs84Point wgs = Utm32Projection.utm32ToWgs84(easting, northing);
    return new WindTurbine(
        gsrn,
        "Horns Rev 1",
        true,
        wgs.latitudeDegrees(),
        wgs.longitudeDegrees(),
        easting,
        northing,
        70.0,
        80.0,
        9.5,
        SOURCE,
        DATE);
  }

  private static AircraftObstacleClearance findByGsrn(
      List<AircraftObstacleClearance> list, String gsrn) {
    return list.stream()
        .filter(r -> r.clearance().obstacle().turbine().gsrnId().equals(gsrn))
        .findFirst()
        .orElseThrow();
  }

  private static ObstacleRepository inMemoryRepo(List<WindTurbine> turbines) {
    return new ObstacleRepository() {
      @Override
      public int saveAll(List<WindTurbine> items) {
        return items.size();
      }

      @Override
      public List<WindTurbine> findAllOffshore() {
        return turbines;
      }

      @Override
      public Optional<WindTurbine> findByGsrnId(String gsrnId) {
        return turbines.stream().filter(t -> t.gsrnId().equals(gsrnId)).findFirst();
      }

      @Override
      public int count() {
        return turbines.size();
      }
    };
  }
}
