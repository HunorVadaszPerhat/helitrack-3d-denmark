/**
 * Meteorological wind vector and ISA freezing-level calculations for the 3D globe weather layer
 * (Sub-Task 2.4.5).
 *
 * Aviation wind convention: wind direction is ALWAYS the compass bearing the wind blows FROM
 * (degrees True). Therefore a 270° wind blows FROM the west (270° T) TOWARD the east (090° T),
 * giving a positive eastward flow vector (dx = +1, dy = 0).
 */

export interface WindFlowVector {
  /** Normalized direction the wind blows FROM in [0, 360) degrees True. */
  fromDeg: number;
  /** Direction the air mass moves TOWARD in [0, 360) degrees True: (fromDeg + 180) % 360. */
  toDeg: number;
  /** Unit eastward flow component (+1 = blowing east, -1 = blowing west). */
  dx: number;
  /** Unit northward flow component (+1 = blowing north, -1 = blowing south). */
  dy: number;
  /** 8-point compass sector the wind blows FROM (e.g. 'W' for 270°). */
  cardinalFrom: string;
}

const CARDINALS = ['N', 'NE', 'E', 'SE', 'S', 'SW', 'W', 'NW'] as const;

/** Standard ISA tropospheric lapse rate: 6.5 °C / km = 1.9812 °C per 1,000 ft. */
export const ISA_LAPSE_RATE_C_PER_1000_FT = 1.9812;

export function windFlowVector(windFromDeg: number): WindFlowVector {
  const fromDeg = ((windFromDeg % 360) + 360) % 360;
  const toDeg = (fromDeg + 180) % 360;
  const toRad = (toDeg * Math.PI) / 180;
  const rawDx = Math.sin(toRad);
  const rawDy = Math.cos(toRad);
  // Snap tiny floating-point residuals (e.g. cos(90°) = 6.12e-17) cleanly to 0.
  const dx = Math.abs(rawDx) < 1e-10 ? 0 : rawDx;
  const dy = Math.abs(rawDy) < 1e-10 ? 0 : rawDy;
  const cardinalIndex = Math.round(fromDeg / 45) % 8;

  return {
    fromDeg,
    toDeg,
    dx,
    dy,
    cardinalFrom: CARDINALS[cardinalIndex] ?? 'N',
  };
}

/**
 * Estimates the 0 °C freezing level in feet MSL from sea-level dry-bulb temperature (°C) using the
 * ISA tropospheric lapse rate (1.9812 °C / 1,000 ft). Returns 0 ft MSL when surface temperature is
 * at or below 0 °C.
 */
export function estimateFreezingLevelFeetMsl(temperatureCelsius: number | null): number | null {
  if (temperatureCelsius === null || !Number.isFinite(temperatureCelsius)) {
    return null;
  }
  if (temperatureCelsius <= 0) {
    return 0;
  }
  return Math.round((temperatureCelsius / ISA_LAPSE_RATE_C_PER_1000_FT) * 1000);
}
