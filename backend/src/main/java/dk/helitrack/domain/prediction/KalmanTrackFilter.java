package dk.helitrack.domain.prediction;

import dk.helitrack.domain.obstacle.Utm32Projection;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * Six-state Constant-Velocity Kalman filter (East, North, Altitude + velocities) in projected
 * {@code EPSG:25832} metres with quality-derived measurement noise and Mahalanobis chi-squared
 * innovation gating (Sub-Task 2.7.2).
 *
 * <p>Uses three decoupled 2×2 axes with Joseph-form covariance updates to guarantee symmetric
 * positive-definite covariance matrices across long coasting and noisy surveillance intervals.
 */
public final class KalmanTrackFilter {

  /** 2-DOF chi-squared 99.9% confidence gate (~3.7 sigma) for rejecting corrupted outlier jumps. */
  public static final double DEFAULT_MAHALANOBIS_GATE_SQ = 13.82;

  /** Default horizontal acceleration process noise (m/s^2) suited to offshore helicopters. */
  public static final double DEFAULT_HORIZ_ACCEL_SIGMA_MPS2 = 1.2;

  /** Default vertical acceleration process noise (m/s^2). */
  public static final double DEFAULT_VERT_ACCEL_SIGMA_MPS2 = 0.5;

  private static final double INITIAL_VELOCITY_SIGMA_MPS = 40.0;
  private static final double INITIAL_VERT_VELOCITY_SIGMA_MPS = 10.0;

  private final double horizAccelSigma;
  private final double vertAccelSigma;
  private final double mahalanobisGateSq;

  private final AxisFilter eastAxis = new AxisFilter();
  private final AxisFilter northAxis = new AxisFilter();
  private final AxisFilter altAxis = new AxisFilter();

  private Instant lastTimestamp;
  private int acceptedUpdates = 0;
  private int rejectedOutliers = 0;

  public KalmanTrackFilter() {
    this(
        DEFAULT_HORIZ_ACCEL_SIGMA_MPS2,
        DEFAULT_VERT_ACCEL_SIGMA_MPS2,
        DEFAULT_MAHALANOBIS_GATE_SQ);
  }

  public KalmanTrackFilter(
      double horizAccelSigma, double vertAccelSigma, double mahalanobisGateSq) {
    if (!Double.isFinite(horizAccelSigma) || horizAccelSigma <= 0.0) {
      throw new IllegalArgumentException("horizAccelSigma must be finite and > 0");
    }
    if (!Double.isFinite(vertAccelSigma) || vertAccelSigma <= 0.0) {
      throw new IllegalArgumentException("vertAccelSigma must be finite and > 0");
    }
    if (!Double.isFinite(mahalanobisGateSq) || mahalanobisGateSq <= 0.0) {
      throw new IllegalArgumentException("mahalanobisGateSq must be finite and > 0");
    }
    this.horizAccelSigma = horizAccelSigma;
    this.vertAccelSigma = vertAccelSigma;
    this.mahalanobisGateSq = mahalanobisGateSq;
  }

  /** Returns {@code true} once the filter has been initialized by its first measurement. */
  public boolean isInitialized() {
    return lastTimestamp != null;
  }

  /**
   * Predicts the current filter state forward to {@code targetTime} without mutating internal
   * state, returning the extrapolated position and grown uncertainty sigmas.
   */
  public KalmanTrackState predictTo(Instant targetTime) {
    Objects.requireNonNull(targetTime, "targetTime must not be null");
    if (!isInitialized()) {
      throw new IllegalStateException("KalmanTrackFilter has not been initialized yet");
    }
    double dt = Math.max(0.0, Duration.between(lastTimestamp, targetTime).toNanos() / 1e9);
    AxisFilter eCopy = eastAxis.copy();
    AxisFilter nCopy = northAxis.copy();
    AxisFilter zCopy = altAxis.copy();
    if (dt > 0.0) {
      eCopy.predict(dt, horizAccelSigma);
      nCopy.predict(dt, horizAccelSigma);
      zCopy.predict(dt, vertAccelSigma);
    }
    return snapshot(eCopy, nCopy, zCopy, targetTime);
  }

