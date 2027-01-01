import {
  Cartesian3,
  ClassificationType,
  Color,
  LabelStyle,
  Rectangle,
  StripeMaterialProperty,
  VerticalOrigin,
} from 'cesium';
import { Entity, LabelGraphics, RectangleGraphics } from 'resium';
import type { InterferenceArea } from '../../api/generated/model';
import { interferenceKey } from './interferenceAreas';

interface InterferenceLayerProps {
  areas: InterferenceArea[];
}

const STRIPES = new StripeMaterialProperty({
  evenColor: Color.fromCssColorString('#f59e0b').withAlpha(0.45),
  oddColor: Color.TRANSPARENT,
  repeat: 12,
});

/**
 * Marks areas of suspected satellite navigation interference on the globe (Sub-Task 3.3.4).
 * Stripes and words carry the meaning, not the colour (HT-HMI-02).
 */
export function InterferenceLayer({ areas }: InterferenceLayerProps) {
  return (
    <>
      {areas.map((area) => (
        <Entity
          key={interferenceKey(area)}
          // At the far edge when looking north, so that aircraft and their labels are in front.
          position={Cartesian3.fromDegrees((area.west + area.east) / 2, area.north)}
        >
          <RectangleGraphics
            coordinates={Rectangle.fromDegrees(area.west, area.south, area.east, area.north)}
            material={STRIPES}
            classificationType={ClassificationType.TERRAIN}
          />
          <LabelGraphics
            text={`SUSPECTED ${area.suspicion}\n[${area.provenance}]`}
            font="700 12px ui-monospace, SFMono-Regular, Menlo, monospace"
            style={LabelStyle.FILL_AND_OUTLINE}
            fillColor={Color.WHITE}
            outlineColor={Color.BLACK}
            outlineWidth={3}
            showBackground={true}
            backgroundColor={Color.fromCssColorString('#78350f').withAlpha(0.85)}
            verticalOrigin={VerticalOrigin.TOP}
          />
        </Entity>
      ))}
    </>
  );
}
