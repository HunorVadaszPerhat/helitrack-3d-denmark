import { useState, type FormEvent, type ReactNode } from 'react';
import {
  handOverOffshoreShift,
  offshoreHandoverReport,
  writeOffshoreNote,
} from '../../api/generated/helitrack';
import type {
  HandoverView,
  OffshoreFlightView,
  ProblemDetail,
  ShiftLogView,
} from '../../api/generated/model';
import { useMay } from '../../auth/access';
import { saveFile } from '../../shared/saveFile';
import { Field } from './FlightPlanForm';
import { formatUtcMinute } from './flightPlanModel';
import { useShiftLog } from './useShiftLog';

const NO_NAMES = 'Never enter names of people on board. An entry cannot be changed or deleted.';

/** What has happened since the last handover, and the handover to the next shift (Sub-Task 3.5.6). */
export function ShiftLogPanel({ flights }: { flights: OffshoreFlightView[] }) {
  const { log, error, reload } = useShiftLog();
  const handles = useMay('HANDLE_TRAFFIC');
  return (
    <section className="ht-shift-log" aria-labelledby="ht-shift-log-title">
      <h2 id="ht-shift-log-title">Log and handover</h2>
      <p className="ht-muted">Label RESTRICTED (training), together with its reports.</p>
      {error && <Problem text={error} />}
      {log ? (
        <div className="ht-traffic-layout">
          <Entries log={log} />
          <div className="ht-detail-panel">
            {handles && (
              <>
                <NoteForm flights={flights} onDone={reload} />
                <HandoverForm last={log.handovers[0]?.number ?? 0} onDone={reload} />
              </>
            )}
            <Handovers handovers={log.handovers} />
          </div>
        </div>
      ) : (
        <p className="ht-muted">No answer from the server yet.</p>
      )}
    </section>
  );
}

