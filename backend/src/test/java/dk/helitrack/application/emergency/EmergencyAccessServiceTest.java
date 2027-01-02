package dk.helitrack.application.emergency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dk.helitrack.application.traffic.ApiErrorCode;
import dk.helitrack.domain.emergency.EmergencyAccess;
import dk.helitrack.domain.emergency.EmergencyAccess.Review;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class EmergencyAccessServiceTest {

  private static final String REASON = "Operator is ill, SIMSHU1 is missing";

  private final Log record = new Log();
  private final MovingClock clock = new MovingClock();
  private EmergencyAccessService service = new EmergencyAccessService(record, clock);

  @Test
  @DisplayName("3.6.5: it is over at the last moment, without anybody doing something")
  void endsOnTime() {
    start("obs-1", 30);
    clock.now = clock.now.plus(Duration.ofMinutes(30)).minusNanos(1_000);
    assertThat(service.activeFor("obs-1", "OBSERVER")).isPresent();
    assertThat(service.active()).hasSize(1);
    clock.now = clock.now.plusNanos(1_000);
    assertThat(service.activeFor("obs-1", "OBSERVER")).isEmpty();
    assertThat(service.active()).isEmpty();
    start("obs-1", 30);
    assertThat(service.active()).extracting(EmergencyAccess::number).containsExactly(2L);
  }

  @Test
  @DisplayName("3.6.5: only for this user, in this role, and not twice")
  void onlyForOne() {
    start("obs-1", 30);
    assertThat(service.activeFor("obs-2", "OBSERVER")).isEmpty();
    assertThat(service.activeFor("obs-1", "OPERATOR")).as("Has another role since").isEmpty();
    refused(ApiErrorCode.HT_EMERGENCY_ACCESS_REFUSED, () -> start("obs-1", 60));
    assertThat(record.all).hasSize(1);
  }

  @ParameterizedTest
  @ValueSource(ints = {Integer.MIN_VALUE, -1, 0, 61, Integer.MAX_VALUE})
  @DisplayName("3.6.5: 60 minutes at most")
  void time(int minutes) {
    refused(ApiErrorCode.HT_INVALID_EMERGENCY_ACCESS, () -> start("obs-1", minutes));
    assertThat(record.all).isEmpty();
  }

  @Test
  @DisplayName("3.6.5: not without a reason")
  void reason() {
    for (String reason : new String[] {null, "", "   too short   ", "x".repeat(501)}) {
      refused(
          ApiErrorCode.HT_INVALID_EMERGENCY_ACCESS,
          () -> service.start("obs-1", "OBSERVER", "OPERATOR", reason, 30));
    }
    assertThat(service.active()).isEmpty();
  }

  @Test
  @DisplayName("3.6.5: what cannot be recorded does not start, but always ends")
  void databaseAway() {
    record.away = true;
    refused(ApiErrorCode.HT_EMERGENCY_ACCESS_UNAVAILABLE, () -> start("obs-1", 30));
    assertThat(service.activeFor("obs-1", "OBSERVER")).isEmpty();
    record.away = false;
    clock.now = clock.now.plus(EmergencyAccessService.RETRY);
    start("obs-1", 30);
    record.away = true;
    assertThat(service.activeFor("obs-1", "OBSERVER")).as("The emergency goes on").isPresent();
    refused(ApiErrorCode.HT_EMERGENCY_ACCESS_UNAVAILABLE, () -> service.end("obs-1"));
    assertThat(service.activeFor("obs-1", "OBSERVER")).isEmpty();
  }

  @Test
  @DisplayName("3.6.5: a restart neither ends it nor makes it longer")
  void restart() {
    start("obs-1", 30);
    start("obs-2", 30);
    service.end("obs-2");
    clock.now = clock.now.plus(Duration.ofMinutes(29));
    service = new EmergencyAccessService(record, clock);
    assertThat(service.activeFor("obs-1", "OBSERVER")).isPresent();
    assertThat(service.activeFor("obs-2", "OBSERVER")).isEmpty();
    refused(ApiErrorCode.HT_EMERGENCY_ACCESS_REFUSED, () -> start("obs-1", 30));
    clock.now = clock.now.plus(Duration.ofMinutes(1));
    assertThat(service.activeFor("obs-1", "OBSERVER")).isEmpty();
  }

  @Test
  @DisplayName("3.6.5: no access while the record cannot be read, and not a question per request")
  void restartWithoutDatabase() {
    start("obs-1", 30);
    service = new EmergencyAccessService(record, clock);
    record.away = true;
    record.questions = 0;
    for (int i = 0; i < 100; i++) {
      assertThat(service.activeFor("obs-1", "OBSERVER")).isEmpty();
    }
    assertThat(record.questions).isEqualTo(1);
    record.away = false;
    clock.now = clock.now.plus(EmergencyAccessService.RETRY);
    assertThat(service.activeFor("obs-1", "OBSERVER")).isPresent();
  }

  @Test
  @DisplayName("3.6.5: reviewed once, by somebody else, and only when it is over")
  void review() {
    start("obs-1", 30);
    String comment = "The phone list says the same";
    refused(
        ApiErrorCode.HT_EMERGENCY_ACCESS_REFUSED, () -> service.review(1, "aud-1", true, comment));
    service.end("obs-1");
    refused(
        ApiErrorCode.HT_EMERGENCY_ACCESS_REFUSED, () -> service.review(1, "obs-1", true, comment));
    refused(ApiErrorCode.HT_INVALID_EMERGENCY_ACCESS, () -> service.review(1, "aud-1", true, ""));
    refused(
        ApiErrorCode.HT_EMERGENCY_ACCESS_NOT_FOUND,
        () -> service.review(2, "aud-1", true, comment));
    assertThat(service.queue()).extracting(EmergencyAccess::review).containsOnlyNulls();

    service.review(1, "aud-1", false, comment);
    assertThat(service.queue().getFirst().review())
        .isEqualTo(new Review(clock.now, "aud-1", false, comment));
    refused(
        ApiErrorCode.HT_EMERGENCY_ACCESS_REFUSED, () -> service.review(1, "aud-2", true, comment));
  }

  private void start(String user, int minutes) {
    service.start(user, "OBSERVER", "OPERATOR", REASON, minutes);
  }

  private static void refused(ApiErrorCode code, ThrowingCallable step) {
    assertThatThrownBy(step)
        .isInstanceOfSatisfying(
            EmergencyAccessException.class, ex -> assertThat(ex.errorCode()).isEqualTo(code));
  }

  private static final class Log implements EmergencyAccessLog {
    private final List<EmergencyAccess> all = new ArrayList<>();
    private boolean away;
    private int questions;

    @Override
    public long start(EmergencyAccess access) {
      answer();
      all.add(with(access, all.size() + 1, null, null));
      return all.size();
    }

    @Override
    public void end(long number, Instant at) {
      answer();
      all.set((int) number - 1, with(all.get((int) number - 1), number, at, null));
    }

    @Override
    public boolean review(long number, Review review) {
      answer();
      EmergencyAccess before = all.get((int) number - 1);
      if (before.review() != null) {
        return false;
      }
      all.set((int) number - 1, with(before, number, before.endedAt(), review));
      return true;
    }

    @Override
    public Optional<EmergencyAccess> find(long number) {
      answer();
      return all.stream().filter(each -> each.number() == number).findFirst();
    }

    @Override
    public List<EmergencyAccess> activeAt(Instant now) {
      answer();
      return all.stream().filter(each -> each.isActive(now)).toList();
    }

    @Override
    public List<EmergencyAccess> notReviewed(int limit) {
      answer();
      return all.stream().filter(each -> each.review() == null).limit(limit).toList();
    }

    @Override
    public List<EmergencyAccess> reviewed(int limit) {
      answer();
      return all.stream().filter(each -> each.review() != null).limit(limit).toList();
    }

    private void answer() {
      questions++;
      if (away) {
        throw new IllegalStateException("The database is away");
      }
    }

    private static EmergencyAccess with(
        EmergencyAccess access, long number, Instant endedAt, Review review) {
      return new EmergencyAccess(
          number,
          access.userName(),
          access.role(),
          access.workingAs(),
          access.reason(),
          access.startedAt(),
          access.endsAt(),
          endedAt,
          review);
    }
  }

  private static final class MovingClock extends Clock {
    private Instant now = Instant.parse("2027-01-02T10:00:00Z");

    @Override
    public Instant instant() {
      return now;
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }
  }
}
