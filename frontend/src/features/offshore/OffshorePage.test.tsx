import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import * as api from '../../api/generated/helitrack';
import type { FlightPlace, OffshoreFlightView, ProblemDetail } from '../../api/generated/model';
import { beyondFuel, formatUtcMinute, planOf, toRequest } from './flightPlanModel';
import { OffshorePage } from './OffshorePage';

vi.mock('../../api/generated/helitrack');

const headers = new Headers();
const EKEB: FlightPlace = {
  kind: 'AERODROME',
  name: 'EKEB',
  latitude: 55.5259,
  longitude: 8.5534,
};
const DECK: FlightPlace = { kind: 'HELIDECK', name: 'Deck-A', latitude: 55.7, longitude: 4.8 };
const PLANNED: OffshoreFlightView = {
  id: '7d9c6a52-0000-4000-8000-000000000001',
  version: 1,
  status: 'PLANNED',
  callsign: 'SIMSHU1',
  provenance: 'SIMULATED',
  plannedDeparture: '2027-01-02T10:30:00Z',
  departedAt: null,
  closedAt: null,
  departure: EKEB,
  stops: [
    { place: DECK, minutesFromDeparture: 64, eta: '2027-01-02T11:34:00Z' },
    { place: EKEB, minutesFromDeparture: 140, eta: '2027-01-02T12:50:00Z' },
  ],
  enduranceMinutes: 200,
  fuelUntil: '2027-01-02T13:50:00Z',
  peopleOnBoard: null,
  missing: ['PEOPLE_ON_BOARD'],
  changedBy: 'op-7',
  changedAt: '2027-01-02T10:00:00Z',
};
const COMPLETE: OffshoreFlightView = { ...PLANNED, version: 2, peopleOnBoard: 12, missing: [] };
const ACTIVE: OffshoreFlightView = {
  ...COMPLETE,
  version: 3,
  status: 'ACTIVE',
  departedAt: '2027-01-02T10:40:30Z',
};
const problem = (status: 409, detail: string) => ({
  status,
  data: {
    type: '',
    title: '',
    status,
    detail,
    instance: '',
    errorCode: 'HT_FLIGHT_CHANGED',
  } satisfies ProblemDetail,
  headers,
});

const button = (name: string | RegExp) =>
  screen.getByRole('button', { name }) as HTMLButtonElement;
const type = (label: RegExp, value: string) =>
  fireEvent.change(screen.getByLabelText(label), { target: { value } });
const listIs = (...data: OffshoreFlightView[]) =>
  vi.mocked(api.listOffshoreFlights).mockResolvedValue({ status: 200, data, headers });

async function select(flight: OffshoreFlightView) {
  listIs(flight);
  render(<OffshorePage />);
  fireEvent.click(await screen.findByRole('button', { name: flight.callsign }));
  type(/Operator/, 'op-7');
}

beforeEach(() => {
  vi.mocked(api.offshoreFlightPlaces).mockResolvedValue({ status: 200, data: [EKEB], headers });
});
afterEach(() => {
  cleanup();
  vi.resetAllMocks();
});

