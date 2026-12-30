import { describe, expect, it } from 'vitest';
import {
  formatAltitudeFeet,
  formatAltitudeWithReference,
  formatDataAge,
  formatDegreesTrue,
  formatSpeedKnots,
  formatUtcIso,
  formatUtcTime,
  formatWgs84Position,
} from './aviationFormat';

describe('Centralized aviation units and UTC Z time formatting (1.5.5, 2.4.2)', () => {
  it('formats altitudes in feet with thousands separator and safe missing handling', () => {
    expect(formatAltitudeFeet(1500)).toBe('1,500 ft');
    expect(formatAltitudeFeet(1499.6)).toBe('1,500 ft');
    expect(formatAltitudeFeet(0)).toBe('0 ft');
    expect(formatAltitudeFeet(-0.2)).toBe('0 ft');
    expect(formatAltitudeFeet(-120)).toBe('-120 ft');
    expect(formatAltitudeFeet(null)).toBe('—');
    expect(formatAltitudeFeet(undefined)).toBe('—');
    expect(formatAltitudeFeet(Number.NaN)).toBe('—');
  });

  it('labels every altitude with its vertical reference datum and UNCORRECTED flag (HT-ALT-01, HT-ALT-03)', () => {
    expect(formatAltitudeWithReference(1500, 'STANDARD_PRESSURE_1013_25_HPA')).toBe(
      '1,500 ft FL (1013.25 hPa)'
    );
    expect(formatAltitudeWithReference(859, 'MEAN_SEA_LEVEL')).toBe('859 ft MSL');
    expect(formatAltitudeWithReference(713, 'GROUND_LEVEL')).toBe('713 ft AGL');
    expect(formatAltitudeWithReference(979, 'WGS84_ELLIPSOID')).toBe(
      '979 ft ELLIPSOID (WGS-84)'
    );
    expect(formatAltitudeWithReference(1500, 'STANDARD_PRESSURE_1013_25_HPA', false)).toBe(
      '1,500 ft FL (1013.25 hPa) [UNCORRECTED]'
    );
    expect(formatAltitudeWithReference(null, 'MEAN_SEA_LEVEL')).toBe('—');
  });

  it('formats ground speeds in knots and clamps negative noise to 0 kt', () => {
    expect(formatSpeedKnots(120.4)).toBe('120 kt');
    expect(formatSpeedKnots(0)).toBe('0 kt');
    expect(formatSpeedKnots(-2)).toBe('0 kt');
    expect(formatSpeedKnots(null)).toBe('—');
  });

  it('formats headings and true tracks as 3-digit zero-padded degrees true', () => {
    expect(formatDegreesTrue(0)).toBe('000° T');
    expect(formatDegreesTrue(5)).toBe('005° T');
    expect(formatDegreesTrue(90)).toBe('090° T');
    expect(formatDegreesTrue(275.4)).toBe('275° T');
    expect(formatDegreesTrue(359.6)).toBe('000° T');
    expect(formatDegreesTrue(360)).toBe('000° T');
    expect(formatDegreesTrue(-10)).toBe('350° T');
    expect(formatDegreesTrue(null)).toBe('—');
  });

  it('formats data age in whole seconds and WGS-84 coordinates with hemispheres', () => {
    expect(formatDataAge(5)).toBe('5 s');
    expect(formatDataAge(125.2)).toBe('125 s');
    expect(formatDataAge(-4)).toBe('0 s');
    expect(formatDataAge(null)).toBe('—');

    expect(formatWgs84Position(55.5856, 12.1314)).toBe('55.5856° N, 12.1314° E');
    expect(formatWgs84Position(-33.8688, -151.2093)).toBe('33.8688° S, 151.2093° W');
    expect(formatWgs84Position(null, 12.0)).toBe('—');
  });

  it('always formats timestamps in UTC ending with Z, converting local offsets cleanly', () => {
    // Already UTC with Z.
    expect(formatUtcIso('2026-12-30T10:00:00Z')).toBe('2026-12-30T10:00:00Z');
    expect(formatUtcTime('2026-12-30T10:00:00Z')).toBe('10:00:00Z');

    // Denmark CET (+01:00) converted to UTC Z.
    expect(formatUtcIso('2026-12-30T11:15:30+01:00')).toBe('2026-12-30T10:15:30Z');
    expect(formatUtcTime('2026-12-30T11:15:30+01:00')).toBe('10:15:30Z');

    // Milliseconds stripped cleanly, still ending with Z.
    expect(formatUtcIso('2026-12-30T10:05:09.789Z')).toBe('2026-12-30T10:05:09Z');

    // Date object input.
    expect(formatUtcIso(new Date('2026-12-30T08:30:00Z'))).toBe('2026-12-30T08:30:00Z');

    // Missing or invalid inputs never emit a bare time without Z.
    expect(formatUtcIso(null)).toBe('—');
    expect(formatUtcIso('')).toBe('—');
    expect(formatUtcIso('not-a-date')).toBe('—');
    expect(formatUtcTime(undefined)).toBe('—');
  });
});
