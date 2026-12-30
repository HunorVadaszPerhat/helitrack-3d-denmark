/**
 * Kinematic dead-reckoning extrapolator and smooth correction blender for 60 FPS helicopter
 * motion on the 3D globe (Sub-Task 2.3.4).
 *
 * Guarantees:
 *  - Straight-line flight extrapolates from ground speed (kt) and true track (°T) within <= 100 m
 *    of the next surveillance report.
 *  - Position corrections blend smoothly over BLEND_DURATION_MS with an anti-backjump along-track
 *    clamp so no marker ever jumps backwards.
 *  - Extrapolation caps cleanly at MAX_EXTRAPOLATION_SECONDS (15 s) so lost-contact aircraft never
 *    coast off the map indefinitely.
 */

export const KNOTS_TO_MPS = 1852 / 3600; // exact international nautical mile / hour
export const EARTH_RADIUS_METRES = 6_371_008.8;
export const MAX_EXTRAPOLATION_SECONDS = 15;
export const DEFAULT_BLEND_DURATION_MS = 1_500;
const MIN_MOVING_SPEED_KNOTS = 5;

export interface MotionReport {
  trackKey: string;
  latitude: number;
  longitude: number;
  altitudeMetres: number;
  groundSpeedKnots: number | null;
  trueTrackDegrees: number | null;
  timeOfApplicabilityMs: number;
}

export interface SmoothedPosition {
  latitude: number;
  longitude: number;
  altitudeMetres: number;
  extrapolatedSeconds: number;
}

/** Great-circle Haversine distance in metres between two WGS-84 points. */
export function haversineDistanceMetres(
  lat1Deg: number,
  lon1Deg: number,
  lat2Deg: number,
  lon2Deg: number
): number {
  const toRad = Math.PI / 180;
  const dLat = (lat2Deg - lat1Deg) * toRad;
  const dLon = (lon2Deg - lon1Deg) * toRad;
  const lat1 = lat1Deg * toRad;
  const lat2 = lat2Deg * toRad;

  const sinLat = Math.sin(dLat / 2);
  const sinLon = Math.sin(dLon / 2);
  const a = sinLat * sinLat + Math.cos(lat1) * Math.cos(lat2) * sinLon * sinLon;
  const c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(Math.max(0, 1 - a)));
  return EARTH_RADIUS_METRES * c;
}

/**
 * Dead-reckons a WGS-84 position forward by {@code dtSeconds} along {@code trueTrackDegrees} at
 * {@code groundSpeedKnots}, clamping {@code dtSeconds} to {@code [0, MAX_EXTRAPOLATION_SECONDS]}.
 */
export function extrapolateLatLon(
  latitude: number,
  longitude: number,
  groundSpeedKnots: number | null,
  trueTrackDegrees: number | null,
  dtSeconds: number
): { latitude: number; longitude: number; clampedSeconds: number } {
  const clampedSeconds = Math.max(0, Math.min(MAX_EXTRAPOLATION_SECONDS, dtSeconds));
  if (
    clampedSeconds <= 0 ||
    groundSpeedKnots === null ||
    groundSpeedKnots <= 0 ||
    trueTrackDegrees === null ||
    !Number.isFinite(groundSpeedKnots) ||
    !Number.isFinite(trueTrackDegrees)
  ) {
    return { latitude, longitude, clampedSeconds };
  }

  const distanceMetres = groundSpeedKnots * KNOTS_TO_MPS * clampedSeconds;
  const trackRad = (trueTrackDegrees * Math.PI) / 180;
  const dNorth = distanceMetres * Math.cos(trackRad);
  const dEast = distanceMetres * Math.sin(trackRad);

  const radToDeg = 180 / Math.PI;
  const cosLat = Math.max(0.01, Math.cos((latitude * Math.PI) / 180));
  const nextLat = latitude + (dNorth / EARTH_RADIUS_METRES) * radToDeg;
  const nextLon = longitude + (dEast / (EARTH_RADIUS_METRES * cosLat)) * radToDeg;

  return { latitude: nextLat, longitude: nextLon, clampedSeconds };
}

interface TrackMotionState {
  anchor: MotionReport;
  blendStartMs: number;
  offsetLat: number;
  offsetLon: number;
  offsetAltM: number;
  lastDisplayed: SmoothedPosition | null;
}

/**
 * Stateful per-track smoother that dead-reckons between updates, blends each incoming correction
 * smoothly over {@code blendDurationMs}, and guarantees no forward-moving marker jumps backwards.
 */
export class TrackMotionSmoother {
  private readonly states = new Map<string, TrackMotionState>();
  private readonly blendDurationMs: number;

  constructor(blendDurationMs = DEFAULT_BLEND_DURATION_MS) {
    this.blendDurationMs = Math.max(1, blendDurationMs);
  }

