import { useState } from 'react';
import { Link } from 'react-router';
import { acknowledgeAlert, offshoreAlerting } from '../../api/generated/helitrack';
import type { FlightInPhaseView, OffshoreAlertingStatus } from '../../api/generated/model';
import { useCurrentStatus, type StatusView } from '../alerting/useCurrentStatus';
import { formatUtcMinute } from './flightPlanModel';
import { CALL_TEXT, minutes } from './NextCall';
import { useAlarmSound } from './useAlarmSound';

/** Missing offshore flights, on every page (Sub-Task 3.5.3). */
export function OffshoreAlarms() {
  return <OffshoreAlarmsBar view={useCurrentStatus(offshoreAlerting)} />;
}

export function OffshoreAlarmsBar({
  view,
}: {
  view: StatusView<OffshoreAlertingStatus> | undefined;
}) {
  const [operatorId, setOperatorId] = useState('');
  const [error, setError] = useState<string | null>(null);
  const status = view?.status;
  const missing = status?.inPhase ?? [];
  const unseen = missing.some((flight) => !flight.acknowledged);
  const silent = useAlarmSound(unseen);

  const acknowledge = async (alertId: string) => {
    try {
      const response = await acknowledgeAlert(alertId, { operatorId });
      setError(response.status === 200 ? null : 'Not acknowledged. The phase may have changed.');
    } catch {
      setError('The server did not answer. The alarm may not have been acknowledged.');
    }
  };

  return (
    <section className="ht-terrain" aria-label="Offshore alerting">
      <div className="ht-terrain-summary">
        <span>
          <strong>Offshore alerting</strong>{' '}
          {view?.current &&
            status?.flightsCurrent &&
            `[ON] ${status.activeFlights} active, ${missing.length} missing`}
          {' · '}Training only
        </span>
      </div>
      <div role="alert">
        {view && !view.current && (
          <p className="ht-terrain-warning">
            [ERROR] Nobody watches the offshore flights. Follow them on paper
            {missing.length > 0 && '. These alarms are the last known ones'}
          </p>
        )}
        {view?.current && !status?.flightsCurrent && (
          <p className="ht-terrain-warning">
            [ERROR] The record of the flights does not answer. Alarms still start for the{' '}
            {status?.activeFlights} flights known before
          </p>
        )}
        {missing.length > 0 && (
          <ul aria-label="Missing flights">
            {missing.map((flight) => (
              <li
                key={flight.alertId}
                className={
                  flight.phase.phase === 'UNCERTAINTY' ? 'ht-terrain-caution' : 'ht-terrain-warning'
                }
              >
                <span aria-hidden="true">
                  {flight.phase.phase === 'UNCERTAINTY' ? '▲' : '▲▲'}{' '}
                </span>
                <strong>
                  {flight.phase.phase} ({flight.phase.code}) {flight.callsign}
                </strong>{' '}
                [{flight.provenance}] · {flight.peopleOnBoard} on board · {reason(flight)} ·{' '}
                <span aria-hidden="true">
                  {minutes(-flight.phase.secondsLeft)} in this phase
                  {flight.nextPhase &&
                    `, ${flight.nextPhase.phase} in ${minutes(flight.nextPhase.secondsLeft)}`}
                </span>{' '}
                {flight.acknowledged ? (
                  <span>· Acknowledged</span>
                ) : (
                  <button
                    type="button"
                    className="ht-button"
                    aria-label={`Acknowledge ${flight.phase.phase.toLowerCase()} of ${flight.callsign}`}
                    disabled={operatorId.trim() === ''}
                    onClick={() => void acknowledge(flight.alertId)}
                  >
                    Acknowledge
                  </button>
                )}
              </li>
            ))}
          </ul>
        )}
        {silent && (
          <p className="ht-terrain-caution">
            [!] The browser blocks the alarm sound. Click anywhere on the page to allow it
          </p>
        )}
        {error && <p className="ht-terrain-warning">[!] {error}</p>}
      </div>
      {missing.length > 0 && (
        <p>
          Acknowledging stops the sound, not the alarm. It ends with a report under{' '}
          <Link to="/offshore">Offshore</Link>. If the flight is real, call the rescue service.
        </p>
      )}
      {unseen && (
        <label className="ht-filter-field">
          <span>Your name or number, to acknowledge</span>
          <input
            value={operatorId}
            maxLength={64}
            onChange={(event) => setOperatorId(event.target.value)}
          />
        </label>
      )}
    </section>
  );
}

function reason(flight: FlightInPhaseView): string {
  const call = `${CALL_TEXT[flight.expectedCall](flight.expectedPlace)}, expected ${formatUtcMinute(flight.expectedAt)}`;
  switch (flight.phase.cause) {
    case 'FUEL':
      return `Fuel used up by the plan since ${formatUtcMinute(flight.phase.startsAt)}, no landing known`;
    case 'NO_CONTACT':
      return `No answer since ${formatUtcMinute(flight.phase.startsAt)}. Next call: ${call}`;
    case 'MISSED_CALL':
      return `Nothing heard. Missing: ${call}`;
  }
}
