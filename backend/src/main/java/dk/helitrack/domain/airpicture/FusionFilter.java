package dk.helitrack.domain.airpicture;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Combines the plots of all sensors of one aircraft into one position (Sub-Task 3.3.2).
 *
 * <p>This is an <em>interacting multiple model</em> (IMM) filter. One Kalman filter has to choose
 * between being calm in straight flight and being quick in a turn. Here three filters, one per
 * {@link FlightPhase}, see the same plots side by side. Each is judged by how well it predicted the
 * last plot, and the answer is their average, weighted by that judgement.
 *
 * <p>The state is east, north, east speed, north speed in EPSG:25832 metres, and turn rate in rad/s
 * (positive = right). Plots may arrive late: a radar needs seconds to report its turn. The filter
 * then goes back to the moment of the plot and repeats what came after it.
 *
 * <p>Not thread-safe; {@link TrackCorrelator} serialises access.
 */
final class FusionFilter {

  /** How late a plot may be and still count. */
  static final Duration MAX_LATENESS = Duration.ofSeconds(10);

  /** Bound on memory if a sensor floods us; normally {@link #MAX_LATENESS} is reached first. */
  private static final int MAX_STEPS = 200;

  private static final FlightPhase[] PHASES = FlightPhase.values();
  private static final int SIZE = 5;
  private static final int TURN_RATE = 4;

  // Unmodelled acceleration, m/s² (1 sigma).
  private static final double CRUISE_ACCELERATION = 0.3;
  private static final double TURN_ACCELERATION = 1.5;

  /** How quickly a turn starts or ends: 1.5°/s for every second. */
  private static final double TURN_RATE_CHANGE = Math.toRadians(1.5);

  /** A hovering helicopter still drifts a little, m/s (1 sigma). */
  private static final double HOVER_DRIFT = 0.5;

  private static final double INITIAL_SPEED_SIGMA = 40.0;
  private static final double INITIAL_TURN_RATE_SIGMA = Math.toRadians(1.0);
  private static final double[] INITIAL_PROBABILITY = {0.6, 0.2, 0.2};

  /** Average time spent in a phase before it changes, in seconds: cruise, turn, hover. */
  private static final double[] PHASE_SECONDS = {60, 20, 60};

  /** Where a phase leads when it ends. Cruise and hover are joined by speeding up or slowing down. */
  private static final double[][] NEXT_PHASE = {{0, 0.9, 0.1}, {0.7, 0, 0.3}, {0.2, 0.8, 0}};

  /**
   * One plot, ready for the filter.
   *
   * @param noise position error that differs from plot to plot
   * @param bias position error that all plots of this sensor share, as far as it is unknown
   * @param velocity variance of both speeds, or null if the plot has no velocity
   */
  record Measurement(
      Instant time,
      double east,
      double north,
      Covariance2 noise,
      Covariance2 bias,
      double eastSpeed,
      double northSpeed,
      Covariance2 velocity) {

    Covariance2 position() {
      return noise.plus(bias);
    }
  }

  /** The weighted average of the three models at one moment. */
  record State(
      Instant time,
      double east,
      double north,
      double eastSpeed,
      double northSpeed,
      double turnRate,
      double turnRateSigma,
      Covariance2 position,
      Covariance2 velocity,
      Map<FlightPhase, Double> phases) {

    private State withExtraError(Covariance2 extra) {
      return new State(
          time,
          east,
          north,
          eastSpeed,
          northSpeed,
          turnRate,
          turnRateSigma,
          position.plus(extra),
          velocity,
          phases);
    }
  }

  /** One motion model: estimate, covariance and probability. Never changed once made. */
  private record Model(double[] x, double[][] p, double probability) {}

  /**
   * The filter after one plot.
   *
   * @param biasShare how much of the estimated position comes from sensors with a bias, 0 to 1.
   *     Ten plots of a radar that is 50 m off are still 50 m off, but a Kalman filter believes that
   *     they average out. This share puts the error back in.
   * @param bias the newest such bias
   */
  private record Step(
      Measurement measurement,
      Instant time,
      Model[] models,
      double biasShare,
      Covariance2 bias) {}

  /** The newest steps, oldest first. The last one is the current state. */
  private final Deque<Step> history = new ArrayDeque<>();

  FusionFilter(Measurement first) {
    history.add(new Step(first, first.time(), initialise(first), 1, first.bias()));
  }

  Instant time() {
    return history.getLast().time;
  }

