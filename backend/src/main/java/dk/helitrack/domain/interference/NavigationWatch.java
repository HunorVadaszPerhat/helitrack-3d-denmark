package dk.helitrack.domain.interference;

import dk.helitrack.domain.model.PositionReport;
import dk.helitrack.domain.model.ReportQuality;
import dk.helitrack.domain.model.Wgs84Position;
import dk.helitrack.domain.prediction.Wgs84Ellipsoid;
import java.time.Duration;
import java.time.Instant;

/**
 * Watches the satellite navigation of one aircraft, as one sensor receives it (Sub-Task 3.3.4).
 *
 * <p>A single odd report means little: a banking aircraft hides satellites for a moment, and a
 * damaged frame can decode to a wrong place. So both signs have to last before they count.
 */
final class NavigationWatch {

  enum Sign {
    NONE,
    INTEGRITY_DROP,
    POSITION_JUMP
  }

  private static final int MIN_REPORTS = 3;
  private static final Duration MIN_JUMP = Duration.ofSeconds(5);
  private static final Duration MIN_INTEGRITY_DROP = Duration.ofSeconds(10);

  /** After this long at the new place we believe it, whatever happened. */
  private static final Duration MAX_JUMP = Duration.ofMinutes(10);

  /** The aircraft guarantees its position to within about 0.6 NM. */
  private static final int GOOD_NIC = 6;

  /** 95% of positions are within 0.1 NM. */
  private static final int GOOD_NACP = 7;

  /** How far a position may be off without being impossible: 1 NM. */
  private static final double TOLERANCE_METRES = 1_852;

  /** Allows for speeding up between two reports. */
  private static final double SPEED_MARGIN = 1.5;

  /** A hovering helicopter may be on its way again before the next report. */
  private static final double MIN_SPEED_MPS = 50;

  /** Assumed when an aircraft does not report its speed: a fast airliner. */
  private static final double UNKNOWN_SPEED_MPS = 300;

  private record Fix(Instant time, Wgs84Position position, double speed) {

    static Fix of(PositionReport report) {
      return new Fix(
          report.timeOfApplicability(),
          report.position(),
          report.groundSpeed() == null
              ? UNKNOWN_SPEED_MPS
              : Math.max(MIN_SPEED_MPS, report.groundSpeed().inMetresPerSecond()));
    }

    /** Could an aircraft have flown from here to there in the time between? */
    boolean canReach(Fix later) {
      double seconds = Duration.between(time, later.time).toMillis() / 1000.0;
      double distance =
          Wgs84Ellipsoid.distanceMetres(
              position.latitudeDegrees(),
              position.longitudeDegrees(),
              later.position.latitudeDegrees(),
              later.position.longitudeDegrees());
      return distance
          <= TOLERANCE_METRES + SPEED_MARGIN * Math.max(speed, later.speed) * seconds;
    }
  }

  private Fix last;

  /** The last position that fits the flight so far. During a jump, the one before it. */
  private Fix trusted;

  private Instant jumpedAt;
  private int reportsSinceJump;

  private boolean hadIntegrity;
  private Instant droppedAt;
  private int reportsSinceDrop;

  /** Takes one airborne report into account; one that is not newer than the last is ignored. */
  void accept(PositionReport report) {
    Fix fix = Fix.of(report);
    if (last != null && !fix.time.isAfter(last.time)) {
      return;
    }
    watchPosition(fix);
    watchIntegrity(report.quality(), fix.time);
    last = fix;
  }

  /** What the newest report looks like in the light of those before it. */
  Sign sign() {
    if (jumpedAt != null && reportsSinceJump >= MIN_REPORTS && lasted(jumpedAt, MIN_JUMP)) {
      return Sign.POSITION_JUMP;
    }
    if (droppedAt != null
        && reportsSinceDrop >= MIN_REPORTS
        && lasted(droppedAt, MIN_INTEGRITY_DROP)) {
      return Sign.INTEGRITY_DROP;
    }
    return Sign.NONE;
  }

  /** Where the aircraft is as far as we can tell: not at the place that it jumped to. */
  Wgs84Position trustedPosition() {
    return trusted.position;
  }

  private void watchPosition(Fix fix) {
    boolean continues = last == null || last.canReach(fix);
    if (jumpedAt == null) {
      if (continues) {
        trusted = fix;
      } else {
        jumpedAt = fix.time;
        reportsSinceJump = 1;
      }
      return;
    }
    // Flying on from the false position proves nothing. Only a second jump, back to where the
    // aircraft can really be by now, ends the first one.
    boolean jumpedBack = !continues && trusted.canReach(fix);
    if (jumpedBack || Duration.between(jumpedAt, fix.time).compareTo(MAX_JUMP) > 0) {
      trusted = fix;
      jumpedAt = null;
    } else {
      reportsSinceJump++;
    }
  }

  private void watchIntegrity(ReportQuality quality, Instant time) {
    if (quality.nic() == null) {
      return; // OpenSky does not pass it on.
    }
    boolean good =
        quality.nic() >= GOOD_NIC && (quality.nacP() == null || quality.nacP() >= GOOD_NACP);
    if (good) {
      hadIntegrity = true;
      droppedAt = null;
    } else if (hadIntegrity) { // Equipment that never had good integrity says nothing about now.
      if (droppedAt == null) {
        droppedAt = time;
        reportsSinceDrop = 0;
      }
      reportsSinceDrop++;
    }
  }

  private boolean lasted(Instant since, Duration minimum) {
    return Duration.between(since, last.time).compareTo(minimum) >= 0;
  }
}
