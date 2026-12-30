/** Mandatory provenance tag for every inspector telemetry value (HT-ATT-01). */
export type TelemetrySourceTag = 'SIMULATED' | 'DERIVED' | 'RECORDED';

/** Helicopter type code selecting configured operating limits (Sub-Task 2.8.4). */
export type HelicopterTypeCode = 'AW139' | 'S92' | 'H145';

/** Per-type operating limits loaded from configuration. */
export interface HelicopterTypeLimits {
  readonly typeCode: HelicopterTypeCode;
  readonly displayName: string;
  readonly nrLowCautionPercent: number;
  readonly nrLowWarningPercent: number;
  readonly nrHighCautionPercent: number;
  readonly maxPitchDegrees: number;
  readonly maxRollDegrees: number;
  readonly maxVerticalSpeedFpm: number;
}

/** Configured limits for Danish offshore & EMS helicopter types. */
export const HELICOPTER_TYPE_LIMITS: Readonly<Record<HelicopterTypeCode, HelicopterTypeLimits>> = {
  AW139: {
    typeCode: 'AW139',
    displayName: 'Leonardo AW139',
    nrLowCautionPercent: 95,
    nrLowWarningPercent: 90,
    nrHighCautionPercent: 105,
    maxPitchDegrees: 25,
    maxRollDegrees: 45,
    maxVerticalSpeedFpm: 2000,
  },
  S92: {
    typeCode: 'S92',
    displayName: 'Sikorsky S-92A',
    nrLowCautionPercent: 96,
    nrLowWarningPercent: 91,
    nrHighCautionPercent: 106,
    maxPitchDegrees: 20,
    maxRollDegrees: 40,
    maxVerticalSpeedFpm: 1800,
  },
  H145: {
    typeCode: 'H145',
    displayName: 'Airbus H145',
    nrLowCautionPercent: 94,
    nrLowWarningPercent: 89,
    nrHighCautionPercent: 104,
    maxPitchDegrees: 25,
    maxRollDegrees: 45,
    maxVerticalSpeedFpm: 2000,
  },
};

/** HT-ATT-02: any instrument value older than 3,000 ms MUST be blanked, never held. */
export const STALE_BLANK_THRESHOLD_MS = 3000;

/** Single timestamped telemetry channel with explicit provenance. */
export interface TimestampedTelemetryValue {
  readonly value: number | null;
  readonly source: TelemetrySourceTag;
  readonly updatedAtMs: number;
}

/** Raw snapshot fed into the helicopter instrument panel. */
export interface InstrumentTelemetrySnapshot {
  readonly pitchDegrees: TimestampedTelemetryValue;
  readonly rollDegrees: TimestampedTelemetryValue;
  readonly yawDegrees: TimestampedTelemetryValue;
  readonly rotorNrPercent: TimestampedTelemetryValue;
  readonly verticalSpeedFpm: TimestampedTelemetryValue;
}

/** Evaluated channel after applying HT-ATT-02 (> 3 s staleness blanking). */
export interface EvaluatedInstrumentValue {
  readonly blanked: boolean;
  readonly displayValue: number | null;
  readonly source: TelemetrySourceTag;
  readonly ageMs: number;
}

export type RotorLimitStatus =
  | 'BLANK'
  | 'NORMAL'
  | 'CAUTION_LOW_NR'
  | 'WARNING_LOW_NR'
  | 'CAUTION_HIGH_NR';

export interface EvaluatedInstrumentPanel {
  readonly limits: HelicopterTypeLimits;
  readonly pitch: EvaluatedInstrumentValue;
  readonly roll: EvaluatedInstrumentValue;
  readonly yaw: EvaluatedInstrumentValue;
  readonly rotorNr: EvaluatedInstrumentValue;
  readonly verticalSpeed: EvaluatedInstrumentValue;
  readonly rotorStatus: RotorLimitStatus;
  readonly cautions: string[];
}

