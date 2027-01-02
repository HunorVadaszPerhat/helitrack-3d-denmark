import { createContext, useContext, useEffect, useState, type ReactNode } from 'react';
import { access } from '../api/generated/helitrack';
import type { AccessView, Permission } from '../api/generated/model';

const RETRY_MS = 5_000;

interface Access {
  /** Null until the server has said what this user may do. */
  view: AccessView | null;
  failed: boolean;
}

/** Without an answer, nothing is allowed. */
export const AccessContext = createContext<Access>({ view: null, failed: false });

/**
 * Asks once what the user may do (Sub-Task 3.6.2). If the role changes, the sign-in ends, and a new
 * one loads the page again. The page only hides what is of no use: the server checks each request.
 */
export function AccessProvider({ children }: { children: ReactNode }) {
  const [state, setState] = useState<Access>({ view: null, failed: false });
  useEffect(() => {
    let active = true;
    let timer: number | undefined;
    const ask = async () => {
      try {
        const answer = await access();
        if (active && answer.status === 200) {
          setState({ view: answer.data, failed: false });
          return;
        }
      } catch {
        // No answer is as good as a wrong one.
      }
      if (!active) return;
      setState({ view: null, failed: true });
      timer = window.setTimeout(() => void ask(), RETRY_MS);
    };
    void ask();
    return () => {
      active = false;
      window.clearTimeout(timer);
    };
  }, []);
  return <AccessContext.Provider value={state}>{children}</AccessContext.Provider>;
}

export function useMay(permission: Permission): boolean {
  return useContext(AccessContext).view?.permissions.includes(permission) ?? false;
}

/** The pages, or why there are none. */
export function OnlyWithRole({ children }: { children: ReactNode }) {
  const { view, failed } = useContext(AccessContext);
  if (view?.role) return children;
  return (
    <section className="ht-panel">
      {view ? (
        <p role="alert" className="ht-terrain-warning">
          [!] {view.userName} has no role here, or more than one. Ask the administrator, then sign
          out and in again
        </p>
      ) : failed ? (
        <p role="alert" className="ht-terrain-warning">
          [!] The server does not say what you may do. Until it does, there are no pages and no
          alarms. This page keeps trying
        </p>
      ) : (
        <p>Asking what you may do…</p>
      )}
    </section>
  );
}
