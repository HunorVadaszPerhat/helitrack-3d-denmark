import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import * as api from '../../api/generated/helitrack';
import type { AuditCheckView, AuditRecordView } from '../../api/generated/model';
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
});