  /**
   * Ingests a new {@link PositionMeasurement}: predicts to measurement time, tests the 2D
   * horizontal Mahalanobis innovation gate, and either updates the state or rejects the outlier.
   */
  public KalmanUpdateOutcome update(PositionMeasurement measurement) {
    Objects.requireNonNull(measurement, "measurement must not be null");
    Utm32Projection.Utm32Point utm =
        Utm32Projection.wgs84ToUtm32(measurement.latitudeDegrees(), measurement.longitudeDegrees());
    double rHoriz = measurement.noise().horizontalSigmaMetres()
        * measurement.noise().horizontalSigmaMetres();
    double rVert = measurement.noise().verticalSigmaMetres()
        * measurement.noise().verticalSigmaMetres();

    if (!isInitialized()) {
      double initVx = 0.0;
      double initVy = 0.0;
      double initVelVar = INITIAL_VELOCITY_SIGMA_MPS * INITIAL_VELOCITY_SIGMA_MPS;
      if (measurement.groundSpeedMps() != null && measurement.trackDegrees() != null) {
        double trackRad = Math.toRadians(measurement.trackDegrees());
        initVx = measurement.groundSpeedMps() * Math.sin(trackRad);
        initVy = measurement.groundSpeedMps() * Math.cos(trackRad);
        initVelVar = 25.0; // 5 m/s 1-sigma when velocity report is supplied
      }
      eastAxis.initialize(utm.eastingMetres(), initVx, rHoriz, initVelVar);
      northAxis.initialize(utm.northingMetres(), initVy, rHoriz, initVelVar);
      altAxis.initialize(
          measurement.altitudeMslMetres(),
          0.0,
          rVert,
          INITIAL_VERT_VELOCITY_SIGMA_MPS * INITIAL_VERT_VELOCITY_SIGMA_MPS);
      lastTimestamp = measurement.timestamp();
      acceptedUpdates = 1;
      return new KalmanUpdateOutcome(
          snapshot(eastAxis, northAxis, altAxis, lastTimestamp), true, 0.0, 0.0, null);
    }

    double dt = Duration.between(lastTimestamp, measurement.timestamp()).toNanos() / 1e9;
    if (dt < 0.0) {
      rejectedOutliers++;
      return new KalmanUpdateOutcome(
          snapshot(eastAxis, northAxis, altAxis, lastTimestamp),
          false,
          0.0,
          0.0,
          "Out-of-order measurement timestamp");
    }

    // Predict on copies first so a gated outlier never corrupts filter state.
    AxisFilter ePred = eastAxis.copy();
    AxisFilter nPred = northAxis.copy();
    AxisFilter zPred = altAxis.copy();
    if (dt > 0.0) {
      ePred.predict(dt, horizAccelSigma);
      nPred.predict(dt, horizAccelSigma);
      zPred.predict(dt, vertAccelSigma);
    }

    double innovE = utm.eastingMetres() - ePred.pos;
    double innovN = utm.northingMetres() - nPred.pos;
    double sE = ePred.p00 + rHoriz;
    double sN = nPred.p00 + rHoriz;
    double mahalanobisSq = (innovE * innovE) / sE + (innovN * innovN) / sN;
    double innovDist = Math.hypot(innovE, innovN);

    // Apply innovation gate once velocity has converged (>= 2 updates).
    if (acceptedUpdates >= 2 && mahalanobisSq > mahalanobisGateSq) {
      rejectedOutliers++;
      // Advance predicted state smoothly without ingesting the corrupted measurement.
      eastAxis.copyFrom(ePred);
      northAxis.copyFrom(nPred);
      altAxis.copyFrom(zPred);
      lastTimestamp = measurement.timestamp();
      return new KalmanUpdateOutcome(
          snapshot(eastAxis, northAxis, altAxis, lastTimestamp),
          false,
          mahalanobisSq,
          innovDist,
          String.format(
              "Innovation gate rejected outlier (dM^2=%.2f > %.2f, innovation=%.1f m)",
              mahalanobisSq, mahalanobisGateSq, innovDist));
    }

    ePred.updatePosition(utm.eastingMetres(), rHoriz);
    nPred.updatePosition(utm.northingMetres(), rHoriz);
    zPred.updatePosition(measurement.altitudeMslMetres(), rVert);

    eastAxis.copyFrom(ePred);
    northAxis.copyFrom(nPred);
    altAxis.copyFrom(zPred);
    lastTimestamp = measurement.timestamp();
    acceptedUpdates++;

    return new KalmanUpdateOutcome(
        snapshot(eastAxis, northAxis, altAxis, lastTimestamp),
        true,
        mahalanobisSq,
        innovDist,
        null);
  }

