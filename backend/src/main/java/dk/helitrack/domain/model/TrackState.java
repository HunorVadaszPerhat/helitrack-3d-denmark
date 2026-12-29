package dk.helitrack.domain.model;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable per-aircraft, per-source track state enforcing monotonic position ordering and
 * staleness evaluation (HT-DOM-03).
 *
 * <p>Invariant: applying a late ({@code timeOfApplicability < latest}) or duplicate ({@code
 * timeOfApplicability == latest}) report for the same aircraft and source never replaces {@link
 * #latestReport()} and never moves the track backward in time.
 */
public record TrackState(
    Icao24 icao24,
    SurveillanceSource source,
    PositionReport latestReport,
    Callsign lastKnownCallsign,
    Squawk lastKnownSquawk,
    long acceptedCount,
    long rejectedLateCount,
    long rejectedDuplicateCount) {

  /** Default age threshold beyond which a track is classified STALE (matches 1.5.4 / HT-HMI-01). */
  public static final Duration DEFAULT_STALE_THRESHOLD = Duration.ofSeconds(60);

  public TrackState {
    Objects.requireNonNull(icao24, "icao24 must not be null");
    Objects.requireNonNull(source, "source must not be null");
    Objects.requireNonNull(latestReport, "latestReport must not be null");
    if (!icao24.equals(latestReport.icao24()) || !source.equals(latestReport.source())) {
      throw new DomainValidationException(
          RejectionCause.MISMATCHED_TRACK_KEY,
          "TrackState key (icao24, source) must match latestReport");
    }
    if (acceptedCount < 1 || rejectedLateCount < 0 || rejectedDuplicateCount < 0) {
      throw new IllegalArgumentException("TrackState counters must be valid non-negative counts");
    }
  }

  /** Initializes a new track from its first validated {@link PositionReport}. */
  public static TrackState initialize(PositionReport firstReport) {
    Objects.requireNonNull(firstReport, "firstReport must not be null");
    return new TrackState(
        firstReport.icao24(),
        firstReport.source(),
        firstReport,
        firstReport.callsign(),
        firstReport.squawk(),
        1L,
        0L,
        0L);
  }

  /**
   * Applies an incoming {@link PositionReport} using strict time-of-applicability ordering
   * (HT-DOM-03).
   *
   * <ul>
   *   <li>Mismatched {@code (icao24, source)} → {@link UpdateOutcome#REJECTED_MISMATCHED_KEY}
   *   <li>{@code report.timeOfApplicability() < latest} → {@link UpdateOutcome#REJECTED_LATE}
   *   <li>{@code report.timeOfApplicability() == latest} → {@link UpdateOutcome#REJECTED_DUPLICATE}
   *   <li>{@code report.timeOfApplicability() > latest} → {@link UpdateOutcome#ACCEPTED}
   * </ul>
   */
  public TrackUpdateResult apply(PositionReport report) {
    Objects.requireNonNull(report, "report must not be null");
    if (!icao24.equals(report.icao24()) || !source.equals(report.source())) {
      return new TrackUpdateResult(this, UpdateOutcome.REJECTED_MISMATCHED_KEY);
    }

    int comparison = report.timeOfApplicability().compareTo(latestReport.timeOfApplicability());
    if (comparison < 0) {
      TrackState updated =
          new TrackState(
              icao24,
              source,
              latestReport,
              lastKnownCallsign,
              lastKnownSquawk,
              acceptedCount,
              rejectedLateCount + 1L,
              rejectedDuplicateCount);
      return new TrackUpdateResult(updated, UpdateOutcome.REJECTED_LATE);
    }
    if (comparison == 0) {
      TrackState updated =
          new TrackState(
              icao24,
              source,
              latestReport,
              lastKnownCallsign,
              lastKnownSquawk,
              acceptedCount,
              rejectedLateCount,
              rejectedDuplicateCount + 1L);
      return new TrackUpdateResult(updated, UpdateOutcome.REJECTED_DUPLICATE);
    }

    Callsign effectiveCallsign =
        report.callsign() != null ? report.callsign() : lastKnownCallsign;
    Squawk effectiveSquawk = report.squawk() != null ? report.squawk() : lastKnownSquawk;
    TrackState updated =
        new TrackState(
            icao24,
            source,
            report,
            effectiveCallsign,
            effectiveSquawk,
            acceptedCount + 1L,
            rejectedLateCount,
            rejectedDuplicateCount);
    return new TrackUpdateResult(updated, UpdateOutcome.ACCEPTED);
  }

  /** Time of applicability of the latest accepted position report. */
  public Instant lastPositionTime() {
    return latestReport.timeOfApplicability();
  }

  /** Age of the latest accepted position at {@code referenceNow}. */
  public Duration dataAgeAt(Instant referenceNow) {
    return latestReport.ageAt(referenceNow);
  }

  /** Evaluates staleness at {@code referenceNow} using {@link #DEFAULT_STALE_THRESHOLD} (60 s). */
  public TrackFreshness freshnessAt(Instant referenceNow) {
    return freshnessAt(referenceNow, DEFAULT_STALE_THRESHOLD);
  }

  /**
   * Evaluates whether this track is {@link TrackFreshness#STALE} (data age strictly exceeds {@code
   * staleThreshold}) or {@link TrackFreshness#FRESH} at {@code referenceNow}.
   */
  public TrackFreshness freshnessAt(Instant referenceNow, Duration staleThreshold) {
    if (staleThreshold == null || staleThreshold.isNegative() || staleThreshold.isZero()) {
      throw new IllegalArgumentException("staleThreshold must be a positive duration");
    }
    return dataAgeAt(referenceNow).compareTo(staleThreshold) > 0
        ? TrackFreshness.STALE
        : TrackFreshness.FRESH;
  }

  public Optional<Callsign> optionalLastKnownCallsign() {
    return Optional.ofNullable(lastKnownCallsign);
  }

  public Optional<Squawk> optionalLastKnownSquawk() {
    return Optional.ofNullable(lastKnownSquawk);
  }
}
