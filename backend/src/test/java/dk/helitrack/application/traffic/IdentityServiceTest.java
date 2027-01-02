package dk.helitrack.application.traffic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.assertj.core.api.Assertions.tuple;

import dk.helitrack.domain.airpicture.Identity;
import dk.helitrack.domain.airpicture.IdentityChange;
import dk.helitrack.domain.airpicture.IdentityRules;
import dk.helitrack.domain.airpicture.TrackIdentity;
import dk.helitrack.domain.airpicture.TrackIdentity.SetBy;
import dk.helitrack.domain.model.Callsign;
import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.model.PositionReport;
import dk.helitrack.domain.model.ReportQuality;
import dk.helitrack.domain.model.Squawk;
import dk.helitrack.domain.model.SurveillanceSource;
import dk.helitrack.domain.model.Wgs84Position;
import dk.helitrack.domain.release.ReleaseLabel;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Identity by rule and by hand, with a record of each change (Sub-Task 3.3.3). */
class IdentityServiceTest {

  private static final Instant NOW = Instant.parse("2027-01-01T10:00:00Z");
  private static final SurveillanceSource OPEN_SKY = SurveillanceSource.live("opensky-live");
  private static final SurveillanceSource RECEIVER = SurveillanceSource.live("own-receiver");
  private static final String OWN = "458801";
  private static final String CIVIL = "458802";

  private final InMemoryTrackStore store =
      new InMemoryTrackStore(Clock.fixed(NOW, ZoneOffset.UTC));
  private final FakeIdentityLog log = new FakeIdentityLog();
  private final IdentityService service =
      new IdentityService(
          store,
          new IdentityRules(Set.of(Icao24.of(OWN))),
          log,
          Clock.fixed(NOW, ZoneOffset.UTC));
  private int second;

  @Test
  @DisplayName("3.3.3: rules set friend, neutral, unknown and suspect, each with a reason")
  void rulesSetTheIdentity() {
    report(OPEN_SKY, OWN, "RESCUE1", "7000");
    report(OPEN_SKY, CIVIL, "OYHAB", "7000");
    report(OPEN_SKY, "458803", null, "7000");
    report(OPEN_SKY, "458804", "OYHAD", "7500");
    assertThat(identity(CIVIL)).isEqualTo(TrackIdentity.NOT_ASSESSED);

    service.applyRules();

    assertThat(identity(OWN).identity()).isEqualTo(Identity.FRIEND);
    assertThat(identity(CIVIL).identity()).isEqualTo(Identity.NEUTRAL);
    assertThat(identity("458803").identity()).isEqualTo(Identity.UNKNOWN);
    assertThat(identity("458804").identity()).isEqualTo(Identity.SUSPECT);
    assertThat(log.changes)
        .hasSize(4)
        .allSatisfy(change -> assertThat(change.current().reason()).isNotBlank());
  }

  @Test
  @DisplayName("3.3.3: each change is recorded once, by rule and by hand, with who, why and when")
  void eachChangeIsRecorded() {
    report(OPEN_SKY, CIVIL, null, "7000");
    service.applyRules();
    service.applyRules(); // Nothing new, nothing to record
    report(OPEN_SKY, CIVIL, "OYHAB", "7000");
    service.applyRules();
    service.setByHand(number(CIVIL), CIVIL, Identity.SUSPECT, " Ignores radio ", "op-7");
    service.releaseToRules(number(CIVIL), CIVIL, "Answered on 121.5", "op-8");

    List<IdentityChange> history = service.history(number(CIVIL));
    assertThat(history).isEqualTo(log.changes);
    assertThat(history)
        .extracting(IdentityChange::previous, change -> change.current().identity())
        .containsExactly(
            tuple(Identity.UNKNOWN, Identity.UNKNOWN),
            tuple(Identity.UNKNOWN, Identity.NEUTRAL),
            tuple(Identity.NEUTRAL, Identity.SUSPECT),
            tuple(Identity.SUSPECT, Identity.NEUTRAL));
    assertThat(history.get(2).current())
        .isEqualTo(
            new TrackIdentity(Identity.SUSPECT, SetBy.OPERATOR, "Ignores radio", "op-7", NOW));
    assertThat(history.get(3).current().reason()).contains("Answered on 121.5");
    assertThat(history.get(3).current().operatorId()).isEqualTo("op-8");
  }