  /** Returns the current filtered track state snapshot. */
  public KalmanTrackState currentState() {
    if (!isInitialized()) {
      throw new IllegalStateException("KalmanTrackFilter has not been initialized yet");
    }
    return snapshot(eastAxis, northAxis, altAxis, lastTimestamp);
  }

  private KalmanTrackState snapshot(
      AxisFilter e, AxisFilter n, AxisFilter z, Instant timestamp) {
    Utm32Projection.Wgs84Point wgs = Utm32Projection.utm32ToWgs84(e.pos, n.pos);
    return new KalmanTrackState(
        wgs.latitudeDegrees(),
        wgs.longitudeDegrees(),
        z.pos,
        e.pos,
        n.pos,
        e.vel,
        n.vel,
        z.vel,
        Math.sqrt(Math.max(0.0, e.p00)),
        Math.sqrt(Math.max(0.0, n.p00)),
        Math.sqrt(Math.max(0.0, z.p00)),
        timestamp,
        acceptedUpdates,
        rejectedOutliers);
  }

  /** Decoupled 1D Constant-Velocity Kalman filter with Joseph-form covariance update. */
  private static final class AxisFilter {
    double pos;
    double vel;
    double p00;
    double p01;
    double p11;

    void initialize(double pos, double vel, double posVar, double velVar) {
      this.pos = pos;
      this.vel = vel;
      this.p00 = posVar;
      this.p01 = 0.0;
      this.p11 = velVar;
    }

    void predict(double dt, double accelSigma) {
      pos = pos + vel * dt;
      double q = accelSigma * accelSigma;
      double dt2 = dt * dt;
      double dt3 = dt2 * dt;
      double dt4 = dt2 * dt2;

      double np00 = p00 + 2.0 * dt * p01 + dt2 * p11 + 0.25 * dt4 * q;
      double np01 = p01 + dt * p11 + 0.5 * dt3 * q;
      double np11 = p11 + dt2 * q;

      p00 = np00;
      p01 = np01;
      p11 = np11;
    }

    void updatePosition(double z, double r) {
      double y = z - pos;
      double s = p00 + r;
      double k0 = p00 / s;
      double k1 = p01 / s;

      pos = pos + k0 * y;
      vel = vel + k1 * y;

      // Joseph-form covariance update: P = (I - K H) P (I - K H)^T + K R K^T
      double oneMinusK0 = 1.0 - k0;
      double np00 = oneMinusK0 * oneMinusK0 * p00 + k0 * k0 * r;
      double np01 = oneMinusK0 * (-k1 * p00 + p01) + k0 * k1 * r;
      double np11 = k1 * k1 * p00 - 2.0 * k1 * p01 + p11 + k1 * k1 * r;

      p00 = Math.max(1e-9, np00);
      p01 = np01;
      p11 = Math.max(1e-9, np11);
    }

    AxisFilter copy() {
      AxisFilter c = new AxisFilter();
      c.copyFrom(this);
      return c;
    }

    void copyFrom(AxisFilter other) {
      this.pos = other.pos;
      this.vel = other.vel;
      this.p00 = other.p00;
      this.p01 = other.p01;
      this.p11 = other.p11;
    }
  }
}
