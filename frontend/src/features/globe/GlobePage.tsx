import { Ion, type ImageryProvider } from 'cesium';
import 'cesium/Build/Cesium/Widgets/widgets.css';
import { useEffect, useMemo, useState } from 'react';
import { ImageryLayer, Viewer } from 'resium';
import { createImageryProvider, resolveImageryConfig } from './imageryConfig';

// Explicitly clear any default Ion access token so Cesium never contacts Cesium Ion cloud APIs
// (Sub-Task 1.6.1: no access token in code, no third-party calls except configured imagery).
Ion.defaultAccessToken = '';

/**
 * Lazy-loaded 3D globe of Danish and North Sea airspace powered by CesiumJS 1.148.1 + Resium
 * 1.29.0 (Sub-Task 1.6.1).
 *
 * All Cesium static assets (Workers, ThirdParty, Assets, Widgets) are served locally from
 * {@code /cesium/}, and imagery defaults to local offline tiles replaceable by a local tile folder.
 */
export default function GlobePage() {
  const imageryConfig = useMemo(() => resolveImageryConfig(import.meta.env), []);
  const [imageryProvider, setImageryProvider] = useState<ImageryProvider | null>(null);
  const [imageryError, setImageryError] = useState<string | null>(null);

  useEffect(() => {
    let active = true;
    createImageryProvider(imageryConfig)
      .then((provider) => {
        if (!active) return;
        setImageryProvider(provider);
        setImageryError(null);
      })
      .catch((err: unknown) => {
        if (!active) return;
        setImageryError(err instanceof Error ? err.message : 'Unable to initialize globe imagery');
      });

    return () => {
      active = false;
    };
  }, [imageryConfig]);

  return (
    <section className="ht-panel">
      <div className="ht-toolbar">
        <div>
          <h1>3D Globe — Danish &amp; North Sea Airspace</h1>
          <p className="ht-muted">
            CesiumJS assets served locally from <code>/cesium/</code> · Zero Ion access token
          </p>
        </div>
        <span
          className={
            imageryConfig.offline ? 'ht-status ht-status-fresh' : 'ht-status ht-status-stale'
          }
        >
          <span aria-hidden="true">{imageryConfig.offline ? '◆ ' : '● '}</span>
          {imageryConfig.label}
        </span>
      </div>

      {imageryError && (
        <p role="alert" className="ht-error-panel ht-error-detail">
          <span aria-hidden="true">[!] </span>
          {imageryError}
        </p>
      )}

      <div className="ht-globe-frame" aria-label="3D Danish airspace globe">
        <Viewer
          full={false}
          className="ht-globe-canvas"
          baseLayer={false}
          baseLayerPicker={false}
          geocoder={false}
          homeButton={false}
          sceneModePicker={false}
          navigationHelpButton={false}
          timeline={false}
          animation={false}
          fullscreenButton={false}
          infoBox={false}
          selectionIndicator={false}
          requestRenderMode={true}
        >
          {imageryProvider && <ImageryLayer imageryProvider={imageryProvider} />}
        </Viewer>
      </div>
    </section>
  );
}
