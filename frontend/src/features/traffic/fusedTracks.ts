import type { TrackView } from '../../api/generated/model';

/**
 * The API has one entry per sensor. A picture needs one symbol per aircraft: this keeps the freshest
 * entry of each system track and puts it at the fused position (Sub-Task 3.3.2, HT-RAP-01).
 */
export function onePerAircraft(tracks: readonly TrackView[]): TrackView[] {
  const freshest = new Map<number, TrackView>();
  for (const track of tracks) {
    const other = freshest.get(track.systemTrackNumber);
    if (!other || track.timeOfApplicability > other.timeOfApplicability) {
      freshest.set(track.systemTrackNumber, track);
    }
  }
  return [...freshest.values()].map((track) =>
    track.fused
      ? { ...track, latitude: track.fused.latitude, longitude: track.fused.longitude }
      : track
  );
}
