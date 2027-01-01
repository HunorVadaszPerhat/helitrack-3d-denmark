import { useEffect, useState } from 'react';
import { terrainWarnings } from '../../api/generated/helitrack';
import type { TerrainWarningStatus } from '../../api/generated/model';

const POLL_MS = 1000;

/** The backend judges all aircraft every second. Without a new result for this long, it has stopped. */
const STOPPED_AFTER_MS = 5000;

export interface TerrainWarningsView {
  /** The last result; null before the first one. */
  status: TerrainWarningStatus | null;
  /** False if there is no current result. What `status` says may then be wrong. */
  current: boolean;
}

/** Asks for the terrain warnings every second. Undefined before the first answer. */
export function useTerrainWarnings(): TerrainWarningsView | undefined {
  const [view, setView] = useState<TerrainWarningsView>();
  useEffect(() => {
    let active = true;
    let evaluatedAt: string | null = null;
    let changedAt = performance.now();
    const show = (status: TerrainWarningStatus | null) => {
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
      terrainWarnings()
        .then((res) => show(res.status === 200 ? res.data : null))
        .catch(() => show(null));
    };
    poll();
    const timer = window.setInterval(poll, POLL_MS);
    return () => {
      active = false;
      window.clearInterval(timer);
    };
  }, []);
  return view;
}