/** Evaluates one telemetry channel against the 3 s blanking threshold (HT-ATT-02). */
export function evaluateInstrumentValue(
  reading: TimestampedTelemetryValue,
  nowMs: number
): EvaluatedInstrumentValue {
  const ageMs = Math.max(0, nowMs - reading.updatedAtMs);
  const stale = ageMs > STALE_BLANK_THRESHOLD_MS;
  const missing = reading.value === null || !Number.isFinite(reading.value);
  if (stale || missing) {
    return {
      blanked: true,
      displayValue: null,
      source: reading.source,
      ageMs,
    };
  }
  return {
    blanked: false,
    displayValue: reading.value,
    source: reading.source,
    ageMs,
  };
}

/**
 * Evaluates all helicopter instruments against per-type operating limits and HT-ATT-01/HT-ATT-02
 * rules (Sub-Task 2.8.4).
 */
export function evaluateInstrumentPanel(
  snapshot: InstrumentTelemetrySnapshot,
  typeCode: HelicopterTypeCode,
  nowMs: number
): EvaluatedInstrumentPanel {
  const limits = HELICOPTER_TYPE_LIMITS[typeCode];
  const pitch = evaluateInstrumentValue(snapshot.pitchDegrees, nowMs);
  const roll = evaluateInstrumentValue(snapshot.rollDegrees, nowMs);
  const yaw = evaluateInstrumentValue(snapshot.yawDegrees, nowMs);
  const rotorNr = evaluateInstrumentValue(snapshot.rotorNrPercent, nowMs);
  const verticalSpeed = evaluateInstrumentValue(snapshot.verticalSpeedFpm, nowMs);

  const cautions: string[] = [];
  let rotorStatus: RotorLimitStatus = 'NORMAL';

  if (rotorNr.blanked || rotorNr.displayValue === null) {
    rotorStatus = 'BLANK';
  } else if (rotorNr.displayValue < limits.nrLowWarningPercent) {
    rotorStatus = 'WARNING_LOW_NR';
    cautions.push(
      `LOW ROTOR RPM WARNING: Nr ${rotorNr.displayValue.toFixed(1)}% < ${limits.nrLowWarningPercent}% (${limits.typeCode})`
    );
  } else if (rotorNr.displayValue < limits.nrLowCautionPercent) {
    rotorStatus = 'CAUTION_LOW_NR';
    cautions.push(
      `LOW ROTOR RPM CAUTION: Nr ${rotorNr.displayValue.toFixed(1)}% < ${limits.nrLowCautionPercent}% (${limits.typeCode})`
    );
  } else if (rotorNr.displayValue > limits.nrHighCautionPercent) {
    rotorStatus = 'CAUTION_HIGH_NR';
    cautions.push(
      `HIGH ROTOR RPM CAUTION: Nr ${rotorNr.displayValue.toFixed(1)}% > ${limits.nrHighCautionPercent}% (${limits.typeCode})`
    );
  }

  if (!pitch.blanked && pitch.displayValue !== null && Math.abs(pitch.displayValue) > limits.maxPitchDegrees) {
    cautions.push(
      `PITCH LIMIT CAUTION: ${pitch.displayValue.toFixed(1)}° exceeds ±${limits.maxPitchDegrees}° (${limits.typeCode})`
    );
  }
  if (!roll.blanked && roll.displayValue !== null && Math.abs(roll.displayValue) > limits.maxRollDegrees) {
    cautions.push(
      `BANK LIMIT CAUTION: ${roll.displayValue.toFixed(1)}° exceeds ±${limits.maxRollDegrees}° (${limits.typeCode})`
    );
  }
  if (
    !verticalSpeed.blanked &&
    verticalSpeed.displayValue !== null &&
    Math.abs(verticalSpeed.displayValue) > limits.maxVerticalSpeedFpm
  ) {
    cautions.push(
      `VERTICAL SPEED CAUTION: ${Math.round(verticalSpeed.displayValue)} fpm exceeds ±${limits.maxVerticalSpeedFpm} fpm (${limits.typeCode})`
    );
  }

  return {
    limits,
    pitch,
    roll,
    yaw,
    rotorNr,
    verticalSpeed,
    rotorStatus,
    cautions,
  };
}