  /** Ingests a newly arrived surveillance report at display clock {@code nowMs}. */
  ingestReport(report: MotionReport, nowMs: number): void {
    const existing = this.states.get(report.trackKey);
    if (!existing) {
      this.states.set(report.trackKey, {
        anchor: report,
        blendStartMs: nowMs,
        offsetLat: 0,
        offsetLon: 0,
        offsetAltM: 0,
        lastDisplayed: null,
      });
      return;
    }

    // Ignore out-of-order older reports so a stale packet can never pull the marker backward.
    if (report.timeOfApplicabilityMs < existing.anchor.timeOfApplicabilityMs) {
      return;
    }

    const displayedNow = this.sampleRaw(existing, nowMs);
    const dtAnchorSec = Math.max(0, (nowMs - report.timeOfApplicabilityMs) / 1000);
    const newTargetNow = extrapolateLatLon(
      report.latitude,
      report.longitude,
      report.groundSpeedKnots,
      report.trueTrackDegrees,
      dtAnchorSec
    );

    this.states.set(report.trackKey, {
      anchor: report,
      blendStartMs: nowMs,
      offsetLat: displayedNow.latitude - newTargetNow.latitude,
      offsetLon: displayedNow.longitude - newTargetNow.longitude,
      offsetAltM: displayedNow.altitudeMetres - report.altitudeMetres,
      lastDisplayed: existing.lastDisplayed ?? displayedNow,
    });
  }

  /** Removes a track when it leaves the region. */
  removeTrack(trackKey: string): void {
    this.states.delete(trackKey);
  }

  /**
   * Samples the smooth, anti-backjump 3D position for {@code trackKey} at display time {@code
   * nowMs}.
   */
  sample(trackKey: string, nowMs: number): SmoothedPosition | null {
    const state = this.states.get(trackKey);
    if (!state) {
      return null;
    }

    const candidate = this.sampleRaw(state, nowMs);
    const prev = state.lastDisplayed;

    if (
      prev !== null &&
      state.anchor.groundSpeedKnots !== null &&
      state.anchor.groundSpeedKnots >= MIN_MOVING_SPEED_KNOTS &&
      state.anchor.trueTrackDegrees !== null
    ) {
      const guarded = clampBackwardStep(
        prev,
        candidate,
        state.anchor.trueTrackDegrees
      );
      state.lastDisplayed = guarded;
      return guarded;
    }

    state.lastDisplayed = candidate;
    return candidate;
  }

  private sampleRaw(state: TrackMotionState, nowMs: number): SmoothedPosition {
    const dtSec = Math.max(0, (nowMs - state.anchor.timeOfApplicabilityMs) / 1000);
    const extrap = extrapolateLatLon(
      state.anchor.latitude,
      state.anchor.longitude,
      state.anchor.groundSpeedKnots,
      state.anchor.trueTrackDegrees,
      dtSec
    );

    const blendElapsed = Math.max(0, nowMs - state.blendStartMs);
    const u = Math.min(1, blendElapsed / this.blendDurationMs);
    // Smooth cubic ease-out decay from 1.0 (at u=0) to 0.0 (at u=1).
    const decay = (1 - u) * (1 - u) * (1 - u);

    return {
      latitude: extrap.latitude + state.offsetLat * decay,
      longitude: extrap.longitude + state.offsetLon * decay,
      altitudeMetres: state.anchor.altitudeMetres + state.offsetAltM * decay,
      extrapolatedSeconds: extrap.clampedSeconds,
    };
  }
}

/**
 * Projects out any negative along-track displacement so a forward-moving helicopter marker never
 * jumps backwards when blending a correction, while still allowing full cross-track convergence.
 */
function clampBackwardStep(
  prev: SmoothedPosition,
  candidate: SmoothedPosition,
  trueTrackDegrees: number
): SmoothedPosition {
  const degToRad = Math.PI / 180;
  const radToDeg = 180 / Math.PI;
  const cosLat = Math.max(0.01, Math.cos(prev.latitude * degToRad));

  const dNorthM = (candidate.latitude - prev.latitude) * degToRad * EARTH_RADIUS_METRES;
  const dEastM = (candidate.longitude - prev.longitude) * degToRad * EARTH_RADIUS_METRES * cosLat;

  const trackRad = trueTrackDegrees * degToRad;
  const fwdNorth = Math.cos(trackRad);
  const fwdEast = Math.sin(trackRad);

  const alongTrackM = dNorthM * fwdNorth + dEastM * fwdEast;
  if (alongTrackM >= 0) {
    return candidate;
  }

  // Remove only the backward along-track component; preserve lateral (cross-track) correction.
  const correctedNorthM = dNorthM - alongTrackM * fwdNorth;
  const correctedEastM = dEastM - alongTrackM * fwdEast;

  return {
    latitude: prev.latitude + (correctedNorthM / EARTH_RADIUS_METRES) * radToDeg,
    longitude: prev.longitude + (correctedEastM / (EARTH_RADIUS_METRES * cosLat)) * radToDeg,
    altitudeMetres: candidate.altitudeMetres,
    extrapolatedSeconds: candidate.extrapolatedSeconds,
  };
}
