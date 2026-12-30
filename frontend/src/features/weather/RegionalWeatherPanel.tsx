import { formatUtcIso } from '../../shared/aviationFormat';

export interface RegionalWeatherView {
  regionId: string;
  regionName: string;
  stationId: string;
  stationName: string;
  latitude: number;
  longitude: number;
  pressureHpa: number;
  windSpeedKnots: number | null;
  windDirectionDeg: number | null;
  visibilityMetres: number | null;
  cloudCoverPercent: number | null;
  temperatureCelsius: number | null;
  observedAt: string;
  ageSeconds: number;
  stale: boolean;
  simulated: boolean;
  source: string;
  attribution: string;
}

export interface RegionalWeatherResponse {
  attribution: string;
  evaluatedAt: string;
  regions: RegionalWeatherView[];
}

interface RegionalWeatherPanelProps {
  weather: RegionalWeatherResponse | null;
  error: string | null;
}

/**
 * Regional Danish sea-level pressure (QNH stand-in), wind, visibility, cloud, and temperature
 * panel with explicit DMI Open Data CC BY 4.0 attribution on screen (Sub-Task 2.4.1).
 */
export function RegionalWeatherPanel({ weather, error }: RegionalWeatherPanelProps) {
  return (
    <section className="ht-panel" aria-label="Regional Danish Weather & QNH">
      <h1>Regional Weather &amp; Sea-Level Pressure (QNH)</h1>
      {error && (
        <p role="alert" className="ht-error-detail">
          [ERROR] {error}
        </p>
      )}
      {!error && !weather && <p className="ht-muted">Loading regional DMI weather observations…</p>}
      {weather && (
        <>
          <table className="ht-table" data-testid="regional-weather-table">
            <thead>
              <tr>
                <th>Region</th>
                <th>Station</th>
                <th>QNH / MSLP (hPa)</th>
                <th>Age</th>
                <th>Wind</th>
                <th>Vis (m)</th>
                <th>Cloud (%)</th>
                <th>Temp (°C)</th>
                <th>Observed (UTC)</th>
              </tr>
            </thead>
            <tbody>
              {weather.regions.map((region) => (
                <tr key={region.regionId} data-testid={`weather-region-${region.regionId}`}>
                  <td>
                    <strong>{region.regionName}</strong>
                    {region.simulated && (
                      <>
                        {' '}
                        <span className="ht-badge ht-badge-sim">SIMULATED</span>
                      </>
                    )}
                  </td>
                  <td>
                    <code>{region.stationId}</code> · {region.stationName}
                  </td>
                  <td>
                    <strong>{region.pressureHpa.toFixed(1)} hPa</strong>
                  </td>
                  <td>
                    <span
                      className={
                        region.stale ? 'ht-status ht-status-stale' : 'ht-status ht-status-fresh'
                      }
                    >
                      {region.ageSeconds} s{region.stale ? ' [STALE]' : ''}
                    </span>
                  </td>
                  <td>
                    {region.windDirectionDeg !== null && region.windSpeedKnots !== null
                      ? `${Math.round(region.windDirectionDeg)}° / ${region.windSpeedKnots.toFixed(0)} kt`
                      : '—'}
                  </td>
                  <td>
                    {region.visibilityMetres !== null
                      ? `${Math.round(region.visibilityMetres)}`
                      : '—'}
                  </td>
                  <td>
                    {region.cloudCoverPercent !== null
                      ? `${Math.round(region.cloudCoverPercent)}%`
                      : '—'}
                  </td>
                  <td>
                    {region.temperatureCelsius !== null
                      ? `${region.temperatureCelsius.toFixed(1)}°C`
                      : '—'}
                  </td>
                  <td>
                    <code>{formatUtcIso(region.observedAt)}</code>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
          <p className="ht-muted" data-testid="dmi-attribution">
            {weather.attribution} · Evaluated: <code>{formatUtcIso(weather.evaluatedAt)}</code>
          </p>
        </>
      )}
    </section>
  );
}
