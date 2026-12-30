package dk.helitrack.domain.prediction;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe surveillance track life-cycle manager handling {@code TENTATIVE -> CONFIRMED ->
 * COASTING -> DROPPED} transitions, Kalman prediction during coasting, growing 95% uncertainty
 * ellipses, and re-acquisition when offshore platform receivers pick up a coasting helicopter
 * (Sub-Task 2.7.3; Scenario S1; {@code HT-PRD-01}).
 */
public final class TrackLifecycleManager {

  private static final class ManagedTrack {
    final String icao24;
    final KalmanTrackFilter filter = new KalmanTrackFilter();
    TrackLifecyclePhase phase = TrackLifecyclePhase.TENTATIVE;
    Instant lastReportedAt;

    ManagedTrack(String icao24) {
      this.icao24 = icao24;
    }
  }

  private final TrackLifecyclePolicy policy;
  private final Map<String, ManagedTrack> activeTracks = new ConcurrentHashMap<>();

  public TrackLifecycleManager() {
    this(TrackLifecyclePolicy.defaultPolicy());
  }

  public TrackLifecycleManager(TrackLifecyclePolicy policy) {
    this.policy = Objects.requireNonNull(policy, "policy must not be null");
  }

  /**
   * Ingests a new surveillance {@link PositionMeasurement} for {@code icao24} and returns a {@link
   * TrackLifecycleEvent} if a life-cycle transition occurred.
   */
  public Optional<TrackLifecycleEvent> ingest(String icao24, PositionMeasurement measurement) {
    if (icao24 == null || icao24.isBlank()) {
      throw new IllegalArgumentException("icao24 must not be blank");
    }
    Objects.requireNonNull(measurement, "measurement must not be null");
    String key = icao24.trim().toUpperCase();

    boolean[] created = {false};
    ManagedTrack track =
        activeTracks.computeIfAbsent(
            key,
            k -> {
              created[0] = true;
              return new ManagedTrack(k);
            });

    synchronized (track) {
      KalmanUpdateOutcome outcome = track.filter.update(measurement);
      if (!outcome.accepted()) {
        // Gated outlier does not refresh lastReportedAt or promote/re-acquire the track.
        return Optional.empty();
      }

      track.lastReportedAt = measurement.timestamp();
      KalmanTrackState state = outcome.state();
      UncertaintyEllipse ellipse =
          UncertaintyEllipse.fromSigmas95(state.sigmaEastMetres(), state.sigmaNorthMetres());

      if (created[0]) {
        if (policy.minUpdatesToConfirm() == 1) {
          track.phase = TrackLifecyclePhase.CONFIRMED;
          return Optional.of(
              new TrackLifecycleEvent(
                  key,
                  null,
                  TrackLifecyclePhase.CONFIRMED,
                  measurement.timestamp(),
                  state,
                  ellipse,
                  "Track created and immediately confirmed"));
        }
        track.phase = TrackLifecyclePhase.TENTATIVE;
        return Optional.of(
            new TrackLifecycleEvent(
                key,
                null,
                TrackLifecyclePhase.TENTATIVE,
                measurement.timestamp(),
                state,
                ellipse,
                "Initial tentative track detection"));
      }

      if (track.phase == TrackLifecyclePhase.TENTATIVE
          && state.acceptedUpdates() >= policy.minUpdatesToConfirm()) {
        track.phase = TrackLifecyclePhase.CONFIRMED;
        return Optional.of(
            new TrackLifecycleEvent(
                key,
                TrackLifecyclePhase.TENTATIVE,
                TrackLifecyclePhase.CONFIRMED,
                measurement.timestamp(),
                state,
                ellipse,
                "Track confirmed after " + state.acceptedUpdates() + " consistent updates"));
      }

      if (track.phase == TrackLifecyclePhase.COASTING) {
        track.phase = TrackLifecyclePhase.CONFIRMED;
        return Optional.of(
            new TrackLifecycleEvent(
                key,
                TrackLifecyclePhase.COASTING,
                TrackLifecyclePhase.CONFIRMED,
                measurement.timestamp(),
                state,
                ellipse,
                "Coasting track re-acquired by surveillance sensor"));
      }

      return Optional.empty();
    }
  }

