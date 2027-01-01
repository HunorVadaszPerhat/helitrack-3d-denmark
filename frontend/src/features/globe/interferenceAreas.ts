import type { InterferenceArea } from '../../api/generated/model';
import { formatUtcIso } from '../../shared/aviationFormat';

/**
 * One line for the list above the globe. Says "suspected": neither kind can be proven. Holds nothing
 * that changes with every poll, or a screen reader would read it out again and again.
 */
export function describeInterference(area: InterferenceArea): string {
  const signs = [
    area.integrityDrops > 0 && `${area.integrityDrops} aircraft lost position integrity`,
    area.positionJumps > 0 && `${area.positionJumps} aircraft jumped`,
  ].filter(Boolean);
  return (
    `SUSPECTED ${area.suspicion} [${area.provenance}] · ` +
    `${area.south.toFixed(2)}–${area.north.toFixed(2)}° N, ` +
    `${area.west.toFixed(2)}–${area.east.toFixed(2)}° E · ` +
    `${signs.join(', ')} · since ${formatUtcIso(area.since)}`
  );
}

export function interferenceKey(area: InterferenceArea): string {
  return `${area.provenance}-${area.south}-${area.west}`;
}
