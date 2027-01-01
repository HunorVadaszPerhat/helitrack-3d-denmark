import type { TacticalExchangeStatus } from '../../api/generated/model';
import { formatDataAge, formatWgs84Position } from '../../shared/aviationFormat';

interface TacticalExchangePanelProps {
  status: TacticalExchangeStatus | null | undefined;
}

/** What leaves HeliTrack, to whom, and what other systems reported (Sub-Task 3.3.5, HT-RAP-03). */
export function TacticalExchangePanel({ status }: TacticalExchangePanelProps) {
  return (
    <section className="ht-panel" aria-label="Tactical exchange">
      <h2>Tactical Exchange (Cursor on Target)</h2>
      <Content status={status} />
    </section>
  );
}

function Content({ status }: TacticalExchangePanelProps) {
  if (status === undefined) {
    return <p className="ht-muted">Checking the tactical exchange…</p>;
  }
  if (status === null) {
    return (
      <p role="alert" className="ht-error-detail">
        [ERROR] The state of the tactical exchange is not available
      </p>
    );
  }
  if (!status.enabled) {
    return <p>[OFF] No track leaves HeliTrack.</p>;
  }
  return (
    <>
      <p>
        <strong>[ON]</strong> Releases{' '}
        {status.releasedIdentities.length > 0
          ? `${status.provenance} tracks with identity ${status.releasedIdentities.join(', ')}`
          : 'nothing: no identity is allowed'}
      </p>
      <p>
        Released now ({status.releasedTracks.length}):{' '}
        {status.releasedTracks.map((t) => t.callsign ?? t.icao24).join(', ') || 'none'}
      </p>
      <p>
        Connected clients ({status.clients.length}): {status.clients.join(', ') || 'none'}
      </p>
      <p>Received, not verified ({status.contacts.length}):</p>
      <ul>
        {status.contacts.map((contact) => (
          <li key={contact.uid}>
            <strong>{contact.callsign ?? contact.uid}</strong> [EXTERNAL · {contact.provenance}] ·
            claims {contact.claimedAffiliation} ·{' '}
            {formatWgs84Position(contact.latitude, contact.longitude)} ·{' '}
            {formatDataAge(contact.ageSeconds)}
          </li>
        ))}
      </ul>
    </>
  );
}
