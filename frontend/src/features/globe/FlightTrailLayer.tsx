import {
  PerInstanceColorAppearance,
  PolylineColorAppearance,
  Primitive,
} from 'cesium';
import { useEffect, useRef } from 'react';
import { useCesium } from 'resium';
import {
  buildSelectedCurtainInstances,
  TrailGeometryCache,
  type AircraftTrailData,
} from './flightTrailGeometry';

interface FlightTrailLayerProps {
  trails: readonly AircraftTrailData[];
  selectedIcao24: string | null;
}

/**
 * Imperative CesiumJS Primitive layer rendering altitude-coloured, age-faded 3D flight trails
 * (batched into a single WebGL draw call with incremental geometry caching for >= 50 FPS with 50+
 * trails) plus a translucent vertical curtain beneath the selected helicopter (Sub-Task 2.2.5).
 */
export function FlightTrailLayer({ trails, selectedIcao24 }: FlightTrailLayerProps) {
  const { viewer } = useCesium();
  const trailsPrimitiveRef = useRef<Primitive | null>(null);
  const curtainPrimitiveRef = useRef<Primitive | null>(null);
  const cacheRef = useRef<TrailGeometryCache>(new TrailGeometryCache());

  useEffect(() => {
    if (!viewer || viewer.isDestroyed()) {
      return;
    }

    const scenePrimitives = viewer.scene.primitives;

    const removeOld = () => {
      if (trailsPrimitiveRef.current) {
        scenePrimitives.remove(trailsPrimitiveRef.current);
        trailsPrimitiveRef.current = null;
      }
      if (curtainPrimitiveRef.current) {
        scenePrimitives.remove(curtainPrimitiveRef.current);
        curtainPrimitiveRef.current = null;
      }
    };

    removeOld();

    const nowMs = Date.now();
    const trailInstances = cacheRef.current.sync(trails, nowMs, selectedIcao24);
    if (trailInstances.length > 0) {
      const primitive = new Primitive({
        geometryInstances: trailInstances,
        appearance: new PolylineColorAppearance({ translucent: true }),
        asynchronous: false,
      });
      scenePrimitives.add(primitive);
      trailsPrimitiveRef.current = primitive;
    }

    const selectedTrail =
      selectedIcao24 !== null
        ? trails.find((t) => t.icao24 === selectedIcao24) ?? null
        : null;
    const curtainInstances = buildSelectedCurtainInstances(selectedTrail);
    if (curtainInstances.length > 0) {
      const curtain = new Primitive({
        geometryInstances: curtainInstances,
        appearance: new PerInstanceColorAppearance({
          flat: true,
          translucent: true,
        }),
        asynchronous: false,
      });
      scenePrimitives.add(curtain);
      curtainPrimitiveRef.current = curtain;
    }

    viewer.scene.requestRender();

    return () => {
      if (!viewer.isDestroyed()) {
        removeOld();
      }
    };
  }, [viewer, trails, selectedIcao24]);

  return null;
}
