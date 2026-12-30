/**
 * Investigation workspace model, distance tool, altitude/speed chart helpers, and lossless
 * case save/reopen serialization (Sub-Task 3.1.4; HT-RPL-02).
 */

export type ReplayMode = 'AS_SEEN' | 'AS_RECOMPUTED';

export interface InvestigationBookmark {
  readonly id: string;
  readonly timestamp: string;
  readonly label: string;
  readonly subjectId: string;
  readonly category: 'ALERT' | 'INCIDENT' | 'OBSERVATION';
}

export interface InvestigationNote {
  readonly id: string;
  readonly timestamp: string;
  readonly author: string;
  readonly text: string;
  readonly linkedBookmarkId: string | null;
}

export interface GeoPoint3D {
  readonly latDeg: number;
  readonly lonDeg: number;
  readonly altFt: number;
}

export interface DistanceMeasurement {
  readonly id: string;
  readonly timestamp: string;
  readonly label: string;
  readonly from: GeoPoint3D;
  readonly to: GeoPoint3D;
  readonly horizontalNm: number;
  readonly horizontalMetres: number;
  readonly verticalFeet: number;
  readonly initialBearingDeg: number;
}

export interface TelemetryPoint {
  readonly timestamp: string;
  readonly altitudeFeet: number;
  readonly groundSpeedKnots: number;
}

export interface InvestigationCase {
  readonly schemaVersion: 1;
  readonly replay: true;
  readonly caseId: string;
  readonly title: string;
  readonly sessionId: string;
  readonly windowStart: string;
  readonly windowEnd: string;
  readonly savedClockTime: string;
  readonly savedPlaybackSpeed: number;
  readonly replayMode: ReplayMode;
  readonly selectedSubjectId: string | null;
  readonly bookmarks: readonly InvestigationBookmark[];
  readonly notes: readonly InvestigationNote[];
  readonly measurements: readonly DistanceMeasurement[];
  readonly telemetryBySubject: Readonly<Record<string, readonly TelemetryPoint[]>>;
  readonly savedAt: string;
}

const EARTH_MEAN_RADIUS_M = 6_371_008.8;
const METRES_PER_NM = 1_852.0;

/**
 * Computes horizontal distance (NM & metres), vertical separation (ft), and initial true bearing
 * (degrees 0-360) between two 3D WGS-84 coordinates.
 */
export function measureDistanceGreatCircle(
  id: string,
  timestamp: string,
  label: string,
  from: GeoPoint3D,
  to: GeoPoint3D,
): DistanceMeasurement {
  const phi1 = (from.latDeg * Math.PI) / 180;
  const phi2 = (to.latDeg * Math.PI) / 180;
  const dPhi = ((to.latDeg - from.latDeg) * Math.PI) / 180;
  const dLambda = ((to.lonDeg - from.lonDeg) * Math.PI) / 180;

  const sinDPhi = Math.sin(dPhi / 2);
  const sinDLambda = Math.sin(dLambda / 2);
  const a = sinDPhi * sinDPhi + Math.cos(phi1) * Math.cos(phi2) * sinDLambda * sinDLambda;
  const c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(Math.max(0, 1 - a)));

  const horizontalMetres = EARTH_MEAN_RADIUS_M * c;
  const horizontalNm = horizontalMetres / METRES_PER_NM;
  const verticalFeet = Math.abs(to.altFt - from.altFt);

  const y = Math.sin(dLambda) * Math.cos(phi2);
  const x = Math.cos(phi1) * Math.sin(phi2) - Math.sin(phi1) * Math.cos(phi2) * Math.cos(dLambda);
  const rawBearing = (Math.atan2(y, x) * 180) / Math.PI;
  const initialBearingDeg = horizontalMetres < 1e-6 ? 0 : (rawBearing + 360) % 360;

  return {
    id,
    timestamp,
    label,
    from,
    to,
    horizontalNm,
    horizontalMetres,
    verticalFeet,
    initialBearingDeg,
  };
}

/**
 * Generates an SVG polyline points string for altitude-over-time or speed-over-time series.
 */
export function buildSparklinePoints(
  values: readonly number[],
  width: number,
  height: number,
  padding = 6,
): string {
  if (values.length === 0) {
    return '';
  }
  const min = Math.min(...values);
  const max = Math.max(...values);
  const span = max - min || 1;
  const usableW = Math.max(1, width - padding * 2);
  const usableH = Math.max(1, height - padding * 2);

  return values
    .map((v, idx) => {
      const x =
        values.length === 1 ? padding + usableW / 2 : padding + (idx / (values.length - 1)) * usableW;
      const y = padding + usableH - ((v - min) / span) * usableH;
      return `${x.toFixed(1)},${y.toFixed(1)}`;
    })
    .join(' ');
}

/** Serializes an InvestigationCase to canonical JSON for exact save/reopen (Sub-Task 3.1.4). */
export function serializeInvestigationCase(kase: InvestigationCase): string {
  if (!kase.replay) {
    throw new Error('InvestigationCase must always have replay=true (HT-RPL-02)');
  }
  return JSON.stringify(kase);
}

/** Deserializes and validates a saved InvestigationCase JSON payload. */
export function deserializeInvestigationCase(rawJson: string): InvestigationCase {
  const parsed = JSON.parse(rawJson) as Partial<InvestigationCase>;
  if (parsed.schemaVersion !== 1) {
    throw new Error(`Unsupported investigation case schemaVersion: ${String(parsed.schemaVersion)}`);
  }
  if (parsed.replay !== true) {
    throw new Error('Refusing to open investigation case without replay=true (HT-RPL-02)');
  }
  if (!parsed.caseId || !parsed.title || !parsed.sessionId) {
    throw new Error('Investigation case is missing required identity fields');
  }
  if (
    typeof parsed.savedPlaybackSpeed !== 'number' ||
    parsed.savedPlaybackSpeed < 0.5 ||
    parsed.savedPlaybackSpeed > 60
  ) {
    throw new Error(`Invalid savedPlaybackSpeed: ${String(parsed.savedPlaybackSpeed)}`);
  }
  if (parsed.replayMode !== 'AS_SEEN' && parsed.replayMode !== 'AS_RECOMPUTED') {
    throw new Error(`Invalid replayMode: ${String(parsed.replayMode)}`);
  }
  return parsed as InvestigationCase;
}
