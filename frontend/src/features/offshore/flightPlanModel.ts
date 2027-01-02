import type {
  DataProvenance,
  FlightPlace,
  FlightPlanRequest,
  OffshoreFlightView,
  PlaceKind,
} from '../../api/generated/model';

/** What the form holds: everything as typed, until it is sent. */
export interface PlaceInput {
  kind: PlaceKind;
  name: string;
  latitude: string;
  longitude: string;
}

export interface StopInput {
  /** Only for React: keeps the inputs of a stop together when another one is removed. */
  key: number;
  place: PlaceInput;
  minutes: string;
}

export interface PlanInput {
  callsign: string;
  provenance: DataProvenance;
  plannedDeparture: string;
  departure: PlaceInput;
  stops: StopInput[];
  enduranceMinutes: string;
  peopleOnBoard: string;
  cruiseKnots: string;
}

export const emptyPlace = (kind: PlaceKind): PlaceInput => ({
  kind,
  name: '',
  latitude: '',
  longitude: '',
});

let lastKey = 0;
export const emptyStop = (): StopInput => ({
  key: ++lastKey,
  place: emptyPlace('HELIDECK'),
  minutes: '',
});

export const emptyPlan = (): PlanInput => ({
  callsign: '',
  provenance: 'LIVE',
  plannedDeparture: '',
  departure: emptyPlace('AERODROME'),
  stops: [emptyStop()],
  enduranceMinutes: '',
  peopleOnBoard: '',
  cruiseKnots: '',
});

export const placeInput = (place: FlightPlace): PlaceInput => ({
  ...place,
  latitude: String(place.latitude),
  longitude: String(place.longitude),
});

export function planOf(flight: OffshoreFlightView): PlanInput {
  return {
    callsign: flight.callsign,
    provenance: flight.provenance,
    plannedDeparture: toUtcInput(flight.plannedDeparture),
    departure: placeInput(flight.departure),
    stops: flight.stops.map((stop) => ({
      key: ++lastKey,
      place: placeInput(stop.place),
      minutes: String(stop.minutesFromDeparture),
    })),
    enduranceMinutes: String(flight.enduranceMinutes ?? ''),
    peopleOnBoard: String(flight.peopleOnBoard ?? ''),
    cruiseKnots: String(flight.cruiseKnots ?? ''),
  };
}

/** The browser has checked already that the required fields are filled and that numbers are numbers. */
export function toRequest(plan: PlanInput, active: OffshoreFlightView | null): FlightPlanRequest {
  const place = (input: PlaceInput): FlightPlace => ({
    ...input,
    latitude: Number(input.latitude),
    longitude: Number(input.longitude),
  });
  return {
    callsign: plan.callsign,
    provenance: plan.provenance,
    // After the take-off it is fixed, and the form would cut off its seconds.
    plannedDeparture: active?.plannedDeparture ?? fromUtcInput(plan.plannedDeparture),
    departure: place(plan.departure),
    stops: plan.stops.map((stop) => ({
      place: place(stop.place),
      minutesFromDeparture: Number(stop.minutes),
    })),
    enduranceMinutes: optionalNumber(plan.enduranceMinutes),
    peopleOnBoard: optionalNumber(plan.peopleOnBoard),
    cruiseKnots: optionalNumber(plan.cruiseKnots),
  };
}

/** An empty field is unknown. It must never turn into 0 people on board. */
const optionalNumber = (text: string): number | null =>
  text.trim() === '' ? null : Number(text);

/** Time as typed, always in UTC: "2027-01-02 10:30". */
export const toUtcInput = (time: string | Date): string =>
  new Date(time).toISOString().slice(0, 16).replace('T', ' ');

export const fromUtcInput = (text: string): string => `${text.trim().replace(' ', 'T')}:00Z`;

const DAY = new Intl.DateTimeFormat('en-GB', { day: 'numeric', month: 'short', timeZone: 'UTC' });

/** "10:30Z", with the day in front if it is not today: "2 Jan 10:30Z". */
export function formatUtcMinute(time: string | null, now: Date = new Date()): string {
  if (!time) return '—';
  const text = toUtcInput(time);
  const clock = `${text.slice(11)}Z`;
  return text.slice(0, 10) === toUtcInput(now).slice(0, 10) ? clock : `${DAY.format(new Date(time))} ${clock}`;
}

/** Landings ahead that the fuel does not reach, by the present estimates. */
export function beyondFuel(flight: OffshoreFlightView): string[] {
  const fuelUntil = flight.fuelUntil;
  if (fuelUntil === null) return [];
  return flight.stops
    .slice(flight.progress?.reachedStops ?? 0)
    .filter((stop) => stop.place.kind !== 'POINT' && Date.parse(stop.eta) > Date.parse(fuelUntil))
    .map((stop) => stop.place.name);
}
