import { useEffect, useState } from 'react';

const POLL_MS = 1000;

/** The backend judges everything every second. Without a new result for this long, it has stopped. */
const STOPPED_AFTER_MS = 5000;

export interface StatusView<Status> {
  /** The last result; null before the first one. */
  status: Status | null;
  /** False if there is no current result. What `status` says may then be wrong. */
  current: boolean;
}

/**
 * Asks for the result of the last round every second. Undefined before the first answer.
 *
 * @param ask a generated API function, not a new one with every render
 */
export function useCurrentStatus<Status extends { evaluatedAt: string | null }>(
  ask: () => Promise<{ status: number; data: Status }>
): StatusView<Status> | undefined {
  const [view, setView] = useState<StatusView<Status>>();
  useEffect(() => {
    let active = true;
    let evaluatedAt: string | null = null;
    let changedAt = performance.now();
    const show = (status: Status | null) => {
      if (!active) return;
      if (status && status.evaluatedAt !== evaluatedAt) {
        evaluatedAt = status.evaluatedAt;
        changedAt = performance.now();
      }
      const current =
        status !== null &&
        status.evaluatedAt !== null &&
        performance.now() - changedAt < STOPPED_AFTER_MS;
      setView((before) => ({ status: status ?? before?.status ?? null, current }));
    };
    const poll = () => {
      ask()
        .then((res) => show(res.status === 200 ? res.data : null))
        .catch(() => show(null));
    };
    poll();
    const timer = window.setInterval(poll, POLL_MS);
    return () => {
      active = false;
      window.clearInterval(timer);
    };
  }, [ask]);
  return view;
}
