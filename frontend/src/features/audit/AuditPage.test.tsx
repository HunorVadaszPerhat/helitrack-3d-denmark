import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import * as api from '../../api/generated/helitrack';
import type {
  AuditCheckView,
  AuditRecordView,
  EmergencyAccessView,
} from '../../api/generated/model';
import { AuditPage } from './AuditPage';

vi.mock('../../api/generated/helitrack');

const headers = new Headers();
const CHECK: AuditCheckView = {
  checkedAt: '2027-01-02T12:00:00.5Z',
  intact: true,
  problems: [],
  records: 41,
  waiting: 0,
  newestCheckpoint: { sequence: 40, hash: 'ab'.repeat(32), at: '2027-01-02T11:59:30Z' },
};
const record = (sequence: number, userName = 'op-7'): AuditRecordView => ({
  sequence,
  at: '2027-01-02T11:58:07.123456Z',
  userName,
  role: 'OPERATOR',
  action: 'CHANGE',
  target: 'POST /api/v1/alerts/7/suppress',
  detail: '{"reason":"x"}',
  hash: 'cd'.repeat(32),
});
const checked = (result: Partial<AuditCheckView>) =>
  vi.mocked(api.checkAuditTrail).mockResolvedValue({
    status: 200,
    data: { ...CHECK, ...result },
    headers,
  });
const ACCESS: EmergencyAccessView = {
  number: 7,
  userName: 'obs-1',
  role: 'OBSERVER',
  workingAs: 'OPERATOR',
  reason: 'Operator is ill',
  startedAt: '2027-01-02T10:00:00Z',
  over: '2027-01-02T10:30:00Z',
  active: false,
  recordedRole: 'OBSERVER as OPERATOR (emergency access 7)',
  review: null,
};
const queued = (data: EmergencyAccessView[]) =>
  vi.mocked(api.emergencyAccessQueue).mockResolvedValue({ status: 200, data, headers });
const found = (records: AuditRecordView[], older = false) =>
  vi.mocked(api.auditRecords).mockResolvedValueOnce({
    status: 200,
    data: { records, older },
    headers,
  });

