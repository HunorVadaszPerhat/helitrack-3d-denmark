import type { TrackView } from '../../api/generated/model';

export type TrafficSortColumn =
  | 'callsign'
  | 'identity'
  | 'aircraftClass'
  | 'pressureAltitudeFeet'
  | 'groundSpeedKnots'
  | 'sourceId'
  | 'dataAgeSeconds';

export type SortDirection = 'asc' | 'desc';

/** Threshold beyond which a track is displayed as STALE (60 seconds, HT-HMI-01 / 1.5.4). */
export const STALE_AGE_THRESHOLD_SECONDS = 60;

/** Returns true when a track is stale (> 60 s old or flagged STALE by the API). */
export function isTrackStale(track: Pick<TrackView, 'dataAgeSeconds' | 'freshness'>): boolean {
  return track.freshness === 'STALE' || track.dataAgeSeconds > STALE_AGE_THRESHOLD_SECONDS;
}

/** Stable track key matching the backend's (icao24, sourceId) uniqueness invariant. */
export function trackKey(track: Pick<TrackView, 'icao24' | 'sourceId'>): string {
  return `${track.icao24}::${track.sourceId}`;
}

/** Returns a new array of tracks sorted deterministically by the chosen column and direction. */
export function sortTracks(
  tracks: readonly TrackView[],
  column: TrafficSortColumn,
  direction: SortDirection
): TrackView[] {
  const factor = direction === 'asc' ? 1 : -1;

  return [...tracks].sort((a, b) => {
    const primary = compareColumn(a, b, column) * factor;
    if (primary !== 0) {
      return primary;
    }
    const icaoCmp = a.icao24.localeCompare(b.icao24);
    if (icaoCmp !== 0) {
      return icaoCmp;
    }
    return a.sourceId.localeCompare(b.sourceId);
  });
}

function compareColumn(a: TrackView, b: TrackView, column: TrafficSortColumn): number {
  switch (column) {
    case 'callsign':
      return (a.callsign ?? a.icao24).localeCompare(b.callsign ?? b.icao24);
    case 'identity':
      return a.identity.identity.localeCompare(b.identity.identity);
    case 'aircraftClass':
      return a.aircraftClass.localeCompare(b.aircraftClass);
    case 'pressureAltitudeFeet':
      return compareNullableNumbers(a.pressureAltitudeFeet, b.pressureAltitudeFeet);
    case 'groundSpeedKnots':
      return compareNullableNumbers(a.groundSpeedKnots, b.groundSpeedKnots);
    case 'sourceId':
      return a.sourceId.localeCompare(b.sourceId);
    case 'dataAgeSeconds':
      return a.dataAgeSeconds - b.dataAgeSeconds;
  }
}

function compareNullableNumbers(a: number | null, b: number | null): number {
  if (a === null && b === null) return 0;
  if (a === null) return 1;
  if (b === null) return -1;
  return a - b;
}
