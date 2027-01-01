package dk.helitrack.adapter.in.simulator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import dk.helitrack.domain.model.Wgs84Position;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Verifies Sub-Task 1.4.1 (Flight kinematics): fixed-step propagation, rate-one turn radius at 120
 * kt (0.64 NM within 1%), speed/climb/descent/turn-rate envelope limits, wind drift separation of
 * heading vs true track, earth-fixed hover station-keeping, and deterministic repeatability.
 */
class HelicopterKinematicsTest {

  private static final Logger log = LoggerFactory.getLogger(HelicopterKinematicsTest.class);

  private static final Wgs84Position ESBJERG = Wgs84Position.of(55.5259, 8.5534);
  private static final Wgs84Position HORNS_REV_TURBINE = Wgs84Position.of(55.4850, 7.9050);

  private final HelicopterKinematicsEngine engine = new HelicopterKinematicsEngine();

  @Test
  void rateOneTurnAt120KnotsProducesRadiusOf0Point64NauticalMilesWithinOnePercent() {
    // Contract: "A rate-one turn (3 deg/s) at 120 kt gives a radius of 0.64 NM, within 1%."
    Instant start = Instant.parse("2026-12-29T08:00:00Z");
    HelicopterKinematicState state =
        HelicopterKinematicState.initial(start, ESBJERG, 1_500.0, 0.0, 120.0, false);
    FlightCommand rateOneRightTurn = FlightCommand.constantRateTurn(120.0, 3.0, 1_500.0);
    Duration step = Duration.ofMillis(500); // 0.5 s fixed step -> 240 steps for a 120 s 360° circle

    List<Wgs84Position> orbit = new ArrayList<>(241);
    orbit.add(state.position());

    Wgs84Position oppositePoint = null;
    for (int i = 1; i <= 240; i++) {
      state =
          engine.step(
              state, HelicopterPerformanceProfile.AW139_OFFSHORE, rateOneRightTurn, WindVector.CALM, step);
      orbit.add(state.position());
      if (i == 120) {
        // After 60 seconds at 3 deg/s, heading is 180 deg (diametrically opposite start).
        assertThat(state.headingDegrees()).isCloseTo(180.0, within(1e-6));
        oppositePoint = state.position();
      }
    }

    // 1. Diameter across the 180-degree opposite point yields exact radius R = D / 2.
    assertThat(oppositePoint).isNotNull();
    double diameterNm = Wgs84Geodesy.distanceNauticalMiles(ESBJERG, oppositePoint);
    double measuredRadiusNm = diameterNm / 2.0;

    // 2. Circle closure error after full 120-second 360-degree turn.
    double closureErrorMetres = Wgs84Geodesy.distanceMetres(ESBJERG, state.position());
    double relativeErrorVs064 = Math.abs(measuredRadiusNm - 0.64) / 0.64;

    log.info(
        "1.4.1 Rate-one turn at 120 kt -> measured radius={} NM (relative error vs 0.64 NM: {}%, closure error={} m)",
        String.format("%.5f", measuredRadiusNm),
        String.format("%.3f", relativeErrorVs064 * 100.0),
        String.format("%.3f", closureErrorMetres));

    assertThat(measuredRadiusNm).isCloseTo(0.64, within(0.64 * 0.01));
    assertThat(relativeErrorVs064).isLessThan(0.01);
    assertThat(closureErrorMetres).isLessThan(1.0);
    assertThat(state.headingDegrees()).isCloseTo(0.0, within(1e-6));
    assertThat(state.altitudeMsl().inFeet()).isCloseTo(1_500.0, within(1e-6));
  }

  @Test
  void enforcesAirspeedClimbDescentAndTurnRatePerformanceLimits() {
    HelicopterPerformanceProfile profile = HelicopterPerformanceProfile.R44_TRAINING;
    Instant start = Instant.parse("2026-12-29T09:00:00Z");
    HelicopterKinematicState state =
        HelicopterKinematicState.initial(start, ESBJERG, 500.0, 0.0, 60.0, false);

    // Command extreme speed (250 kt > 110 max), extreme climb (20,000 ft > 10,000 ceiling), extreme turn (15 deg/s > 3 max).
    FlightCommand extremeClimb = new FlightCommand(250.0, null, 15.0, 20_000.0, false, null);
    Duration step = Duration.ofSeconds(1);

    for (int s = 0; s < 700; s++) {
      HelicopterKinematicState next = engine.step(state, profile, extremeClimb, WindVector.CALM, step);

      assertThat(next.trueAirspeedKnots()).isLessThanOrEqualTo(profile.maxAirspeedKnots() + 1e-6);
      assertThat(next.trueAirspeedKnots() - state.trueAirspeedKnots())
          .isLessThanOrEqualTo(profile.maxAccelerationKnotsPerSec() + 1e-6);
      assertThat(next.verticalSpeedFpm()).isLessThanOrEqualTo(profile.maxClimbRateFpm() + 1e-6);
      assertThat(next.turnRateDegPerSec()).isLessThanOrEqualTo(profile.maxTurnRateDegPerSec() + 1e-6);
      assertThat(next.altitudeMsl().inFeet()).isLessThanOrEqualTo(profile.serviceCeilingFeet() + 1e-6);

      state = next;
    }

    assertThat(state.trueAirspeedKnots()).isCloseTo(profile.maxAirspeedKnots(), within(1e-6));
    assertThat(state.altitudeMsl().inFeet()).isCloseTo(profile.serviceCeilingFeet(), within(0.1));

    // Now command rapid descent to -500 ft (below ground floor 0 ft) and verify descent rate limit.
    FlightCommand rapidDescent = FlightCommand.cruise(80.0, 90.0, -500.0);
    for (int s = 0; s < 700; s++) {
      state = engine.step(state, profile, rapidDescent, WindVector.CALM, step);
      assertThat(state.verticalSpeedFpm()).isGreaterThanOrEqualTo(-profile.maxDescentRateFpm() - 1e-6);
      assertThat(state.altitudeMsl().inFeet()).isGreaterThanOrEqualTo(profile.minAltitudeFeet() - 1e-6);
    }

    assertThat(state.altitudeMsl().inFeet()).isCloseTo(0.0, within(0.1));
  }