function Entries({ log }: { log: ShiftLogView }) {
  return (
    <div>
      <p className="ht-muted">
        {log.entryCount} {log.entryCount === 1 ? 'entry' : 'entries'} since{' '}
        {formatUtcMinute(log.since)}
        {log.handovers.length === 0 && ', as there was no handover yet'}.
        {log.entryCount > log.entries.length &&
          ` Only the newest ${log.entries.length} are shown. The report has them all.`}
      </p>
      <div className="ht-table-wrap ht-log-entries" tabIndex={0} role="group" aria-label="Log entries">
        <table className="ht-table">
          <caption className="ht-sr-only">Log since the last handover, newest entry first</caption>
          <thead>
            <tr>
              <th scope="col">Time</th>
              <th scope="col">Flight</th>
              <th scope="col">What</th>
              <th scope="col">By</th>
            </tr>
          </thead>
          <tbody>
            {log.entries.length === 0 && (
              <tr>
                <td colSpan={4} className="ht-empty-row">
                  Nothing was recorded.
                </td>
              </tr>
            )}
            {log.entries.map((entry, index) => (
              // Entries are only added, so counted from the oldest one each keeps its number.
              <tr key={log.entryCount - index}>
                <td className="ht-num">{formatUtcMinute(entry.at)}</td>
                <td>
                  {entry.callsign}{' '}
                  {entry.provenance && (
                    <span
                      className={`ht-prov ${entry.provenance === 'LIVE' ? 'ht-prov-live' : 'ht-prov-sim'}`}
                    >
                      {entry.provenance}
                    </span>
                  )}
                </td>
                <td className="ht-log-text">{entry.text}</td>
                <td className="ht-log-text">{entry.by}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </div>
  );
}

function NoteForm({
  flights,
  onDone,
}: {
  flights: OffshoreFlightView[];
  onDone: () => void;
}) {
  const [flightId, setFlightId] = useState('');
  const [text, setText] = useState('');
  const save = async () => {
    const response = await writeOffshoreNote({ flightId: flightId || null, text });
    if (response.status !== 204) return response.data;
    setText('');
    return null;
  };
  return (
    <LogForm title="Note" button="Write note" save={save} onDone={onDone}>
      <Field label="About">
        <select value={flightId} onChange={(e) => setFlightId(e.target.value)}>
          <option value="">No single flight</option>
          {flights.map(({ id, callsign, provenance, status }) => (
            <option key={id} value={id}>
              {callsign} [{provenance}] {status}
            </option>
          ))}
        </select>
      </Field>
      <Field label="Text of the note">
        <textarea
          value={text}
          rows={2}
          maxLength={500}
          required
          onChange={(e) => setText(e.target.value)}
        />
      </Field>
    </LogForm>
  );
}

function HandoverForm({ last, onDone }: { last: number; onDone: () => void }) {
  const [takenOverBy, setTakenOverBy] = useState('');
  const [remarks, setRemarks] = useState('');
  // The handover that the operator saw when the typing began. If somebody else is faster, the
  // server then refuses this one, although the list here already has the new one.
  const [seen, setSeen] = useState<number | null>(null);
  const save = async () => {
    const response = await handOverOffshoreShift({
      lastHandover: seen ?? last,
      takenOverBy,
      remarks,
    });
    if (response.status === 200 || response.status === 409) setSeen(null);
    if (response.status !== 200) return response.data;
    setTakenOverBy('');
    setRemarks('');
    return null;
  };
  return (
    <LogForm title="Handover" button="Hand over" save={save} onDone={onDone}>
      <Field label="Taken over by">
        <input
          value={takenOverBy}
          maxLength={64}
          required
          onChange={(e) => {
            setSeen(seen ?? last);
            setTakenOverBy(e.target.value);
          }}
        />
      </Field>
      <Field label="Remarks for the next shift">
        <textarea
          value={remarks}
          rows={3}
          maxLength={2000}
          onChange={(e) => {
            setSeen(seen ?? last);
            setRemarks(e.target.value);
          }}
        />
      </Field>
    </LogForm>
  );
}

/** A form that says why something was not recorded. Save returns null if it was. */
function LogForm({
  title,
  button,
  save,
  onDone,
  children,
}: {
  title: string;
  button: string;
  save: () => Promise<ProblemDetail | null>;
  /** After every attempt: without an answer, only the log says whether it was recorded. */
  onDone: () => void;
  children: ReactNode;
}) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const submit = async (event: FormEvent) => {
    event.preventDefault();
    setBusy(true);
    setError(null);
    try {
      const problem = await save();
      setError(problem && (problem.detail || 'The server refused it.'));
    } catch {
      setError('The server did not answer. Look at the log to see if it was recorded.');
    }
    setBusy(false);
    onDone();
  };
  return (
    <form className="ht-log-form" aria-label={title} onSubmit={(event) => void submit(event)}>
      <h3>{title}</h3>
      {children}
      <p className="ht-muted">{NO_NAMES}</p>
      <button type="submit" className="ht-button" disabled={busy}>
        {button}
      </button>
      {error && <Problem text={error} />}
    </form>
  );
}

function Handovers({ handovers }: { handovers: HandoverView[] }) {
  const [failed, setFailed] = useState<number | null>(null);
  if (handovers.length === 0) return null;
  // Not a plain link: the browser would ask for the report without the access token.
  const save = async (number: number) => {
    setFailed(null);
    try {
      const response = await offshoreHandoverReport(number);
      if (response.status === 200) saveFile(`shift-handover-${number}.pdf`, response.data);
      else setFailed(number);
    } catch {
      setFailed(number);
    }
  };
  return (
    <>
      <h3>Reports</h3>
      <ul className="ht-handovers">
        {handovers.map(({ number, at, handedOverBy, takenOverBy }) => (
          <li key={number}>
            <button type="button" className="ht-button" onClick={() => void save(number)}>
              Handover {number} (PDF)
            </button>
            <br />
            <span className="ht-muted">
              {formatUtcMinute(at)}, {handedOverBy} → {takenOverBy}
            </span>
          </li>
        ))}
      </ul>
      {failed !== null && <Problem text={`The report of handover ${failed} did not arrive.`} />}
    </>
  );
}

function Problem({ text }: { text: string }) {
  return (
    <p role="alert" className="ht-error-detail">
      <span aria-hidden="true">[!] </span>
      {text}
    </p>
  );
}
