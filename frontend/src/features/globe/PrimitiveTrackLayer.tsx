import {
  BillboardCollection,
  Cartesian2,
  Color,
  LabelCollection,
} from 'cesium';
import { useEffect, useRef } from 'react';
import { useCesium } from 'resium';
import type { TrackView } from '../../api/generated/model';
import { trackSymbol } from '../identity/trackSymbol';
import {
  LABEL_BACKGROUND_COLOR,
  LABEL_HORIZONTAL_ORIGIN,
  LABEL_PIXEL_OFFSET,
  LABEL_VERTICAL_ORIGIN,
  SYMBOL_ALWAYS_IN_FRONT_METRES,
  trackToCartesian3,
} from './helicopterGlobe';
import { clusterTrackLabels } from './renderPerformance';

interface PrimitiveTrackLayerProps {
  tracks: readonly TrackView[];
  pixelRatio: number;
}

/**
 * High-density imperative Cesium primitive layer using a single {@link BillboardCollection} and
 * spatially clustered {@link LabelCollection} for >= 100 tracks (Sub-Task 1.6.5, HT-GEO-03).
 *
 * Bypasses React per-entity reconciliation and Cesium EntityCollection observers so 500+ tracks
 * update well within the 20 ms (50 FPS) frame budget under {@code requestRenderMode}.
 */
export function PrimitiveTrackLayer({ tracks, pixelRatio }: PrimitiveTrackLayerProps) {
  const { scene } = useCesium();
  const billboardsRef = useRef<BillboardCollection | null>(null);
  const labelsRef = useRef<LabelCollection | null>(null);

  // Mount collections once on the Cesium scene and clean them up on unmount.
  useEffect(() => {
    if (!scene || scene.isDestroyed()) return;
    const billboards = new BillboardCollection({ scene });
    const labels = new LabelCollection({ scene });
    scene.primitives.add(billboards);
    scene.primitives.add(labels);
    billboardsRef.current = billboards;
    labelsRef.current = labels;

    return () => {
      if (!scene.isDestroyed()) {
        scene.primitives.remove(billboards);
        scene.primitives.remove(labels);
      }
      billboardsRef.current = null;
      labelsRef.current = null;
    };
  }, [scene]);

  // Synchronize all billboards and clustered labels whenever tracks change, then request one render.
  useEffect(() => {
    const billboards = billboardsRef.current;
    const labels = labelsRef.current;
    if (!scene || scene.isDestroyed() || !billboards || !labels) return;

    billboards.removeAll();
    for (const track of tracks) {
      const symbol = trackSymbol(track, pixelRatio);
      billboards.add({
        position: trackToCartesian3(track),
        image: symbol.image,
        width: symbol.width,
        height: symbol.height,
        pixelOffset: new Cartesian2(symbol.offsetX, symbol.offsetY),
        disableDepthTestDistance: SYMBOL_ALWAYS_IN_FRONT_METRES,
      });
    }

    labels.removeAll();
    const clustered = clusterTrackLabels(tracks);
    for (const item of clustered) {
      labels.add({
        position: item.position,
        text: item.text,
        font: '12px ui-monospace, SFMono-Regular, Menlo, Consolas, monospace',
        fillColor: item.hasEmergency ? Color.fromCssColorString('#ff6b6b') : Color.WHITE,
        showBackground: true,
        backgroundColor: LABEL_BACKGROUND_COLOR,
        horizontalOrigin: LABEL_HORIZONTAL_ORIGIN,
        verticalOrigin: LABEL_VERTICAL_ORIGIN,
        pixelOffset: LABEL_PIXEL_OFFSET,
      });
    }

    scene.requestRender();
  }, [scene, tracks, pixelRatio]);

  return null;
}