  /**
   * Advances surveillance time to {@code now}, transitioning silent tracks into {@code COASTING}
   * and terminating tracks that exceed {@link TrackLifecyclePolicy#dropAfter()} with a {@code
   * DROPPED} event.
   */
  public List<TrackLifecycleEvent> advanceTime(Instant now) {
    Objects.requireNonNull(now, "now must not be null");
    List<TrackLifecycleEvent> events = new ArrayList<>();
    List<String> keysToRemove = new ArrayList<>();

    for (ManagedTrack track : activeTracks.values()) {
      synchronized (track) {
        if (track.lastReportedAt == null) {
          continue;
        }
        Duration silence = Duration.between(track.lastReportedAt, now);
        if (silence.isNegative()) {
          continue;
        }

        if (track.phase == TrackLifecyclePhase.TENTATIVE
            && silence.compareTo(policy.tentativeDropAfter()) >= 0) {
          KalmanTrackState coasted = track.filter.predictTo(now);
          UncertaintyEllipse ellipse =
              UncertaintyEllipse.fromSigmas95(
                  coasted.sigmaEastMetres(), coasted.sigmaNorthMetres());
          track.phase = TrackLifecyclePhase.DROPPED;
          keysToRemove.add(track.icao24);
          events.add(
              new TrackLifecycleEvent(
                  track.icao24,
                  TrackLifecyclePhase.TENTATIVE,
                  TrackLifecyclePhase.DROPPED,
                  now,
                  coasted,
                  ellipse,
                  "Tentative track dropped after " + silence.toSeconds() + " s without confirmation"));
        } else if (track.phase == TrackLifecyclePhase.CONFIRMED
            && silence.compareTo(policy.dropAfter()) >= 0) {
          KalmanTrackState coasted = track.filter.predictTo(now);
          UncertaintyEllipse ellipse =
              UncertaintyEllipse.fromSigmas95(
                  coasted.sigmaEastMetres(), coasted.sigmaNorthMetres());
          track.phase = TrackLifecyclePhase.DROPPED;
          keysToRemove.add(track.icao24);
          events.add(
              new TrackLifecycleEvent(
                  track.icao24,
                  TrackLifecyclePhase.CONFIRMED,
                  TrackLifecyclePhase.DROPPED,
                  now,
                  coasted,
                  ellipse,
                  "Track dropped after " + silence.toSeconds() + " s without surveillance reports"));
        } else if (track.phase == TrackLifecyclePhase.CONFIRMED
            && silence.compareTo(policy.coastAfter()) >= 0) {
          KalmanTrackState coasted = track.filter.predictTo(now);
          UncertaintyEllipse ellipse =
              UncertaintyEllipse.fromSigmas95(
                  coasted.sigmaEastMetres(), coasted.sigmaNorthMetres());
          track.phase = TrackLifecyclePhase.COASTING;
          events.add(
              new TrackLifecycleEvent(
                  track.icao24,
                  TrackLifecyclePhase.CONFIRMED,
                  TrackLifecyclePhase.COASTING,
                  now,
                  coasted,
                  ellipse,
                  "Track entered coasting after " + silence.toSeconds() + " s without reports"));
        } else if (track.phase == TrackLifecyclePhase.COASTING
            && silence.compareTo(policy.dropAfter()) >= 0) {
          KalmanTrackState coasted = track.filter.predictTo(now);
          UncertaintyEllipse ellipse =
              UncertaintyEllipse.fromSigmas95(
                  coasted.sigmaEastMetres(), coasted.sigmaNorthMetres());
          track.phase = TrackLifecyclePhase.DROPPED;
          keysToRemove.add(track.icao24);
          events.add(
              new TrackLifecycleEvent(
                  track.icao24,
                  TrackLifecyclePhase.COASTING,
                  TrackLifecyclePhase.DROPPED,
                  now,
                  coasted,
                  ellipse,
                  "Coasting track dropped after " + silence.toSeconds() + " s coasting limit"));
        }
      }
    }

    for (String key : keysToRemove) {
      activeTracks.remove(key);
    }
    return events;
  }

  /** Returns the current live or extrapolated snapshot of {@code icao24} at {@code now}. */
  public Optional<ManagedTrackSnapshot> snapshot(String icao24, Instant now) {
    Objects.requireNonNull(now, "now must not be null");
    if (icao24 == null || icao24.isBlank()) {
      return Optional.empty();
    }
    ManagedTrack track = activeTracks.get(icao24.trim().toUpperCase());
    if (track == null) {
      return Optional.empty();
    }
    synchronized (track) {
      if (track.lastReportedAt == null) {
        return Optional.empty();
      }
      KalmanTrackState state = track.filter.predictTo(now);
      UncertaintyEllipse ellipse =
          UncertaintyEllipse.fromSigmas95(state.sigmaEastMetres(), state.sigmaNorthMetres());
      Duration silence = Duration.between(track.lastReportedAt, now);
      if (silence.isNegative()) {
        silence = Duration.ZERO;
      }
      return Optional.of(
          new ManagedTrackSnapshot(
              track.icao24,
              track.phase,
              state,
              ellipse,
              track.lastReportedAt,
              silence,
              track.phase == TrackLifecyclePhase.COASTING));
    }
  }

  /** Returns the number of currently active (non-dropped) tracks. */
  public int activeCount() {
    return activeTracks.size();
  }
}
