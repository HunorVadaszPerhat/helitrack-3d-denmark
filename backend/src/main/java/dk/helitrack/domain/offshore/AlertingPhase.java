package dk.helitrack.domain.offshore;

/** The three phases of the alerting service for an aircraft, with their codes (Sub-Task 3.5.3). */
public enum AlertingPhase {
  /** Nobody knows whether the aircraft is safe. */
  UNCERTAINTY("INCERFA"),
  /** There is reason to fear that it is not. */
  ALERT("ALERFA"),
  /** It is reasonably certain that it needs help at once. */
  DISTRESS("DETRESFA");

  private final String code;

  AlertingPhase(String code) {
    this.code = code;
  }

  public String code() {
    return code;
  }
}
