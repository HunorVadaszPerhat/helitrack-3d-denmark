package dk.helitrack.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;

import dk.helitrack.application.terrain.TerrainWarningService;
import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.terrain.TerrainRule.Kind;
import dk.helitrack.domain.terrain.TerrainRule.Level;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

class TerrainWarningTimerTest {

  @Test
  @DisplayName("3.4.5: the metrics give alerts and flight hours, real and simulated ones apart")
  void metrics() {
    TerrainWarningService service = Mockito.mock(TerrainWarningService.class);
    SimpleMeterRegistry metrics = new SimpleMeterRegistry();
    new TerrainWarningTimer(service, metrics);
    Mockito.when(service.hoursWatched(DataProvenance.LIVE)).thenReturn(2.5);
    Mockito.when(service.alertsRaised(DataProvenance.LIVE, Kind.TERRAIN, Level.CAUTION))
        .thenReturn(4L);
    Mockito.when(service.alertsRaised(DataProvenance.LIVE, Kind.SINK_RATE, Level.WARNING))
        .thenReturn(1L);

    assertThat(hours(metrics, "LIVE")).isEqualTo(2.5);
    assertThat(hours(metrics, "SIMULATED")).isZero();
    assertThat(alerts(metrics, "LIVE")).isEqualTo(5);
    assertThat(alerts(metrics, "SIMULATED")).isZero();
  }

  private static double hours(SimpleMeterRegistry metrics, String provenance) {
    return metrics
        .get(TerrainWarningTimer.HOURS)
        .tag("provenance", provenance)
        .functionCounter()
        .count();
  }

  private static double alerts(SimpleMeterRegistry metrics, String provenance) {
    return metrics
        .get(TerrainWarningTimer.ALERTS)
        .tag("provenance", provenance)
        .functionCounters()
        .stream()
        .mapToDouble(counter -> counter.count())
        .sum();
  }
}
