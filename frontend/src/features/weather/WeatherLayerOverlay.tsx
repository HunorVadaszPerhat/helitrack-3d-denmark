import { formatAltitudeWithReference, formatDegreesTrue } from '../../shared/aviationFormat';
import type { RegionalWeatherResponse } from './RegionalWeatherPanel';
import { estimateFreezingLevelFeetMsl, windFlowVector } from './weatherLayerModel';

interface WeatherLayerOverlayProps {
  weather: RegionalWeatherResponse | null;
  selectedRegionId: string;
  onSelectRegion: (regionId: string) => void;
}

/**
 * Interactive weather layer panel displaying wind direction & speed, sea-level pressure (QNH),
 * visibility, and ISA freezing level for the selected Danish airspace area (Sub-Task 2.4.5).
 *
 * Wind arrows follow aviation meteorological convention: a 270° wind is drawn starting on the west
 * side of the compass rose and pointing east (blowing FROM the west).
 */
export function WeatherLayerOverlay({
  weather,
  selectedRegionId,
  onSelectRegion,
}: WeatherLayerOverlayProps) {
  if (!weather || weather.regions.length === 0) {
    return (
      <aside className="ht-panel" data-testid="weather-layer-overlay" aria-label="Weather Layer">
        <strong>Weather Layer</strong> — <span className="ht-muted">Loading DMI weather…</span>
      </aside>
    );
  }

  const active =
    weather.regions.find((r) => r.regionId === selectedRegionId) ?? weather.regions[0];
  if (!active) {
    return null;
  }
  const wind =
    active.windDirectionDeg !== null ? windFlowVector(active.windDirectionDeg) : null;
  const freezingFt = estimateFreezingLevelFeetMsl(active.temperatureCelsius);

  // SVG compass rose (48x48, center at 24,24): +x is East, -y is North.
  // A 270° wind (from West, dx=+1, dy=0) draws from (10, 24) to (38, 24) pointing East.
  const cx = 24;
  const cy = 24;
  const halfLen = 14;
  const x1 = wind ? cx - wind.dx * halfLen : cx;
  const y1 = wind ? cy + wind.dy * halfLen : cy;
  const x2 = wind ? cx + wind.dx * halfLen : cx;
  const y2 = wind ? cy - wind.dy * halfLen : cy;

  return (
    <aside className="ht-panel" data-testid="weather-layer-overlay" aria-label="Weather Layer">
      <div style={{ display: 'flex', flexWrap: 'wrap', gap: '1rem', alignItems: 'center' }}>
        <label>
          <strong>Weather Area:</strong>{' '}
          <select
            aria-label="Weather area"
            value={active.regionId}
            onChange={(e) => onSelectRegion(e.target.value)}
          >
            {weather.regions.map((r) => (
              <option key={r.regionId} value={r.regionId}>
                {r.regionName}
              </option>
            ))}
          </select>
        </label>

        {wind && (
          <div style={{ display: 'inline-flex', alignItems: 'center', gap: '0.5rem' }}>
            <svg
              width={48}
              height={48}
              viewBox="0 0 48 48"
              role="img"
              aria-label={`Wind ${Math.round(wind.fromDeg)} degrees blowing from ${wind.cardinalFrom}`}
              data-testid="wind-arrow"
              data-wind-from-deg={Math.round(wind.fromDeg)}
              data-wind-to-deg={Math.round(wind.toDeg)}
              data-flow-dx={wind.dx.toFixed(3)}
              data-flow-dy={wind.dy.toFixed(3)}
            >
              <defs>
                <marker
                  id="ht-wind-arrowhead"
                  markerWidth="6"
                  markerHeight="6"
                  refX="5"
                  refY="3"
                  orient="auto"
                >
                  <path d="M0,0 L6,3 L0,6 Z" fill="#38bdf8" />
                </marker>
              </defs>
              <circle cx={cx} cy={cy} r={20} fill="none" stroke="#475569" strokeWidth={1} />
              <line
                data-testid="wind-arrow-shaft"
                x1={x1}
                y1={y1}
                x2={x2}
                y2={y2}
                stroke="#38bdf8"
                strokeWidth={2.5}
                markerEnd="url(#ht-wind-arrowhead)"
              />
            </svg>
            <span data-testid="wind-summary">
              <strong>Wind:</strong> {formatDegreesTrue(wind.fromDeg)} (from {wind.cardinalFrom}){' '}
              {active.windSpeedKnots !== null ? `${Math.round(active.windSpeedKnots)} kt` : ''}
            </span>
          </div>
        )}

        <span data-testid="pressure-summary">
          <strong>QNH:</strong> {active.pressureHpa.toFixed(1)} hPa ({active.stationId},{' '}
          {active.ageSeconds} s)
        </span>

        <span data-testid="visibility-summary">
          <strong>Visibility:</strong>{' '}
          {active.visibilityMetres !== null
            ? `${(active.visibilityMetres / 1000).toFixed(1)} km`
            : '—'}
        </span>

        <span data-testid="freezing-level-summary">
          <strong>Freezing Level (0 °C):</strong>{' '}
          {freezingFt !== null
            ? freezingFt === 0
              ? 'SURFACE (0 ft MSL)'
              : formatAltitudeWithReference(freezingFt, 'MEAN_SEA_LEVEL')
            : '—'}
        </span>
      </div>
      <div className="ht-muted" style={{ marginTop: '0.25rem', fontSize: '0.8rem' }}>
        {weather.attribution}
      </div>
    </aside>
  );
}