  @Test
  void westerlyWindProducesEastwardDriftAndSeparatesHeadingFromTrueTrack() {
    Instant start = Instant.parse("2026-12-29T10:00:00Z");
    HelicopterKinematicState state =
        HelicopterKinematicState.initial(start, ESBJERG, 1_500.0, 0.0, 100.0, false);

    // 20 kt wind FROM 270 deg (westerly) pushes a northbound 100 kt helicopter eastward!
    WindVector westerlyWind = WindVector.from(270.0, 20.0);
    FlightCommand flyNorth = FlightCommand.cruise(100.0, 0.0, 1_500.0);

    // Fly for 10 minutes (600 s) at 1-second fixed steps.
    for (int s = 0; s < 600; s++) {
      state =
          engine.step(
              state, HelicopterPerformanceProfile.AW139_OFFSHORE, flyNorth, westerlyWind, Duration.ofSeconds(1));
    }

    // Expected: ground speed = sqrt(100^2 + 20^2) = 101.98 kt; true track = atan2(20, 100) = 11.31 deg.
    double expectedGsKnots = Math.hypot(100.0, 20.0);
    double expectedTrackDeg = Math.toDegrees(Math.atan2(20.0, 100.0));

    assertThat(state.headingDegrees()).isCloseTo(0.0, within(1e-6));
    assertThat(state.groundSpeed().inKnots()).isCloseTo(expectedGsKnots, within(0.05));
    assertThat(state.trueTrack().inDegrees()).isCloseTo(expectedTrackDeg, within(0.05));

    // After 10 minutes at 101.98 kt -> total ground distance ~ 16.997 NM, drifted east of Esbjerg.
    double distanceNm = Wgs84Geodesy.distanceNauticalMiles(ESBJERG, state.position());
    assertThat(distanceNm).isCloseTo(expectedGsKnots * (10.0 / 60.0), within(0.02));
    assertThat(state.position().longitudeDegrees()).isGreaterThan(ESBJERG.longitudeDegrees());
  }

  @Test
  void hoverHoldDeceleratesToZeroGroundSpeedAndHoldsStationInCrosswindDuringHoist() {
    Instant start = Instant.parse("2026-12-29T11:00:00Z");
    HelicopterKinematicState state =
        HelicopterKinematicState.initial(start, HORNS_REV_TURBINE, 500.0, 270.0, 30.0, false);

    // Strong 25 kt westerly wind at Horns Rev wind farm.
    WindVector offshoreWind = WindVector.from(270.0, 25.0);
    FlightCommand hoverAtTurbine = FlightCommand.hover(150.0, 270.0);

    // Decelerate into hover (30 kt at 4.5 kt/s takes ~7 s).
    for (int s = 0; s < 15; s++) {
      state =
          engine.step(
              state, HelicopterPerformanceProfile.H145_HOIST, hoverAtTurbine, offshoreWind, Duration.ofSeconds(1));
    }

    assertThat(state.hovering()).isTrue();
    assertThat(state.groundSpeed().inKnots()).isZero();
    assertThat(state.trueTrack()).isNull();
    // Holding earth-fixed station in 25 kt wind requires 25 kt airspeed into wind.
    assertThat(state.trueAirspeedKnots()).isCloseTo(25.0, within(1e-6));

    // Record locked hover position and stay in hover while descending to 150 ft hoist altitude for 60 s.
    Wgs84Position hoverAnchor = state.position();
    for (int s = 0; s < 60; s++) {
      state =
          engine.step(
              state, HelicopterPerformanceProfile.H145_HOIST, hoverAtTurbine, offshoreWind, Duration.ofSeconds(1));
    }

    assertThat(Wgs84Geodesy.distanceMetres(hoverAnchor, state.position())).isZero();
    assertThat(state.altitudeMsl().inFeet()).isCloseTo(150.0, within(0.1));
    assertThat(state.hovering()).isTrue();
  }

  @Test
  void fixedStepKinematicsIsStrictlyDeterministic() {
    Instant start = Instant.parse("2026-12-29T12:00:00Z");
    HelicopterKinematicState initial =
        HelicopterKinematicState.initial(start, ESBJERG, 1_000.0, 45.0, 100.0, false);
    FlightCommand command = FlightCommand.cruise(130.0, 270.0, 2_500.0);
    WindVector wind = WindVector.from(240.0, 18.0);
    Duration step = Duration.ofMillis(500);

    HelicopterKinematicState runA = initial;
    HelicopterKinematicState runB = initial;
    for (int i = 0; i < 120; i++) {
      runA = engine.step(runA, HelicopterPerformanceProfile.AW139_OFFSHORE, command, wind, step);
      runB = engine.step(runB, HelicopterPerformanceProfile.AW139_OFFSHORE, command, wind, step);
    }

    assertThat(runA).isEqualTo(runB);
  }
}
