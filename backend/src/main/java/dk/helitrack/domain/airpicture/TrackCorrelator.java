package dk.helitrack.domain.airpicture;

import dk.helitrack.domain.airpicture.CorrelationResult.Outcome;
import dk.helitrack.domain.airpicture.FusionFilter.Measurement;
import dk.helitrack.domain.model.AltitudeUnit;
import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.model.SurveillanceSource;
import dk.helitrack.domain.obstacle.Utm32Projection;
import dk.helitrack.domain.obstacle.Utm32Projection.Utm32Point;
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
import java.util.function.Function;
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
 * <p>The plots of a track are fused by a {@link FusionFilter}. Its prediction is also what the next
 * plot is compared with, so better fusion means safer matching. Aircraft seen by a radar and by
 * ADS-B teach a {@link RadarBiasEstimator} how far that radar is off (Sub-Task 3.3.2).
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

  /**
   * The numbers after it are for aircraft that not everybody may know of, and for those that were
   * found without an address.
   */
  public static final int LAST_OPEN_NUMBER = 32_767;

  /** A prediction across a longer gap is too uncertain to recognise an aircraft by. */
  private static final double MAX_PREDICTION_SECONDS = 60.0;

  /** One sensor sees one aircraft once per look, so a second plot this soon is another aircraft. */
  private static final double MIN_REVISIT_SECONDS = 1.0;

  /** An address match this far outside the prediction is a jump, not noise (0.5 NM). */
  private static final double JUMP_METRES = 926.0;

  /** With nothing but jumps for this long, the aircraft really is where the jumps say. */
  private static final double REANCHOR_AFTER_SECONDS = 15.0;

  /** Margin in the comparison of two velocities, m/s (1 sigma). */
  private static final double VELOCITY_MARGIN_MPS = 5.0;

  private static final double ALTITUDE_SIGMA_METRES = 30.0;

  /** Usual rate of climb or descent of a helicopter, m/s (about 1,000 ft/min). */
  private static final double CLIMB_RATE_MPS = 5.0;

  /** A radar is compared with a satellite position at most this far away in time. */
  private static final double MAX_REFERENCE_AGE_SECONDS = 5.0;

  /** Acceleration that the comparison has to allow for meanwhile, m/s² (1 sigma). */
  private static final double MANOEUVRE_MPS2 = 3.0;

  /** 99.9% chi-squared limits, indexed by the number of compared values (2 = position only). */
  private static final double[] GATE = {0, 0, 13.82, 16.27, 18.47, 20.52};

  /**
   * Smallest lead of the best explanation over the next one. Costs are minus twice a log
   * likelihood, so 9.2 means "at least 100 times more likely".
   */
  private static final double DECISION_MARGIN = 9.2;

  /**
   * A track whose last plot is farther away than this cannot match, whatever its velocity. Checked
   * first, because predicting three models for every pair of plot and track is slow.
   */
  private static final double COARSE_GATE_METRES = 20_000.0;

  private final Clock clock;
  private final List<Track> tracks = new ArrayList<>();
  private final Map<AddressKey, Track> byAddress = new HashMap<>();
  private final Set<Integer> numbersInUse = new HashSet<>();
  private final Map<SurveillanceSource, RadarBiasEstimator> radarBiases = new HashMap<>();
  private final Function<SurveillanceSource, SensorProfile> profiles;
  private final Predicate<Icao24> open;
  private int lastOpenNumber = 0;
  private int lastOtherNumber = LAST_OPEN_NUMBER;

  /** Treats every sensor as ADS-B. */
  public TrackCorrelator(Clock clock) {
    this(clock, sensor -> SensorProfile.adsb());
  }

  /** With open aircraft only. */
  public TrackCorrelator(Clock clock, Function<SurveillanceSource, SensorProfile> profiles) {
    this(clock, profiles, address -> true);
  }

  /**
   * @param clock decides when a silent track is dropped; matching uses the times in the plots
   * @param profiles describes the errors of each sensor; must always give the same answer
   * @param open whether everybody may know of the aircraft. All others get their numbers from
   *     another series. In a common one, 1, 2, 4 would tell that there is a number 3 (Sub-Task
   *     3.6.3)
   */
  public TrackCorrelator(
      Clock clock,
      Function<SurveillanceSource, SensorProfile> profiles,
      Predicate<Icao24> open) {
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.profiles = Objects.requireNonNull(profiles, "profiles must not be null");
    this.open = Objects.requireNonNull(open, "open must not be null");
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
      Candidate candidate = prepare(i, plot);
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

  /**
   * Returns all numbered tracks; tentative ones are left out. Each estimate applies to the time of
   * the newest plot of its track, so nothing in it is extrapolated.
   */
  public List<SystemTrack> tracks() {
    return tracksAt(null);
  }

  /** As {@link #tracks()}, but every track is moved to the same moment. */
  synchronized List<SystemTrack> tracksAt(Instant time) {
    Instant now = clock.instant();
    dropSilentTracks(now);
    return tracks.stream().filter(Track::isNumbered).map(track -> track.view(now, time)).toList();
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
        track.number = nextNumber(open.test(track.icao24));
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
              track.number = nextNumber(false);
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
  private int nextNumber(boolean isOpen) {
    int first = isOpen ? 1 : LAST_OPEN_NUMBER + 1;
    int last = isOpen ? LAST_OPEN_NUMBER : MAX_TRACK_NUMBER;
    int number = isOpen ? lastOpenNumber : lastOtherNumber;
    for (int i = first; i <= last; i++) {
      number = number == last ? first : number + 1;
      if (numbersInUse.add(number)) {
        if (isOpen) {
          lastOpenNumber = number;
        } else {
          lastOtherNumber = number;
        }
        return number;
      }
    }
    throw new IllegalStateException("All system track numbers of this series are in use");
  }

  /** Translates a plot into map coordinates and removes the bias known so far. */
  private Candidate prepare(int index, SensorPlot plot) {
    SensorProfile profile = profiles.apply(plot.sensor());
    Utm32Point measured =
        Utm32Projection.wgs84ToUtm32(
            plot.position().latitudeDegrees(), plot.position().longitudeDegrees());
    Utm32Point point = measured;
    Covariance2 noise;
    Covariance2 bias = Covariance2.ZERO;
    RadarBiasEstimator radar = null;
    if (profile.kind() == SensorProfile.Kind.RADAR) {
      radar =
          radarBiases.computeIfAbsent(plot.sensor(), sensor -> new RadarBiasEstimator(profile));
      point = radar.correct(measured);
      noise = radar.noiseAt(point);
      bias = radar.uncertaintyAt(point);
    } else {
      noise =
          Covariance2.circular(
              plot.statedSigmaMetres() != null
                  ? plot.statedSigmaMetres()
                  : profile.positionSigmaMetres());
    }

    double eastSpeed = 0;
    double northSpeed = 0;
    Covariance2 velocityNoise = null;
    if (plot.hasVelocity()) {
      double gridTrack =
          Math.toRadians(
              plot.trackDegreesOrZero()
                  - GridNorth.convergenceDegrees(
                      plot.position().latitudeDegrees(), plot.position().longitudeDegrees()));
      eastSpeed = plot.groundSpeed().inMetresPerSecond() * Math.sin(gridTrack);
      northSpeed = plot.groundSpeed().inMetresPerSecond() * Math.cos(gridTrack);
      velocityNoise = Covariance2.circular(profile.velocitySigmaMps());
    }
    return new Candidate(
        index,
        plot,
        measured,
        radar,
        new Measurement(
            plot.time(),
            point.eastingMetres(),
            point.northingMetres(),
            noise,
            bias,
            eastSpeed,
            northSpeed,
            velocityNoise));
  }

  private static double secondsBetween(Instant from, Instant to) {
    return Duration.between(from, to).toNanos() / 1e9;
  }

  private record AddressKey(DataProvenance provenance, Icao24 icao24) {
    static AddressKey of(SensorPlot plot) {
      return new AddressKey(plot.sensor().provenance(), plot.icao24());
    }
  }

  /**
   * A plot on its way to a track.
   *
   * @param measured position as the sensor gave it, before any correction
   * @param radar what is known about the bias of the sensor, or null if it is not a radar
   * @param measurement the corrected plot in the terms of the filter
   */
  private record Candidate(
      int index,
      SensorPlot plot,
      Utm32Point measured,
      RadarBiasEstimator radar,
      Measurement measurement) {}

  private record Pairing(Candidate candidate, Track track, double cost) {}

  /** The track chosen for a plot, or {@link #AMBIGUOUS}. */
  private record Match(Track track) {
    static final Match AMBIGUOUS = new Match(null);

    boolean isAmbiguous() {
      return track == null;
    }
  }

  /** One aircraft. */
  private static final class Track {

    private final DataProvenance provenance;
    private final Map<SurveillanceSource, Instant> lastPlotBySensor = new HashMap<>();
    private final Map<SurveillanceSource, Instant> lastSeenBySensor = new HashMap<>();
    private FusionFilter filter;
    private Measurement lastPlot;
    private Instant lastSeenAt;
    private Instant accuracyStatedAt;
    private SensorPlot lastAltitudePlot;
    private Candidate lastReference;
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

    SystemTrack view(Instant now, Instant estimateAt) {
      Set<SurveillanceSource> active =
          lastSeenBySensor.entrySet().stream()
              .filter(seen -> isRecent(seen.getValue(), now))
              .map(Map.Entry::getKey)
              .collect(Collectors.toSet());
      return new SystemTrack(
          number,
          Optional.ofNullable(icao24),
          active,
          FusedEstimate.from(filter.stateAt(estimateAt == null ? filter.time() : estimateAt)),
          accuracyStatedAt == null || !isRecent(accuracyStatedAt, now));
    }

    private static boolean isRecent(Instant seen, Instant now) {
      return Duration.between(seen, now).compareTo(Duration.ofMinutes(1)) <= 0;
    }

    /**
     * How badly the plot fits this track, or infinity if it cannot belong to it. Each difference is
     * divided by the error we expect in it, so metres, m/s and feet can be added up.
     */
    double cost(Candidate candidate) {
      Measurement plot = candidate.measurement;
      double dt = secondsBetween(filter.time(), plot.time());
      if (dt > MAX_PREDICTION_SECONDS || -dt > FusionFilter.MAX_LATENESS.toSeconds()) {
        return Double.POSITIVE_INFINITY;
      }
      if (Math.abs(plot.east() - lastPlot.east()) > COARSE_GATE_METRES
          || Math.abs(plot.north() - lastPlot.north()) > COARSE_GATE_METRES) {
        return Double.POSITIVE_INFINITY;
      }
      FusionFilter.State there = filter.stateAt(plot.time());
      double east = plot.east() - there.east();
      double north = plot.north() - there.north();

      Covariance2 expected = there.position().plus(plot.position());
      double misfit = expected.misfit(east, north);
      int compared = 2;
      if (plot.velocity() != null) {
        misfit +=
            there
                .velocity()
                .plus(plot.velocity())
                .plus(Covariance2.circular(VELOCITY_MARGIN_MPS))
                .misfit(
                    plot.eastSpeed() - there.eastSpeed(), plot.northSpeed() - there.northSpeed());
        compared += 2;
      }
      if (candidate.plot.pressureAltitude() != null && lastAltitudePlot != null) {
        double climb =
            CLIMB_RATE_MPS * secondsBetween(lastAltitudePlot.time(), candidate.plot.time());
        misfit +=
            square(altitudeMetres(candidate.plot) - altitudeMetres(lastAltitudePlot))
                / (square(ALTITUDE_SIGMA_METRES) + square(climb));
        compared += 1;
      }
      if (misfit > GATE[compared]) {
        return Double.POSITIVE_INFINITY;
      }
      // A vague track fits many plots a little, so its width counts against it. A value that could
      // not be compared counts as an average fit, so that knowing less is never an advantage.
      return misfit + (5 - compared) + Math.log(expected.determinant());
    }

    void accept(Candidate candidate, Instant now) {
      SensorPlot plot = candidate.plot;
      plots++;
      lastSeenAt = now;
      lastSeenBySensor.put(plot.sensor(), now);
      Instant previous = lastPlotBySensor.get(plot.sensor());
      if (plot.time().equals(previous)) {
        return; // The same plot again. Counting it twice would fake a better quality.
      }
      if (previous == null || plot.time().isAfter(previous)) {
        lastPlotBySensor.put(plot.sensor(), plot.time());
      }

      double gap = filter == null ? 0.0 : secondsBetween(filter.time(), plot.time());
      boolean restart = filter == null || gap > MAX_PREDICTION_SECONDS;
      if (!restart && isJump(candidate)) {
        if (gap <= REANCHOR_AFTER_SECONDS) {
          return; // Same aircraft, but its position is not believed (yet).
        }
        restart = true;
      }
      if (restart) {
        filter = new FusionFilter(candidate.measurement);
      } else if (!filter.update(candidate.measurement)) {
        return; // Too late: the plot proves presence but adds no position.
      }

      lastPlot = candidate.measurement;
      if (plot.statedSigmaMetres() != null || candidate.radar != null) {
        accuracyStatedAt = now;
      }
      if (plot.pressureAltitude() != null) {
        lastAltitudePlot = plot;
      }
      if (candidate.radar == null) {
        lastReference = plot.hasVelocity() ? candidate : null;
      } else if (lastReference != null) {
        compareWithReference(candidate);
      }
    }

    private void compareWithReference(Candidate radarPlot) {
      Measurement reference = lastReference.measurement;
      double dt = secondsBetween(reference.time(), radarPlot.plot.time());
      if (Math.abs(dt) > MAX_REFERENCE_AGE_SECONDS) {
        return;
      }
      // The satellite position, moved to the time of the radar plot by its own velocity. Using the
      // fused position instead would compare the radar partly with itself and hide its bias.
      radarPlot.radar.compare(
          radarPlot.measured,
          new Utm32Point(
              reference.east() + reference.eastSpeed() * dt,
              reference.north() + reference.northSpeed() * dt),
          Math.sqrt(
              square(reference.position().largestSigma())
                  + square(reference.velocity().largestSigma() * dt)
                  + square(0.5 * MANOEUVRE_MPS2 * dt * dt)));
    }

    private boolean isJump(Candidate candidate) {
      Measurement plot = candidate.measurement;
      FusionFilter.State there = filter.stateAt(plot.time());
      double east = plot.east() - there.east();
      double north = plot.north() - there.north();
      return Math.hypot(east, north) > JUMP_METRES
          && there.position().plus(plot.position()).misfit(east, north) > GATE[2];
    }

    private static double altitudeMetres(SensorPlot plot) {
      return plot.pressureAltitude().toUnit(AltitudeUnit.METRES).value();
    }

    private static double square(double value) {
      return value * value;
    }
  }
}
