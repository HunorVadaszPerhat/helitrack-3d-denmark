import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import * as api from '../../api/generated/helitrack';
import type { OffshoreFlightView, ProblemDetail, ShiftLogView } from '../../api/generated/model';
import { saveFile } from '../../shared/saveFile';
import { ShiftLogPanel } from './ShiftLogPanel';
import { allow, AS_OPERATOR } from '../../auth/testAccess';

vi.mock('../../api/generated/helitrack');
vi.mock('../../shared/saveFile');

const headers = new Headers();
const LOG: ShiftLogView = {
  since: '2027-01-02T08:00:00Z',
  entries: [
    {
      at: '2027-01-02T10:18:00Z',
      callsign: 'SIMSHU1',
      provenance: 'SIMULATED',
      text: 'ALERT (ALERFA) since 10:18Z',
      by: 'system',
    },
    { at: '2027-01-02T10:00:00Z', callsign: null, provenance: null, text: 'Note: fog', by: 'op-7' },
  ],
  entryCount: 2,
  handovers: [
    {
      number: 3,
      from: '2027-01-02T00:00:00Z',
      at: '2027-01-02T08:00:00Z',
      handedOverBy: 'op-6',
      takenOverBy: 'op-7',
      remarks: '',
    },
  ],
};
const FLIGHT = {
  id: '7d9c6a52-0000-4000-8000-000000000001',
  callsign: 'SIMSHU1',
  provenance: 'SIMULATED',
  status: 'ACTIVE',
} as OffshoreFlightView;

const type = (label: string, value: string) =>
  fireEvent.change(screen.getByLabelText(label), { target: { value } });
const problem = (detail: string) => ({ detail }) as ProblemDetail;
const answer = (log: ShiftLogView) =>
  vi.mocked(api.offshoreLog).mockResolvedValue({ status: 200, data: log, headers });

describe('ShiftLogPanel', () => {
  beforeEach(() => {
    vi.resetAllMocks();
    answer(LOG);
  });
  afterEach(cleanup);

  it('shows the log since the last handover, and the reports', async () => {
    render(<ShiftLogPanel flights={[FLIGHT]} />, allow(AS_OPERATOR));
    const rows = within(await screen.findByRole('table')).getAllByRole('row');
    expect(rows[1]!.textContent).toContain('SIMSHU1 SIMULATED');
    expect(rows[1]!.textContent).toContain('ALERT (ALERFA) since 10:18Z');
    expect(rows[2]!.textContent).toContain('Note: fog');
    expect(screen.getByText(/2 entries since/)).toBeTruthy();

    const report = new Blob(['%PDF']);
    vi.mocked(api.offshoreHandoverReport).mockResolvedValueOnce({
      status: 200,
      data: report,
      headers,
    });
    fireEvent.click(screen.getByRole('button', { name: 'Handover 3 (PDF)' }));
    await waitFor(() => expect(saveFile).toHaveBeenCalledWith('shift-handover-3.pdf', report));
    vi.mocked(api.offshoreHandoverReport).mockRejectedValueOnce(new Error('down'));
    fireEvent.click(screen.getByRole('button', { name: 'Handover 3 (PDF)' }));
    expect((await screen.findByRole('alert')).textContent).toContain('handover 3 did not arrive');
  });

  it('says when not all entries are shown, and when there was no handover', async () => {
    answer({ ...LOG, entryCount: 300, handovers: [] });
    render(<ShiftLogPanel flights={[]} />, allow(AS_OPERATOR));
    const summary = await screen.findByText(/300 entries since/);
    expect(summary.textContent).toContain('no handover yet');
    expect(summary.textContent).toContain('Only the newest 2 are shown');
  });

  it('writes a note about a flight, and keeps the text if it was refused', async () => {
    render(<ShiftLogPanel flights={[FLIGHT]} />, allow(AS_OPERATOR));
    const form = await screen.findByRole('form', { name: 'Note' });
    expect(form.textContent).toContain('Never enter names of people on board');
    type('Text of the note', 'Called the deck');
    fireEvent.change(screen.getByRole('combobox', { name: 'About' }), {
      target: { value: FLIGHT.id },
    });
    vi.mocked(api.writeOffshoreNote).mockResolvedValueOnce({
      status: 503,
      data: problem('The note could not be recorded'),
      headers,
    });
    fireEvent.submit(form);
    expect((await screen.findByRole('alert')).textContent).toContain('could not be recorded');
    const text = screen.getByLabelText<HTMLTextAreaElement>('Text of the note');
    expect(text.value).toBe('Called the deck');

    vi.mocked(api.writeOffshoreNote).mockResolvedValueOnce({
      status: 204,
      data: undefined,
      headers,
    });
    fireEvent.submit(form);
    await waitFor(() => expect(text.value).toBe(''));
    expect(api.writeOffshoreNote).toHaveBeenLastCalledWith({
      flightId: FLIGHT.id,
      text: 'Called the deck',
    });
    expect(screen.queryByRole('alert')).toBeNull();
  });

  it('hands over the shift that the operator saw, not one that began meanwhile', async () => {
    const { rerender } = render(<ShiftLogPanel flights={[]} />, allow(AS_OPERATOR));
    const form = await screen.findByRole('form', { name: 'Handover' });
    type('Taken over by', 'op-8');
    type('Remarks for the next shift', 'Boat on its way');

    // Somebody else hands over. The note makes the page load the log again.
    answer({ ...LOG, handovers: [{ ...LOG.handovers[0]!, number: 4 }] });
    vi.mocked(api.writeOffshoreNote).mockResolvedValue({ status: 204, data: undefined, headers });
    type('Text of the note', 'x');
    fireEvent.submit(screen.getByRole('form', { name: 'Note' }));
    await screen.findByRole('button', { name: 'Handover 4 (PDF)' });
    rerender(<ShiftLogPanel flights={[]} />);

    vi.mocked(api.handOverOffshoreShift).mockResolvedValueOnce({
      status: 409,
      data: problem('Somebody else has handed over in the meantime'),
      headers,
    });
    fireEvent.submit(form);
    expect((await screen.findByRole('alert')).textContent).toContain('Somebody else');
    expect(api.handOverOffshoreShift).toHaveBeenLastCalledWith({
      lastHandover: 3,
      takenOverBy: 'op-8',
      remarks: 'Boat on its way',
    });

    // Told about it, the operator can do it again.
    vi.mocked(api.handOverOffshoreShift).mockResolvedValueOnce({
      status: 200,
      data: { ...LOG.handovers[0]!, number: 5 },
      headers,
    });
    fireEvent.submit(form);
    const remarks = screen.getByLabelText<HTMLTextAreaElement>('Remarks for the next shift');
    await waitFor(() => expect(remarks.value).toBe(''));
    expect(vi.mocked(api.handOverOffshoreShift).mock.lastCall![0].lastHandover).toBe(4);
  });

  it('says when the server does not answer', async () => {
    render(<ShiftLogPanel flights={[]} />, allow(AS_OPERATOR));
    await screen.findByRole('form', { name: 'Handover' });
    vi.mocked(api.offshoreLog).mockRejectedValue(new Error('down'));
    vi.mocked(api.handOverOffshoreShift).mockRejectedValue(new Error('down'));
    fireEvent.submit(screen.getByRole('form', { name: 'Handover' }));
    await waitFor(() => expect(screen.getAllByRole('alert')).toHaveLength(2));
    expect(screen.getByText(/The log may be out of date/)).toBeTruthy();
    expect(screen.getByText(/Look at the log to see if it was recorded/)).toBeTruthy();
  });
});
