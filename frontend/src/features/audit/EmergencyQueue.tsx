import { useCallback, useEffect, useState, type FormEvent } from 'react';
import { emergencyAccessQueue, reviewEmergencyAccess } from '../../api/generated/helitrack';
import type { EmergencyAccessView } from '../../api/generated/model';
import { time } from './time';

/** Every emergency access, until somebody else has said what to think of it (Sub-Task 3.6.5). */
export function EmergencyQueue({
  onShowRecords,
}: {
  onShowRecords: (access: EmergencyAccessView) => void;
}) {
  const [queue, setQueue] = useState<EmergencyAccessView[] | null>(null);
  const [failed, setFailed] = useState(false);
  const load = useCallback(async () => {
    try {
      const answer = await emergencyAccessQueue();
      if (answer.status === 200) setQueue(answer.data);
      setFailed(answer.status !== 200);
    } catch {
      setFailed(true);
    }
  }, []);
  useEffect(() => void load(), [load]);

  const waiting = queue?.filter((access) => !access.review) ?? [];
  const reviewed = queue?.filter((access) => access.review) ?? [];
  return (
    <section aria-labelledby="ht-emergency-queue">
      <h2 id="ht-emergency-queue">
        Emergency access to review{queue && ` (${waiting.length})`}
      </h2>
      {failed && (
        <p role="alert" className="ht-error-detail">
          [!] The queue did not arrive. There may be something to review
        </p>
      )}
      {queue && waiting.length === 0 && <p>Nothing to review.</p>}
      <ul className="ht-emergency-queue">
        {waiting.map((access) => (
          <li key={access.number} className="ht-terrain-caution">
            <Summary access={access} onShowRecords={onShowRecords} />
            {access.active ? (
              <p>It still goes on. You can review it when it is over.</p>
            ) : (
              <Review access={access} onDone={() => void load()} />
            )}
          </li>
        ))}
      </ul>
      {reviewed.length > 0 && (
        <details>
          <summary>Last reviewed</summary>
          <ul className="ht-emergency-queue">
            {reviewed.map((access) => (
              <li key={access.number}>
                <Summary access={access} onShowRecords={onShowRecords} />
                <p>
                  <strong>{access.review!.justified ? '[OK] Justified' : '[!] Not justified'}</strong>
                  , {access.review!.by} at {time(access.review!.at)}: {access.review!.comment}
                </p>
              </li>
            ))}
          </ul>
        </details>
      )}
    </section>
  );
}

function Summary({
  access,
  onShowRecords,
}: {
  access: EmergencyAccessView;
  onShowRecords: (access: EmergencyAccessView) => void;
}) {
  return (
    <p className="ht-log-text">
      <strong>
        {access.number}: {access.userName}
      </strong>{' '}
      ({access.role.toLowerCase()}) as {access.workingAs.toLowerCase()}, {time(access.startedAt)} to{' '}
      {time(access.over)}
      <br />
      Reason: {access.reason}
      <br />
      <button type="button" className="ht-button" onClick={() => onShowRecords(access)}>
        Show what {access.userName} did
      </button>
    </p>
  );
}

function Review({ access, onDone }: { access: EmergencyAccessView; onDone: () => void }) {
  const [comment, setComment] = useState('');
  const [justified, setJustified] = useState<boolean | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const save = async (event: FormEvent) => {
    event.preventDefault();
    if (justified === null) return;
    setBusy(true);
    setError(null);
    try {
      const answer = await reviewEmergencyAccess(access.number, { justified, comment });
      if (answer.status === 204) onDone();
      else setError(answer.data.detail || 'The server refused it.');
    } catch {
      setError('The server did not answer. Load the page again to see if it was recorded.');
    }
    setBusy(false);
  };
  return (
    <form aria-label={`Review ${access.number}`} onSubmit={(event) => void save(event)}>
      <fieldset className="ht-emergency-buttons">
        <legend>Was it justified?</legend>
        {[true, false].map((each) => (
          <label key={String(each)}>
            <input
              type="radio"
              name={`justified-${access.number}`}
              required
              checked={justified === each}
              onChange={() => setJustified(each)}
            />{' '}
            {each ? 'Yes' : 'No'}
          </label>
        ))}
      </fieldset>
      <label className="ht-filter-field">
        <span>How do you know? It cannot be changed later</span>
        <textarea
          value={comment}
          rows={2}
          minLength={10}
          maxLength={500}
          required
          onChange={(event) => setComment(event.target.value)}
        />
      </label>
      <button type="submit" className="ht-button" disabled={busy}>
        Save review
      </button>
      {error && <p role="alert">[!] {error}</p>}
    </form>
  );
}
