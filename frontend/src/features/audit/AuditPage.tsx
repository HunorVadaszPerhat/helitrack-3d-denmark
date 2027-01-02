import { useCallback, useEffect, useRef, useState, type FormEvent } from 'react';
import { auditRecords, checkAuditTrail } from '../../api/generated/helitrack';
import type {
  AuditCheckView,
  AuditRecordView,
  EmergencyAccessView,
} from '../../api/generated/model';
import { EmergencyQueue } from './EmergencyQueue';
import { time } from './time';

/** Who has seen, exported or changed restricted data, for the auditor (Sub-Task 3.6.4). */
export function AuditPage() {
  const [access, setAccess] = useState<EmergencyAccessView | null>(null);
  return (
    <section className="ht-panel">
      <h1>Audit</h1>
      <p className="ht-muted">
        Who has seen, exported or changed restricted data. Looking at the same thing again within
        five minutes is not recorded again. This page does not refresh itself.
      </p>
      <EmergencyQueue onShowRecords={setAccess} />
      <Check />
      {/* Begins anew for each one, so nothing of the last search stays. */}
      <Records
        key={access?.number ?? 'all'}
        access={access}
        onShowAll={() => setAccess(null)}
      />
    </section>
  );
}

function Check() {
  const [result, setResult] = useState<AuditCheckView | 'none' | null>(null);
  const [busy, setBusy] = useState(false);
  const check = useCallback(async () => {
    setBusy(true);
    try {
      const answer = await checkAuditTrail();
      setResult(answer.status === 200 ? answer.data : 'none');
    } catch {
      setResult('none');
    }
    setBusy(false);
  }, []);
  useEffect(() => void check(), [check]);
  return (
    <section aria-labelledby="ht-audit-check">
      <h2 id="ht-audit-check">Is it intact?</h2>
      {result === 'none' && (
        <p role="alert" className="ht-error-detail">
          [!] The records could not be checked. This says nothing about them: try again
        </p>
      )}
      {result && result !== 'none' && <Result result={result} />}
      <button type="button" className="ht-button" disabled={busy} onClick={() => void check()}>
        {busy ? 'Checking…' : 'Check again'}
      </button>
    </section>
  );
}

function Result({ result }: { result: AuditCheckView }) {
  const { intact, problems, records, waiting, checkedAt, newestCheckpoint } = result;
  return (
    <>
      {intact ? (
        <p role="status">
          [OK] Nobody has changed or deleted a record. {records} checked at {time(checkedAt)}
        </p>
      ) : (
        <div role="alert" className="ht-terrain-warning">
          <p>[!] The audit trail is not intact. {records} records checked at {time(checkedAt)}</p>
          <ul>
            {problems.map((problem) => (
              <li key={problem}>{problem}</li>
            ))}
          </ul>
        </div>
      )}
      {waiting > 0 && (
        <p className="ht-terrain-warning">
          [!] {waiting} more {waiting === 1 ? 'record waits' : 'records wait'} for the database. They
          are not in the list yet
        </p>
      )}
      {newestCheckpoint && (
        <p>
          Write this down, and compare it at the next audit: record {newestCheckpoint.sequence} of{' '}
          {time(newestCheckpoint.at)} has the hash{' '}
          <code className="ht-log-text">{newestCheckpoint.hash}</code>
        </p>
      )}
    </>
  );
}

function Records({
  access,
  onShowAll,
}: {
  /** Only what was done with this one, or null for all. */
  access: EmergencyAccessView | null;
  onShowAll: () => void;
}) {
  const [typed, setTyped] = useState('');
  const [user, setUser] = useState('');
  const [records, setRecords] = useState<AuditRecordView[] | null>(null);
  const [older, setOlder] = useState(false);
  const [failed, setFailed] = useState(false);
  const [busy, setBusy] = useState(true);

  const title = useRef<HTMLHeadingElement>(null);

  const load = useCallback(async (userName: string, known: AuditRecordView[]) => {
    setBusy(true);
    setFailed(false);
    try {
      const answer = await auditRecords({
        ...(access ? { userName: access.userName, role: access.recordedRole } : userName && { userName }),
        ...(known.length > 0 && { before: known.at(-1)!.sequence }),
      });
      if (answer.status === 200) {
        setRecords([...known, ...answer.data.records]);
        setOlder(answer.data.older);
      } else setFailed(true);
    } catch {
      setFailed(true);
    }
    setBusy(false);
  }, [access]);
  useEffect(() => void load('', []), [load]);
  useEffect(() => {
    if (access) title.current?.focus();
  }, [access]);

  const search = (event: FormEvent) => {
    event.preventDefault();
    // Records of another user must not stay under the new name.
    setRecords(null);
    setOlder(false);
    setUser(typed.trim());
    void load(typed.trim(), []);
  };
  return (
    <section aria-labelledby="ht-audit-records">
      <h2 id="ht-audit-records" ref={title} tabIndex={-1}>
        {access
          ? `Records of emergency access ${access.number}`
          : user
            ? `Records of ${user}`
            : 'Records'}
      </h2>
      {access ? (
        <button type="button" className="ht-button" onClick={onShowAll}>
          Show all records
        </button>
      ) : (
        <form className="ht-audit-search" onSubmit={search}>
          <label>
            User name <input value={typed} onChange={(e) => setTyped(e.target.value)} />
          </label>
          <button type="submit" className="ht-button" disabled={busy}>
            Show newest
          </button>
        </form>
      )}
      {failed && (
        <p role="alert" className="ht-error-detail">
          [!] The records did not arrive
        </p>
      )}
      {records && <Table records={records} />}
      {older && (
        <button
          type="button"
          className="ht-button"
          disabled={busy}
          onClick={() => void load(user, records ?? [])}
        >
          Show older ones
        </button>
      )}
    </section>
  );
}

function Table({ records }: { records: AuditRecordView[] }) {
  return (
    <div className="ht-table-wrap" tabIndex={0} role="group" aria-label="Audit records">
      <table className="ht-table ht-audit">
        <caption className="ht-sr-only">Audit records, newest first</caption>
        <thead>
          <tr>
            <th scope="col">Record</th>
            <th scope="col">Time</th>
            <th scope="col">Who</th>
            <th scope="col">What</th>
            <th scope="col">Details</th>
            <th scope="col">Hash</th>
          </tr>
        </thead>
        <tbody>
          {records.length === 0 && (
            <tr>
              <td colSpan={6} className="ht-empty-row">
                Nothing was recorded.
              </td>
            </tr>
          )}
          {records.map((record) => (
            <tr key={record.sequence}>
              <td className="ht-num">{record.sequence}</td>
              <td className="ht-num">{time(record.at)}</td>
              <td className="ht-log-text">
                {record.userName} ({record.role.toLowerCase()})
              </td>
              <td className="ht-log-text">
                <strong>{record.action}</strong> {record.target}
              </td>
              <td className="ht-log-text">{record.detail}</td>
              <td className="ht-num" title={record.hash}>
                {record.hash.slice(0, 12)}…
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
