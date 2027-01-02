import { useContext, useEffect, useState, type FormEvent } from 'react';
import {
  activeEmergencyAccess,
  endEmergencyAccess,
  startEmergencyAccess,
} from '../api/generated/helitrack';
import type { AccessView, EmergencyNotice, OwnEmergencyAccess } from '../api/generated/model';
import { reloadPage } from '../shared/reloadPage';
import { AccessContext, useMay } from './access';

const POLL_MS = 5_000;
const TIMEOUT_MS = 10_000;

const clock = (at: string) => `${at.slice(11, 16)}Z`;

/**
 * Work in the next higher role if nobody else is there, and see who does that (Sub-Task 3.6.5).
 *
 * The page is loaded again at the start and at the end. So nothing of the higher role stays in its
 * memory. The server does not need this: it refuses by its own clock.
 */
export function EmergencyAccessBar() {
  const { view } = useContext(AccessContext);
  const seesColleagues = useMay('SEE_RECORDS');
  if (!view) return null;
  return (
    <>
      {view.emergencyAccess ? (
        <Running view={view} access={view.emergencyAccess} />
      ) : (
        view.emergencyRole && <Ask emergencyRole={view.emergencyRole} />
      )}
      {seesColleagues && <Notices own={view.userName} />}
    </>
  );
}

function Running({ view, access }: { view: AccessView; access: OwnEmergencyAccess }) {
  const [failed, setFailed] = useState(false);
  useEffect(() => {
    const timer = window.setTimeout(reloadPage, access.secondsLeft * 1000);
    return () => window.clearTimeout(timer);
  }, [access]);
  const end = async () => {
    try {
      await endEmergencyAccess();
      // Also if it was refused or not recorded: the next page shows what is true.
      reloadPage();
    } catch {
      setFailed(true);
    }
  };
  return (
    <section aria-label="Your emergency access" className="ht-terrain-warning ht-emergency">
      <p>
        <strong>
          [!] Emergency access: you work as {view.emergencyRole?.toLowerCase()} until{' '}
          {clock(access.endsAt)}.
        </strong>{' '}
        Everything you look at and do is recorded and will be reviewed. At the end, this page
        loads again, and what you have not saved is lost.
      </p>
      <button type="button" className="ht-button" onClick={() => void end()}>
        End it now
      </button>
      {failed && <span role="alert">[!] The server did not answer. It may still go on</span>}
    </section>
  );
}

function Ask({ emergencyRole }: { emergencyRole: string }) {
  const [open, setOpen] = useState(false);
  const [reason, setReason] = useState('');
  const [minutes, setMinutes] = useState(30);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const role = emergencyRole.toLowerCase();
  const start = async (event: FormEvent) => {
    event.preventDefault();
    setBusy(true);
    setError(null);
    try {
      const answer = await startEmergencyAccess({ reason, minutes });
      if (answer.status === 204) {
        reloadPage();
        return;
      }
      setError(answer.data.detail || 'The server refused it.');
    } catch {
      setError('The server did not answer. Load the page again to see if it has begun.');
    }
    setBusy(false);
  };
  if (!open) {
    return (
      <div className="ht-emergency-ask">
        <button type="button" className="ht-button" onClick={() => setOpen(true)}>
          Emergency access…
        </button>
      </div>
    );
  }
  return (
    <form
      className="ht-terrain-caution ht-emergency"
      aria-label="Emergency access"
      onSubmit={(event) => void start(event)}
    >
      <p>
        <strong>Work as {role} for a short time.</strong> Only if it cannot wait and nobody with
        this role is there. Your colleagues see it at once, everything is recorded, and an auditor
        asks why.
      </p>
      <label className="ht-filter-field">
        <span>What has happened? Never enter names of people on board</span>
        <textarea
          value={reason}
          rows={2}
          minLength={10}
          maxLength={500}
          required
          onChange={(event) => setReason(event.target.value)}
        />
      </label>
      <label className="ht-filter-field">
        <span>For how long?</span>
        <select value={minutes} onChange={(event) => setMinutes(Number(event.target.value))}>
          {[15, 30, 60].map((each) => (
            <option key={each} value={each}>
              {each} minutes
            </option>
          ))}
        </select>
      </label>
      <div className="ht-emergency-buttons">
        <button type="submit" className="ht-button" disabled={busy}>
          Start as {role}
        </button>
        <button type="button" className="ht-button" onClick={() => setOpen(false)}>
          Cancel
        </button>
      </div>
      {error && <p role="alert">[!] {error}</p>}
    </form>
  );
}

function Notices({ own }: { own: string }) {
  const [notices, setNotices] = useState<EmergencyNotice[]>([]);
  useEffect(() => {
    const stopped = new AbortController();
    let timer: number | undefined;
    const ask = async () => {
      try {
        const answer = await activeEmergencyAccess({
          signal: AbortSignal.any([stopped.signal, AbortSignal.timeout(TIMEOUT_MS)]),
        });
        if (answer.status === 200 && !stopped.signal.aborted) setNotices(answer.data);
      } catch {
        // Keeps the last ones. Other parts of the page say that the server is away.
      }
      if (!stopped.signal.aborted) timer = window.setTimeout(() => void ask(), POLL_MS);
    };
    void ask();
    return () => {
      stopped.abort();
      window.clearTimeout(timer);
    };
  }, []);
  return (
    <div role="alert">
      {notices
        .filter((notice) => notice.userName !== own)
        .map((notice) => (
          <p key={notice.number} className="ht-terrain-caution ht-emergency">
            [!] Emergency access: <strong>{notice.userName}</strong> ({notice.role.toLowerCase()})
            works as {notice.workingAs.toLowerCase()} until {clock(notice.endsAt)}
          </p>
        ))}
    </div>
  );
}
