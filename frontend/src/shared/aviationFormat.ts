/**
 * Centralized aviation unit and UTC time formatting for HeliTrack 3D Denmark (Sub-Task 1.5.5).
 *
 * Conventions:
 * - Altitude: feet ("1,500 ft")
 * - Ground speed: knots ("120 kt")
 * - Heading / true track: three-digit degrees true ("090° T", "000° T")
 * - Position: WGS-84 decimal degrees with explicit N/S and E/W hemispheres
 * - Time: UTC only, ALWAYS ending with "Z" (never local timezone offsets)
 */

const MISSING = '—';
const INTEGER_FORMAT = new Intl.NumberFormat('en-US', {
  maximumFractionDigits: 0,
});

/** Formats an altitude in feet (e.g. "1,500 ft"), or "—" when absent/non-finite. */
export function formatAltitudeFeet(feet: number | null | undefined): string {
  if (feet === null || feet === undefined || !Number.isFinite(feet)) {
    return MISSING;
  }
  const rounded = Math.round(feet);
  const normalized = Object.is(rounded, -0) ? 0 : rounded;
  return `${INTEGER_FORMAT.format(normalized)} ft`;
}

/**
 * Formats the position quality of a fused track, the radius that holds the aircraft in 95% of cases
 * (Sub-Task 3.3.2, HT-RAP-02). Rounds up: a quality figure must not look better than it is.
 */
export function formatPositionQuality(
  fused: { uncertainty95Metres: number; accuracyAssumed: boolean } | null | undefined
): string {
  if (!fused || !Number.isFinite(fused.uncertainty95Metres)) {
    return 'unknown';
  }
  const metres = fused.uncertainty95Metres;
  const radius =
    metres < 1000 ? `±${Math.ceil(metres)} m` : `±${(Math.ceil(metres / 100) / 10).toFixed(1)} km`;
  return fused.accuracyAssumed ? `${radius} (assumed)` : radius;
}

export type AltitudeReferenceDatum =
  | 'STANDARD_PRESSURE_1013_25_HPA'
  | 'MEAN_SEA_LEVEL'
  | 'GROUND_LEVEL'
  | 'WGS84_ELLIPSOID';

const ALTITUDE_REFERENCE_LABELS: Record<AltitudeReferenceDatum, string> = {
  STANDARD_PRESSURE_1013_25_HPA: 'FL (1013.25 hPa)',
  MEAN_SEA_LEVEL: 'MSL',
  GROUND_LEVEL: 'AGL',
  WGS84_ELLIPSOID: 'ELLIPSOID (WGS-84)',
};

/**
 * Formats an altitude in feet with its mandatory vertical reference label (Sub-Task 2.4.2,
 * HT-ALT-01: flight level, mean sea level, ground, or ellipsoid) and optional UNCORRECTED tag
 * (HT-ALT-03).
 */
export function formatAltitudeWithReference(
  feet: number | null | undefined,
  reference: AltitudeReferenceDatum,
  corrected = true
): string {
  const base = formatAltitudeFeet(feet);
  if (base === MISSING) {
    return MISSING;
  }
  const datumLabel = ALTITUDE_REFERENCE_LABELS[reference];
  return corrected ? `${base} ${datumLabel}` : `${base} ${datumLabel} [UNCORRECTED]`;
}

/** Formats a ground speed in knots (e.g. "120 kt"), or "—" when absent/non-finite. */
export function formatSpeedKnots(knots: number | null | undefined): string {
  if (knots === null || knots === undefined || !Number.isFinite(knots)) {
    return MISSING;
  }
  const rounded = Math.max(0, Math.round(knots));
  return `${INTEGER_FORMAT.format(rounded)} kt`;
}

/**
 * Formats a bearing, heading, or true track as 3-digit zero-padded degrees True in [000, 359]
 * (e.g. "005° T", "090° T", "000° T").
 */
export function formatDegreesTrue(degrees: number | null | undefined): string {
  if (degrees === null || degrees === undefined || !Number.isFinite(degrees)) {
    return MISSING;
  }
  const rounded = Math.round(degrees);
  const normalized = ((rounded % 360) + 360) % 360;
  return `${String(normalized).padStart(3, '0')}° T`;
}

/** Formats a track data age in whole seconds (e.g. "5 s", "125 s"). */
export function formatDataAge(seconds: number | null | undefined): string {
  if (seconds === null || seconds === undefined || !Number.isFinite(seconds)) {
    return MISSING;
  }
  const clamped = Math.max(0, Math.round(seconds));
  return `${INTEGER_FORMAT.format(clamped)} s`;
}

/** Formats a WGS-84 position with explicit N/S and E/W hemispheres (e.g. "55.5856° N, 12.1314° E"). */
export function formatWgs84Position(
  latitude: number | null | undefined,
  longitude: number | null | undefined
): string {
  if (
    latitude === null ||
    latitude === undefined ||
    longitude === null ||
    longitude === undefined ||
    !Number.isFinite(latitude) ||
    !Number.isFinite(longitude)
  ) {
    return MISSING;
  }
  const latHem = latitude >= 0 ? 'N' : 'S';
  const lonHem = longitude >= 0 ? 'E' : 'W';
  return `${Math.abs(latitude).toFixed(4)}° ${latHem}, ${Math.abs(longitude).toFixed(4)}° ${lonHem}`;
}

/**
 * Formats any ISO-8601 timestamp or Date as canonical UTC ISO-8601 truncated to whole seconds and
 * ALWAYS ending in "Z" (e.g. "2026-12-30T10:00:00Z").
 */
export function formatUtcIso(input: string | Date | null | undefined): string {
  const date = parseUtcDate(input);
  if (!date) {
    return MISSING;
  }
  return date.toISOString().replace(/\.\d{3}Z$/, 'Z');
}

/**
 * Formats any ISO-8601 timestamp or Date as compact aviation Zulu time ("HH:MM:SSZ"), ALWAYS
 * ending in "Z".
 */
export function formatUtcTime(input: string | Date | null | undefined): string {
  const iso = formatUtcIso(input);
  if (iso === MISSING) {
    return MISSING;
  }
  return iso.slice(11);
}

function parseUtcDate(input: string | Date | null | undefined): Date | null {
  if (input === null || input === undefined) {
    return null;
  }
  if (input instanceof Date) {
    return Number.isNaN(input.getTime()) ? null : input;
  }
  const trimmed = input.trim();
  if (!trimmed) {
    return null;
  }
  // If an ISO string lacks an explicit timezone designator, interpret as UTC rather than local time.
  const hasZone = /(?:Z|[+-]\d{2}:?\d{2})$/i.test(trimmed);
  const parsed = new Date(hasZone ? trimmed : `${trimmed}Z`);
  return Number.isNaN(parsed.getTime()) ? null : parsed;
}
