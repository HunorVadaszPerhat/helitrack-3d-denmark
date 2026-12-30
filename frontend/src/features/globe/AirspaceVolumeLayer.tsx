import {
  Color,
  HeightReference,
  HorizontalOrigin,
  LabelStyle,
  PolygonHierarchy,
  PolylineDashMaterialProperty,
  VerticalOrigin,
} from 'cesium';
import { useMemo } from 'react';
import { Entity, LabelGraphics, PolygonGraphics, PolylineGraphics } from 'resium';
import {
  buildAirspaceExtrusion,
  type AirspaceVolume3dDto,
} from './airspaceVolumeGeometry';
import { HeightReferenceService } from './heightReferenceService';

interface AirspaceVolumeLayerProps {
  volumes: AirspaceVolume3dDto[];
}

/**
 * Renders 3D extruded Danish airspace volumes on the CesiumJS globe (Sub-Task 2.5.5).
 *
 * Active volumes render as translucent filled extrusions with solid perimeters and "[ACTIVE]"
 * labels; inactive volumes render unfilled (wireframe-only) with dashed perimeters and "[INACTIVE]"
 * labels so operators can distinguish activity without relying on colour.
 */
export function AirspaceVolumeLayer({ volumes }: AirspaceVolumeLayerProps) {
  const heightReference = useMemo(() => new HeightReferenceService(), []);

  const descriptors = useMemo(
    () => volumes.map((v) => buildAirspaceExtrusion(v, heightReference)),
    [volumes, heightReference]
  );

  return (
    <>
      {descriptors.map((desc) => (
        <Entity
          key={desc.designator}
          id={`airspace-${desc.designator}`}
          name={desc.designator}
          position={desc.labelPosition}
        >
          <PolygonGraphics
            hierarchy={new PolygonHierarchy(desc.positions)}
            height={desc.lowerHeightMetres}
            extrudedHeight={desc.upperHeightMetres}
            fill={desc.fill}
            material={desc.fillColor}
            outline={true}
            outlineColor={desc.outlineColor}
            outlineWidth={desc.outlineWidth}
          />
          <PolylineGraphics
            positions={desc.rimPositions}
            width={desc.outlineWidth}
            material={
              desc.outlineStyle === 'dashed'
                ? new PolylineDashMaterialProperty({
                    color: desc.outlineColor,
                    dashLength: 16,
                  })
                : desc.outlineColor
            }
          />
          <LabelGraphics
            text={desc.labelText}
            font="600 11px ui-monospace, SFMono-Regular, Menlo, monospace"
            style={LabelStyle.FILL_AND_OUTLINE}
            fillColor={Color.WHITE}
            outlineColor={Color.BLACK}
            outlineWidth={3}
            showBackground={true}
            backgroundColor={Color.fromCssColorString('#0f172a').withAlpha(0.78)}
            horizontalOrigin={HorizontalOrigin.CENTER}
            verticalOrigin={VerticalOrigin.BOTTOM}
            heightReference={HeightReference.NONE}
          />
        </Entity>
      ))}
    </>
  );
}