  /**
   * Takes one plot into account.
   *
   * @return false if the plot is too late to be used
   */
  boolean update(Measurement measurement) {
    List<Measurement> later = new ArrayList<>();
    if (measurement.time().isBefore(history.getFirst().time)) {
      return false;
    }
    while (history.getLast().time.isAfter(measurement.time())) {
      later.addFirst(history.removeLast().measurement);
    }
    apply(measurement);
    later.forEach(this::apply);

    Instant oldest = time().minus(MAX_LATENESS);
    while (history.size() > MAX_STEPS
        || history.size() > 1 && history.getFirst().time.isBefore(oldest)) {
      history.removeFirst();
    }
    return true;
  }

  /**
   * Where the aircraft is, or was, at the given moment. A moment before the oldest remembered plot
   * gives the state at that plot.
   */
  State stateAt(Instant time) {
    Step base = history.getFirst();
    for (Step step : history) {
      if (step.time.isAfter(time)) {
        break;
      }
      base = step;
    }
    double seconds = Math.max(0, seconds(base.time, time));
    State state = combine(seconds == 0 ? base.models : predict(base.models, seconds), time);
    return state.withExtraError(base.bias.times(square(base.biasShare)));
  }

  private void apply(Measurement measurement) {
    Step last = history.getLast();
    double seconds = seconds(last.time, measurement.time());
    Model[] models = seconds == 0 ? last.models : predict(last.models, seconds);

    // Every plot pulls the position towards itself; its share grows and all others shrink.
    Covariance2 before = combine(models, measurement.time()).position();
    Covariance2 total = before.plus(measurement.position());
    double pull = (before.ee() + before.nn()) / (total.ee() + total.nn());
    boolean biased = measurement.bias().ee() + measurement.bias().nn() > 0;
    history.addLast(
        new Step(
            measurement,
            measurement.time(),
            correct(models, measurement),
            (1 - pull) * last.biasShare + (biased ? pull : 0),
            biased ? measurement.bias() : last.bias));
  }

  private static Model[] initialise(Measurement first) {
    Model[] models = new Model[PHASES.length];
    for (int i = 0; i < models.length; i++) {
      double[] x = {first.east(), first.north(), 0, 0, 0};
      double[][] p = new double[SIZE][SIZE];
      addTo(p, 0, first.position());
      addTo(p, 2, Covariance2.circular(INITIAL_SPEED_SIGMA));
      p[TURN_RATE][TURN_RATE] = square(INITIAL_TURN_RATE_SIGMA);
      models[i] = new Model(x, p, INITIAL_PROBABILITY[i]);
    }
    return first.velocity() == null ? models : correct(models, first, false);
  }

  // ---- Step 1: mix and predict -------------------------------------------------------------

  private static Model[] predict(Model[] models, double dt) {
    int n = models.length;
    double[][] change = new double[n][n];
    for (int from = 0; from < n; from++) {
      double stay = Math.exp(-dt / PHASE_SECONDS[from]);
      for (int to = 0; to < n; to++) {
        change[from][to] = from == to ? stay : (1 - stay) * NEXT_PHASE[from][to];
      }
    }

    Model[] predicted = new Model[n];
    for (int to = 0; to < n; to++) {
      double[] weights = new double[n];
      double total = 0;
      for (int from = 0; from < n; from++) {
        weights[from] = change[from][to] * models[from].probability;
        total += weights[from];
      }
      for (int from = 0; from < n; from++) {
        weights[from] /= total;
      }
      // "Interacting": each model starts from what the others know, as far as they are likely.
      double[] x = mean(models, weights);
      double[][] p = spread(models, weights, x);
      predicted[to] =
          switch (PHASES[to]) {
            case CRUISE -> cruise(x, p, dt, total);
            case TURN -> turn(x, p, dt, total);
            case HOVER -> hover(x, p, dt, total);
          };
    }
    return predicted;
  }

  private static Model cruise(double[] x, double[][] p, double dt, double probability) {
    double[][] f = new double[SIZE][SIZE];
    for (int axis = 0; axis < 2; axis++) {
      f[axis][axis] = 1;
      f[axis][axis + 2] = dt;
      f[axis + 2][axis + 2] = 1;
    }
    double[][] next = transform(f, p);
    addAcceleration(next, CRUISE_ACCELERATION, dt);
    next[TURN_RATE][TURN_RATE] += 1e-10; // Turn rate is zero by definition of this model.
    return new Model(multiply(f, x), next, probability);
  }

