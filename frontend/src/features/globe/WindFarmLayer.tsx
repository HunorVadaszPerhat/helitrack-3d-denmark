import {
  Cartesian2,
  Cartesian3,
  Color,
  LabelStyle,
  PerInstanceColorAppearance,
  Primitive,
  VerticalOrigin,
} from 'cesium';
import { useEffect, useMemo } from 'react';
import {
  EllipseGraphics,
  Entity,
  LabelGraphics,
  PointGraphics,
  PolylineGraphics,
  useCesium,
} from 'resium';
import { heightReferenceService } from './heightReferenceService';
import {
  buildInstancedTurbineBatch,
  buildWindFarmOutlines,
  DANISH_OFFSHORE_HELIDECKS,
  type TurbineObstacleGeometryDto,
} from './windFarmLayerModel';

interface WindFarmLayerProps {
  geometries: readonly TurbineObstacleGeometryDto[];
}

/**
 * 3D offshore wind farm, instanced turbine, and North Sea helideck layer (Sub-Task 2.6.5).
 *
 * Renders all offshore wind turbine towers and swept rotor discs as two GPU-instanced Cesium
 * {@link Primitive} draw calls for >= 50 FPS performance, alongside wind farm perimeter outlines
 * and Danish offshore helidecks with 1.5 NM helicopter traffic zones (HTZ).
 */
export function WindFarmLayer({ geometries }: WindFarmLayerProps) {
  const { viewer } = useCesium();

  const outlines = useMemo(
    () => buildWindFarmOutlines(geometries, heightReferenceService),
    [geometries]
  );

  // Mount GPU-instanced turbine towers & rotor discs directly on the Cesium scene primitive stack.
  useEffect(() => {
    if (!viewer || viewer.isDestroyed() || geometries.length === 0) {
      return;
    }

    const batch = buildInstancedTurbineBatch(geometries, heightReferenceService);
    const towerPrimitive = new Primitive({
      geometryInstances: batch.towerInstances,
      appearance: new PerInstanceColorAppearance({ flat: false, translucent: false }),
      asynchronous: false,
    });
    const rotorPrimitive = new Primitive({
      geometryInstances: batch.rotorDiscInstances,
      appearance: new PerInstanceColorAppearance({ flat: true, translucent: true }),
      asynchronous: false,
    });

    viewer.scene.primitives.add(towerPrimitive);
    viewer.scene.primitives.add(rotorPrimitive);
    viewer.scene.requestRender();

    return () => {
      if (!viewer.isDestroyed()) {
        viewer.scene.primitives.remove(towerPrimitive);
        viewer.scene.primitives.remove(rotorPrimitive);
        viewer.scene.requestRender();
      }
    };
  }, [viewer, geometries]);

  return (
    <>
      {outlines.map((farm) => (
        <Entity key={`farm-${farm.windFarmName}`} name={farm.windFarmName} position={farm.labelPosition}>
          <PolylineGraphics
            positions={farm.positions}
            width={2}
            material={Color.DEEPSKYBLUE.withAlpha(0.85)}
          />
          <LabelGraphics
            text={farm.labelText}
            font="11px monospace"
            fillColor={Color.LIGHTCYAN}
            outlineColor={Color.BLACK}
            outlineWidth={2}
            style={LabelStyle.FILL_AND_OUTLINE}
            verticalOrigin={VerticalOrigin.BOTTOM}
            pixelOffset={new Cartesian2(0, -6)}
            showBackground={true}
            backgroundColor={Color.fromBytes(10, 20, 32, 190)}
          />
        </Entity>
      ))}

      {DANISH_OFFSHORE_HELIDECKS.map((deck) => {
        const position = Cartesian3.fromDegrees(
          deck.longitude,
          deck.latitude,
          heightReferenceService.mslFeetToEllipsoidMetres(
            deck.deckElevationMslMetres / 0.3048,
            deck.latitude,
            deck.longitude
          )
        );
        return (
          <Entity key={`helideck-${deck.id}`} name={`Helideck ${deck.name}`} position={position}>
            <PointGraphics
              pixelSize={9}
              color={Color.GOLD}
              outlineColor={Color.BLACK}
              outlineWidth={2}
            />
            <EllipseGraphics
              semiMajorAxis={deck.htzRadiusMetres}
              semiMinorAxis={deck.htzRadiusMetres}
              material={Color.GOLD.withAlpha(0.1)}
              outline={true}
              outlineColor={Color.GOLD.withAlpha(0.75)}
              outlineWidth={1.5}
              height={heightReferenceService.mslFeetToEllipsoidMetres(
                0,
                deck.latitude,
                deck.longitude
              )}
            />
            <LabelGraphics
              text={`H ${deck.name} (${deck.id})\nHTZ 1.5 NM · ${Math.round(deck.deckElevationMslMetres)} m MSL`}
              font="11px monospace"
              fillColor={Color.GOLD}
              outlineColor={Color.BLACK}
              outlineWidth={2}
              style={LabelStyle.FILL_AND_OUTLINE}
              verticalOrigin={VerticalOrigin.BOTTOM}
              pixelOffset={new Cartesian2(0, -10)}
              showBackground={true}
              backgroundColor={Color.fromBytes(24, 18, 6, 190)}
            />
          </Entity>
        );
      })}
    </>
  );
}
