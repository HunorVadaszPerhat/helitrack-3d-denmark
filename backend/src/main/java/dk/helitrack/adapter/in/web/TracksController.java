package dk.helitrack.adapter.in.web;

import dk.helitrack.adapter.in.security.Clearance;
import dk.helitrack.application.traffic.ApiErrorCode;
import dk.helitrack.application.traffic.InvalidTrackQueryException;
import dk.helitrack.application.traffic.TrackQuery;
import dk.helitrack.application.traffic.TrackQueryService;
import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.model.TrackFreshness;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.util.Locale;
import java.util.Objects;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Operator traffic query REST endpoint (Sub-Task 1.5.1, HT-HMI-01, HT-HMI-03).
 *
 * <p>Supports filtering by WGS-84 bounding box ({@code minLat}, {@code maxLat}, {@code minLon},
 * {@code maxLon}), {@code provenance} ({@code LIVE}, {@code SIMULATED}, {@code REPLAY}), {@code
 * source} (source identifier), and {@code freshness} ({@code FRESH}, {@code STALE}).
 */
@RestController
@RequestMapping("/api/v1/tracks")
public class TracksController {

  public static final String METRIC_QUERY_DURATION = "helitrack.api.tracks.query.duration";

  private final TrackQueryService trackQueryService;
  private final Timer queryTimer;

  public TracksController(TrackQueryService trackQueryService, MeterRegistry meterRegistry) {
    this.trackQueryService =
        Objects.requireNonNull(trackQueryService, "trackQueryService must not be null");
    Objects.requireNonNull(meterRegistry, "meterRegistry must not be null");
    this.queryTimer =
        Timer.builder(METRIC_QUERY_DURATION)
            .description("Latency of GET /api/v1/tracks queries")
            .register(meterRegistry);
  }

  @GetMapping
  public TracksResponse listTracks(
      @RequestParam(required = false) Double minLat,
      @RequestParam(required = false) Double maxLat,
      @RequestParam(required = false) Double minLon,
      @RequestParam(required = false) Double maxLon,
      @RequestParam(required = false) String provenance,
      @RequestParam(required = false) String source,
      @RequestParam(required = false) String freshness,
      Authentication user) {

    DataProvenance parsedProvenance = parseProvenance(provenance);
    TrackFreshness parsedFreshness = parseFreshness(freshness);
    TrackQuery query =
        new TrackQuery(minLat, maxLat, minLon, maxLon, parsedProvenance, source, parsedFreshness);

    return queryTimer.record(
        () -> TracksResponse.from(trackQueryService.query(query, Clearance.of(user))));
  }

  private static DataProvenance parseProvenance(String raw) {
    if (raw == null || raw.isBlank()) {
      return null;
    }
    try {
      return DataProvenance.valueOf(raw.trim().toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException ex) {
      throw new InvalidTrackQueryException(
          ApiErrorCode.HT_INVALID_PROVENANCE,
          "Unsupported provenance filter '"
              + raw
              + "'; expected one of LIVE, SIMULATED, REPLAY");
    }
  }

  private static TrackFreshness parseFreshness(String raw) {
    if (raw == null || raw.isBlank()) {
      return null;
    }
    try {
      return TrackFreshness.valueOf(raw.trim().toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException ex) {
      throw new InvalidTrackQueryException(
          ApiErrorCode.HT_INVALID_FRESHNESS,
          "Unsupported freshness filter '" + raw + "'; expected FRESH or STALE");
    }
  }
}
