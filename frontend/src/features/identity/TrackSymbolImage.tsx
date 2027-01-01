import { trackSymbol, type SymbolTrack } from './trackSymbol';

/** The symbol without direction, for lists. Default export, because it is loaded lazily. */
export default function TrackSymbolImage({ track }: { track: SymbolTrack }) {
  const symbol = trackSymbol({ ...track, trueTrackDegrees: null });
  // Decorative: the identity is always written next to it.
  return <img src={symbol.image} width={symbol.width} height={symbol.height} alt="" />;
}
