import { useCallback, useEffect, useState } from 'react';
import { listOffshoreFlights } from '../../api/generated/helitrack';
import type { OffshoreFlightView } from '../../api/generated/model';

const POLL_MS = 5000;
const TIMEOUT_MS = 10_000;
const NO_ANSWER = 'The server does not answer. The list shows the last known state.';

/** Keeps the offshore flights up to date, also with what other operators enter. */
export function useOffshoreFlights() {
  const [flights, setFlights] = useState<OffshoreFlightView[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [round, setRound] = useState(0);

  useEffect(() => {
    const stopped = new AbortController();
    let timer: number | undefined;
    const load = async () => {
      try {
        const response = await listOffshoreFlights({
          signal: AbortSignal.any([stopped.signal, AbortSignal.timeout(TIMEOUT_MS)]),
        });
        if (stopped.signal.aborted) return;
        if (response.status === 200) {
          setFlights(response.data);
          setError(null);
        } else {
          setError(response.data.errorCode ? response.data.detail : NO_ANSWER);
        }
      } catch {
        if (stopped.signal.aborted) return;
        setError(NO_ANSWER);
      }
      timer = window.setTimeout(load, POLL_MS);
    };
    void load();
    return () => {
      stopped.abort();
      window.clearTimeout(timer);
    };
  }, [round]);

  const reload = useCallback(() => setRound((before) => before + 1), []);
  return { flights, error, reload };
}
