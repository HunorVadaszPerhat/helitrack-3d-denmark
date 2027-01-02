package dk.helitrack.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import dk.helitrack.application.offshore.OffshoreAlertingService;
import dk.helitrack.application.offshore.OffshoreAlertingService.AlertingStatus;
import dk.helitrack.application.offshore.OffshoreSearchService;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class OffshoreAlertingTimerTest {

  @Test
  @DisplayName("HT-OFF-02: neither a hanging database nor a failed round stops the alerting")
  void goesOn() throws InterruptedException {
    OffshoreAlertingService service = mock(OffshoreAlertingService.class);
    when(service.status())
        .thenReturn(new AlertingStatus(Instant.parse("2027-01-02T10:00:00Z"), true, 3, List.of()));
    CountDownLatch never = new CountDownLatch(1);
    when(service.synchronize())
        .thenAnswer(
            call -> {
              never.await();
              return true;
            });
    // Not verify(timeout()): it would wait inside evaluate(), and so hold its lock.
    CountDownLatch rounds = new CountDownLatch(3);
    doAnswer(
            call -> {
              rounds.countDown();
              throw new IllegalStateException("bad round");
            })
        .when(service)
        .evaluate();

    OffshoreSearchService search = mock(OffshoreSearchService.class);
    CountDownLatch observed = new CountDownLatch(3);
    doAnswer(
            call -> {
              observed.countDown();
              return null;
            })
        .when(search)
        .observe();

    SimpleMeterRegistry metrics = new SimpleMeterRegistry();
    OffshoreAlertingTimer timer = new OffshoreAlertingTimer(service, search, metrics);
    try {
      assertThat(rounds.await(10, TimeUnit.SECONDS)).isTrue();
      assertThat(observed.await(10, TimeUnit.SECONDS)).as("last positions").isTrue();
      assertThat(metrics.get(OffshoreAlertingTimer.ACTIVE).gauge().value()).isEqualTo(3);
      assertThat(metrics.get(OffshoreAlertingTimer.IN_PHASE).tag("phase", "ALERT").gauge().value())
          .isZero();
    } finally {
      timer.destroy();
    }
  }
}
