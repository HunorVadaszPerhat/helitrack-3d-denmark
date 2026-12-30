package dk.helitrack.domain.alert;

/**
 * Operational alert severity with default audio cue and escalation eligibility (Sub-Task 2.7.5).
 */
public enum AlertSeverity {
  ADVISORY("CHIME_SOFT", false),
  CAUTION("TONE_DOUBLE", false),
  CRITICAL("ALARM_CONTINUOUS", true);

  private final String defaultSoundCue;
  private final boolean escalatesWhenUnacknowledged;

  AlertSeverity(String defaultSoundCue, boolean escalatesWhenUnacknowledged) {
    this.defaultSoundCue = defaultSoundCue;
    this.escalatesWhenUnacknowledged = escalatesWhenUnacknowledged;
  }

  public String defaultSoundCue() {
    return defaultSoundCue;
  }

  public boolean escalatesWhenUnacknowledged() {
    return escalatesWhenUnacknowledged;
  }
}
