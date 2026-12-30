import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import {
  RegionalWeatherPanel,
  type RegionalWeatherResponse,
} from './RegionalWeatherPanel';

/**
 * Verifies Sub-Task 2.4.1 ("Done when: Each region has a current pressure value with its age and
 * station, and DMI is credited on screen").
 */
describe('RegionalWeatherPanel (2.4.1)', () => {
  it('renders current pressure, age, station for each region and credits DMI on screen', () => {
    const sample: RegionalWeatherResponse = {
      attribution: 'Data: Danish Meteorological Institute (DMI) Open Data — CC BY 4.0',
      evaluatedAt: '2026-12-30T16:00:00Z',
      regions: [
        {
          regionId: 'denmark',
          regionName: 'Denmark (FIR København)',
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
        {
          regionId: 'north-sea',
          regionName: 'North Sea (Offshore Helidecks)',
          stationId: '06052',
          stationName: 'Thyborøn (North Sea Coast)',
          latitude: 56.7069,
          longitude: 8.2188,
          pressureHpa: 988.2,
          windSpeedKnots: 22.0,
          windDirectionDeg: 280.0,
          visibilityMetres: 7500,
          cloudCoverPercent: 75,
          temperatureCelsius: 7.8,
          observedAt: '2026-12-30T15:58:00Z',
          ageSeconds: 120,
          stale: false,
          simulated: false,
          source: 'DMI Open Data (CC BY 4.0)',
          attribution: 'Data: Danish Meteorological Institute (DMI) Open Data — CC BY 4.0',
        },
      ],
    };

    render(<RegionalWeatherPanel weather={sample} error={null} />);

    const denmarkRow = screen.getByTestId('weather-region-denmark');
    expect(denmarkRow.textContent).toContain('06180');
    expect(denmarkRow.textContent).toContain('990.0 hPa');
    expect(denmarkRow.textContent).toContain('120 s');

    const northSeaRow = screen.getByTestId('weather-region-north-sea');
    expect(northSeaRow.textContent).toContain('06052');
    expect(northSeaRow.textContent).toContain('988.2 hPa');
    expect(northSeaRow.textContent).toContain('280° / 22 kt');

    const credit = screen.getByTestId('dmi-attribution');
    expect(credit.textContent).toContain('Danish Meteorological Institute (DMI)');
    expect(credit.textContent).toContain('CC BY 4.0');
  });
});