  @Test
  @DisplayName("3.3.3: no record, no change; the rules catch up when the database is back")
  void changeWithoutRecordDoesNotHappen() {
    report(OPEN_SKY, CIVIL, "OYHAB", "7000");
    log.down = true;
    assertThat(service.applyRules()).isFalse();
    assertThat(identity(CIVIL)).isEqualTo(TrackIdentity.NOT_ASSESSED);
    assertRefused(
        ApiErrorCode.HT_IDENTITY_LOG_UNAVAILABLE,
        () -> service.setByHand(number(CIVIL), CIVIL, Identity.FRIEND, "Known", "op-7"));
    assertThat(identity(CIVIL)).isEqualTo(TrackIdentity.NOT_ASSESSED);

    log.down = false;
    assertThat(service.applyRules()).isTrue();
    assertThat(identity(CIVIL).identity()).isEqualTo(Identity.NEUTRAL);
    assertThat(log.changes).hasSize(1);
  }

  @Test
  @DisplayName("3.3.3: a rule never overrides a decision by hand")
  void decisionByHandStays() {
    report(OPEN_SKY, CIVIL, "OYHAB", "7000");
    service.applyRules();
    service.setByHand(number(CIVIL), CIVIL, Identity.FRIEND, "Confirmed by phone", "op-7");
    report(OPEN_SKY, CIVIL, "OYHAB", "7500");
    service.applyRules();
    assertThat(identity(CIVIL).identity()).isEqualTo(Identity.FRIEND);
  }

  @Test
  @DisplayName("3.3.3: a hijack code from any source makes suspect, and taking it back does not clear it")
  void suspicionDoesNotEndByItself() {
    report(OPEN_SKY, OWN, "RESCUE1", "7500");
    report(RECEIVER, OWN, "RESCUE1", "7000");
    service.applyRules();
    assertThat(identity(OWN).identity()).isEqualTo(Identity.SUSPECT);

    report(OPEN_SKY, OWN, "RESCUE1", "7000");
    service.applyRules();
    assertThat(identity(OWN).identity()).isEqualTo(Identity.SUSPECT);

    service.releaseToRules(number(OWN), OWN, "Crew confirmed a wrong code", "op-7");
    service.applyRules();
    assertThat(identity(OWN).identity()).isEqualTo(Identity.FRIEND);
  }

  @Test
  void refusesIncompleteOrMisdirectedChanges() {
    report(OPEN_SKY, CIVIL, "OYHAB", "7000");
    int number = number(CIVIL);
    String tooLong = "x".repeat(TrackIdentity.MAX_REASON_LENGTH + 1);
    assertRefused(
        ApiErrorCode.HT_INVALID_IDENTITY_CHANGE,
        () -> service.setByHand(number, CIVIL, Identity.FRIEND, "  ", "op-7"));
    assertRefused(
        ApiErrorCode.HT_INVALID_IDENTITY_CHANGE,
        () -> service.setByHand(number, CIVIL, Identity.FRIEND, tooLong, "op-7"));
    assertRefused(
        ApiErrorCode.HT_INVALID_IDENTITY_CHANGE,
        () -> service.setByHand(number, CIVIL, null, "Known", "op-7"));
    assertRefused(
        ApiErrorCode.HT_INVALID_IDENTITY_CHANGE,
        () -> service.releaseToRules(number, CIVIL, "Known", null));
    assertRefused(
        ApiErrorCode.HT_TRACK_CHANGED,
        () -> service.setByHand(number, OWN, Identity.FRIEND, "Known", "op-7"));
    assertRefused(
        ApiErrorCode.HT_TRACK_NOT_FOUND,
        () -> service.setByHand(999, CIVIL, Identity.FRIEND, "Known", "op-7"));
    assertRefused(ApiErrorCode.HT_TRACK_NOT_FOUND, () -> service.history(999));
    assertThat(log.changes).isEmpty();
  }

  private static void assertRefused(ApiErrorCode code, ThrowingCallable change) {
    assertThat(catchThrowableOfType(IdentityException.class, change).errorCode()).isEqualTo(code);
  }

  private void report(SurveillanceSource source, String address, String callsign, String squawk) {
    Instant time = NOW.minusSeconds(60).plusSeconds(++second);
    store.upsert(
        new PositionReport(
            Icao24.of(address),
            time,
            NOW,
            source,
            Wgs84Position.of(55.5856, 12.1314),
            null,
            null,
            callsign == null ? null : Callsign.of(callsign),
            Squawk.of(squawk),
            null,
            null,
            null,
            ReportQuality.unknown(false)),
        null);
  }

  private int number(String address) {
    return store.findAll(ReleaseLabel.RESTRICTED).stream()
        .filter(track -> track.trackState().icao24().hex().equals(address))
        .findFirst()
        .orElseThrow()
        .systemTrackNumber();
  }

  private TrackIdentity identity(String address) {
    return service.identityOf(number(address), Icao24.of(address));
  }
}
