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
  HT_IDENTITY_LOG_UNAVAILABLE("identity-log-unavailable", "Identity record unavailable");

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
