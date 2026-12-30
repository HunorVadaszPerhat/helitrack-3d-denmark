import { feedStatuses, listTracks } from './generated/helitrack';
import type { ApiErrorCode, FeedHealthSnapshot, TrackView } from './generated/model';

/**
 * Compile-time contract consumer proving that the Orval-generated TypeScript client compiles
 * cleanly under strict TypeScript 7.1.2 and locks in the critical operator fields (Sub-Task 1.5.2).
 */
export async function fetchDanishSimulatedTracks(): Promise<TrackView[]> {
  const response = await listTracks({
    minLat: 54.5,
    maxLat: 57.8,
    minLon: 7.8,
    maxLon: 15.3,
    provenance: 'SIMULATED',
    freshness: 'FRESH',
  });

  if (response.status === 400) {
    const code: ApiErrorCode = response.data.errorCode;
    throw new Error(`Traffic API error [${code}]: ${response.data.detail}`);
  }

  return response.data.tracks.filter(
    (track) =>
      track.sourceId.length > 0 &&
      track.dataAgeSeconds >= 0 &&
      (track.pressureAltitudeFeet === null || Number.isFinite(track.pressureAltitudeFeet))
  );
}

export async function fetchFeedHealth(): Promise<FeedHealthSnapshot[]> {
  const response = await feedStatuses();
  return response.data;
}