describe('Offshore flights (3.5.1)', () => {
  it('offers no take-off while the number on board is unknown, and says so', async () => {
    await select(PLANNED);
    expect(screen.getByText(/Cannot depart. Missing: number on board/)).toBeDefined();
    expect(within(screen.getByRole('table')).getByText('[!] unknown')).toBeDefined();
    fireEvent.click(button('Now'));
    expect(button('Record take-off').disabled).toBe(true);
  });

  it('records the take-off only with a time and an operator', async () => {
    vi.mocked(api.departOffshoreFlight).mockResolvedValue({ status: 200, data: ACTIVE, headers });
    await select(COMPLETE);
    expect(button('Record take-off').disabled).toBe(true); // One click is not enough
    type(/Take-off/, '2027-01-02 10:40');
    fireEvent.click(button('Record take-off'));

    await screen.findByText('Record arrival');
    expect(api.departOffshoreFlight).toHaveBeenCalledWith(COMPLETE.id, {
      version: 2,
      at: '2027-01-02T10:40:00Z',
      operatorId: 'op-7',
    });
    // The time of the take-off is gone, and an active flight cannot be cancelled.
    expect((screen.getByLabelText(/Arrival/) as HTMLInputElement).value).toBe('');
    expect(screen.queryByRole('button', { name: 'Cancel flight' })).toBeNull();
  });

  it('files a plan with unknown values as null, never as 0', async () => {
    vi.mocked(api.fileOffshoreFlight).mockResolvedValue({ status: 200, data: PLANNED, headers });
    listIs();
    render(<OffshorePage />);
    await screen.findByText('There are no offshore flights.');
    type(/Operator/, 'op-7');
    fireEvent.click(button('New plan'));
    type(/Callsign/, 'SIMSHU1');
    type(/Aircraft is/, 'SIMULATED');
    type(/Planned departure/, '2027-01-02 10:30');
    await screen.findAllByRole('option', { name: 'EKEB (aerodrome)' });
    type(/From/, 'known:EKEB');
    type(/Name/, 'Deck-A');
    type(/Latitude/, '55.7');
    type(/Longitude/, '4.8');
    type(/Minutes after/, '64');
    fireEvent.click(button('File plan'));

    await screen.findByRole('region', { name: 'Flight SIMSHU1' });
    expect(api.fileOffshoreFlight).toHaveBeenCalledWith({
      operatorId: 'op-7',
      plan: {
        callsign: 'SIMSHU1',
        provenance: 'SIMULATED',
        plannedDeparture: '2027-01-02T10:30:00Z',
        departure: EKEB,
        stops: [{ place: DECK, minutesFromDeparture: 64 }],
        enduranceMinutes: null,
        peopleOnBoard: null,
      },
    });
  });

  it('keeps what was typed if a colleague was faster, and sends the version of the form', async () => {
    vi.mocked(api.reviseOffshoreFlight).mockResolvedValue(
      problem(409, 'SIMSHU1 was changed by somebody else in the meantime')
    );
    await select(PLANNED);
    fireEvent.click(button('Change plan'));
    type(/Number on board/, '14');
    fireEvent.click(button('Save changes'));
    expect((await screen.findByRole('alert')).textContent).toContain('changed by somebody else');
    expect((screen.getByLabelText(/Number on board/) as HTMLInputElement).value).toBe('14');
    expect(vi.mocked(api.reviseOffshoreFlight).mock.calls[0]![1].version).toBe(1);
  });

  it('shows the last known flights when the server stops answering', async () => {
    vi.mocked(api.listOffshoreFlights).mockRejectedValue(new Error('down'));
    render(<OffshorePage />);
    await waitFor(() =>
      expect(screen.getByRole('alert').textContent).toContain('does not answer')
    );
    // Not "there are no flights": nobody knows that.
    expect(screen.getByText('No answer from the server yet.')).toBeDefined();
  });
});

describe('Flight plan model (3.5.1)', () => {
  it('sends an unchanged active flight back exactly as it was', () => {
    const active = { ...ACTIVE, plannedDeparture: '2027-01-02T10:30:15.5Z' };
    const request = toRequest(planOf(active), active);
    expect(request.plannedDeparture).toBe('2027-01-02T10:30:15.5Z');
    expect(request.departure).toEqual(EKEB);
    expect(request.stops.map(({ place }) => place)).toEqual([DECK, EKEB]);
  });

  it('finds landings beyond the fuel, and adds the date to times of another day', () => {
    expect(beyondFuel(ACTIVE)).toEqual([]);
    expect(beyondFuel({ ...ACTIVE, enduranceMinutes: 100 })).toEqual(['EKEB']);
    const now = new Date('2027-01-02T09:00:00Z');
    expect(formatUtcMinute('2027-01-02T10:30:59Z', now)).toBe('10:30Z');
    expect(formatUtcMinute('2027-01-03T00:10:00Z', now)).toBe('3 Jan 00:10Z');
  });
});
