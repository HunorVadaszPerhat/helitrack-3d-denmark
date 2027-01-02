import { useState } from 'react';
import { Link } from 'react-router';
import { enterOffshoreSearch, offshoreSearchAreas } from '../../api/generated/helitrack';
import {
  SearchObject,
  type SearchAreaView,
  type SearchCircleView,
  type SearchWindView,
} from '../../api/generated/model';
import { useMay } from '../../auth/access';
import { formatWgs84Position } from '../../shared/aviationFormat';
import { withLabel } from '../../shared/releaseLabel';
import { useCurrentStatus } from '../alerting/useCurrentStatus';
import { Field, UtcInput } from './FlightPlanForm';
import { formatUtcMinute } from './flightPlanModel';
import {
  conditionsInput,
  conditionsRequest,
  degrees,
  describeFlownOn,
  describeLastPosition,
  OBJECT_TEXT,
  type ConditionsInput,
} from './searchAreaModel';
import { SearchPatternPanel } from './SearchPatternPanel';

/** Where to search for a flight that is in an alerting phase (Sub-Task 3.5.4). */
export function SearchAreaPanel({ flightId }: { flightId: string }) {
  const handles = useMay('HANDLE_TRAFFIC');
  const view = useCurrentStatus(offshoreSearchAreas);
  const area = view?.status?.areas.find((each) => each.flightId === flightId);
  return (
    <section aria-label="Search area">
      <h3>Search area</h3>
      {view && !view.current && (
        <p role="alert" className="ht-error-detail">
          [!] The server does not answer. {area && 'This area is the last known one'}
        </p>
      )}
      {area ? (
        <>
          <SearchAreaFacts area={area} />
          {/* A new form for each entry, so that it never shows what a colleague has replaced. */}
          {handles && <ConditionsForm key={area.conditions?.entry ?? 0} area={area} />}
          {area.circles.length > 0 && <SearchPatternPanel area={area} />}
        </>
      ) : (
        view?.current && <p className="ht-muted">It appears with the alarm.</p>
      )}
    </section>
  );
}

function SearchAreaFacts({ area }: { area: SearchAreaView }) {
  const { lastPosition, wind, drift, conditions, helicopters } = area;
  const flownOn = describeFlownOn(area);
  return (
    <>
      <dl className="ht-flight-progress">
        {/* Of the last position, and so of the whole area. */}
        <dt>Label (training)</dt>
        <dd>{area.label}</dd>
        <dt>Last position</dt>
        <dd>
          {describeLastPosition(lastPosition)}, {Math.floor(lastPosition.ageSeconds / 60)} min ago
          {flownOn && <strong>. [!] {flownOn}</strong>}
        </dd>
        <dt>Looking for</dt>
        <dd>{OBJECT_TEXT[area.object]}</dd>
        <dt>Wind</dt>
        <dd>{wind ? describeWind(wind) : <strong>[!] Unknown. Enter it, or no area can be calculated</strong>}</dd>
        <dt>Current</dt>
        <dd>
          {conditions?.current
            ? `towards ${degrees(conditions.current.towardsDegrees)} with ${conditions.current.knots} kt, entered by ${conditions.enteredBy}`
            : 'unknown. Estimated from the wind, so the area is larger'}
        </dd>
        {drift && (
          <>
            <dt>Drift</dt>
            <dd>
              towards {degrees(drift.towardsDegrees)} with {drift.knots.toFixed(1)} kt
            </dd>
          </>
        )}
      </dl>
      {area.circles.length > 0 && <Circles circles={area.circles} />}
      <h4>Helicopters in range</h4>
      {helicopters.length === 0 ? (
        <p className="ht-muted">None in the air picture.</p>
      ) : (
        <ol aria-label="Helicopters in range">
          {helicopters.map((each) => (
            <li key={each.icao24}>
              <strong>{withLabel(each.callsign ?? each.icao24, each.label)}</strong> {each.nauticalMiles.toFixed(1)} NM,
              about {each.minutes} min{each.onGround && ', on the ground'}
            </li>
          ))}
        </ol>
      )}
      <p className="ht-muted">
        Time at an assumed speed. Ask for fuel, equipment and crew. <Link to="/globe">See it on the globe</Link>
      </p>
    </>
  );
}

