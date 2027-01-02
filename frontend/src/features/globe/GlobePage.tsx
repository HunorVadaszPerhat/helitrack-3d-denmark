import {
  Cartesian3,
  Ion,
  type ImageryProvider,
  type TerrainProvider,
  type Viewer as CesiumViewer,
} from 'cesium';
import 'cesium/Build/Cesium/Widgets/widgets.css';
import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { ImageryLayer, Viewer, type CesiumComponentRef } from 'resium';
import { fetchFromApi } from '../../auth/signIn';
import { interference, listTracks, offshoreSearchAreas } from '../../api/generated/helitrack';
import type { InterferenceArea, SearchAreaView, TrackView } from '../../api/generated/model';
import {
  formatAltitudeFeet,
  formatDataAge,
  formatWgs84Position,
} from '../../shared/aviationFormat';
import { onePerAircraft } from '../traffic/fusedTracks';
import { trackKey } from '../traffic/trackSorting';
import { CameraPresetBar } from './CameraPresetBar';
import {
  buildFlyToOptions,
  createTerrainProvider,
  findPresetById,
  resolveTerrainConfig,
  type CameraPreset,
  type DanishPresetId,
} from './danishPresets';
import { AirspaceVolumeLayer } from './AirspaceVolumeLayer';
import type { AirspaceVolume3dDto } from './airspaceVolumeGeometry';
import { ExternalContactLayer } from './ExternalContactLayer';
import { FlightTrailLayer } from './FlightTrailLayer';
import type { AircraftTrailData } from './flightTrailGeometry';
import { HelicopterTrackLayer } from './HelicopterTrackLayer';
import { describeInterference, interferenceKey } from './interferenceAreas';
import { InterferenceLayer } from './InterferenceLayer';
import { SearchAreaLayer } from './SearchAreaLayer';
import { describeSearchArea } from './searchCircles';
import { WindFarmLayer } from './WindFarmLayer';
import {
  formatObstacleAttribution,
  type TurbineGeometryResponseDto,
} from './windFarmLayerModel';
import { createImageryProvider, resolveImageryConfig } from './imageryConfig';
import { selectRenderMode } from './renderPerformance';
import { FrozenPictureOverlay } from '../live/FrozenPictureOverlay';
import type { FeedConnectivityState } from '../live/frozenPictureWatchdog';
import type { RegionalWeatherResponse } from '../weather/RegionalWeatherPanel';
import { useCurrentStatus } from '../alerting/useCurrentStatus';
import { useTacticalExchange } from '../tactical/useTacticalExchange';
import { WeatherLayerOverlay } from '../weather/WeatherLayerOverlay';
import { LinkedAttitudeInspector } from '../attitude/LinkedAttitudeInspector';
import {
  buildLinkedInspectorState,
  type TrackMotionSample,
} from '../attitude/linkedViewSync';
import { withLabel } from '../../shared/releaseLabel';

// Explicitly clear any default Ion access token so Cesium never contacts Cesium Ion cloud APIs
// (Sub-Task 1.6.1: no access token in code, no third-party calls except configured imagery).
Ion.defaultAccessToken = '';

/**
 * Lazy-loaded 3D globe of Danish and North Sea airspace powered by CesiumJS 1.148.1 + Resium
 * 1.29.0 (Sub-Tasks 1.6.1, 1.6.2 & 1.6.3).
 *
 * Includes offline-first imagery and terrain, keyboard-reachable camera presets for Roskilde,
 * Kastrup, Esbjerg, Tyra East, and Denmark, distance-switched 3D helicopter tracks with
 * callsign/altitude/speed/source/age data blocks, regional DMI weather layer (2.4.5), and
 * extruded 3D Danish airspace volumes (2.5.5).
 */
