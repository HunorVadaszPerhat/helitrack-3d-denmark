package dk.helitrack.adapter.in.web;

import dk.helitrack.application.traffic.TrackQueryService;
import java.time.Instant;
import java.util.List;

/**
 * REST response envelope for {@code GET /api/v1/tracks} (Sub-Task 1.5.1, HT-HMI-01).
 *
 * @param evaluatedAt UTC instant at which data age and freshness were computed
 * @param totalCount number of tracks matching the active filters, of those that the user may see
 * @param tracks matching tracks in deterministic {@code (icao24, sourceId)} order
 */
public record TracksResponse(Instant evaluatedAt, int totalCount, List<TrackView> tracks) {

  public static TracksResponse from(TrackQueryService.QueryResult result) {
    List<TrackView> views = result.tracks().stream().map(TrackView::from).toList();
    return new TracksResponse(result.evaluatedAt(), views.size(), views);
  }
}
