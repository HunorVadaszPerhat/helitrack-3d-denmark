import { useEffect, useState } from 'react';
import { offshoreFlightPlaces } from '../../api/generated/helitrack';
import { useMay } from '../../auth/access';
import type { FlightPlace, OffshoreFlightView } from '../../api/generated/model';
import { FlightPanel } from './FlightPanel';
import { FlightPlanForm } from './FlightPlanForm';
import { formatUtcMinute } from './flightPlanModel';
import { NextCall } from './NextCall';
import { ShiftLogPanel } from './ShiftLogPanel';
import { useOffshoreFlights } from './useOffshoreFlights';

/** Offshore flights from the plan to the arrival (Sub-Tasks 3.5.1 and 3.5.2). */
export function OffshorePage() {
  const seesFlights = useMay('SEE_PICTURE');
  if (seesFlights) return <Flights />;
  return (
    <section className="ht-panel">
      <h1>Offshore Flights</h1>
      <p className="ht-muted">Your role sees the records, not the flights. All times are UTC.</p>
      <ShiftLogPanel flights={[]} />
    </section>
  );
}

function Flights() {
  const handles = useMay('HANDLE_TRAFFIC');
  const seesLog = useMay('SEE_RECORDS');
  const { flights, error, reload } = useOffshoreFlights();
  const [places, setPlaces] = useState<FlightPlace[]>([]);
  // The newest version this page knows; the list follows with its next answer.
  const [selected, setSelected] = useState<OffshoreFlightView | null>(null);
  // The plan being changed stays as it was when the form was opened, and so does its version.
  const [form, setForm] = useState<{ flight: OffshoreFlightView | null } | null>(null);

  useEffect(() => {
    let active = true;
    // Without them, every place can still be typed.
    offshoreFlightPlaces()
      .then((response) => {
        if (active && response.status === 200) setPlaces(response.data);
      })
      .catch(() => {});
    return () => {
      active = false;
    };
  }, []);

  const listed = flights?.find(({ id }) => id === selected?.id);
  const shown = listed && selected && listed.version >= selected.version ? listed : selected;

  const show = (flight: OffshoreFlightView) => {
    setSelected(flight);
    setForm(null);
    reload();
  };

  return (
    <section className="ht-panel">
      <div className="ht-toolbar">
        <div>
          <h1>Offshore Flights</h1>
          <p className="ht-muted">
            Training only. It does not call a rescue service. All times are UTC.
          </p>
        </div>
        <div className="ht-filters">
          {handles && (
            <button type="button" className="ht-button" onClick={() => setForm({ flight: null })}>
              New plan
            </button>
          )}
        </div>
      </div>

      {error && (
        <p role="alert" className="ht-error-panel ht-error-detail">
          <span aria-hidden="true">[!] </span>
          {error}
        </p>
      )}

      <div className="ht-traffic-layout">
        <FlightTable flights={flights} selectedId={shown?.id} onSelect={show} />
        {form ? (
          <FlightPlanForm
            key={form.flight?.id ?? 'new'}
            flight={form.flight}
            places={places}
            onSaved={show}
            onClose={() => setForm(null)}
          />
        ) : shown ? (
          <FlightPanel
            key={`${shown.id}-${shown.version}`}
            flight={shown}
            onChanged={show}
            onEdit={() => setForm({ flight: shown })}
          />
        ) : (
          <p className="ht-detail-panel ht-muted">
            Select a flight{handles && ', or file a new plan'}.
          </p>
        )}
      </div>

      {seesLog && <ShiftLogPanel flights={flights ?? []} />}
    </section>
  );
}

function FlightTable({
  flights,
  selectedId,
  onSelect,
}: {
  flights: OffshoreFlightView[] | null;
  selectedId: string | undefined;
  onSelect: (flight: OffshoreFlightView) => void;
}) {
  return (
    <div className="ht-table-wrap">
      <table className="ht-table">
        <caption className="ht-sr-only">
          Active and planned offshore flights, and those closed in the last 24 hours
        </caption>
        <thead>
          <tr>
            <th scope="col">Callsign</th>
            <th scope="col">Status</th>
            <th scope="col">Next call</th>
            <th scope="col">Route</th>
            <th scope="col">Departure</th>
            <th scope="col">Last ETA</th>
            <th scope="col">Fuel until</th>
            <th scope="col">On board</th>
          </tr>
        </thead>
        <tbody>
          {!flights?.length && (
            <tr>
              <td colSpan={8} className="ht-empty-row">
                {flights ? 'There are no offshore flights.' : 'No answer from the server yet.'}
              </td>
            </tr>
          )}
          {flights?.map((flight) => (
            <tr key={flight.id} className={flight.id === selectedId ? 'ht-row-selected' : ''}>
              <td>
                <button
                  type="button"
                  className="ht-button"
                  aria-pressed={flight.id === selectedId}
                  onClick={() => onSelect(flight)}
                >
                  {flight.callsign}
                </button>{' '}
                <span
                  className={`ht-prov ${flight.provenance === 'LIVE' ? 'ht-prov-live' : 'ht-prov-sim'}`}
                >
                  {flight.provenance}
                </span>
              </td>
              <td>
                <strong>{flight.status}</strong>
              </td>
              <td>
                <NextCall flight={flight} />
              </td>
              <td>
                {[flight.departure, ...flight.stops.map(({ place }) => place)]
                  .map(({ name }) => name)
                  .join(' → ')}
              </td>
              <td className="ht-num">
                {formatUtcMinute(flight.departedAt ?? flight.plannedDeparture)}
              </td>
              <td className="ht-num">{formatUtcMinute(flight.stops.at(-1)?.eta ?? null)}</td>
              <td className="ht-num">
                {flight.fuelUntil ? formatUtcMinute(flight.fuelUntil) : '[!] unknown'}
              </td>
              <td className="ht-num">{flight.peopleOnBoard ?? '[!] unknown'}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
