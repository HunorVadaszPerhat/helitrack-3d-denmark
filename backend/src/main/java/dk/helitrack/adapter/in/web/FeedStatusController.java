package dk.helitrack.adapter.in.web;

import dk.helitrack.adapter.in.opensky.FeedHealthSnapshot;
import dk.helitrack.adapter.in.opensky.OpenSkyFeedHealthMonitor;
import java.util.List;
import java.util.Objects;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Operator-facing surveillance feed status endpoint (Sub-Task 1.3.5, HT-ING-02).
 *
 * <p>Exposes live feed freshness ({@code IDLE}, {@code HEALTHY}, {@code DEGRADED}, {@code STALE}),
 * consecutive failure counts, and last successful poll timestamps so operators always see when a
 * surveillance picture is degraded or stale (Design Rule 4).
 */
@RestController
@RequestMapping("/api/v1/feeds")
public class FeedStatusController {

  private final OpenSkyFeedHealthMonitor openSkyFeedHealthMonitor;

  public FeedStatusController(OpenSkyFeedHealthMonitor openSkyFeedHealthMonitor) {
    this.openSkyFeedHealthMonitor =
        Objects.requireNonNull(
            openSkyFeedHealthMonitor, "openSkyFeedHealthMonitor must not be null");
  }

  @GetMapping("/status")
  public List<FeedHealthSnapshot> feedStatuses() {
    return List.of(openSkyFeedHealthMonitor.snapshot());
  }
}
