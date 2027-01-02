import type { AlertingPhaseView, OffshoreFlightView, TrackCheck } from '../../api/generated/model';
import { formatUtcMinute } from './flightPlanModel';
import { NextCall } from './NextCall';

const TRACK_TEXT: Record<Exclude<TrackCheck, 'ESTIMATED'>, string> = {
  NO_TRACK: 'No current track with this callsign, or more than one',
  NOT_APPROACHING: 'The track does not fly towards the next place, or is slow',
  ON_DECK: 'On deck',
};

/** How an active flight is doing (Sub-Task 3.5.2). */
export function FlightProgress({ flight }: { flight: OffshoreFlightView }) {
  const progress = flight.progress;
  if (!progress) return null;
  const { trackCheck, trackEta, trackLaterSeconds } = progress;
  return (
    <dl className="ht-flight-progress" aria-label="Progress">
      <dt>Next call</dt>
      <dd>
        <NextCall flight={flight} />
      </dd>
      <dt>{progress.phase ? 'Alerting phase' : 'If nothing is heard'}</dt>
      <dd>
        {progress.phase && <strong>[!] {phaseText(progress.phase, 'since')}</strong>}
        {progress.phase && progress.nextPhase && ', then '}
        {progress.nextPhase && phaseText(progress.nextPhase, 'at')}
      </dd>
      <dt>Last report</dt>
      <dd>
        {formatUtcMinute(progress.lastReportAt)}, {drift(progress.delaySeconds, 'the plan')}
        {progress.radarService && '. Radar service: no position reports required'}
      </dd>
      <dt>Air picture</dt>
      <dd>
        {trackCheck === 'ESTIMATED'
          ? `Next place ${formatUtcMinute(trackEta)}, ${drift(trackLaterSeconds ?? 0, 'the crew estimate')}`
          : TRACK_TEXT[trackCheck]}
        {progress.newEstimateNeeded && <strong>. [!] Ask for a new estimate</strong>}
      </dd>
    </dl>
  );
}

const phaseText = (phase: AlertingPhaseView, when: 'since' | 'at'): string =>
  `${phase.phase} (${phase.code}) ${when} ${formatUtcMinute(phase.startsAt)}`;

/** Until when the aircraft can turn round (Sub-Task 3.5.2). */
export function PointOfNoReturn({ flight }: { flight: OffshoreFlightView }) {
  const point = flight.pointOfNoReturn;
  if (!point) {
    if (flight.progress?.onDeck) return <>unknown until the take-off</>;
    return <>unknown{flight.cruiseKnots === null && ', no airspeed in the plan'}</>;
  }
  const place = point.returnTo;
  switch (point.state) {
    case 'ALWAYS':
      return <>none, fuel for {place} up to the next landing</>;
    case 'NO_LONGER':
      return <strong>[!] Passed. Cannot return to {place}</strong>;
    case 'POSSIBLE':
      return (
        <>
          {formatUtcMinute(point.at)}, {point.nauticalMiles?.toFixed(0)} NM from {place}
        </>
      );
  }
}

function drift(seconds: number, than: string): string {
  const minutes = Math.round(Math.abs(seconds) / 60);
  return minutes === 0 ? `as in ${than}` : `${minutes} min ${seconds > 0 ? 'later' : 'earlier'} than ${than}`;
}
