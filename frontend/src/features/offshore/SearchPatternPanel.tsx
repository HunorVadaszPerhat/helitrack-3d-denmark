import { useState } from 'react';
import { offshoreSearchPattern } from '../../api/generated/helitrack';
import {
  OffshoreSearchPatternMinutesAhead,
  SearchPatternKind,
  type SearchAreaView,
  type SearchPatternView,
} from '../../api/generated/model';
import { formatWgs84Position } from '../../shared/aviationFormat';
import { Field } from './FlightPlanForm';
import { formatUtcMinute } from './flightPlanModel';
import { degrees } from './searchAreaModel';
import { basisOf, describeTurn, PATTERN_TEXT, PATTERN_USE, sketch } from './searchPatternModel';

/** How to fly over the search area, with the file for the crew (Sub-Task 3.5.5). */
export function SearchPatternPanel({ area }: { area: SearchAreaView }) {
  const [kind, setKind] = useState<SearchPatternKind>('EXPANDING_SQUARE');
  const [minutesAhead, setMinutesAhead] = useState<OffshoreSearchPatternMinutesAhead>(30);
  const [spacing, setSpacing] = useState('');
  const [knots, setKnots] = useState('90');
  const [result, setResult] = useState<{ pattern: SearchPatternView; basis: string } | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const calculate = async () => {
    setBusy(true);
    setError(null);
    // An old pattern next to a new question could be taken for the answer.
    setResult(null);
    const basis = basisOf(area);
    try {
      const response = await offshoreSearchPattern(area.flightId, {
        kind,
        minutesAhead,
        trackSpacingNm: Number(spacing),
        knots: Number(knots),
      });
      if (response.status === 200) setResult({ pattern: response.data, basis });
      else setError(response.data.detail);
    } catch {
      setError('The server did not answer.');
    }
    setBusy(false);
  };

  return (
    <section aria-label="Search pattern">
      <h4>Search pattern</h4>
      <form
        className="ht-plan-form"
        aria-label="Search pattern settings"
        onSubmit={(event) => {
          event.preventDefault();
          void calculate();
        }}
      >
        <Field label="Pattern">
          <select value={kind} onChange={(e) => setKind(e.target.value as SearchPatternKind)}>
            {Object.values(SearchPatternKind).map((each) => (
              <option key={each} value={each}>
                {PATTERN_TEXT[each]}
              </option>
            ))}
          </select>
        </Field>
        <Field label="Start of the search">
          <select
            value={minutesAhead}
            onChange={(e) =>
              setMinutesAhead(Number(e.target.value) as OffshoreSearchPatternMinutesAhead)
            }
          >
            {Object.values(OffshoreSearchPatternMinutesAhead).map((each) => (
              <option key={each} value={each}>
                {each === 0 ? 'Now' : `In ${each} min`}
              </option>
            ))}
          </select>
        </Field>
        <Field label="Track spacing (NM)">
          <input
            type="number"
            step="any"
            min={0.1}
            max={50}
            required
            value={spacing}
            onChange={(e) => setSpacing(e.target.value)}
          />
        </Field>
        <Field label="Search speed (kt)">
          <input
            type="number"
            step="any"
            min={1}
            max={200}
            required
            value={knots}
            onChange={(e) => setKnots(e.target.value)}
          />
        </Field>
        <p className="ht-muted">{PATTERN_USE[kind]}</p>
        <button type="submit" className="ht-button" disabled={busy}>
          Calculate pattern
        </button>
        {error && (
          <p role="alert" className="ht-error-detail">
            <span aria-hidden="true">[!] </span>
            {error}
          </p>
        )}
      </form>
      {result && (
        <Pattern pattern={result.pattern} area={area} changed={result.basis !== basisOf(area)} />
      )}
    </section>
  );
}

