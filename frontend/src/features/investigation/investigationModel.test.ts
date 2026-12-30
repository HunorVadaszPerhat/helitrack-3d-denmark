import { describe, expect, it } from 'vitest';
import {
  buildSparklinePoints,
  deserializeInvestigationCase,
  measureDistanceGreatCircle,
  serializeInvestigationCase,
  type InvestigationCase,
} from './investigationModel';

describe('Sub-Task 3.1.4 — Investigation workspace model', () => {
  it('measures Roskilde (EKRK) to Kastrup (EKCH) distance, bearing, and vertical separation', () => {
    const m = measureDistanceGreatCircle(
      'dist-1',
      '2026-12-29T09:02:00Z',
      'EKRK to EKCH',
      { latDeg: 55.5856, lonDeg: 12.1314, altFt: 1450 },
      { latDeg: 55.618, lonDeg: 12.6508, altFt: 1150 },
    );

    expect(m.horizontalNm).toBeGreaterThan(17.5);
    expect(m.horizontalNm).toBeLessThan(18.0);
    expect(m.horizontalMetres).toBeCloseTo(m.horizontalNm * 1852, 1);
    expect(m.verticalFeet).toBe(300);
    expect(m.initialBearingDeg).toBeGreaterThan(82);
    expect(m.initialBearingDeg).toBeLessThan(85);
  });

  it('builds SVG polyline paths for altitude and speed over time', () => {
    const path = buildSparklinePoints([1450, 1300, 1250, 1150], 260, 72);
    const coords = path.split(' ');
    expect(coords).toHaveLength(4);
    expect(coords[0]).toBe('6.0,6.0');
    expect(coords[3]).toBe('254.0,66.0');
    expect(buildSparklinePoints([], 260, 72)).toBe('');
  });

  it('Done-when: a saved investigation case serializes and reopens identically', () => {
    const saved: InvestigationCase = {
      schemaVersion: 1,
      replay: true,
      caseId: 'CASE-2026-001',
      title: 'S6: Entry at Kastrup (990 hPa)',
      sessionId: 'rpl-s6-kastrup',
      windowStart: '2026-12-29T09:00:00Z',
      windowEnd: '2026-12-29T09:30:00Z',
      savedClockTime: '2026-12-29T09:03:00Z',
      savedPlaybackSpeed: 2,
      replayMode: 'AS_RECOMPUTED',
      selectedSubjectId: '458101',
      bookmarks: [
        {
          id: 'bm-1',
          timestamp: '2026-12-29T09:02:00Z',
          label: 'Approaching EKCH CTR',
          subjectId: '458101',
          category: 'ALERT',
        },
      ],
      notes: [
        {
          id: 'note-1',
          timestamp: '2026-12-29T09:03:05Z',
          author: 'investigator-dk',
          text: 'QNH 990 hPa verified against DMI observation.',
          linkedBookmarkId: 'bm-1',
        },
      ],
      measurements: [
        measureDistanceGreatCircle(
          'm-1',
          '2026-12-29T09:02:00Z',
          'Distance to CTR',
          { latDeg: 55.605, lonDeg: 12.48, altFt: 1250 },
          { latDeg: 55.618, lonDeg: 12.6508, altFt: 1150 },
        ),
      ],
      telemetryBySubject: {
        '458101': [
          { timestamp: '2026-12-29T09:00:00Z', altitudeFeet: 1450, groundSpeedKnots: 118 },
          { timestamp: '2026-12-29T09:03:00Z', altitudeFeet: 1150, groundSpeedKnots: 108 },
        ],
      },
      savedAt: '2026-12-29T10:00:00Z',
    };

    const json = serializeInvestigationCase(saved);
    const reopened = deserializeInvestigationCase(json);
    expect(reopened).toEqual(saved);
  });

  it('HT-RPL-02: refuses to reopen a case missing replay=true', () => {
    const tampered = JSON.stringify({
      schemaVersion: 1,
      replay: false,
      caseId: 'CASE-BAD',
      title: 'Tampered',
      sessionId: 'rpl-1',
      savedPlaybackSpeed: 1,
      replayMode: 'AS_SEEN',
    });
    expect(() => deserializeInvestigationCase(tampered)).toThrow(/HT-RPL-02/);
  });
});
