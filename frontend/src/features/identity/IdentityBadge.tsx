import { lazy, Suspense } from 'react';
import type { SymbolTrack } from './trackSymbol';

const TrackSymbolImage = lazy(() => import('./TrackSymbolImage'));

/** Map symbol plus the identity in words (Sub-Task 3.3.3, HT-HMI-02). */
export function IdentityBadge({ track }: { track: SymbolTrack }) {
  return (
    <span className="ht-identity">
      <span className="ht-identity-symbol">
        <Suspense fallback={null}>
          <TrackSymbolImage track={track} />
        </Suspense>
      </span>
      {track.identity.identity}
    </span>
  );
}
