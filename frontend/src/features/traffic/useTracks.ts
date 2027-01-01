import { useCallback, useEffect, useMemo, useState } from 'react';
import { listTracks } from '../../api/generated/helitrack';
import type { ListTracksParams, TracksResponse } from '../../api/generated/model';

const POLL_MS = 2000;
const TIMEOUT_MS = 10_000;
const NO_ANSWER = 'The server does not answer. The list shows the last known data.';

/**
 * Keeps the list of tracks up to date. The age of every track goes on counting between two answers,
 * and above all when there are none: old data must never look fresh (HT-HMI-01).
 */
export function useTracks({ provenance, freshness }: ListTracksParams) {
  const [answer, setAnswer] = useState<{ data: TracksResponse; receivedAt: number } | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  const [now, setNow] = useState(() => Date.now());
  const [round, setRound] = useState(0);

  useEffect(() => {
    const stopped = new AbortController();
    let timer: number | undefined;
    const load = async () => {
      try {
        const response = await listTracks(
          { provenance, freshness },
          { signal: AbortSignal.any([stopped.signal, AbortSignal.timeout(TIMEOUT_MS)]) }
        );
        if (stopped.signal.aborted) return;
        if (response.status === 200) {
          setAnswer({ data: response.data, receivedAt: Date.now() });
          setNow(Date.now());
          setError(null);
        } else {
          // Something between us and the server may answer as well, without a problem detail.
          const { errorCode, detail } = response.data;
          setError(errorCode ? `[${errorCode}] ${detail}` : NO_ANSWER);
        }
      } catch {
        if (stopped.signal.aborted) return;
        setError(NO_ANSWER);
      }
      setLoading(false);
      timer = window.setTimeout(load, POLL_MS);
    };
    setLoading(true);
    void load();
    return () => {
      stopped.abort();
      window.clearTimeout(timer);
    };
  }, [provenance, freshness, round]);

  useEffect(() => {
    const timer = window.setInterval(() => setNow(Date.now()), 1000);
    return () => window.clearInterval(timer);
  }, []);

  const data = useMemo(() => {
    if (!answer) return null;
    const waited = Math.max(0, now - answer.receivedAt) / 1000;
    return {
      ...answer.data,
      tracks: answer.data.tracks.map((track) => ({
        ...track,
        dataAgeSeconds: track.dataAgeSeconds + waited,
      })),
    };
  }, [answer, now]);

  const reload = useCallback(() => setRound((before) => before + 1), []);
  return { data, error, loading, reload };
}