export default function GlobePage() {
  const imageryConfig = useMemo(() => resolveImageryConfig(import.meta.env), []);
  const terrainConfig = useMemo(() => resolveTerrainConfig(import.meta.env), []);

  const viewerRef = useRef<CesiumComponentRef<CesiumViewer> | null>(null);
  const prevMotionSamplesRef = useRef<Map<string, TrackMotionSample>>(new Map());
  const [imageryProvider, setImageryProvider] = useState<ImageryProvider | null>(null);
  const [terrainProvider, setTerrainProvider] = useState<TerrainProvider | undefined>(undefined);
  const [tracks, setTracks] = useState<TrackView[]>([]);
  const [trails, setTrails] = useState<AircraftTrailData[]>([]);
  const [selectedIcao24, setSelectedIcao24] = useState<string | null>(null);
  const [sceneError, setSceneError] = useState<string | null>(null);
  const [activePresetId, setActivePresetId] = useState<DanishPresetId>('denmark');
  const [startedAtMs] = useState<number>(() => Date.now());
  const [lastUpdateMs, setLastUpdateMs] = useState<number | null>(null);
  const [nowMs, setNowMs] = useState<number>(() => Date.now());
  const [feedState, setFeedState] = useState<FeedConnectivityState>('HEALTHY');
  const [showWeatherLayer, setShowWeatherLayer] = useState<boolean>(true);
  const [showAirspaceLayer, setShowAirspaceLayer] = useState<boolean>(true);
  const [showWindFarmLayer, setShowWindFarmLayer] = useState<boolean>(true);
  const [weatherRegionId, setWeatherRegionId] = useState<string>('denmark');
  const [weather, setWeather] = useState<RegionalWeatherResponse | null>(null);
  const [airspaceVolumes, setAirspaceVolumes] = useState<AirspaceVolume3dDto[]>([]);
  const [obstacleData, setObstacleData] = useState<TurbineGeometryResponseDto | null>(null);

  // Null while the monitor cannot be reached: "unknown" must not look like "nothing found".
  const [interferenceAreas, setInterferenceAreas] = useState<InterferenceArea[] | null>([]);

  const tactical = useTacticalExchange();
  const search = useCurrentStatus(offshoreSearchAreas);
  const searchAreas = search?.status?.areas ?? [];
  useEffect(() => {
    viewerRef.current?.cesiumElement?.scene.requestRender();
  }, [tactical, search]);

  const activePreset = useMemo(() => findPresetById(activePresetId), [activePresetId]);

  const linkedInspectorState = useMemo(() => {
    if (!selectedIcao24) return null;
    const selected = tracks.find((t) => t.icao24 === selectedIcao24);
    if (!selected) return null;
    const sharedClockMs = lastUpdateMs ?? nowMs;
    const prevSample = prevMotionSamplesRef.current.get(selected.icao24) ?? null;
    return buildLinkedInspectorState(selected, prevSample, sharedClockMs);
  }, [selectedIcao24, tracks, lastUpdateMs, nowMs]);

  useEffect(() => {
    let active = true;
    Promise.all([createImageryProvider(imageryConfig), createTerrainProvider(terrainConfig)])
      .then(([imagery, terrain]) => {
        if (!active) return;
        setImageryProvider(imagery);
        setTerrainProvider(terrain);
        setSceneError(null);
      })
      .catch((err: unknown) => {
        if (!active) return;
        setSceneError(err instanceof Error ? err.message : 'Unable to initialize 3D scene');
      });

    return () => {
      active = false;
    };
  }, [imageryConfig, terrainConfig]);

  useEffect(() => {
    let active = true;
    const poll = () => {
      listTracks()
        .then((res) => {
          if (!active) return;
          if (res.status === 200) {
            const tickMs = Date.now();
            setTracks((prevTracks) => {
              const map = prevMotionSamplesRef.current;
              for (const t of prevTracks) {
                map.set(t.icao24, {
                  trueTrackDegrees: t.trueTrackDegrees,
                  altitudeFeet: t.pressureAltitudeFeet ?? t.geometricAltitudeFeet,
                  timestampMs: lastUpdateMs ?? tickMs,
                });
              }
              return onePerAircraft(res.data.tracks);
            });
            setLastUpdateMs(tickMs);
            setFeedState('HEALTHY');
            viewerRef.current?.cesiumElement?.scene.requestRender();
          } else {
            setFeedState('DEGRADED');
          }
        })
        .catch(() => {
          if (!active) return;
          setFeedState('OFFLINE');
        });
    };
    poll();
    const timer = window.setInterval(poll, 2000);
    const watchdogTimer = window.setInterval(() => {
      if (active) {
        setNowMs(Date.now());
      }
    }, 1000);
    return () => {
      active = false;
      window.clearInterval(timer);
      window.clearInterval(watchdogTimer);
    };
  }, []);

  // Areas of suspected satellite navigation interference (Sub-Task 3.3.4).
  useEffect(() => {
    let active = true;
    const show = (areas: InterferenceArea[] | null) => {
      if (!active) return;
      setInterferenceAreas(areas);
      viewerRef.current?.cesiumElement?.scene.requestRender();
    };
    const poll = () => {
      interference()
        .then((res) => show(res.status === 200 && res.data.evaluatedAt ? res.data.areas : null))
        .catch(() => show(null));
    };
    poll();
    const timer = window.setInterval(poll, 5000);
    return () => {
      active = false;
      window.clearInterval(timer);
    };
  }, []);

  // Fetch simplified 3D trails for up to 50 active tracks (Sub-Task 2.2.5).
  useEffect(() => {
    if (tracks.length === 0) {
      setTrails([]);
      return;
    }
    let active = true;
    const targetIcaos = Array.from(new Set(tracks.map((t) => t.icao24))).slice(0, 50);

    Promise.all(
      targetIcaos.map(async (icao24): Promise<AircraftTrailData | null> => {
        try {
          const res = await fetchFromApi(`/api/v1/tracks/${encodeURIComponent(icao24)}/trail?format=json`);
          if (!res.ok) return null;
          const body = (await res.json()) as AircraftTrailData;
          return body.segments && body.segments.length > 0 ? body : null;
        } catch {
          return null;
        }
      })
    ).then((loaded) => {
      if (!active) return;
      setTrails(loaded.filter((item): item is AircraftTrailData => item !== null));
      viewerRef.current?.cesiumElement?.scene.requestRender();
    });

    return () => {
      active = false;
    };
  }, [tracks]);

  // Fetch regional DMI weather for the 3D globe weather layer (Sub-Task 2.4.5).
  useEffect(() => {
    let active = true;
    fetchFromApi('/api/v1/weather/regions')
      .then(async (res) => {
        if (!res.ok) return null;
        return (await res.json()) as RegionalWeatherResponse;
      })
      .then((data) => {
        if (active && data) {
          setWeather(data);
        }
      })
      .catch(() => {
        // Weather overlay gracefully stays in loading state if backend is unreachable.
      });
    return () => {
      active = false;
    };
  }, []);

  // Fetch extruded 3D Danish airspace volumes with live activity status (Sub-Task 2.5.5).
  useEffect(() => {
    let active = true;
    fetchFromApi('/api/v1/airspace/volumes/3d')
      .then(async (res) => {
        if (!res.ok) return null;
        return (await res.json()) as AirspaceVolume3dDto[];
      })
      .then((data) => {
        if (active && Array.isArray(data)) {
          setAirspaceVolumes(data);
          viewerRef.current?.cesiumElement?.scene.requestRender();
        }
      })
      .catch(() => {
        // Airspace layer stays empty gracefully if backend is unreachable.
      });
    return () => {
      active = false;
    };
  }, []);

  // Fetch offshore wind turbine geometry & DEA source/date metadata (Sub-Task 2.6.5, HT-OBS-02).
  useEffect(() => {
    let active = true;
    fetchFromApi('/api/v1/obstacles/turbines/geometry')
      .then(async (res) => {
        if (!res.ok) return null;
        return (await res.json()) as TurbineGeometryResponseDto;
      })
      .then((data) => {
        if (active && data && Array.isArray(data.geometries)) {
          setObstacleData(data);
          viewerRef.current?.cesiumElement?.scene.requestRender();
        }
      })
      .catch(() => {
        // Wind farm layer stays empty gracefully if backend is unreachable.
      });
    return () => {
      active = false;
    };
  }, []);

  const flyToPreset = useCallback((preset: CameraPreset) => {
    setActivePresetId(preset.id);
    if (preset.id === 'roskilde' || preset.id === 'kastrup') {
      setWeatherRegionId('zealand');
    } else if (preset.id === 'esbjerg') {
      setWeatherRegionId('jutland');
    } else if (preset.id === 'tyra') {
      setWeatherRegionId('north-sea');
    } else {
      setWeatherRegionId('denmark');
    }
    const viewer = viewerRef.current?.cesiumElement;
    if (!viewer) {
      return;
    }
    viewer.camera.flyTo(buildFlyToOptions(preset));
    viewer.scene.requestRender();
  }, []);

  const flyToSearchArea = ({ circles, lastPosition }: SearchAreaView) => {
    const viewer = viewerRef.current?.cesiumElement;
    if (!viewer) return;
    // From straight above, so that the circles are round and none of them is cut off.
    const { latitude, longitude } = circles.at(-1) ?? lastPosition;
    viewer.camera.flyTo({
      destination: Cartesian3.fromDegrees(
        longitude,
        latitude,
        Math.max(40_000, (circles.at(-1)?.radiusNm ?? 0) * 1852 * 5)
      ),
      duration: 1,
    });
    viewer.scene.requestRender();
  };

  // Position camera over Denmark immediately once the Viewer mounts.
  useEffect(() => {
    const viewer = viewerRef.current?.cesiumElement;
    if (!viewer) return;
    const initial = buildFlyToOptions(findPresetById('denmark'));
    viewer.camera.setView({
      destination: initial.destination,
      orientation: initial.orientation,
    });
    viewer.scene.requestRender();
  }, [imageryProvider]);

  return (
    <section className="ht-panel">
      <div className="ht-toolbar">
        <div>
          <h1>3D Globe — Danish &amp; North Sea Airspace</h1>
          <p className="ht-muted">
            Camera: <strong>{activePreset.label}</strong> ({activePreset.icaoCode}) ·{' '}
            <code>{formatWgs84Position(activePreset.latitude, activePreset.longitude)}</code> ·
            Tracks: <strong>{tracks.length}</strong> · Trails: <strong>{trails.length}</strong> ·
            Airspace: <strong>{airspaceVolumes.length}</strong> · Press keys <code>0–4</code> to
            switch view
          </p>
        </div>
        <div className="ht-filters">
          <FrozenPictureOverlay
            lastUpdateMs={lastUpdateMs}
            nowMs={nowMs}
            feedState={feedState}
            startedAtMs={startedAtMs}
          />
          <button
            type="button"
            className="ht-status ht-status-fresh"
            aria-pressed={showWeatherLayer}
            onClick={() => setShowWeatherLayer((prev) => !prev)}
          >
            {showWeatherLayer ? '[WEATHER: ON]' : '[WEATHER: OFF]'}
          </button>
          <button
            type="button"
            className="ht-status ht-status-fresh"
            aria-pressed={showAirspaceLayer}
            onClick={() => {
              setShowAirspaceLayer((prev) => !prev);
              viewerRef.current?.cesiumElement?.scene.requestRender();
            }}
          >
            {showAirspaceLayer ? '[AIRSPACE: ON]' : '[AIRSPACE: OFF]'}
          </button>
          <button
            type="button"
            className="ht-status ht-status-fresh"
            aria-pressed={showWindFarmLayer}
            onClick={() => {
              setShowWindFarmLayer((prev) => !prev);
              viewerRef.current?.cesiumElement?.scene.requestRender();
            }}
          >
            {showWindFarmLayer ? '[WIND FARMS: ON]' : '[WIND FARMS: OFF]'}
          </button>
          <span
            className={
              imageryConfig.offline ? 'ht-status ht-status-fresh' : 'ht-status ht-status-stale'
            }
          >
            <span aria-hidden="true">{imageryConfig.offline ? '◆ ' : '● '}</span>
            {imageryConfig.label}
          </span>
          <span className="ht-status ht-status-fresh">
            <span aria-hidden="true">▲ </span>
            {terrainConfig.label}
          </span>
          <span className="ht-status ht-status-fresh">
            <span aria-hidden="true">◎ </span>
            {selectRenderMode(tracks.length) === 'primitive-collection' ? 'PRIMITIVES' : 'ENTITIES'}
          </span>
        </div>
      </div>

      <CameraPresetBar activePresetId={activePresetId} onSelectPreset={flyToPreset} />

      {interferenceAreas === null && (
        <p className="ht-muted">
          <span aria-hidden="true">[?] </span>Interference monitor not available
        </p>
      )}
      {interferenceAreas !== null && interferenceAreas.length > 0 && (
        <div className="ht-interference" role="alert">
          <ul aria-label="Suspected interference">
            {interferenceAreas.map((area) => (
              <li key={interferenceKey(area)}>
                <span aria-hidden="true">[!] </span>
                {describeInterference(area)}
              </li>
            ))}
          </ul>
        </div>
      )}

      {search && !search.current && searchAreas.length > 0 && (
        <p role="alert" className="ht-error-detail">
          [!] The server does not answer. The search areas are the last known ones
        </p>
      )}
      {searchAreas.length > 0 && (
        <div className="ht-interference">
          <ul aria-label="Search areas">
            {searchAreas.map((area) => (
              <li key={area.flightId}>
                {describeSearchArea(area)}{' '}
                <button type="button" className="ht-button" onClick={() => flyToSearchArea(area)}>
                  Show {area.callsign}
                </button>
              </li>
            ))}
          </ul>
        </div>
      )}

      {showWeatherLayer && (
        <WeatherLayerOverlay
          weather={weather}
          selectedRegionId={weatherRegionId}
          onSelectRegion={setWeatherRegionId}
        />
      )}

      {tracks.length > 0 && (
        <ul className="ht-globe-tracks" aria-label="Active tracks on globe">
          {tracks.slice(0, 12).map((track) => {
            const isSelected = selectedIcao24 === track.icao24;
            return (
              <li key={trackKey(track)} className="ht-globe-track-pill">
                <button
                  type="button"
                  aria-pressed={isSelected}
                  onClick={() =>
                    setSelectedIcao24((prev) => (prev === track.icao24 ? null : track.icao24))
                  }
                  style={{
                    background: 'none',
                    border: 'none',
                    color: 'inherit',
                    cursor: 'pointer',
                    padding: 0,
                    font: 'inherit',
                  }}
                >
                  <strong>{withLabel(track.callsign ?? track.icao24, track.label)}</strong>
                  <span className="ht-sub-meta"> [{track.provenance}]</span>
                  <span> · {track.identity.identity}</span>
                  <span> · {formatAltitudeFeet(track.pressureAltitudeFeet)}</span>
                  <span className="ht-sub-meta"> · {formatDataAge(track.dataAgeSeconds)}</span>
                  {isSelected && <span className="ht-sub-meta"> · [CURTAIN]</span>}
                </button>
              </li>
            );
          })}
        </ul>
      )}

      {sceneError && (
        <p role="alert" className="ht-error-panel ht-error-detail">
          <span aria-hidden="true">[!] </span>
          {sceneError}
        </p>
      )}

      {showWindFarmLayer && obstacleData && (
        <p className="ht-muted" data-testid="obstacle-data-attribution">
          {formatObstacleAttribution(
            obstacleData.source,
            obstacleData.registerDate,
            obstacleData.count,
            obstacleData.missingFoundationCount
          )}
        </p>
      )}

      <div className="ht-globe-frame" aria-label="3D Danish airspace globe">
        <Viewer
          ref={viewerRef}
          full={false}
          className="ht-globe-canvas"
          terrainProvider={terrainProvider}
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
          // Draw in device pixels; otherwise everything is blurred at 200% zoom (Sub-Task 3.3.3).
          useBrowserRecommendedResolution={false}
          maximumRenderTimeChange={Number.POSITIVE_INFINITY}
        >
          {imageryProvider && <ImageryLayer imageryProvider={imageryProvider} />}
          {showAirspaceLayer && <AirspaceVolumeLayer volumes={airspaceVolumes} />}
          {showWindFarmLayer && <WindFarmLayer geometries={obstacleData?.geometries ?? []} />}
          <InterferenceLayer areas={interferenceAreas ?? []} />
          <SearchAreaLayer areas={searchAreas} />
          <FlightTrailLayer trails={trails} selectedIcao24={selectedIcao24} />
          <ExternalContactLayer contacts={tactical?.contacts ?? []} />
          <HelicopterTrackLayer tracks={tracks} />
        </Viewer>
      </div>

      {linkedInspectorState && (
        <LinkedAttitudeInspector
          linkedState={linkedInspectorState}
          nowMs={nowMs}
          onClose={() => setSelectedIcao24(null)}
        />
      )}
    </section>
  );
}
