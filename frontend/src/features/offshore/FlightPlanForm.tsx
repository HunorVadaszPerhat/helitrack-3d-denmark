import { useState, type ReactNode } from 'react';
import { fileOffshoreFlight, reviseOffshoreFlight } from '../../api/generated/helitrack';
import {
  PlaceKind,
  type FlightPlace,
  type OffshoreFlightView,
} from '../../api/generated/model';
import {
  emptyPlace,
  emptyPlan,
  emptyStop,
  placeInput,
  planOf,
  toRequest,
  type PlaceInput,
  type PlanInput,
  type StopInput,
} from './flightPlanModel';

interface FlightPlanFormProps {
  /** Null for a new plan. */
  flight: OffshoreFlightView | null;
  places: readonly FlightPlace[];
  operatorId: string;
  onSaved: (flight: OffshoreFlightView) => void;
  onClose: () => void;
}

/** Enters or changes a flight plan (Sub-Task 3.5.1). Asks for a number on board, never for names. */
export function FlightPlanForm({
  flight,
  places,
  operatorId,
  onSaved,
  onClose,
}: FlightPlanFormProps) {
  const [plan, setPlan] = useState<PlanInput>(() => (flight ? planOf(flight) : emptyPlan()));
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const active = flight?.status === 'ACTIVE' ? flight : null;
  const reached = active?.progress?.reachedStops ?? 0;

  const change = (part: Partial<PlanInput>) => setPlan((before) => ({ ...before, ...part }));
  const changeStop = (key: number, part: Partial<StopInput>) =>
    change({ stops: plan.stops.map((stop) => (stop.key === key ? { ...stop, ...part } : stop)) });

  const save = async () => {
    setBusy(true);
    setError(null);
    try {
      const request = { plan: toRequest(plan, active), operatorId };
      const response = flight
        ? await reviseOffshoreFlight(flight.id, { ...request, version: flight.version })
        : await fileOffshoreFlight(request);
      if (response.status === 200) {
        onSaved(response.data);
        return;
      }
      setError(response.data.detail);
    } catch {
      setError('The server did not answer. Look at the list before you try again.');
    }
    setBusy(false);
  };

  return (
    <form
      className="ht-detail-panel ht-plan-form"
      aria-label={flight ? `Plan of ${flight.callsign}` : 'New flight plan'}
      onSubmit={(event) => {
        event.preventDefault();
        void save();
      }}
    >
      <h2>{flight ? `Change ${flight.callsign}` : 'New flight plan'}</h2>
      <fieldset disabled={active !== null}>
        <legend>{active ? 'Flight (fixed after the take-off)' : 'Flight'}</legend>
        <Field label="Callsign">
          <input
            required
            maxLength={8}
            pattern="[A-Za-z0-9]+"
            value={plan.callsign}
            onChange={(e) => change({ callsign: e.target.value })}
          />
        </Field>
        <Field label="Aircraft is">
          <select
            value={plan.provenance}
            onChange={(e) => change({ provenance: e.target.value === 'LIVE' ? 'LIVE' : 'SIMULATED' })}
          >
            <option value="LIVE">LIVE (real)</option>
            <option value="SIMULATED">SIMULATED</option>
          </select>
        </Field>
        <Field label="Planned departure (UTC)">
          <UtcInput
            value={plan.plannedDeparture}
            onChange={(plannedDeparture) => change({ plannedDeparture })}
          />
        </Field>
        <PlaceFields
          label="From"
          place={plan.departure}
          places={places}
          onChange={(departure) => change({ departure })}
        />
      </fieldset>

      {plan.stops.map((stop, index) => (
        <fieldset key={stop.key} disabled={index < reached}>
          <legend>
            {index === plan.stops.length - 1 ? 'Destination' : `Stop ${index + 1}`}
            {index < reached && ' (reached)'}
          </legend>
          <PlaceFields
            label="Place"
            place={stop.place}
            places={places}
            onChange={(place) => changeStop(stop.key, { place })}
          />
          <Field label="Minutes after departure">
            <input
              type="number"
              required
              min={1}
              value={stop.minutes}
              onChange={(e) => changeStop(stop.key, { minutes: e.target.value })}
            />
          </Field>
          {plan.stops.length > 1 && (
            <button
              type="button"
              className="ht-button"
              aria-label={`Remove stop ${index + 1}`}
              onClick={() => change({ stops: plan.stops.filter(({ key }) => key !== stop.key) })}
            >
              Remove
            </button>
          )}
        </fieldset>
      ))}
      {active && (
        <p className="ht-muted">
          Minutes as in the plan: the present delay is added to them. If only the estimate has
          changed, record a report instead.
        </p>
      )}
      <button
        type="button"
        className="ht-button"
        onClick={() => change({ stops: [...plan.stops, emptyStop()] })}
      >
        Add stop
      </button>

      <fieldset>
        <legend>{active ? 'Needed during the flight' : 'Needed for the departure'}</legend>
        <Field label="Endurance (minutes from the first take-off)">
          <input
            type="number"
            min={1}
            required={active !== null}
            value={plan.enduranceMinutes}
            onChange={(e) => change({ enduranceMinutes: e.target.value })}
          />
        </Field>
        <Field label="Number on board (with crew)">
          <input
            type="number"
            min={1}
            max={99}
            required={active !== null}
            value={plan.peopleOnBoard}
            onChange={(e) => change({ peopleOnBoard: e.target.value })}
          />
        </Field>
        <Field label="Cruise airspeed (kt, for the point of no return)">
          <input
            type="number"
            min={50}
            max={200}
            value={plan.cruiseKnots}
            onChange={(e) => change({ cruiseKnots: e.target.value })}
          />
        </Field>
        <p className="ht-muted">
          A count only, never names.
          {active ? ' After refuelling, enter the new total endurance.' : ' Leave empty if unknown.'}
        </p>
      </fieldset>

      {error && (
        <p role="alert" className="ht-error-detail">
          <span aria-hidden="true">[!] </span>
          {error}
        </p>
      )}
      <button type="submit" className="ht-button" disabled={busy || operatorId.trim() === ''}>
        {flight ? 'Save changes' : 'File plan'}
      </button>{' '}
      <button type="button" className="ht-button" onClick={onClose}>
        Close
      </button>
      {operatorId.trim() === '' && <p className="ht-muted">Enter the operator above to save.</p>}
    </form>
  );
}

