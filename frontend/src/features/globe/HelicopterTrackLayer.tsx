import { Color, Math as CesiumMath } from 'cesium';
import { BillboardGraphics, Entity, LabelGraphics, ModelGraphics } from 'resium';
import type { TrackView } from '../../api/generated/model';
import { trackKey } from '../traffic/trackSorting';
import {
  computeTrackOrientation,
  formatTrackDataBlock,
  HELICOPTER_MODEL_URL,
  HELICOPTER_SYMBOL_DATA_URI,
  LABEL_BACKGROUND_COLOR,
  LABEL_HORIZONTAL_ORIGIN,
  LABEL_PIXEL_OFFSET,
  LABEL_VERTICAL_ORIGIN,
  MODEL_DISTANCE_CONDITION,
  SYMBOL_DISTANCE_CONDITION,
  trackToCartesian3,
} from './helicopterGlobe';
import { PrimitiveTrackLayer } from './PrimitiveTrackLayer';
import { selectRenderMode } from './renderPerformance';

interface HelicopterTrackLayerProps {
  tracks: readonly TrackView[];
}

/**
 * Draws active tracks on the Cesium 3D globe:
 * - Below 100 tracks: Resium Entities with close-up glTF model (0–15 km), distant symbol, and
 *   individual data blocks (Sub-Task 1.6.3).
 * - At or above 100 tracks: imperative BillboardCollection + clustered LabelCollection primitives
 *   for 50+ FPS performance (Sub-Task 1.6.5, HT-GEO-03).
 */
export function HelicopterTrackLayer({ tracks }: HelicopterTrackLayerProps) {
  if (selectRenderMode(tracks.length) === 'primitive-collection') {
    return <PrimitiveTrackLayer tracks={tracks} />;
  }

  return (
    <>
      {tracks.map((track) => {
        const position = trackToCartesian3(track);
        const orientation = computeTrackOrientation(position, track.trueTrackDegrees);
        const rotationRad = -CesiumMath.toRadians(track.trueTrackDegrees ?? 0);

        return (
          <Entity
            key={trackKey(track)}
            name={track.callsign ?? track.icao24}
            position={position}
            orientation={orientation}
          >
            <ModelGraphics
              uri={HELICOPTER_MODEL_URL}
              minimumPixelSize={48}
              maximumScale={200}
              distanceDisplayCondition={MODEL_DISTANCE_CONDITION}
            />
            <BillboardGraphics
              image={HELICOPTER_SYMBOL_DATA_URI}
              width={26}
              height={26}
              rotation={rotationRad}
              distanceDisplayCondition={SYMBOL_DISTANCE_CONDITION}
            />
            <LabelGraphics
              text={formatTrackDataBlock(track)}
              font="12px ui-monospace, SFMono-Regular, Menlo, Consolas, monospace"
              fillColor={Color.WHITE}
              showBackground={true}
              backgroundColor={LABEL_BACKGROUND_COLOR}
              horizontalOrigin={LABEL_HORIZONTAL_ORIGIN}
              verticalOrigin={LABEL_VERTICAL_ORIGIN}
              pixelOffset={LABEL_PIXEL_OFFSET}
            />
          </Entity>
        );
      })}
    </>
  );
}