const describeWind = (wind: SearchWindView): string =>
  `from ${degrees(wind.fromDegrees)} with ${wind.knots.toFixed(0)} kt, ` +
  (wind.station
    ? `${wind.station} ${formatUtcMinute(wind.observedAt)}${wind.simulated ? ' [SIMULATED]' : ''}`
    : 'entered by an operator');

function Circles({ circles }: { circles: SearchCircleView[] }) {
  return (
    <div className="ht-table-wrap">
      <table className="ht-table" aria-label="Search circles">
        <thead>
          <tr>
            <th scope="col">Time</th>
            <th scope="col">Centre</th>
            <th scope="col">Radius</th>
            <th scope="col">Drift</th>
          </tr>
        </thead>
        <tbody>
          {circles.map((circle) => (
            <tr key={circle.minutesAhead}>
              <th scope="row">
                {circle.minutesAhead === 0 ? 'Now' : `+${circle.minutesAhead} min`}
                <br />
                {formatUtcMinute(circle.at)}
              </th>
              <td>{formatWgs84Position(circle.latitude, circle.longitude)}</td>
              <td className="ht-num">{circle.radiusNm.toFixed(1)} NM</td>
              <td className="ht-num">{circle.driftNm.toFixed(1)} NM</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

function ConditionsForm({ area }: { area: SearchAreaView }) {
  // The entry as it was when the form was opened. The area itself is replaced every second.
  const [entered] = useState(area.conditions);
  const [input, setInput] = useState<ConditionsInput>(() => conditionsInput(entered));
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const change = (part: Partial<ConditionsInput>) =>
    setInput((before) => ({ ...before, ...part }));

  const filled = (...values: string[]) => values.some((value) => value !== '');
  const wind = filled(input.windFrom, input.windKnots);
  const current = filled(input.currentTowards, input.currentKnots);
  const position = filled(input.latitude, input.longitude, input.positionAt, input.positionError);

  const number = (
    label: string,
    name: keyof ConditionsInput,
    required: boolean,
    [min, max]: [number, number]
  ) => (
    <Field label={label}>
      <input
        type="number"
        step="any"
        min={min}
        max={max}
        required={required}
        value={input[name]}
        onChange={(e) => change({ [name]: e.target.value })}
      />
    </Field>
  );

  const save = async () => {
    setBusy(true);
    setError(null);
    try {
      const response = await enterOffshoreSearch(area.flightId, conditionsRequest(input, entered));
      if (response.status !== 200) setError(response.data.detail);
    } catch {
      setError('The server did not answer. Look at the area before you try again.');
    }
    setBusy(false);
  };

  return (
    <details className="ht-search-entry">
      <summary>Enter wind, current or a better position</summary>
      <form
        className="ht-plan-form"
        aria-label="Search conditions"
        onSubmit={(event) => {
          event.preventDefault();
          void save();
        }}
      >
        <Field label="Looking for">
          <select
            value={input.object}
            onChange={(e) => change({ object: e.target.value as SearchObject })}
          >
            {Object.values(SearchObject).map((object) => (
              <option key={object} value={object}>
                {OBJECT_TEXT[object]}
              </option>
            ))}
          </select>
        </Field>
        <fieldset>
          <legend>Wind (empty: from the weather station)</legend>
          {number('From (degrees)', 'windFrom', wind, [0, 360])}
          {number('Wind speed (kt)', 'windKnots', wind, [0, 100])}
        </fieldset>
        <fieldset>
          <legend>Current (empty: unknown)</legend>
          {number('Towards (degrees)', 'currentTowards', current, [0, 360])}
          {number('Current speed (kt)', 'currentKnots', current, [0, 10])}
        </fieldset>
        <fieldset>
          <legend>Last position from a beacon or a call (empty: none)</legend>
          <p className="ht-muted">Everybody sees it, also who may not see restricted aircraft.</p>
          {number('Latitude', 'latitude', position, [-90, 90])}
          {number('Longitude', 'longitude', position, [-180, 180])}
          <Field label="Time of the position (UTC)">
            <UtcInput
              value={input.positionAt}
              required={position}
              onChange={(positionAt) => change({ positionAt })}
            />
          </Field>
          {number('Position error (NM)', 'positionError', position, [0, 100])}
        </fieldset>
        <button type="submit" className="ht-button" disabled={busy}>
          Record conditions
        </button>
        {error && (
          <p role="alert" className="ht-error-detail">
            <span aria-hidden="true">[!] </span>
            {error}
          </p>
        )}
      </form>
    </details>
  );
}
