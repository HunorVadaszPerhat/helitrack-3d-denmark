import type {
  LastPositionView,
  SearchAreaView,
  SearchConditionsRequest,
  SearchConditionsView,
  SearchObject,
} from '../../api/generated/model';
import { formatWgs84Position } from '../../shared/aviationFormat';
import { formatUtcMinute, fromUtcInput, toUtcInput } from './flightPlanModel';

export const OBJECT_TEXT: Record<SearchObject, string> = {
  LIFE_RAFT: 'Life raft',
  PERSON_IN_WATER: 'Person in the water',
};

/** "007°", as directions are spoken. */
export const degrees = (value: number): string =>
  `${String(Math.round(value) % 360).padStart(3, '0')}°`;

export function describeLastPosition(last: LastPositionView): string {
  const how = {
    TRACK: 'seen in the air picture',
    REPORT: `reported at ${last.place}`,
    ENTERED: 'entered by an operator',
  }[last.source];
  return `${formatWgs84Position(last.latitude, last.longitude)}, ${how} ${formatUtcMinute(last.at)}`;
}

/** The circles are around the last position. This says what they cannot know. */
export function describeFlownOn({ flownOn }: SearchAreaView): string | null {
  return (
    flownOn &&
    `It may have flown on: up to ${flownOn.nauticalMiles.toFixed(0)} NM towards ${flownOn.towards} ` +
      `by ${formatUtcMinute(flownOn.until)}. The circles do not cover that. Search the route too`
  );
}

/** What the form holds: everything as typed, until it is sent. */
export interface ConditionsInput {
  object: SearchObject;
  windFrom: string;
  windKnots: string;
  currentTowards: string;
  currentKnots: string;
  latitude: string;
  longitude: string;
  positionAt: string;
  positionError: string;
}

export function conditionsInput(entered: SearchConditionsView | null): ConditionsInput {
  const { wind, current, position } = entered ?? {};
  const text = (value: number | undefined) => (value === undefined ? '' : String(value));
  return {
    object: entered?.object ?? 'LIFE_RAFT',
    windFrom: text(wind?.fromDegrees),
    windKnots: text(wind?.knots),
    currentTowards: text(current?.towardsDegrees),
    currentKnots: text(current?.knots),
    latitude: text(position?.latitude),
    longitude: text(position?.longitude),
    positionAt: position ? toUtcInput(position.at) : '',
    positionError: text(position?.errorNm),
  };
}

/**
 * The form makes sure that the fields of a group are filled together or not at all.
 *
 * @param entered the entry that the form was opened with
 */
export function conditionsRequest(
  input: ConditionsInput,
  entered: SearchConditionsView | null,
  operatorId: string
): SearchConditionsRequest {
  const before = entered?.position;
  return {
    entry: entered?.entry ?? 0,
    object: input.object,
    wind:
      input.windKnots === ''
        ? null
        : { fromDegrees: Number(input.windFrom), knots: Number(input.windKnots) },
    current:
      input.currentKnots === ''
        ? null
        : { towardsDegrees: Number(input.currentTowards), knots: Number(input.currentKnots) },
    position:
      input.latitude === ''
        ? null
        : {
            latitude: Number(input.latitude),
            longitude: Number(input.longitude),
            // Unchanged, it keeps the seconds that the form does not show.
            at:
              before && toUtcInput(before.at) === input.positionAt
                ? before.at
                : fromUtcInput(input.positionAt),
            errorNm: Number(input.positionError),
          },
    operatorId,
  };
}
