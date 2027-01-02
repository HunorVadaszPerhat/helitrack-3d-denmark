package dk.helitrack.application.traffic;

/**
 * Stable, machine-readable API error codes returned inside RFC 9457 Problem Details responses
 * (Sub-Task 1.5.1, HT-HMI-03).
 */
public enum ApiErrorCode {
  HT_INCOMPLETE_BOUNDING_BOX("incomplete-bounding-box", "Incomplete bounding box"),
  HT_INVALID_BOUNDING_BOX("invalid-bounding-box", "Invalid bounding box"),
  HT_INVALID_PROVENANCE("invalid-provenance", "Invalid provenance filter"),
  HT_INVALID_FRESHNESS("invalid-freshness", "Invalid freshness filter"),
  HT_INVALID_PARAMETER("invalid-parameter", "Invalid query parameter"),
  HT_TRACK_NOT_FOUND("track-not-found", "Track not found"),
  HT_TRACK_CHANGED("track-changed", "Track is a different aircraft"),
  HT_INVALID_IDENTITY_CHANGE("invalid-identity-change", "Invalid identity change"),
  HT_IDENTITY_LOG_UNAVAILABLE("identity-log-unavailable", "Identity record unavailable"),
  HT_INVALID_FLIGHT_PLAN("invalid-flight-plan", "Invalid flight plan"),
  HT_FLIGHT_NOT_FOUND("flight-not-found", "Flight not found"),
  HT_FLIGHT_CHANGED("flight-changed", "Flight was changed by somebody else"),
  HT_FLIGHT_STEP_REFUSED("flight-step-refused", "Step not possible now"),
  HT_FLIGHT_LOG_UNAVAILABLE("flight-log-unavailable", "Flight record unavailable"),
  HT_INVALID_LOG_ENTRY("invalid-log-entry", "Invalid log entry"),
  HT_HANDOVER_NOT_FOUND("handover-not-found", "Handover not found"),
  HT_HANDOVER_CHANGED("handover-changed", "Somebody else has handed over"),
  HT_NOT_SIGNED_IN("not-signed-in", "Sign in first"),
  HT_NOT_ALLOWED("not-allowed", "Not allowed for your role"),
  HT_SIGN_IN_UNAVAILABLE("sign-in-unavailable", "Access tokens cannot be checked now"),
  HT_AUDIT_UNAVAILABLE("audit-unavailable", "Audit trail unavailable"),
  HT_INVALID_EMERGENCY_ACCESS("invalid-emergency-access", "Invalid emergency access"),
  HT_EMERGENCY_ACCESS_NOT_FOUND("emergency-access-not-found", "Emergency access not found"),
  HT_EMERGENCY_ACCESS_REFUSED("emergency-access-refused", "Emergency access refused"),
  HT_EMERGENCY_ACCESS_UNAVAILABLE(
      "emergency-access-unavailable", "Emergency access unavailable");

  private static final String PROBLEM_TYPE_PREFIX = "https://helitrack.dk/problems/";

  private final String slug;
  private final String title;

  ApiErrorCode(String slug, String title) {
    this.slug = slug;
    this.title = title;
  }

  public String problemTypeUri() {
    return PROBLEM_TYPE_PREFIX + slug;
  }

  public String title() {
    return title;
  }
}