function Pattern({
  pattern,
  area,
  changed,
}: {
  pattern: SearchPatternView;
  area: SearchAreaView;
  changed: boolean;
}) {
  return (
    <>
      {changed && (
        <p role="alert" className="ht-error-detail">
          [!] The last position or the conditions have changed. Calculate the pattern again
        </p>
      )}
      <p>
        <strong>
          {PATTERN_TEXT[pattern.kind]} {area.callsign} [{area.provenance}]
        </strong>{' '}
        for the area of {formatUtcMinute(pattern.at)}, calculated{' '}
        {formatUtcMinute(pattern.calculatedAt)}
      </p>
      {!pattern.coversArea && (
        <p>
          <strong>
            [!] It reaches {pattern.reachNm.toFixed(2)} NM from the centre, but the radius of the
            area is {pattern.radiusNm.toFixed(1)} NM. The rest is not searched
          </strong>
        </p>
      )}
      <Sketch pattern={pattern} />
      <dl className="ht-flight-progress">
        <dt>Starts at</dt>
        <dd>{formatWgs84Position(pattern.start.latitude, pattern.start.longitude)}</dd>
        <dt>Length</dt>
        <dd>
          {pattern.lengthNm.toFixed(1)} NM, {pattern.flightMinutes} min at {pattern.knots} kt. With
          turns and sightings, plan {pattern.onSceneMinutes} min
        </dd>
        <dt>Meanwhile</dt>
        <dd>
          the area drifts {pattern.driftMeanwhileNm.toFixed(1)} NM. The pattern does not move with it
        </dd>
      </dl>
      <button type="button" className="ht-button" onClick={() => download(pattern)}>
        Download GPX
      </button>
      <div className="ht-table-wrap">
        <table className="ht-table" aria-label="Search legs">
          <thead>
            <tr>
              <th scope="col">Leg</th>
              <th scope="col">Turn</th>
              <th scope="col">Course (true)</th>
              <th scope="col">Length</th>
              <th scope="col">Ends at</th>
            </tr>
          </thead>
          <tbody>
            {pattern.legs.map((leg) => (
              <tr key={leg.number}>
                <th scope="row">{leg.number}</th>
                <td>{describeTurn(leg.number, leg.turnDegrees)}</td>
                <td className="ht-num">{degrees(leg.courseDegrees)}</td>
                <td className="ht-num">{leg.lengthNm.toFixed(2)} NM</td>
                <td>{formatWgs84Position(leg.end.latitude, leg.end.longitude)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </>
  );
}

function Sketch({ pattern }: { pattern: SearchPatternView }) {
  const { size, middle, radius, points } = sketch(pattern);
  const [start, first] = points;
  return (
    <svg
      className="ht-pattern-sketch"
      viewBox={`0 0 ${size} ${size}`}
      role="img"
      aria-label={`${PATTERN_TEXT[pattern.kind]} over the search area, north up. The legs are in the table`}
    >
      <defs>
        <marker
          id="ht-pattern-arrow"
          viewBox="0 0 10 10"
          refX="8"
          refY="5"
          markerWidth="7"
          markerHeight="7"
          orient="auto"
        >
          <path d="M0 0 L10 5 L0 10 z" />
        </marker>
      </defs>
      <circle cx={middle} cy={middle} r={radius} />
      <polyline points={points.map(({ x, y }) => `${x},${y}`).join(' ')} />
      {/* The first leg again, with an arrow for its direction. */}
      <line
        x1={start!.x}
        y1={start!.y}
        x2={first!.x}
        y2={first!.y}
        markerEnd="url(#ht-pattern-arrow)"
      />
      <rect x={start!.x - 5} y={start!.y - 5} width={10} height={10} />
      <text x={size - 8} y={16} textAnchor="end">
        N ↑
      </text>
      <text x={8} y={16}>
        ■ start
      </text>
    </svg>
  );
}

function download({ fileName, gpx }: SearchPatternView) {
  const url = URL.createObjectURL(new Blob([gpx], { type: 'application/gpx+xml' }));
  const link = document.createElement('a');
  link.href = url;
  link.download = fileName;
  link.click();
  URL.revokeObjectURL(url);
}
