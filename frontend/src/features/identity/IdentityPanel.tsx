import { useEffect, useState } from 'react';
import {
  releaseTrackIdentity,
  setTrackIdentity,
  trackIdentityHistory,
} from '../../api/generated/helitrack';
import {
  Identity,
  type IdentityChangeView,
  type TrackIdentityView,
  type TrackView,
} from '../../api/generated/model';
import { formatUtcIso } from '../../shared/aviationFormat';
import { IdentityBadge } from './IdentityBadge';

interface IdentityPanelProps {
  track: TrackView;
  operatorId: string;
  onOperatorIdChange: (operatorId: string) => void;
  /** Called after a change, so that the page can load the tracks again. */
  onChanged: () => void;
}

/**
 * Shows the identity of a track and its history, and lets an operator change it with a reason
 * (Sub-Task 3.3.3). Give it a key per track, so that a half-written reason never moves to another
 * aircraft.
 */
export function IdentityPanel({
  track,
  operatorId,
  onOperatorIdChange,
  onChanged,
}: IdentityPanelProps) {
  // Newer than the track until the page has loaded again.
  const [changed, setChanged] = useState<TrackIdentityView | null>(null);
  const [choice, setChoice] = useState<Identity>(track.identity.identity);
  const [reason, setReason] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [history, setHistory] = useState<IdentityChangeView[]>([]);

  const current =
    changed && (changed.since ?? '') > (track.identity.since ?? '') ? changed : track.identity;
  const canRelease = current.setBy === 'OPERATOR' || current.identity === 'SUSPECT';
  const complete = reason.trim() !== '' && operatorId.trim() !== '';

  useEffect(() => {
    let active = true;
    trackIdentityHistory(track.systemTrackNumber)
      .then((response) => {
        if (!active) return;
        if (response.status === 200) setHistory(response.data);
        else setError(response.data.detail);
      })
      .catch(() => {
        if (active) setError('The identity history could not be loaded');
      });
    return () => {
      active = false;
    };
  }, [track.systemTrackNumber, current.since]);

  const send = async (release: boolean) => {
    setBusy(true);
    setError(null);
    try {
      const author = { icao24: track.icao24, reason, operatorId };
      const response = release
        ? await releaseTrackIdentity(track.systemTrackNumber, author)
        : await setTrackIdentity(track.systemTrackNumber, { ...author, identity: choice });
      if (response.status === 200) {
        setChanged(response.data);
        setChoice(response.data.identity);
        setReason('');
        onChanged();
      } else {
        setError(response.data.detail);
      }
    } catch {
      setError('The server did not answer. Check the identity before you try again.');
    } finally {
      setBusy(false);
    }
  };

  return (
    <section className="ht-identity-panel" aria-label="Identity">
      <h3>Identity</h3>
      <IdentityBadge track={{ ...track, identity: current }} />
      <p>
        {describeAuthor(current)}: {current.reason}
      </p>

      <form
        className="ht-identity-form"
        onSubmit={(event) => {
          event.preventDefault();
          void send(false);
        }}
      >
        <label className="ht-filter-field">
          <span>New identity</span>
          <select value={choice} onChange={(e) => setChoice(e.target.value as Identity)}>
            {Object.values(Identity).map((identity) => (
              <option key={identity}>{identity}</option>
            ))}
          </select>
        </label>
        <label className="ht-filter-field">
          <span>Reason (required)</span>
          <input value={reason} maxLength={500} onChange={(e) => setReason(e.target.value)} />
        </label>
        <label className="ht-filter-field">
          <span>Operator (required)</span>
          <input
            value={operatorId}
            maxLength={64}
            onChange={(e) => onOperatorIdChange(e.target.value)}
          />
        </label>
        <button type="submit" className="ht-button" disabled={busy || !complete}>
          Set identity
        </button>
        {canRelease && (
          <button
            type="button"
            className="ht-button"
            disabled={busy || !complete}
            onClick={() => void send(true)}
          >
            Let rules decide
          </button>
        )}
      </form>

      {error && (
        <p role="alert" className="ht-error-detail">
          <span aria-hidden="true">[!] </span>
          {error}
        </p>
      )}

      {history.length > 0 && (
        <details>
          <summary>Recorded changes ({history.length})</summary>
          <ol className="ht-identity-history" reversed>
            {history.toReversed().map((change, index) => (
              <li key={history.length - index}>
                <code>{change.current.since ? formatUtcIso(change.current.since) : ''}</code>{' '}
                {change.previous} → <strong>{change.current.identity}</strong>,{' '}
                {describeAuthor(change.current)}: {change.current.reason}
              </li>
            ))}
          </ol>
        </details>
      )}
    </section>
  );
}

function describeAuthor({ setBy, operatorId }: TrackIdentityView): string {
  if (setBy === 'OPERATOR') return `Set by ${operatorId}`;
  return operatorId ? `Set by rule, released by ${operatorId}` : 'Set by rule';
}
