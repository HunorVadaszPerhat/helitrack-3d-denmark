import type { SearchAreaView, SearchCircleView } from '../../api/generated/model';
import { describeFlownOn, OBJECT_TEXT } from '../offshore/searchAreaModel';
import { withLabel } from '../../shared/releaseLabel';

/**
 * Points of the circle as longitude, latitude, longitude, ... One minute of latitude is a nautical
 * mile. Over a few miles that is right to less than 1 %.
 */
export function circlePoints({
  latitude,
  longitude,
  radiusNm,
}: Pick<SearchCircleView, 'latitude' | 'longitude' | 'radiusNm'>): number[] {
  const points: number[] = [];
  for (let bearing = 0; bearing <= 360; bearing += 5) {
    const angle = (bearing * Math.PI) / 180;
    points.push(
      longitude +
        ((radiusNm / 60) * Math.sin(angle)) / Math.cos((latitude * Math.PI) / 180),
      latitude + (radiusNm / 60) * Math.cos(angle)
    );
  }
  return points;
}

/** One line for the list above the globe. */
export function describeSearchArea(area: SearchAreaView): string {
  const [now] = area.circles;
  const last = area.circles.at(-1);
  const size =
    now && last
      ? `radius ${now.radiusNm.toFixed(1)} NM now, ${last.radiusNm.toFixed(1)} NM in ${last.minutesAhead} min`
      : 'no area, the wind is unknown';
  const flownOn = describeFlownOn(area);
  return (
    `SEARCH AREA ${withLabel(area.callsign, area.label)} [${area.provenance}] · ${area.peopleOnBoard} on board · ` +
    `${OBJECT_TEXT[area.object]} · ${size}${flownOn ? `. ${flownOn}` : ''}`
  );
}