  /** Flies along a circle with the current turn rate, which may itself change. */
  private static Model turn(double[] x, double[][] p, double dt, double probability) {
    double w = x[TURN_RATE];
    double a = w * dt;
    double sin = Math.sin(a);
    double cos = Math.cos(a);
    // sin(a)/w and (1-cos(a))/w, and their derivatives, stay finite when the turn rate is zero.
    boolean straight = Math.abs(w) < 1e-5;
    double s = straight ? dt : sin / w;
    double c = straight ? w * dt * dt / 2 : (1 - cos) / w;
    double ds = straight ? -w * dt * dt * dt / 3 : (dt * cos - s) / w;
    double dc = straight ? dt * dt / 2 : (dt * sin - c) / w;
    double ve = x[2];
    double vn = x[3];

    // A right turn moves north speed into east speed.
    double[] next = {
      x[0] + s * ve + c * vn, x[1] - c * ve + s * vn, cos * ve + sin * vn, -sin * ve + cos * vn, w
    };
    double[][] f = {
      {1, 0, s, c, ds * ve + dc * vn},
      {0, 1, -c, s, -dc * ve + ds * vn},
      {0, 0, cos, sin, dt * next[3]},
      {0, 0, -sin, cos, -dt * next[2]},
      {0, 0, 0, 0, 1}
    };
    double[][] nextP = transform(f, p);
    addAcceleration(nextP, TURN_ACCELERATION, dt);
    nextP[TURN_RATE][TURN_RATE] += square(TURN_RATE_CHANGE) * dt;
    return new Model(next, nextP, probability);
  }

  /** Comes to rest during the step, at an unknown moment, so half of the old speed still counts. */
  private static Model hover(double[] x, double[][] p, double dt, double probability) {
    double[][] f = new double[SIZE][SIZE];
    for (int axis = 0; axis < 2; axis++) {
      f[axis][axis] = 1;
      f[axis][axis + 2] = dt / 2;
    }
    double[][] next = transform(f, p);
    addTo(next, 0, Covariance2.circular(Math.hypot(x[2], x[3]) * dt / Math.sqrt(12)));
    addTo(next, 0, Covariance2.circular(HOVER_DRIFT * Math.sqrt(dt)));
    addTo(next, 2, Covariance2.circular(HOVER_DRIFT));
    next[TURN_RATE][TURN_RATE] += 1e-10;
    return new Model(multiply(f, x), next, probability);
  }

  private static void addAcceleration(double[][] p, double sigma, double dt) {
    double q = sigma * sigma;
    for (int axis = 0; axis < 2; axis++) {
      p[axis][axis] += q * dt * dt * dt / 3;
      p[axis][axis + 2] += q * dt * dt / 2;
      p[axis + 2][axis] += q * dt * dt / 2;
      p[axis + 2][axis + 2] += q * dt;
    }
  }

  // ---- Step 2: compare with the plot and correct --------------------------------------------

  private static Model[] correct(Model[] models, Measurement z) {
    return correct(models, z, true);
  }

  private static Model[] correct(Model[] models, Measurement z, boolean usePosition) {
    Model[] corrected = new Model[models.length];
    double[] logLikelihood = new double[models.length];
    double best = Double.NEGATIVE_INFINITY;
    for (int i = 0; i < models.length; i++) {
      double[] x = models[i].x.clone();
      double[][] p = models[i].p;
      if (usePosition) {
        Covariance2 s = block(p, 0).plus(z.position());
        logLikelihood[i] += logLikelihood(s, z.east() - x[0], z.north() - x[1]);
        p = correct(x, p, 0, s, z.east() - x[0], z.north() - x[1]);
      }
      if (z.velocity() != null) {
        Covariance2 s = block(p, 2).plus(z.velocity());
        double east = z.eastSpeed() - x[2];
        double north = z.northSpeed() - x[3];
        logLikelihood[i] += logLikelihood(s, east, north);
        p = correct(x, p, 2, s, east, north);
      }
      corrected[i] = new Model(x, p, models[i].probability);
      best = Math.max(best, logLikelihood[i]);
    }
    double total = 0;
    double[] weights = new double[models.length];
    for (int i = 0; i < models.length; i++) {
      // Never quite zero, or a model could not come back when the flight phase changes.
      weights[i] = Math.max(1e-6, models[i].probability * Math.exp(logLikelihood[i] - best));
      total += weights[i];
    }
    for (int i = 0; i < models.length; i++) {
      corrected[i] = new Model(corrected[i].x, corrected[i].p, weights[i] / total);
    }
    return corrected;
  }

