import { useEffect, useState } from 'react';
import type {
  ExpectedCallKind,
  ExpectedCallView,
  OffshoreFlightView,
} from '../../api/generated/model';
import { formatUtcMinute } from './flightPlanModel';

export const CALL_TEXT: Record<ExpectedCallKind, (place: string) => string> = {
  POSITION: (place) => `Position at ${place}`,
  ARRIVAL: (place) => `Landing at ${place}`,
  TAKE_OFF: (place) => `Take-off to ${place}`,
  OPERATIONS_NORMAL: () => 'Operations normal',
};

/**
 * When each call is due by the clock of this computer, fixed when the answer is first shown. The
 * server says how many seconds are left, so a wrong clock here does not matter.
 */
const dueAt = new WeakMap<ExpectedCallView, number>();

function secondsLeft(call: ExpectedCallView, now: number): number {
  let due = dueAt.get(call);
  if (due === undefined) {
    due = Date.now() + call.secondsLeft * 1000;
    dueAt.set(call, due);
  }
  return Math.floor((due - now) / 1000);
}

/** The next call from the crew, counting down, also while the server does not answer (3.5.2). */
export function NextCall({ flight }: { flight: OffshoreFlightView }) {
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => {
    const timer = window.setInterval(() => setNow(Date.now()), 1000);
    return () => window.clearInterval(timer);
  }, []);

  if (!flight.progress) return <>—</>;
  const call = flight.progress.nextCall;
  const left = secondsLeft(call, now);
  const place = flight.stops[call.stop - 1]?.place.name ?? '';
  return (
    <>
      {left < 0 ? (
        <strong className="ht-call-overdue">[!] OVERDUE {minutes(-left)}</strong>
      ) : (
        <strong className="ht-num">in {minutes(left)}</strong>
      )}{' '}
      {CALL_TEXT[call.kind](place)}, {formatUtcMinute(call.expectedAt)}
    </>
  );
}

/** "12:05", minutes and seconds. */
export const minutes = (seconds: number): string =>
  `${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, '0')}`;