describe('AuditPage', () => {
  beforeEach(() => {
    vi.resetAllMocks();
    checked({});
    queued([]);
  });
  afterEach(cleanup);

  it('shows who did what, and the older records on request', async () => {
    found([record(41), record(40)], true);
    render(<AuditPage />);
    const row = (await screen.findAllByRole('row'))[1]!;
    expect(row.textContent).toContain('412027-01-02 11:58:07Zop-7 (operator)CHANGE POST /api');
    expect(row.textContent).toContain('{"reason":"x"}');
    expect(within(row).getByTitle('cd'.repeat(32))).toBeTruthy();

    found([record(39)]);
    fireEvent.click(screen.getByRole('button', { name: 'Show older ones' }));
    await waitFor(() => expect(screen.getAllByRole('row')).toHaveLength(4));
    expect(api.auditRecords).toHaveBeenLastCalledWith({ before: 40 });
    expect(screen.queryByRole('button', { name: 'Show older ones' })).toBeNull();
  });

  it('shows one user, and never the records of another one under that name', async () => {
    found([record(41)]);
    render(<AuditPage />);
    await screen.findAllByRole('row');
    vi.mocked(api.auditRecords).mockRejectedValueOnce(new Error('down'));
    fireEvent.change(screen.getByLabelText('User name'), { target: { value: ' inv-1 ' } });
    fireEvent.click(screen.getByRole('button', { name: 'Show newest' }));
    expect(screen.getByRole('heading', { name: 'Records of inv-1' })).toBeTruthy();
    expect((await screen.findByText(/did not arrive/)).textContent).toBeTruthy();
    expect(screen.queryByRole('table')).toBeNull();
    found([]);
    fireEvent.click(screen.getByRole('button', { name: 'Show newest' }));
    expect(await screen.findByText('Nothing was recorded.')).toBeTruthy();
    expect(api.auditRecords).toHaveBeenLastCalledWith({ userName: 'inv-1' });
  });

  it('says that it is intact, and what to write down', async () => {
    found([]);
    render(<AuditPage />);
    expect((await screen.findByRole('status')).textContent).toContain('[OK]');
    expect(screen.getByText('ab'.repeat(32)).closest('p')!.textContent).toContain('record 40');
  });

  it('says which record was changed, and when it does not know', async () => {
    found([]);
    checked({ intact: false, problems: ['Record 12 is missing'], waiting: 2 });
    render(<AuditPage />);
    const alert = await screen.findByRole('alert');
    expect(alert.textContent).toContain('not intact');
    expect(alert.textContent).toContain('Record 12 is missing');
    expect(screen.queryByText(/\[OK\]/)).toBeNull();
    expect(screen.getByText(/2 more records wait for the database/)).toBeTruthy();

    vi.mocked(api.checkAuditTrail).mockResolvedValue({
      status: 503,
      data: { type: '', title: '', status: 503 } as never,
      headers,
    });
    fireEvent.click(screen.getByRole('button', { name: 'Check again' }));
    expect(await screen.findByText(/says nothing about them/)).toBeTruthy();
    expect(screen.queryByText(/not intact|\[OK\]/)).toBeNull();
  });

  it('shows what was done in one emergency access, and all again (3.6.5)', async () => {
    found([record(41)]);
    queued([ACCESS]);
    render(<AuditPage />);
    await screen.findAllByRole('row');
    found([record(12, 'obs-1')]);
    fireEvent.click(await screen.findByRole('button', { name: 'Show what obs-1 did' }));
    expect(screen.queryByRole('table')).toBeNull();
    const title = screen.getByRole('heading', { name: 'Records of emergency access 7' });
    expect(document.activeElement).toBe(title);
    expect((await screen.findAllByRole('row'))[1]!.textContent).toContain('obs-1');
    expect(api.auditRecords).toHaveBeenLastCalledWith({
      userName: 'obs-1',
      role: 'OBSERVER as OPERATOR (emergency access 7)',
    });
    found([record(41)]);
    fireEvent.click(screen.getByRole('button', { name: 'Show all records' }));
    await screen.findAllByRole('row');
    expect(api.auditRecords).toHaveBeenLastCalledWith({});
  });

  it('asks for a verdict and a comment when the emergency is over (3.6.5)', async () => {
    found([]);
    queued([ACCESS, { ...ACCESS, number: 8, active: true }]);
    render(<AuditPage />);
    await screen.findByRole('heading', { name: 'Emergency access to review (2)' });
    expect(screen.getByText(/It still goes on/)).toBeTruthy();
    const form = screen.getByRole('form', { name: 'Review 7' });
    expect(screen.queryByRole('form', { name: 'Review 8' })).toBeNull();

    fireEvent.submit(form);
    expect(api.reviewEmergencyAccess).not.toHaveBeenCalled();
    fireEvent.click(within(form).getByLabelText('No'));
    fireEvent.change(within(form).getByRole('textbox'), { target: { value: 'Nobody was ill' } });
    vi.mocked(api.reviewEmergencyAccess).mockResolvedValueOnce({
      status: 409,
      data: { detail: 'Somebody has reviewed it in the meantime' } as never,
      headers,
    });
    fireEvent.submit(form);
    expect((await within(form).findByRole('alert')).textContent).toContain('in the meantime');

    vi.mocked(api.reviewEmergencyAccess).mockResolvedValueOnce({
      status: 204,
      data: undefined,
      headers,
    });
    const review = {
      at: '2027-01-02T12:00:00Z',
      by: 'aud-1',
      justified: false,
      comment: 'Nobody was ill',
    };
    queued([{ ...ACCESS, review }]);
    fireEvent.submit(form);
    expect(await screen.findByText('Nothing to review.')).toBeTruthy();
    expect(screen.getByText('[!] Not justified')).toBeTruthy();
    expect(api.reviewEmergencyAccess).toHaveBeenLastCalledWith(7, {
      justified: false,
      comment: 'Nobody was ill',
    });
  });

  it('never says that there is nothing to review when it does not know (3.6.5)', async () => {
    found([]);
    vi.mocked(api.emergencyAccessQueue).mockRejectedValue(new Error('down'));
    render(<AuditPage />);
    expect(await screen.findByText(/There may be something to review/)).toBeTruthy();
    expect(screen.queryByText('Nothing to review.')).toBeNull();
  });
});
