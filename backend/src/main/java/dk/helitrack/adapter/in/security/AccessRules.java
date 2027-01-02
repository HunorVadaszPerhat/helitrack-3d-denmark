package dk.helitrack.adapter.in.security;

import static dk.helitrack.adapter.in.security.AccessRules.Trace.CHANGE;
import static dk.helitrack.adapter.in.security.AccessRules.Trace.EXPORT;
import static dk.helitrack.adapter.in.security.AccessRules.Trace.NOTHING;
import static dk.helitrack.adapter.in.security.AccessRules.Trace.VIEW;
import static dk.helitrack.adapter.in.security.Permission.APPROVE_EXCEPTIONS;
import static dk.helitrack.adapter.in.security.Permission.HANDLE_TRAFFIC;
import static dk.helitrack.adapter.in.security.Permission.REVIEW_EMERGENCY_ACCESS;
import static dk.helitrack.adapter.in.security.Permission.RUN_SYSTEM;
import static dk.helitrack.adapter.in.security.Permission.SEE_AUDIT;
import static dk.helitrack.adapter.in.security.Permission.SEE_FEEDS;
import static dk.helitrack.adapter.in.security.Permission.SEE_PICTURE;
import static dk.helitrack.adapter.in.security.Permission.SEE_RECORDS;
import static dk.helitrack.adapter.in.security.Permission.USE_EMERGENCY_ACCESS;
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
 *
 * <p>The last value says what is recorded about it. {@code AuditFilter} does that before the
 * endpoint is asked.
 */
final class AccessRules {

  /** What leaves a trace in the audit trail (Sub-Task 3.6.4, {@code HT-SEC-02}). */
  enum Trace {
    /** There is never anything restricted in the answer. */
    NOTHING,
    /** There can be, if the user may see it. */
    VIEW,
    /** The same, in a form that leaves the system. */
    EXPORT,
    CHANGE
  }

  record Rule(HttpMethod method, String path, Permission permission, Trace trace) {}