  private static double logLikelihood(Covariance2 s, double east, double north) {
    return -0.5 * (s.misfit(east, north) + Math.log(s.determinant()));
  }

  /** Kalman correction with two measured values that are the states {@code at} and {@code at+1}. */
  private static double[][] correct(
      double[] x, double[][] p, int at, Covariance2 s, double east, double north) {
    double[][] gain = new double[SIZE][2];
    for (int i = 0; i < SIZE; i++) {
      gain[i][0] = (p[i][at] * s.nn() - p[i][at + 1] * s.en()) / s.determinant();
      gain[i][1] = (p[i][at + 1] * s.ee() - p[i][at] * s.en()) / s.determinant();
      x[i] += gain[i][0] * east + gain[i][1] * north;
    }
    double[][] next = new double[SIZE][SIZE];
    for (int i = 0; i < SIZE; i++) {
      for (int j = 0; j <= i; j++) {
        next[i][j] = p[i][j] - gain[i][0] * p[at][j] - gain[i][1] * p[at + 1][j];
        next[j][i] = next[i][j]; // Keeps rounding errors from making it lopsided.
      }
    }
    return next;
  }

  // ---- Step 3: combine ----------------------------------------------------------------------

  private static State combine(Model[] models, Instant time) {
    double[] weights = new double[models.length];
    Map<FlightPhase, Double> phases = new EnumMap<>(FlightPhase.class);
    for (int i = 0; i < models.length; i++) {
      weights[i] = models[i].probability;
      phases.put(PHASES[i], weights[i]);
    }
    double[] x = mean(models, weights);
    double[][] p = spread(models, weights, x);
    return new State(
        time,
        x[0],
        x[1],
        x[2],
        x[3],
        x[TURN_RATE],
        Math.sqrt(p[TURN_RATE][TURN_RATE]),
        block(p, 0),
        block(p, 2),
        phases);
  }

  private static double[] mean(Model[] models, double[] weights) {
    double[] x = new double[SIZE];
    for (int m = 0; m < models.length; m++) {
      for (int i = 0; i < SIZE; i++) {
        x[i] += weights[m] * models[m].x[i];
      }
    }
    return x;
  }

  /** Average covariance, plus the disagreement between the models, which is uncertainty too. */
  private static double[][] spread(Model[] models, double[] weights, double[] mean) {
    double[][] p = new double[SIZE][SIZE];
    for (int m = 0; m < models.length; m++) {
      double[] x = models[m].x;
      for (int i = 0; i < SIZE; i++) {
        for (int j = 0; j < SIZE; j++) {
          p[i][j] += weights[m] * (models[m].p[i][j] + (x[i] - mean[i]) * (x[j] - mean[j]));
        }
      }
    }
    return p;
  }

  // ---- Small matrix helpers -----------------------------------------------------------------

  private static Covariance2 block(double[][] p, int at) {
    return new Covariance2(p[at][at], p[at][at + 1], p[at + 1][at + 1]);
  }

  private static void addTo(double[][] p, int at, Covariance2 c) {
    p[at][at] += c.ee();
    p[at][at + 1] += c.en();
    p[at + 1][at] += c.en();
    p[at + 1][at + 1] += c.nn();
  }

  private static double[] multiply(double[][] f, double[] x) {
    double[] y = new double[SIZE];
    for (int i = 0; i < SIZE; i++) {
      for (int k = 0; k < SIZE; k++) {
        y[i] += f[i][k] * x[k];
      }
    }
    return y;
  }

  /** F · P · Fᵀ: how uncertainty changes when the state moves. */
  private static double[][] transform(double[][] f, double[][] p) {
    double[][] fp = new double[SIZE][SIZE];
    double[][] result = new double[SIZE][SIZE];
    for (int i = 0; i < SIZE; i++) {
      for (int k = 0; k < SIZE; k++) {
        if (f[i][k] != 0) {
          for (int j = 0; j < SIZE; j++) {
            fp[i][j] += f[i][k] * p[k][j];
          }
        }
      }
    }
    for (int i = 0; i < SIZE; i++) {
      for (int j = 0; j < SIZE; j++) {
        for (int k = 0; k < SIZE; k++) {
          result[i][j] += fp[i][k] * f[j][k];
        }
      }
    }
    return result;
  }

  private static double seconds(Instant from, Instant to) {
    return Duration.between(from, to).toNanos() / 1e9;
  }

  private static double square(double value) {
    return value * value;
  }
}
