import { render, screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import type { RegionalWeatherResponse } from './RegionalWeatherPanel';
import { WeatherLayerOverlay } from './WeatherLayerOverlay';
import { estimateFreezingLevelFeetMsl, windFlowVector } from './weatherLayerModel';

/**
 * Verifies Sub-Task 2.4.5 ("Wind, pressure, visibility and freezing level for the selected area.
 * Done when: A 270° wind is drawn blowing from the west.").
 */
describe('WeatherLayerOverlay & weatherLayerModel (2.4.5)', () => {
  it('maps 270° wind to blowing FROM the west (dx = +1 eastward, dy = 0)', () => {
    const west = windFlowVector(270);
    expect(west.fromDeg).toBe(270);
    expect(west.toDeg).toBe(90);
    expect(west.dx).toBe(1);
    expect(west.dy).toBe(0);
    expect(west.cardinalFrom).toBe('W');

    // Cross-check the other cardinal directions.
    expect(windFlowVector(0)).toMatchObject({ fromDeg: 0, toDeg: 180, dx: 0, dy: -1, cardinalFrom: 'N' });
    expect(windFlowVector(90)).toMatchObject({ fromDeg: 90, toDeg: 270, dx: -1, dy: 0, cardinalFrom: 'E' });
    expect(windFlowVector(180)).toMatchObject({ fromDeg: 180, toDeg: 0, dx: 0, dy: 1, cardinalFrom: 'S' });
  });

  it('estimates ISA freezing level in feet MSL and clamps sub-zero temperatures to surface', () => {
    expect(estimateFreezingLevelFeetMsl(6.5)).toBe(3281);
    expect(estimateFreezingLevelFeetMsl(0)).toBe(0);
    expect(estimateFreezingLevelFeetMsl(-3.5)).toBe(0);
    expect(estimateFreezingLevelFeetMsl(null)).toBeNull();
  });

  it('draws a 270° wind arrow pointing from west (x1 < x2) to east alongside QNH, visibility, and freezing level', () => {
    const weather: RegionalWeatherResponse = {
      attribution: 'Data: Danish Meteorological Institute (DMI) Open Data — CC BY 4.0',
      evaluatedAt: '2026-12-30T16:00:00Z',
      regions: [
        {
          regionId: 'zealand',
          regionName: 'Zealand (Kastrup / Roskilde)',
          stationId: '06180',
          stationName: 'Københavns Lufthavn (EKCH)',
          latitude: 55.6159,
          longitude: 12.6454,
          pressureHpa: 990.0,
          windSpeedKnots: 14.0,
          windDirectionDeg: 270.0,
          visibilityMetres: 10000,
          cloudCoverPercent: 45,
          temperatureCelsius: 6.5,
          observedAt: '2026-12-30T15:58:00Z',
          ageSeconds: 120,
          stale: false,
          simulated: false,
          source: 'DMI Open Data (CC BY 4.0)',
          attribution: 'Data: Danish Meteorological Institute (DMI) Open Data — CC BY 4.0',
        },
      ],
    };

    render(
      <WeatherLayerOverlay
        weather={weather}
        selectedRegionId="zealand"
        onSelectRegion={vi.fn()}
      />
    );

    const arrow = screen.getByTestId('wind-arrow');
    expect(arrow.getAttribute('data-wind-from-deg')).toBe('270');
    expect(arrow.getAttribute('data-wind-to-deg')).toBe('90');
    expect(arrow.getAttribute('data-flow-dx')).toBe('1.000');
    expect(arrow.getAttribute('data-flow-dy')).toBe('0.000');

    // Shaft starts on the west (x1 = 10) and points east (x2 = 38) horizontally (y1 = y2 = 24).
    const shaft = screen.getByTestId('wind-arrow-shaft');
    expect(Number(shaft.getAttribute('x1'))).toBeLessThan(Number(shaft.getAttribute('x2')));
    expect(Number(shaft.getAttribute('y1'))).toBe(Number(shaft.getAttribute('y2')));

    expect(screen.getByTestId('wind-summary').textContent).toContain('270° T (from W)');
    expect(screen.getByTestId('pressure-summary').textContent).toContain('990.0 hPa');
    expect(screen.getByTestId('visibility-summary').textContent).toContain('10.0 km');
    expect(screen.getByTestId('freezing-level-summary').textContent).toContain('3,281 ft MSL');
  });
});
