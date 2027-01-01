import { useEffect, useState } from 'react';
import { tacticalExchange } from '../../api/generated/helitrack';
import type { TacticalExchangeStatus } from '../../api/generated/model';

const POLL_MS = 5000;

/** State of the tactical exchange: undefined before the first answer, null if there is none. */
export function useTacticalExchange(): TacticalExchangeStatus | null | undefined {
  const [status, setStatus] = useState<TacticalExchangeStatus | null>();
  useEffect(() => {
    let active = true;
    const poll = () => {
      tacticalExchange()
        .then((res) => active && setStatus(res.status === 200 ? res.data : null))
        .catch(() => active && setStatus(null));
    };
    poll();
    const timer = window.setInterval(poll, POLL_MS);
    return () => {
      active = false;
      window.clearInterval(timer);
    };
  }, []);
  return status;
}
