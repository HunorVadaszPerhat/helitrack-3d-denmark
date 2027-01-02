import { useCallback, useEffect, useState } from 'react';
import { offshoreLog } from '../../api/generated/helitrack';
import type { ShiftLogView } from '../../api/generated/model';

const POLL_MS = 5000;
const TIMEOUT_MS = 10_000;
const NO_ANSWER = 'The server does not answer. The log may be out of date.';

/** Keeps the log up to date, also with what other operators enter (Sub-Task 3.5.6). */
export function useShiftLog() {
  const [log, setLog] = useState<ShiftLogView | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [round, setRound] = useState(0);

  useEffect(() => {
    const stopped = new AbortController();
    let timer: number | undefined;
    const load = async () => {
      let problem: string | null = NO_ANSWER;
      try {
        const response = await offshoreLog({
          signal: AbortSignal.any([stopped.signal, AbortSignal.timeout(TIMEOUT_MS)]),
        });
        if (response.status === 200) {
          problem = null;
          if (!stopped.signal.aborted) setLog(response.data);
        }
      } catch {
        // No answer is shown like a wrong one.
      }
      if (stopped.signal.aborted) return;
      setError(problem);
      timer = window.setTimeout(load, POLL_MS);
    };
    void load();
    return () => {
      stopped.abort();
      window.clearTimeout(timer);
    };
  }, [round]);

  const reload = useCallback(() => setRound((before) => before + 1), []);
  return { log, error, reload };
}
