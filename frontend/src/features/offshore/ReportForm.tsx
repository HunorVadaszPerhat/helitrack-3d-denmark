import { useState } from 'react';
import { arriveOffshoreFlight, reportOffshoreFlight } from '../../api/generated/helitrack';
import type { FlightReportKind, OffshoreFlightView } from '../../api/generated/model';
import type { Answer } from './FlightPanel';
import { Field, UtcInput } from './FlightPlanForm';
import { fromUtcInput, toUtcInput } from './flightPlanModel';

interface Option {
  value: string;
  label: string;
  /** Null for the arrival at the destination, which ends the flight. */
  kind: FlightReportKind | null;
  stop: number | null;
}

/** The reports that fit the present state. The one that is expected next is chosen already. */
function optionsFor(flight: OffshoreFlightView): { options: Option[]; expected: string } {
  const { onDeck, radarService, reachedStops, nextCall } = flight.progress!;
  const option = (kind: FlightReportKind, label: string, stop: number | null = null): Option => ({
    value: stop ? `${kind}-${stop}` : kind,
    label,
    kind,
    stop,
  });
  const arrival: Option = {
    value: 'ARRIVAL',
    label: `Arrived at ${flight.stops.at(-1)!.place.name} (ends the flight)`,
    kind: null,
    stop: null,
  };
  const withoutCrew = [
    option('NO_CONTACT', 'Called, but no answer'),
    option('CONFIRMED_SAFE', 'Safe without doubt, seen or heard by others'),
  ];
  if (onDeck) {
    const deck = flight.stops[reachedStops - 1]!.place.name;
    return {
      options: [
        option('TAKE_OFF', `Took off from ${deck}`),
        option('OPERATIONS_NORMAL', `Operations normal, still on ${deck}`),
        ...withoutCrew,
        arrival,
      ],
      expected: 'TAKE_OFF',
    };
  }
  const ahead = flight.stops
    .map(({ place }, index) => ({ place, stop: index + 1 }))
    .slice(reachedStops, -1)
    .map(({ place, stop }) =>
      place.kind === 'POINT'
        ? option('POSITION', `Passed ${place.name}`, stop)
        : option('LANDING', `Landed at ${place.name}`, stop)
    );
  const options = [
    option('OPERATIONS_NORMAL', 'Operations normal'),
    ...ahead,
    radarService
      ? option('RADAR_SERVICE_OFF', 'Radar service ended')
      : option('RADAR_SERVICE_ON', 'Radar contact (service begins)'),
    ...withoutCrew,
    arrival,
  ];
  const expected =
    nextCall.kind === 'OPERATIONS_NORMAL'
      ? 'OPERATIONS_NORMAL'
      : (ahead.find(({ stop }) => stop === nextCall.stop)?.value ?? 'ARRIVAL');
  return { options, expected };
}

/** Records what was heard of an active flight, or that nobody answered (Feature 3.5). */
export function ReportForm({
  flight,
  operatorId,
  disabled,
  send,
}: {
  flight: OffshoreFlightView;
  operatorId: string;
  disabled: boolean;
  send: (action: Promise<Answer>) => void;
}) {
  const { options, expected } = optionsFor(flight);
  const [value, setValue] = useState(expected);
  const [time, setTime] = useState('');
  const [estimate, setEstimate] = useState('');
  const chosen = options.find((option) => option.value === value) ?? options[0]!;
  const next = flight.stops[chosen.stop ?? flight.progress!.reachedStops];

  const canEstimate = chosen.kind !== null && chosen.kind !== 'NO_CONTACT';

  const record = () => {
    const common = { version: flight.version, at: fromUtcInput(time), operatorId };
    send(
      chosen.kind === null
        ? arriveOffshoreFlight(flight.id, common)
        : reportOffshoreFlight(flight.id, {
            ...common,
            kind: chosen.kind,
            stop: chosen.stop,
            nextEstimate: !canEstimate || estimate.trim() === '' ? null : fromUtcInput(estimate),
          })
    );
  };

  return (
    <form
      className="ht-identity-form"
      aria-label="Report"
      onSubmit={(event) => {
        event.preventDefault();
        record();
      }}
    >
      <Field label="What was heard">
        <select value={chosen.value} onChange={(e) => setValue(e.target.value)}>
          {options.map((option) => (
            <option key={option.value} value={option.value}>
              {option.label}
            </option>
          ))}
        </select>
      </Field>
      <Field label="Time of the report (UTC)">
        <UtcInput value={time} onChange={setTime} />
      </Field>
      <button type="button" className="ht-button" onClick={() => setTime(toUtcInput(new Date()))}>
        Now
      </button>
      {canEstimate && next && (
        <Field
          label={`New estimate for ${next.place.name} (UTC${chosen.kind === 'TAKE_OFF' ? '' : ', if given'})`}
        >
          <UtcInput
            value={estimate}
            onChange={setEstimate}
            required={chosen.kind === 'TAKE_OFF'}
          />
        </Field>
      )}
      <button type="submit" className="ht-button" disabled={disabled || time === ''}>
        {chosen.kind === null ? 'Record arrival' : 'Record report'}
      </button>
    </form>
  );
}
