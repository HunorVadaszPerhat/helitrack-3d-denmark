package dk.helitrack.domain.airspace;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Objects;
import java.util.Set;

/**
 * Scheduled UTC activity hours for an airspace volume (Sub-Task 2.5.1).
 *
 * <p>Supports permanent H24 volumes as well as weekday/time-of-day operating windows (e.g.
 * MON–FRI 07:00–17:00 UTC). Temporary NOTAM activations are layered on top in Sub-Task 2.5.6.
 */
public record ActivitySchedule(
    boolean alwaysActive,
    LocalTime activeFromUtc,
    LocalTime activeUntilUtc,
    Set<DayOfWeek> activeDays,
    String notes) {

  public ActivitySchedule {
    activeDays = activeDays == null ? Set.of() : Set.copyOf(activeDays);
    if (!alwaysActive && (activeFromUtc == null || activeUntilUtc == null)) {
      throw new IllegalArgumentException(
          "Non-H24 ActivitySchedule must specify activeFromUtc and activeUntilUtc");
    }
    if (notes == null || notes.isBlank()) {
      throw new IllegalArgumentException("ActivitySchedule notes must not be blank");
    }
  }

  public static ActivitySchedule h24() {
    return new ActivitySchedule(true, null, null, Set.of(), "H24");
  }

  /** Returns {@code true} if this volume is scheduled active at the given UTC instant. */
  public boolean isActiveAt(Instant instant) {
    Objects.requireNonNull(instant, "instant must not be null");
    if (alwaysActive) {
      return true;
    }
    ZonedDateTime utc = instant.atZone(ZoneOffset.UTC);
    if (!activeDays.isEmpty() && !activeDays.contains(utc.getDayOfWeek())) {
      return false;
    }
    LocalTime time = utc.toLocalTime();
    if (!activeUntilUtc.isBefore(activeFromUtc)) {
      return !time.isBefore(activeFromUtc) && !time.isAfter(activeUntilUtc);
    }
    // Overnight window crossing 00:00 UTC (e.g. 22:00–05:00 UTC).
    return !time.isBefore(activeFromUtc) || !time.isAfter(activeUntilUtc);
  }
}
