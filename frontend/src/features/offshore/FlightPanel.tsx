import { useState } from 'react';
import { cancelOffshoreFlight, departOffshoreFlight } from '../../api/generated/helitrack';
import type {
  FlightRequirement,
  OffshoreFlightView,
  ProblemDetail,
} from '../../api/generated/model';
import { Field, UtcInput } from './FlightPlanForm';
import { FlightProgress, PointOfNoReturn } from './FlightProgress';
import { ReportForm } from './ReportForm';
import { SearchAreaPanel } from './SearchAreaPanel';
import { beyondFuel, formatUtcMinute, fromUtcInput, toUtcInput } from './flightPlanModel';

const REQUIREMENT_TEXT: Record<FlightRequirement, string> = {
  ENDURANCE: 'endurance',
  PEOPLE_ON_BOARD: 'number on board',
};

interface FlightPanelProps {
  flight: OffshoreFlightView;
  operatorId: string;
  onChanged: (flight: OffshoreFlightView) => void;
  onEdit: () => void;
}

export type Answer = { status: 200; data: OffshoreFlightView } | { status: number; data: ProblemDetail };

/**
 * One offshore flight with its progress and its next step (Sub-Tasks 3.5.1 and 3.5.2). Give it a key per flight and version, so
 * that a time typed for one step is never used for the next.
 */
export function FlightPanel({ flight, operatorId, onChanged, onEdit }: FlightPanelProps) {
  // Empty at first: take-off and arrival cannot be undone, so one click must not be enough.
  const [time, setTime] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const planned = flight.status === 'PLANNED';
  const open = planned || flight.status === 'ACTIVE';
  const noOperator = operatorId.trim() === '';
  const outOfReach = beyondFuel(flight);

  const send = async (action: Promise<Answer>) => {
    setBusy(true);
    setError(null);
    try {
      const response = await action;
      if (isFlight(response)) {
        onChanged(response.data);
        return;
      }
      setError(response.data.detail);
    } catch {
      setError('The server did not answer. Look at the list before you try again.');
    }
    setBusy(false);
  };

  const depart = () =>
    void send(
      departOffshoreFlight(flight.id, { version: flight.version, at: fromUtcInput(time), operatorId })
    );

  return (
    <section className="ht-detail-panel" aria-label={`Flight ${flight.callsign}`}>
      <h2>
        {flight.callsign} <span className="ht-status">{flight.status}</span>
      </h2>
      {planned && flight.missing.length > 0 && (
        <p className="ht-terrain-caution">
          <span aria-hidden="true">[!] </span>
          Cannot depart. Missing: {flight.missing.map((item) => REQUIREMENT_TEXT[item]).join(', ')}
        </p>
      )}
      <FlightProgress flight={flight} />
      <dl className="ht-detail-grid">
        <div>
          <dt>Aircraft is</dt>
          <dd>{flight.provenance}</dd>
        </div>
        <div>
          <dt>{flight.departedAt ? 'Took off' : 'Planned departure'}</dt>
          <dd>{formatUtcMinute(flight.departedAt ?? flight.plannedDeparture)}</dd>
        </div>
        <div>
          <dt>Number on board</dt>
          <dd>{flight.peopleOnBoard ?? 'unknown'}</dd>
        </div>
        <div>
          <dt>Fuel until</dt>
          <dd>{flight.fuelUntil ? formatUtcMinute(flight.fuelUntil) : 'unknown'}</dd>
        </div>
        {open && (
          <div>
            <dt>Point of no return</dt>
            <dd>
              <PointOfNoReturn flight={flight} />
            </dd>
          </div>
        )}
        {flight.closedAt && (
          <div>
            <dt>{flight.status === 'ARRIVED' ? 'Arrived' : 'Cancelled'}</dt>
            <dd>{formatUtcMinute(flight.closedAt)}</dd>
          </div>
        )}
        <div>
          <dt>Last change</dt>
          <dd>
            {formatUtcMinute(flight.changedAt)} by {flight.changedBy}
          </dd>
        </div>
      </dl>
      <h3>Route from {flight.departure.name}</h3>
      <ol aria-label="Route">
        {flight.stops.map((stop, index) => (
          <li key={stop.minutesFromDeparture}>
            <strong>{stop.place.name}</strong> ({stop.place.kind.toLowerCase()}){' '}
            {stop.reachedAt
              ? `reached ${formatUtcMinute(stop.reachedAt)}`
              : index < (flight.progress?.reachedStops ?? 0)
                ? 'left out or not reported'
                : `ETA ${formatUtcMinute(stop.eta)}`}
          </li>
        ))}
      </ol>
      {open && outOfReach.length > 0 && (
        <p>
          <span aria-hidden="true">[!] </span>
          Needs fuel on the way: the endurance ends before {outOfReach.join(', ')}.
        </p>
      )}

      {flight.progress?.phase && (
        <SearchAreaPanel flightId={flight.id} operatorId={operatorId} />
      )}
      {flight.status === 'ACTIVE' && (
        <ReportForm
          flight={flight}
          operatorId={operatorId}
          disabled={busy || noOperator}
          send={(action) => void send(action)}
        />
      )}
      {planned && (
        <form
          className="ht-identity-form"
          onSubmit={(event) => {
            event.preventDefault();
            depart();
          }}
        >
          <Field label="Take-off (UTC)">
            <UtcInput value={time} onChange={setTime} />
          </Field>
          <button type="button" className="ht-button" onClick={() => setTime(toUtcInput(new Date()))}>
            Now
          </button>
          <button
            type="submit"
            className="ht-button"
            disabled={busy || noOperator || time === '' || flight.missing.length > 0}
          >
            Record take-off
          </button>
        </form>
      )}
      {open && (
        <button type="button" className="ht-button" onClick={onEdit}>
          Change plan
        </button>
      )}{' '}
      {planned && (
        <button
          type="button"
          className="ht-button"
          disabled={busy || noOperator}
          onClick={() =>
            void send(cancelOffshoreFlight(flight.id, { version: flight.version, operatorId }))
          }
        >
          Cancel flight
        </button>
      )}
      {open && noOperator && <p className="ht-muted">Enter the operator above to record a step.</p>}
      {error && (
        <p role="alert" className="ht-error-detail">
          <span aria-hidden="true">[!] </span>
          {error}
        </p>
      )}
    </section>
  );
}

const isFlight = (answer: Answer): answer is { status: 200; data: OffshoreFlightView } =>
  answer.status === 200;
