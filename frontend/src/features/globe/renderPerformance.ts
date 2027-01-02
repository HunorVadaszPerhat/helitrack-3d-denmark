import type { Cartesian3 } from 'cesium';
import type { TrackView } from '../../api/generated/model';
import { formatAltitudeFeet } from '../../shared/aviationFormat';
import { isTrackStale } from '../traffic/trackSorting';
import { formatTrackDataBlock, trackToCartesian3 } from './helicopterGlobe';

/**
 * Track count at or above which the globe switches from Resium Entity wrappers to imperative
 * Cesium BillboardCollection + LabelCollection primitives (Sub-Task 1.6.5, HT-GEO-03).
 */
export const PRIMITIVE_COLLECTION_THRESHOLD = 100;

/** Target minimum frame rate with 500 tracks (HT-GEO-03: >= 50 FPS -> <= 20 ms/frame). */
export const TARGET_MIN_FPS = 50;
export const MAX_FRAME_BUDGET_MS = 1000 / TARGET_MIN_FPS; // 20 ms

export type GlobeRenderMode = 'entity' | 'primitive-collection';

export function selectRenderMode(trackCount: number): GlobeRenderMode {
  return trackCount >= PRIMITIVE_COLLECTION_THRESHOLD ? 'primitive-collection' : 'entity';
}

export interface ClusteredLabel {
  id: string;
  position: Cartesian3;
  text: string;
  trackCount: number;
  isCluster: boolean;
  hasEmergency: boolean;
}

/**
 * Spatially clusters overlapping track data blocks into concise cluster summaries while keeping
 * every individual aircraft symbol visible on the globe (Sub-Task 1.6.5).
 *
 * Safety rule: tracks squawking an ICAO emergency code (7500/7600/7700) are NEVER merged into a
 * cluster so an emergency label is never hidden.
 */
export function clusterTrackLabels(
  tracks: readonly TrackView[],
  cellLatDegrees = 0.15,
  cellLonDegrees = 0.25
): ClusteredLabel[] {
  const labels: ClusteredLabel[] = [];
  const buckets = new Map<string, TrackView[]>();

  for (const track of tracks) {
    if (track.emergencySquawk) {
      labels.push({
        id: `emerg-${track.icao24}-${track.sourceId}`,
        position: trackToCartesian3(track),
        text: `[!] EMERG ${track.squawk ?? ''}\n${formatTrackDataBlock(track)}`,
        trackCount: 1,
        isCluster: false,
        hasEmergency: true,
      });
      continue;
    }
    const row = Math.floor(track.latitude / cellLatDegrees);
    const col = Math.floor(track.longitude / cellLonDegrees);
    const key = `${row}:${col}`;
    const bucket = buckets.get(key);
    if (bucket) {
      bucket.push(track);
    } else {
      buckets.set(key, [track]);
    }
  }

  for (const [key, group] of buckets.entries()) {
    if (group.length === 1) {
      const only = group[0]!;
      labels.push({
        id: `single-${only.icao24}-${only.sourceId}`,
        position: trackToCartesian3(only),
        text: formatTrackDataBlock(only),
        trackCount: 1,
        isCluster: false,
        hasEmergency: false,
      });
      continue;
    }

    // Compute cluster centroid and altitude range.
    let latSum = 0;
    let lonSum = 0;
    let minAlt = Number.POSITIVE_INFINITY;
    let maxAlt = Number.NEGATIVE_INFINITY;
    let staleCount = 0;
    let simCount = 0;
    let liveCount = 0;

    for (const t of group) {
      latSum += t.latitude;
      lonSum += t.longitude;
      const alt = t.pressureAltitudeFeet ?? t.geometricAltitudeFeet;
      if (alt !== null) {
        if (alt < minAlt) minAlt = alt;
        if (alt > maxAlt) maxAlt = alt;
      }
      if (isTrackStale(t)) staleCount++;
      if (t.provenance === 'SIMULATED') simCount++;
      if (t.provenance === 'LIVE') liveCount++;
    }

    const avgLat = latSum / group.length;
    const avgLon = lonSum / group.length;
    const repAlt = Number.isFinite(maxAlt) ? maxAlt : 0;
    const position = trackToCartesian3({
      latitude: avgLat,
      longitude: avgLon,
      pressureAltitudeFeet: repAlt,
      geometricAltitudeFeet: null,
    });

    const provSummary =
      simCount > 0 && liveCount > 0 ? 'SIM+LIVE' : simCount > 0 ? 'SIM' : 'LIVE';
    const altRange =
      Number.isFinite(minAlt) && Number.isFinite(maxAlt)
        ? `${formatAltitudeFeet(minAlt)}–${formatAltitudeFeet(maxAlt)}`
        : 'ALT —';
    const staleTag = staleCount > 0 ? ` · [!] ${staleCount} STALE` : '';

    labels.push({
      id: `cluster-${key}`,
      position,
      text: `${group.length} tracks [${provSummary}]${staleTag}\n${altRange}`,
      trackCount: group.length,
      isCluster: true,
      hasEmergency: false,
    });
  }

  return labels;
}

/** Generates deterministic synthetic Danish tracks for scripted 500-track performance runs. */
export function generateSyntheticDanishTracks(count: number): TrackView[] {
  const tracks: TrackView[] = [];
  for (let i = 0; i < count; i++) {
    const lat = 54.6 + ((i * 37) % 310) * 0.01;
    const lon = 7.9 + ((i * 53) % 720) * 0.01;
    const emergency = i === 0;
    tracks.push({
      systemTrackNumber: i + 1,
      icao24: `45${(i + 1).toString(16).toUpperCase().padStart(4, '0')}`,
      callsign: `SIM${String(i + 1).padStart(4, '0')}`,
      squawk: emergency ? '7700' : '4311',
      emergencySquawk: emergency,
      aircraftClass: 'HELICOPTER',
      classificationConfidence: 'HIGH',
      sourceId: i % 2 === 0 ? 'helitrack-simulator' : 'opensky-live',
      provenance: i % 2 === 0 ? 'SIMULATED' : 'LIVE',
      latitude: lat,
      longitude: lon,
      pressureAltitudeFeet: 500 + (i % 25) * 100,
      geometricAltitudeFeet: 620 + (i % 25) * 100,
      groundSpeedKnots: 80 + (i % 70),
      trueTrackDegrees: (i * 17) % 360,
      onGround: false,
      timeOfApplicability: '2026-12-30T10:00:00Z',
      timeOfReceipt: '2026-12-30T10:00:01Z',
      dataAgeSeconds: i % 15 === 0 ? 90 : 4,
      freshness: i % 15 === 0 ? 'STALE' : 'FRESH',
      label: 'OPEN',
      fused: null,
      identity: {
        identity: (['NEUTRAL', 'FRIEND', 'UNKNOWN', 'SUSPECT'] as const)[i % 4]!,
        setBy: 'RULE',
        reason: 'Synthetic',
        operatorId: null,
        since: '2026-12-30T09:59:00Z',
      },
    });
  }
  return tracks;
}
