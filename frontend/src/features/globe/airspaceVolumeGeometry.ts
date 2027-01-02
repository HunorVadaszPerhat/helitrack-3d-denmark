import { Cartesian3, Color } from 'cesium';
import type { ReleaseLabel } from '../../api/generated/model';
import { withLabel } from '../../shared/releaseLabel';
import { HeightReferenceService } from './heightReferenceService';

export interface AirspaceVertexDto {
  latitude: number;
  longitude: number;
}

export interface VerticalLimitDto {
  value: number;
  datum: 'SFC' | 'AGL' | 'AMSL' | 'FL' | 'UNL';
}

export interface AirspaceVolume3dDto {
  designator: string;
  name: string;
  type: 'CTR' | 'TMA' | 'RESTRICTED' | 'DANGER' | 'MILITARY' | 'HELICOPTER_ZONE';
  airspaceClass: string;
  vertices: AirspaceVertexDto[];
  lowerLimit: VerticalLimitDto;
  upperLimit: VerticalLimitDto;
  lowerLimitLabel: string;
  upperLimitLabel: string;
  active: boolean;
  activityNotes: string;
  airacCycle: string;
  synthetic: boolean;
  /** Who may see it. Not to be confused with the type RESTRICTED. */
  label: ReleaseLabel;
}

export interface AirspaceExtrusionDescriptor {
  designator: string;
  positions: Cartesian3[];
  rimPositions: Cartesian3[];
  lowerHeightMetres: number;
  upperHeightMetres: number;
  labelPosition: Cartesian3;
  labelText: string;
  /** Active volumes are filled; inactive volumes render wireframe-only (non-colour distinction). */
  fill: boolean;
  fillColor: Color;
  /** Active volumes use solid outlines; inactive volumes use dashed outlines (non-colour distinction). */
  outlineStyle: 'solid' | 'dashed';
  outlineWidth: number;
  outlineColor: Color;
  active: boolean;
}

const DEFAULT_UNL_CEILING_FEET = 25_000;

/**
 * Converts a published airspace vertical limit into WGS-84 ellipsoid metres for CesiumJS 3D
 * extrusion via {@link HeightReferenceService} (Sub-Task 2.5.5).
 */
export function verticalLimitToEllipsoidMetres(
  limit: VerticalLimitDto,
  latitude: number,
  longitude: number,
  heightReference: HeightReferenceService
): number {
  let mslFeet: number;
  switch (limit.datum) {
    case 'SFC':
      mslFeet = 0;
      break;
    case 'AGL':
    case 'AMSL':
      mslFeet = limit.value;
      break;
    case 'FL':
      mslFeet = limit.value * 100;
      break;
    case 'UNL':
      mslFeet = DEFAULT_UNL_CEILING_FEET;
      break;
  }
  return heightReference.mslFeetToEllipsoidMetres(mslFeet, latitude, longitude);
}

/**
 * Builds an extruded 3D CesiumJS descriptor for an airspace volume (Sub-Task 2.5.5).
 *
 * - Preserves exact source WGS-84 coordinates (no simplification or offset).
 * - Differentiates active vs inactive volumes WITHOUT relying on colour alone:
 *   - Active: translucent filled extrusion + solid perimeter + "[ACTIVE]" label.
 *   - Inactive: unfilled wireframe + dashed perimeter + "[INACTIVE]" label.
 */
export function buildAirspaceExtrusion(
  volume: AirspaceVolume3dDto,
  heightReference: HeightReferenceService = new HeightReferenceService()
): AirspaceExtrusionDescriptor {
  const vertices = volume.vertices;
  const ring =
    vertices.length > 1 &&
    vertices[0]?.latitude === vertices[vertices.length - 1]?.latitude &&
    vertices[0]?.longitude === vertices[vertices.length - 1]?.longitude
      ? vertices.slice(0, -1)
      : vertices;

  let sumLat = 0;
  let sumLon = 0;
  const flatDegrees: number[] = [];
  for (const v of ring) {
    sumLat += v.latitude;
    sumLon += v.longitude;
    flatDegrees.push(v.longitude, v.latitude);
  }
  const centroidLat = ring.length > 0 ? sumLat / ring.length : 55.6;
  const centroidLon = ring.length > 0 ? sumLon / ring.length : 12.6;

  const lowerHeightMetres = verticalLimitToEllipsoidMetres(
    volume.lowerLimit,
    centroidLat,
    centroidLon,
    heightReference
  );
  const upperHeightMetres = Math.max(
    lowerHeightMetres + 50,
    verticalLimitToEllipsoidMetres(volume.upperLimit, centroidLat, centroidLon, heightReference)
  );

  // Exact polygon perimeter coordinates (lon, lat) matching source vertices.
  const positions = Cartesian3.fromDegreesArray(flatDegrees);

  // Closed top-rim polyline at upperHeightMetres for solid (active) vs dashed (inactive) border.
  const rimDegreesHeights: number[] = [];
  for (const v of vertices) {
    rimDegreesHeights.push(v.longitude, v.latitude, upperHeightMetres);
  }
  const rimPositions = Cartesian3.fromDegreesArrayHeights(rimDegreesHeights);

  const labelPosition = Cartesian3.fromDegrees(centroidLon, centroidLat, upperHeightMetres + 60);
  const classTag =
    volume.airspaceClass !== 'UNCLASSIFIED'
      ? `${volume.type} · Class ${volume.airspaceClass}`
      : volume.type;
  const activityBadge = volume.active ? '[ACTIVE]' : '[INACTIVE]';
  const labelText = [
    withLabel(`${volume.designator} [${classTag}]`, volume.label),
    `${volume.lowerLimitLabel} – ${volume.upperLimitLabel}`,
    `${activityBadge} ${volume.activityNotes}`,
  ].join('\n');

  const baseColor = colorForAirspaceType(volume.type);

  return {
    designator: volume.designator,
    positions,
    rimPositions,
    lowerHeightMetres,
    upperHeightMetres,
    labelPosition,
    labelText,
    fill: volume.active,
    fillColor: baseColor.withAlpha(volume.active ? 0.22 : 0.0),
    outlineStyle: volume.active ? 'solid' : 'dashed',
    outlineWidth: volume.active ? 2.5 : 1.5,
    outlineColor: baseColor.withAlpha(volume.active ? 0.92 : 0.72),
    active: volume.active,
  };
}

function colorForAirspaceType(type: AirspaceVolume3dDto['type']): Color {
  switch (type) {
    case 'CTR':
      return Color.fromCssColorString('#38bdf8');
    case 'TMA':
      return Color.fromCssColorString('#22d3ee');
    case 'RESTRICTED':
      return Color.fromCssColorString('#f87171');
    case 'DANGER':
      return Color.fromCssColorString('#fbbf24');
    case 'MILITARY':
      return Color.fromCssColorString('#c084fc');
    case 'HELICOPTER_ZONE':
      return Color.fromCssColorString('#34d399');
  }
}