const KIND_TEXT: Record<PlaceKind, string> = {
  AERODROME: 'Other aerodrome',
  HELIDECK: 'Other helideck',
  POINT: 'Reporting point (no landing)',
};

function PlaceFields({
  label,
  place,
  places,
  onChange,
}: {
  label: string;
  place: PlaceInput;
  places: readonly FlightPlace[];
  onChange: (place: PlaceInput) => void;
}) {
  const known = places.find((candidate) => {
    const input = placeInput(candidate);
    return (
      input.kind === place.kind &&
      input.name === place.name &&
      input.latitude === place.latitude &&
      input.longitude === place.longitude
    );
  });
  return (
    <>
      <Field label={label}>
        <select
          value={known ? `known:${known.name}` : place.kind}
          onChange={(e) => {
            const choice = places.find(({ name }) => `known:${name}` === e.target.value);
            onChange(choice ? placeInput(choice) : emptyPlace(e.target.value as PlaceKind));
          }}
        >
          {places.map(({ name, kind }) => (
            <option key={name} value={`known:${name}`}>
              {name} ({kind.toLowerCase()})
            </option>
          ))}
          {Object.values(PlaceKind).map((kind) => (
            <option key={kind} value={kind}>
              {KIND_TEXT[kind]}
            </option>
          ))}
        </select>
      </Field>
      {!known && (
        <>
          <Field label="Name">
            <input
              required
              maxLength={32}
              value={place.name}
              onChange={(e) => onChange({ ...place, name: e.target.value })}
            />
          </Field>
          <Field label="Latitude (° N)">
            <input
              type="number"
              step="any"
              required
              value={place.latitude}
              onChange={(e) => onChange({ ...place, latitude: e.target.value })}
            />
          </Field>
          <Field label="Longitude (° E)">
            <input
              type="number"
              step="any"
              required
              value={place.longitude}
              onChange={(e) => onChange({ ...place, longitude: e.target.value })}
            />
          </Field>
        </>
      )}
    </>
  );
}

/**
 * A time in UTC. Not the time field of the browser: that one follows the language of the computer,
 * so it may show 00:04 as "12:04 AM", or the month before the day.
 */
export function UtcInput({
  value,
  onChange,
  required = true,
}: {
  value: string;
  onChange: (value: string) => void;
  required?: boolean;
}) {
  return (
    <input
      required={required}
      pattern="\d{4}-\d{2}-\d{2} [0-2]\d:[0-5]\d"
      title="Year-month-day hour:minute in UTC, for example 2027-01-02 14:30"
      placeholder="YYYY-MM-DD HH:MM"
      value={value}
      onChange={(e) => onChange(e.target.value)}
    />
  );
}

export function Field({ label, children }: { label: string; children: ReactNode }) {
  return (
    <label className="ht-filter-field">
      <span>{label}</span>
      {children}
    </label>
  );
}