  static final List<Rule> ALL =
      List.of(
          new Rule(GET, "/api/v1/tracks", SEE_PICTURE, VIEW),
          new Rule(GET, "/api/v1/tracks/{icao24}/trail", SEE_PICTURE, VIEW),
          new Rule(GET, "/api/v1/interference", SEE_PICTURE, VIEW),
          new Rule(GET, "/api/v1/tactical", SEE_PICTURE, NOTHING),
          new Rule(GET, "/api/v1/terrain-warnings", SEE_PICTURE, VIEW),
          new Rule(GET, "/api/v1/weather/regions", SEE_PICTURE, NOTHING),
          new Rule(GET, "/api/v1/weather/regions/{regionId}", SEE_PICTURE, NOTHING),
          new Rule(GET, "/api/v1/weather/altimetry/correct", SEE_PICTURE, NOTHING),
          new Rule(GET, "/api/v1/weather/geoid", SEE_PICTURE, NOTHING),
          new Rule(GET, "/api/v1/weather/agl", SEE_PICTURE, NOTHING),
          new Rule(GET, "/api/v1/airspace/volumes", SEE_PICTURE, VIEW),
          new Rule(GET, "/api/v1/airspace/volumes/3d", SEE_PICTURE, VIEW),
          new Rule(GET, "/api/v1/airspace/cycles", SEE_PICTURE, VIEW),
          new Rule(GET, "/api/v1/obstacles/turbines", SEE_PICTURE, NOTHING),
          new Rule(GET, "/api/v1/obstacles/turbines/geometry", SEE_PICTURE, NOTHING),
          new Rule(GET, "/api/v1/obstacles/turbines/clearance", SEE_PICTURE, NOTHING),
          new Rule(GET, "/api/v1/obstacles/turbines/clearance/aircraft", SEE_PICTURE, VIEW),
          new Rule(GET, "/api/v1/offshore-flights", SEE_PICTURE, VIEW),
          new Rule(GET, "/api/v1/offshore-flights/alerting", SEE_PICTURE, NOTHING),
          new Rule(GET, "/api/v1/offshore-flights/places", SEE_PICTURE, NOTHING),
          new Rule(GET, "/api/v1/offshore-flights/search-areas", SEE_PICTURE, VIEW),
          new Rule(GET, "/api/v1/offshore-flights/{id}/search-pattern", SEE_PICTURE, EXPORT),
          //
          new Rule(GET, "/api/v1/alerts", SEE_RECORDS, VIEW),
          new Rule(GET, "/api/v1/tracks/{systemTrackNumber}/identity/history", SEE_RECORDS, VIEW),
          new Rule(GET, "/api/v1/airspace/activations", SEE_RECORDS, VIEW),
          new Rule(GET, "/api/v1/obstacles/turbines/hoist-exceptions", SEE_RECORDS, VIEW),
          new Rule(GET, "/api/v1/offshore-log", SEE_RECORDS, VIEW),
          new Rule(GET, "/api/v1/offshore-log/handovers/{number}/report.pdf", SEE_RECORDS, EXPORT),
          //
          new Rule(GET, "/api/v1/audit", SEE_AUDIT, VIEW),
          new Rule(GET, "/api/v1/audit/check", SEE_AUDIT, NOTHING),
          //
          new Rule(GET, "/api/v1/emergency-access", SEE_RECORDS, NOTHING),
          new Rule(POST, "/api/v1/emergency-access", USE_EMERGENCY_ACCESS, CHANGE),
          new Rule(POST, "/api/v1/emergency-access/end", USE_EMERGENCY_ACCESS, CHANGE),
          new Rule(GET, "/api/v1/emergency-access/queue", REVIEW_EMERGENCY_ACCESS, VIEW),
          new Rule(
              POST, "/api/v1/emergency-access/{number}/review", REVIEW_EMERGENCY_ACCESS, CHANGE),
          //
          new Rule(GET, "/api/v1/feeds/status", SEE_FEEDS, NOTHING),
          //
          new Rule(POST, "/api/v1/alerts/{id}/acknowledge", HANDLE_TRAFFIC, CHANGE),
          new Rule(POST, "/api/v1/alerts/{id}/clear", HANDLE_TRAFFIC, CHANGE),
          new Rule(POST, "/api/v1/alerts/{id}/suppress", HANDLE_TRAFFIC, CHANGE),
          new Rule(POST, "/api/v1/tracks/{systemTrackNumber}/identity", HANDLE_TRAFFIC, CHANGE),
          new Rule(POST, "/api/v1/tracks/{systemTrackNumber}/identity/release", HANDLE_TRAFFIC, CHANGE),
          new Rule(POST, "/api/v1/offshore-flights", HANDLE_TRAFFIC, CHANGE),
          new Rule(POST, "/api/v1/offshore-flights/{id}/revise", HANDLE_TRAFFIC, CHANGE),
          new Rule(POST, "/api/v1/offshore-flights/{id}/depart", HANDLE_TRAFFIC, CHANGE),
          new Rule(POST, "/api/v1/offshore-flights/{id}/report", HANDLE_TRAFFIC, CHANGE),
          new Rule(POST, "/api/v1/offshore-flights/{id}/arrive", HANDLE_TRAFFIC, CHANGE),
          new Rule(POST, "/api/v1/offshore-flights/{id}/cancel", HANDLE_TRAFFIC, CHANGE),
          new Rule(POST, "/api/v1/offshore-flights/{id}/search", HANDLE_TRAFFIC, CHANGE),
          new Rule(POST, "/api/v1/offshore-log/notes", HANDLE_TRAFFIC, CHANGE),
          new Rule(POST, "/api/v1/offshore-log/handovers", HANDLE_TRAFFIC, CHANGE),
          //
          new Rule(POST, "/api/v1/airspace/activations/manual", APPROVE_EXCEPTIONS, CHANGE),
          new Rule(POST, "/api/v1/airspace/activations/notam", APPROVE_EXCEPTIONS, CHANGE),
          new Rule(DELETE, "/api/v1/airspace/activations/{id}", APPROVE_EXCEPTIONS, CHANGE),
          new Rule(POST, "/api/v1/obstacles/turbines/hoist-exceptions", APPROVE_EXCEPTIONS, CHANGE),
          new Rule(DELETE, "/api/v1/obstacles/turbines/hoist-exceptions/{id}", APPROVE_EXCEPTIONS, CHANGE),
          //
          new Rule(POST, "/api/v1/obstacles/turbines/import", RUN_SYSTEM, CHANGE),
          new Rule(GET, "/api/v1/diagnostics/dead-letters", RUN_SYSTEM, VIEW),
          new Rule(GET, "/api/v1/diagnostics/pipeline-metrics", RUN_SYSTEM, NOTHING),
          new Rule(GET, "/actuator", RUN_SYSTEM, NOTHING),
          new Rule(GET, "/actuator/health", RUN_SYSTEM, NOTHING),
          new Rule(GET, "/actuator/health/**", RUN_SYSTEM, NOTHING),
          new Rule(GET, "/actuator/info", RUN_SYSTEM, NOTHING),
          new Rule(GET, "/actuator/metrics", RUN_SYSTEM, NOTHING),
          new Rule(GET, "/actuator/metrics/{requiredMetricName}", RUN_SYSTEM, NOTHING));

  private AccessRules() {}
}
