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

interface HelicopterTrackLayerProps {
  tracks: readonly TrackView[];
}

/**
 * Draws active tracks on the Cesium 3D globe with automatic distance-based LOD:
 * - Close-up (0–15 km): local glTF 2.0 helicopter model oriented nose along true track
 * - At distance (> 15 km): crisp directional SVG rotorcraft symbol
 * - Always paired with a callsign / altitude / speed / source / age data block (Sub-Task 1.6.3).
 */
export function HelicopterTrackLayer({ tracks }: HelicopterTrackLayerProps) {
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
