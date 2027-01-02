package dk.helitrack.adapter.in.security;

import static dk.helitrack.adapter.in.security.Permission.APPROVE_EXCEPTIONS;
import static dk.helitrack.adapter.in.security.Permission.HANDLE_TRAFFIC;
import static dk.helitrack.adapter.in.security.Permission.RUN_SYSTEM;
import static dk.helitrack.adapter.in.security.Permission.SEE_FEEDS;
import static dk.helitrack.adapter.in.security.Permission.SEE_PICTURE;
import static dk.helitrack.adapter.in.security.Permission.SEE_RECORDS;
import static org.springframework.http.HttpMethod.DELETE;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.POST;

import java.util.List;
import org.springframework.http.HttpMethod;

/**
 * Which permission each endpoint needs (Sub-Task 3.6.2, {@code HT-SEC-01}). What is not in this
 * list is refused for everybody, so a new endpoint works only after somebody has decided who may
 * use it.
 *
 * <p>Each address is written as at the endpoint. A rule for a whole group of addresses would open
 * later ones without a decision. The WebSocket has its own check. The result is in {@code
 * docs/verification/access-matrix.md}.
 */
final class AccessRules {

  record Rule(HttpMethod method, String path, Permission permission) {}

  static final List<Rule> ALL =
      List.of(
          new Rule(GET, "/api/v1/tracks", SEE_PICTURE),
          new Rule(GET, "/api/v1/tracks/{icao24}/trail", SEE_PICTURE),
          new Rule(GET, "/api/v1/interference", SEE_PICTURE),
          new Rule(GET, "/api/v1/tactical", SEE_PICTURE),
          new Rule(GET, "/api/v1/terrain-warnings", SEE_PICTURE),
          new Rule(GET, "/api/v1/weather/regions", SEE_PICTURE),
          new Rule(GET, "/api/v1/weather/regions/{regionId}", SEE_PICTURE),
          new Rule(GET, "/api/v1/weather/altimetry/correct", SEE_PICTURE),
          new Rule(GET, "/api/v1/weather/geoid", SEE_PICTURE),
          new Rule(GET, "/api/v1/weather/agl", SEE_PICTURE),
          new Rule(GET, "/api/v1/airspace/volumes", SEE_PICTURE),
          new Rule(GET, "/api/v1/airspace/volumes/3d", SEE_PICTURE),
          new Rule(GET, "/api/v1/airspace/cycles", SEE_PICTURE),
          new Rule(GET, "/api/v1/obstacles/turbines", SEE_PICTURE),
          new Rule(GET, "/api/v1/obstacles/turbines/geometry", SEE_PICTURE),
          new Rule(GET, "/api/v1/obstacles/turbines/clearance", SEE_PICTURE),
          new Rule(GET, "/api/v1/obstacles/turbines/clearance/aircraft", SEE_PICTURE),
          new Rule(GET, "/api/v1/offshore-flights", SEE_PICTURE),
          new Rule(GET, "/api/v1/offshore-flights/alerting", SEE_PICTURE),
          new Rule(GET, "/api/v1/offshore-flights/places", SEE_PICTURE),
          new Rule(GET, "/api/v1/offshore-flights/search-areas", SEE_PICTURE),
          new Rule(GET, "/api/v1/offshore-flights/{id}/search-pattern", SEE_PICTURE),
          //
          new Rule(GET, "/api/v1/alerts", SEE_RECORDS),
          new Rule(GET, "/api/v1/tracks/{systemTrackNumber}/identity/history", SEE_RECORDS),
          new Rule(GET, "/api/v1/airspace/activations", SEE_RECORDS),
          new Rule(GET, "/api/v1/obstacles/turbines/hoist-exceptions", SEE_RECORDS),
          new Rule(GET, "/api/v1/offshore-log", SEE_RECORDS),
          new Rule(GET, "/api/v1/offshore-log/handovers/{number}/report.pdf", SEE_RECORDS),
          //
          new Rule(GET, "/api/v1/feeds/status", SEE_FEEDS),
          //
          new Rule(POST, "/api/v1/alerts/{id}/acknowledge", HANDLE_TRAFFIC),
          new Rule(POST, "/api/v1/alerts/{id}/clear", HANDLE_TRAFFIC),
          new Rule(POST, "/api/v1/alerts/{id}/suppress", HANDLE_TRAFFIC),
          new Rule(POST, "/api/v1/tracks/{systemTrackNumber}/identity", HANDLE_TRAFFIC),
          new Rule(POST, "/api/v1/tracks/{systemTrackNumber}/identity/release", HANDLE_TRAFFIC),
          new Rule(POST, "/api/v1/offshore-flights", HANDLE_TRAFFIC),
          new Rule(POST, "/api/v1/offshore-flights/{id}/revise", HANDLE_TRAFFIC),
          new Rule(POST, "/api/v1/offshore-flights/{id}/depart", HANDLE_TRAFFIC),
          new Rule(POST, "/api/v1/offshore-flights/{id}/report", HANDLE_TRAFFIC),
          new Rule(POST, "/api/v1/offshore-flights/{id}/arrive", HANDLE_TRAFFIC),
          new Rule(POST, "/api/v1/offshore-flights/{id}/cancel", HANDLE_TRAFFIC),
          new Rule(POST, "/api/v1/offshore-flights/{id}/search", HANDLE_TRAFFIC),
          new Rule(POST, "/api/v1/offshore-log/notes", HANDLE_TRAFFIC),
          new Rule(POST, "/api/v1/offshore-log/handovers", HANDLE_TRAFFIC),
          //
          new Rule(POST, "/api/v1/airspace/activations/manual", APPROVE_EXCEPTIONS),
          new Rule(POST, "/api/v1/airspace/activations/notam", APPROVE_EXCEPTIONS),
          new Rule(DELETE, "/api/v1/airspace/activations/{id}", APPROVE_EXCEPTIONS),
          new Rule(POST, "/api/v1/obstacles/turbines/hoist-exceptions", APPROVE_EXCEPTIONS),
          new Rule(DELETE, "/api/v1/obstacles/turbines/hoist-exceptions/{id}", APPROVE_EXCEPTIONS),
          //
          new Rule(POST, "/api/v1/obstacles/turbines/import", RUN_SYSTEM),
          new Rule(GET, "/api/v1/diagnostics/dead-letters", RUN_SYSTEM),
          new Rule(GET, "/api/v1/diagnostics/pipeline-metrics", RUN_SYSTEM),
          new Rule(GET, "/actuator", RUN_SYSTEM),
          new Rule(GET, "/actuator/health", RUN_SYSTEM),
          new Rule(GET, "/actuator/health/**", RUN_SYSTEM),
          new Rule(GET, "/actuator/info", RUN_SYSTEM),
          new Rule(GET, "/actuator/metrics", RUN_SYSTEM),
          new Rule(GET, "/actuator/metrics/{requiredMetricName}", RUN_SYSTEM));

  private AccessRules() {}
}
