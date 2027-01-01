package dk.helitrack.domain.airpicture;

import dk.helitrack.domain.airpicture.CorrelationResult.Outcome;
import dk.helitrack.domain.model.AltitudeUnit;
import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.model.SurveillanceSource;
import dk.helitrack.domain.obstacle.Utm32Projection;
import dk.helitrack.domain.obstacle.Utm32Projection.Utm32Point;
import dk.helitrack.domain.prediction.KalmanTrackFilter;
import dk.helitrack.domain.prediction.KalmanTrackState;
import dk.helitrack.domain.prediction.MeasurementNoise;
import dk.helitrack.domain.prediction.PositionMeasurement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Decides which plots from different sensors belong to the same aircraft, and gives every aircraft
 * one stable system track number (Sub-Task 3.3.1; {@code HT-RAP-01}, {@code HT-SUR-03}).
 *
 * <ol>
 *   <li><strong>By address.</strong> A plot with a known ICAO address joins the track of that
 *       address. Nothing else is asked: the address is the aircraft's identity.
 *   <li><strong>By position, velocity and altitude.</strong> A plot without an address, or the
 *       first plot of a new address, is compared with where every candidate track should be at the
 *       time of the plot.
 *   <li><strong>New track.</strong> If nothing fits. Without an address the track stays tentative,
 *       without a number, until {@value #PLOTS_TO_CONFIRM} plots agree, so that a single false echo
 *       never uses up a number.
 * </ol>
 *
 * <p>When two explanations are almost equally likely, the plot is held back rather than guessed: a
 * missed update costs one radar turn, a swapped track gives a pilot's identity to someone else.
 *
 * <p>Live, simulated and replayed plots never share a track (Design Rule 6). Instances are
 * thread-safe.
 */
public final class TrackCorrelator {

  /** Plots without an address needed before a tentative track gets a number. */
  public static final int PLOTS_TO_CONFIRM = 3;

  /** An aircraft with an address keeps its number through gaps in coverage up to this long. */
  public static final Duration ADDRESSED_DROP_AFTER = Duration.ofMinutes(5);

  /** Without an address only the predicted position can find the aircraft again. */
  public static final Duration UNADDRESSED_DROP_AFTER = Duration.ofSeconds(60);

  public static final Duration TENTATIVE_DROP_AFTER = Duration.ofSeconds(30);

  /** Highest number that fits the 16 bits of ASTERIX item I062/040. */
  public static final int MAX_TRACK_NUMBER = 65_535;

  /** A prediction across a longer gap is too uncertain to recognise an aircraft by. */
  private static final double MAX_PREDICTION_SECONDS = 60.0;

  /** One sensor sees one aircraft once per look, so a second plot this soon is another aircraft. */
  private static final double MIN_REVISIT_SECONDS = 1.0;

  /** An address match this far outside the prediction is a jump, not noise (0.5 NM). */
  private static final double JUMP_METRES = 926.0;

  /** With nothing but jumps for this long, the aircraft really is where the jumps say. */
  private static final double REANCHOR_AFTER_SECONDS = 15.0;

  /**
   * A reported velocity older than this no longer describes the aircraft. Three turns of the
   * slowest radar.
   */
  private static final double MAX_VELOCITY_AGE_SECONDS = 36.0;

  /** Acceleration a helicopter can reach in a brisk turn, m/s² (1 sigma). */
  private static final double MANOEUVRE_SIGMA_MPS2 = 3.0;

  private static final double VERTICAL_ACCEL_SIGMA_MPS2 = 0.5;
  private static final double VELOCITY_SIGMA_MPS = 5.0;
  private static final double ALTITUDE_SIGMA_METRES = 30.0;
  private static final double UNKNOWN_ALTITUDE_SIGMA_METRES = 1e5;

  /** 99.9% chi-squared limits, indexed by the number of compared values (2 = position only). */
  private static final double[] GATE = {0, 0, 13.82, 16.27, 18.47, 20.52};

  /**
   * Smallest lead of the best explanation over the next one. Costs are minus twice a log
   * likelihood, so 9.2 means "at least 100 times more likely".
   */
  private static final double DECISION_MARGIN = 9.2;

  /** Tracks farther away than this cannot match, whatever the velocity. Saves the full test. */
  private static final double COARSE_GATE_METRES = 20_000.0;

  private final Clock clock;
  private final List<Track> tracks = new ArrayList<>();
  private final Map<AddressKey, Track> byAddress = new HashMap<>();
  private final Set<Integer> numbersInUse = new HashSet<>();
  private int lastNumber = 0;

  /** The clock decides when a silent track is dropped; matching uses the times in the plots. */
  public TrackCorrelator(Clock clock) {
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  /** Correlates a single plot. See {@link #correlate(List)}. */
  public CorrelationResult correlate(SensorPlot plot) {
    return correlate(List.of(plot)).getFirst();
  }

  /**
   * Correlates the plots of one look of one sensor, for example one turn of a radar. Plots that
   * arrive together should be passed together: each track can then take only its own plot.
   *
   * @return one result per plot, in the same order
   */
  public synchronized List<CorrelationResult> correlate(List<SensorPlot> plots) {
    Instant now = clock.instant();
    dropSilentTracks(now);

    CorrelationResult[] results = new CorrelationResult[plots.size()];
    List<Candidate> newAddresses = new ArrayList<>();
    List<Candidate> withoutAddress = new ArrayList<>();
    for (int i = 0; i < plots.size(); i++) {
      SensorPlot plot = plots.get(i);
      Candidate candidate = new Candidate(i, plot, project(plot));
      Track known = plot.icao24() == null ? null : byAddress.get(AddressKey.of(plot));
      if (known != null) {
        known.accept(candidate, now);
        results[i] = CorrelationResult.of(Outcome.MATCHED_BY_ADDRESS, known.number);
      } else if (plot.icao24() != null) {
        newAddresses.add(candidate);
      } else {
        withoutAddress.add(candidate);
      }
    }
    correlateNewAddresses(newAddresses, results, now);
    correlateWithoutAddress(withoutAddress, results, now);
    return List.of(results);
  }

  /** Returns all numbered tracks; tentative ones are left out. */
  public synchronized List<SystemTrack> tracks() {
    Instant now = clock.instant();
    dropSilentTracks(now);
    return tracks.stream().filter(Track::isNumbered).map(track -> track.view(now)).toList();
  }

  /**
   * Handles the first plot of each address. A radar may already follow the aircraft without knowing
   * who it is; then that track learns its address and keeps its number.
   */
  private void correlateNewAddresses(
      List<Candidate> candidates, CorrelationResult[] results, Instant now) {
    Map<Candidate, Match> matches = new HashMap<>();
    List<Candidate> unmatched = candidates;
    for (boolean numbered : new boolean[] {true, false}) {
      Map<Candidate, Match> found =
          assign(unmatched, track -> track.isNumbered() == numbered && track.icao24 == null);
      matches.putAll(found);
      unmatched = unmatched.stream().filter(candidate -> !found.containsKey(candidate)).toList();
    }

    for (Candidate candidate : candidates) {
      AddressKey key = AddressKey.of(candidate.plot);
      Track track = byAddress.get(key); // Set if the same new address came twice in this list.
      if (track == null) {
        Match match = matches.get(candidate);
        if (match == null || match.isAmbiguous()) {
          track = start(candidate, now);
        } else {
          track = match.track;
          track.accept(candidate, now);
        }
        track.icao24 = candidate.plot.icao24();
        byAddress.put(key, track);
      } else {
        track.accept(candidate, now);
      }
      boolean isNew = !track.isNumbered();
      if (isNew) {
        track.number = nextNumber();
      }
      results[candidate.index] =
          CorrelationResult.of(
              isNew ? Outcome.NEW_TRACK : Outcome.MATCHED_BY_POSITION, track.number);
    }
  }

  private void correlateWithoutAddress(
      List<Candidate> candidates, CorrelationResult[] results, Instant now) {
    List<Candidate> unmatched = candidates;
    // Numbered tracks choose first: a stray tentative track must not win plots from a real one.
    for (boolean numbered : new boolean[] {true, false}) {
      Map<Candidate, Match> found = assign(unmatched, track -> track.isNumbered() == numbered);
      found.forEach(
          (candidate, match) -> {
            if (match.isAmbiguous()) {
              results[candidate.index] = CorrelationResult.withoutNumber(Outcome.AMBIGUOUS);
              return;
            }
            Track track = match.track;
            track.accept(candidate, now);
            if (!numbered && track.plots >= PLOTS_TO_CONFIRM) {
              track.number = nextNumber();
            }
            results[candidate.index] =
                track.isNumbered()
                    ? CorrelationResult.of(
                        numbered ? Outcome.MATCHED_BY_POSITION : Outcome.NEW_TRACK, track.number)
                    : CorrelationResult.withoutNumber(Outcome.TENTATIVE);
          });
      unmatched = unmatched.stream().filter(candidate -> !found.containsKey(candidate)).toList();
    }
    for (Candidate candidate : unmatched) {
      start(candidate, now);
      results[candidate.index] = CorrelationResult.withoutNumber(Outcome.TENTATIVE);
    }
  }

  /**
   * Gives plots to tracks, most likely pair first, each plot and each track at most once.
   *
   * @return a match for every plot that fits a track, in the order found; plots that fit none are
   *     missing
   */
  private Map<Candidate, Match> assign(List<Candidate> candidates, Predicate<Track> eligible) {
    Map<Candidate, Map<Track, Double>> costs = new HashMap<>();
    List<Pairing> pairings = new ArrayList<>();
    for (Candidate candidate : candidates) {
      for (Track track : tracks) {
        if (eligible.test(track)
            && track.provenance == candidate.plot.sensor().provenance()
            && !track.wasJustSeenBy(candidate.plot)) {
          double cost = track.cost(candidate);
          if (cost < Double.POSITIVE_INFINITY) {
            costs.computeIfAbsent(candidate, key -> new HashMap<>()).put(track, cost);
            pairings.add(new Pairing(candidate, track, cost));
          }
        }
      }
    }
    pairings.sort(Comparator.comparingDouble(Pairing::cost));

    Map<Candidate, Match> matches = new LinkedHashMap<>();
    Map<Track, Candidate> owners = new HashMap<>();
    for (Pairing pairing : pairings) {
      if (!matches.containsKey(pairing.candidate) && !owners.containsKey(pairing.track)) {
        matches.put(pairing.candidate, new Match(pairing.track));
        owners.put(pairing.track, pairing.candidate);
      }
    }

    // Check every pair against the other ways to explain the same plots.
    Set<Candidate> ambiguous = new HashSet<>();
    for (Pairing other : pairings) {
      Match chosen = matches.get(other.candidate);
      Candidate owner = owners.get(other.track);
      if (chosen != null && chosen.track == other.track) {
        continue;
      }
      // Cost of giving this plot to the other track, compared with the chosen solution.
      double extra = other.cost;
      if (chosen != null) {
        extra -= costs.get(other.candidate).get(chosen.track);
      }
      if (owner != null) {
        extra -= costs.get(owner).get(other.track);
        if (chosen != null) { // The two plots would trade places.
          extra += costs.get(owner).getOrDefault(chosen.track, Double.POSITIVE_INFINITY);
        }
      }
      if (extra < DECISION_MARGIN) {
        ambiguous.add(other.candidate);
        if (owner != null) {
          ambiguous.add(owner);
        }
      }
    }
    ambiguous.forEach(candidate -> matches.put(candidate, Match.AMBIGUOUS));
    return matches;
  }

  private Track start(Candidate candidate, Instant now) {
    Track track = new Track(candidate.plot.sensor().provenance());
    track.accept(candidate, now);
    tracks.add(track); // Last, so that a failure above leaves no half-built track behind.
    return track;
  }

  private void dropSilentTracks(Instant now) {
    tracks.removeIf(
        track -> {
          Duration limit =
              track.icao24 != null
                  ? ADDRESSED_DROP_AFTER
                  : track.isNumbered() ? UNADDRESSED_DROP_AFTER : TENTATIVE_DROP_AFTER;
          if (Duration.between(track.lastSeenAt, now).compareTo(limit) <= 0) {
            return false;
          }
          if (track.icao24 != null) {
            byAddress.remove(new AddressKey(track.provenance, track.icao24));
          }
          numbersInUse.remove(track.number);
          return true;
        });
  }

  /** Counts up and wraps around, so that a freed number comes back as late as possible. */
  private int nextNumber() {
    if (numbersInUse.size() >= MAX_TRACK_NUMBER) {
      throw new IllegalStateException("All system track numbers are in use");
    }
    do {
      lastNumber = lastNumber % MAX_TRACK_NUMBER + 1;
    } while (!numbersInUse.add(lastNumber));
    return lastNumber;
  }

  private static Utm32Point project(SensorPlot plot) {
    return Utm32Projection.wgs84ToUtm32(
        plot.position().latitudeDegrees(), plot.position().longitudeDegrees());
  }

  private static double secondsBetween(Instant from, Instant to) {
    return Duration.between(from, to).toNanos() / 1e9;
  }

  private record AddressKey(DataProvenance provenance, Icao24 icao24) {
    static AddressKey of(SensorPlot plot) {
      return new AddressKey(plot.sensor().provenance(), plot.icao24());
    }
  }

  private record Candidate(int index, SensorPlot plot, Utm32Point point) {}

  private record Pairing(Candidate candidate, Track track, double cost) {}

  /** The track chosen for a plot, or {@link #AMBIGUOUS}. */
  private record Match(Track track) {
    static final Match AMBIGUOUS = new Match(null);

    boolean isAmbiguous() {
      return track == null;
    }
  }

  /** One aircraft, with just enough motion state to recognise its next plot. */
  private static final class Track {

    private final DataProvenance provenance;
    private final Map<SurveillanceSource, Instant> lastPlotBySensor = new HashMap<>();
    private final Map<SurveillanceSource, Instant> lastSeenBySensor = new HashMap<>();
    private KalmanTrackFilter filter;
    private KalmanTrackState estimate;
    private Instant lastUsedPlot;
    private Instant lastSeenAt;
    private boolean altitudeKnown;
    private SensorPlot lastVelocityPlot;
    private Icao24 icao24;
    private int number;
    private int plots;

    Track(DataProvenance provenance) {
      this.provenance = provenance;
    }

    boolean isNumbered() {
      return number != 0;
    }

    boolean wasJustSeenBy(SensorPlot plot) {
      Instant last = lastPlotBySensor.get(plot.sensor());
      return last != null && Math.abs(secondsBetween(last, plot.time())) < MIN_REVISIT_SECONDS;
    }

    SystemTrack view(Instant now) {
      Set<SurveillanceSource> active =
          lastSeenBySensor.entrySet().stream()
              .filter(
                  seen ->
                      Duration.between(seen.getValue(), now).compareTo(Duration.ofMinutes(1)) <= 0)
              .map(Map.Entry::getKey)
              .collect(Collectors.toSet());
      return new SystemTrack(number, Optional.ofNullable(icao24), active, estimate);
    }

    /**
     * How badly the plot fits this track, or infinity if it cannot belong to it. Each difference is
     * divided by the error we expect in it, so metres, m/s and feet can be added up.
     */
    double cost(Candidate candidate) {
      SensorPlot plot = candidate.plot;
      if (Math.abs(candidate.point.eastingMetres() - estimate.eastingMetres()) > COARSE_GATE_METRES
          || Math.abs(candidate.point.northingMetres() - estimate.northingMetres())
              > COARSE_GATE_METRES) {
        return Double.POSITIVE_INFINITY;
      }
      double dt = secondsBetween(estimate.timestamp(), plot.time());
      if (Math.abs(dt) > MAX_PREDICTION_SECONDS) {
        return Double.POSITIVE_INFINITY;
      }

      KalmanTrackState there = dt > 0 ? filter.predictTo(plot.time()) : estimate;
      double back = Math.min(dt, 0.0); // A late plot is compared with where the track came from.
      double backSigma = 0.5 * MANOEUVRE_SIGMA_MPS2 * back * back - VELOCITY_SIGMA_MPS * back;
      double plotVariance = square(plot.horizontalSigmaMetres()) + square(backSigma);
      double eastVariance = square(there.sigmaEastMetres()) + plotVariance;
      double northVariance = square(there.sigmaNorthMetres()) + plotVariance;
      double misfit =
          square(candidate.point.eastingMetres() - there.eastingMetres() - there.vxMps() * back)
                  / eastVariance
              + square(
                      candidate.point.northingMetres()
                          - there.northingMetres()
                          - there.vyMps() * back)
                  / northVariance;
      int compared = 2;

      double velocityAge =
          lastVelocityPlot == null
              ? Double.POSITIVE_INFINITY
              : Math.abs(secondsBetween(lastVelocityPlot.time(), plot.time()));
      if (plot.hasVelocity() && velocityAge <= MAX_VELOCITY_AGE_SECONDS) {
        double variance =
            2 * square(VELOCITY_SIGMA_MPS) + square(MANOEUVRE_SIGMA_MPS2 * velocityAge);
        misfit +=
            (square(eastSpeed(plot) - eastSpeed(lastVelocityPlot))
                    + square(northSpeed(plot) - northSpeed(lastVelocityPlot)))
                / variance;
        compared += 2;
      }
      if (plot.pressureAltitude() != null && altitudeKnown) {
        double variance = square(there.sigmaAltMetres()) + square(ALTITUDE_SIGMA_METRES);
        misfit += square(altitudeMetres(plot) - there.altitudeMslMetres()) / variance;
        compared += 1;
      }
      if (misfit > GATE[compared]) {
        return Double.POSITIVE_INFINITY;
      }
      // A vague track fits many plots a little, so its width counts against it. A value that could
      // not be compared counts as an average fit, so that knowing less is never an advantage.
      return misfit + (5 - compared) + Math.log(eastVariance * northVariance);
    }

    void accept(Candidate candidate, Instant now) {
      SensorPlot plot = candidate.plot;
      plots++;
      lastSeenAt = now;
      lastSeenBySensor.put(plot.sensor(), now);
      lastPlotBySensor.merge(plot.sensor(), plot.time(), (a, b) -> a.isAfter(b) ? a : b);

      double gap = filter == null ? 0.0 : secondsBetween(lastUsedPlot, plot.time());
      if (filter != null && gap <= MAX_PREDICTION_SECONDS && isJump(candidate)) {
        if (gap <= REANCHOR_AFTER_SECONDS) {
          return; // Same aircraft, but its position is not believed (yet).
        }
        filter = null;
      }
      if (filter == null || gap > MAX_PREDICTION_SECONDS) {
        filter =
            new KalmanTrackFilter(
                MANOEUVRE_SIGMA_MPS2, VERTICAL_ACCEL_SIGMA_MPS2, Double.MAX_VALUE);
        altitudeKnown = false;
        lastVelocityPlot = null;
      }
      update(plot);
    }

    private boolean isJump(Candidate candidate) {
      KalmanTrackState there = filter.predictTo(candidate.plot.time());
      double distance =
          Math.hypot(
              candidate.point.eastingMetres() - there.eastingMetres(),
              candidate.point.northingMetres() - there.northingMetres());
      double sigma =
          Math.sqrt(
              square(Math.max(there.sigmaEastMetres(), there.sigmaNorthMetres()))
                  + square(candidate.plot.horizontalSigmaMetres()));
      return distance > JUMP_METRES && square(distance / sigma) > GATE[2];
    }

    private void update(SensorPlot plot) {
      boolean hasAltitude = plot.pressureAltitude() != null;
      double altitude =
          hasAltitude ? altitudeMetres(plot) : estimate == null ? 0.0 : estimate.altitudeMslMetres();
      boolean used =
          filter
              .update(
                  new PositionMeasurement(
                      plot.position().latitudeDegrees(),
                      plot.position().longitudeDegrees(),
                      altitude,
                      plot.hasVelocity() ? plot.groundSpeed().inMetresPerSecond() : null,
                      plot.hasVelocity() ? plot.trueTrack().inDegrees() : null,
                      new MeasurementNoise(
                          plot.horizontalSigmaMetres(),
                          hasAltitude
                              ? MeasurementNoise.DEFAULT_VERTICAL_SIGMA_METRES
                              : UNKNOWN_ALTITUDE_SIGMA_METRES),
                      plot.time()))
              .accepted();
      if (!used) {
        return; // Older than the estimate: the plot proves presence but adds no position.
      }
      estimate = filter.currentState();
      lastUsedPlot = plot.time();
      altitudeKnown |= hasAltitude;
      if (plot.hasVelocity()) {
        lastVelocityPlot = plot;
      }
    }

    private static double altitudeMetres(SensorPlot plot) {
      return plot.pressureAltitude().toUnit(AltitudeUnit.METRES).value();
    }

    private static double eastSpeed(SensorPlot plot) {
      return plot.groundSpeed().inMetresPerSecond() * Math.sin(plot.trueTrack().inRadians());
    }

    private static double northSpeed(SensorPlot plot) {
      return plot.groundSpeed().inMetresPerSecond() * Math.cos(plot.trueTrack().inRadians());
    }

    private static double square(double value) {
      return value * value;
    }
  }
}
