import { Cartographic, Math as CesiumMath } from 'cesium';
import { describe, expect, it } from 'vitest';
import {
  buildAirspaceExtrusion,
  type AirspaceVolume3dDto,
} from './airspaceVolumeGeometry';
import { HeightReferenceService } from './heightReferenceService';

/**
 * Verifies Sub-Task 2.5.5 ("Extruded volumes by class, labelled with limits and activity.
 * Done when: Volumes match the source coordinates, and inactive areas look different without
 * relying on colour.").
 */
describe('Airspace 3D extruded volumes (2.5.5)', () => {
  const kastrupCtrActive: AirspaceVolume3dDto = {
    designator: 'EKCH-CTR-SYN',
    name: 'Synthetic Kastrup Control Zone',
    type: 'CTR',
    airspaceClass: 'D',
    vertices: [
      { latitude: 55.52, longitude: 12.42 },
      { latitude: 55.52, longitude: 12.82 },
      { latitude: 55.72, longitude: 12.82 },
      { latitude: 55.72, longitude: 12.42 },
      { latitude: 55.52, longitude: 12.42 },
    ],
    lowerLimit: { value: 0, datum: 'SFC' },
    upperLimit: { value: 1500, datum: 'AMSL' },
    lowerLimitLabel: 'SFC',
    upperLimitLabel: '1500 ft AMSL',
    active: true,
    activityNotes: 'H24',
    airacCycle: '2026-13',
    synthetic: true,
    label: 'OPEN',
  };

  const bornholmRestrictedInactive: AirspaceVolume3dDto = {
    designator: 'EKR-101-SYN',
    name: 'Synthetic Bornholm Restricted Area',
    type: 'RESTRICTED',
    airspaceClass: 'UNCLASSIFIED',
    vertices: [
      { latitude: 54.98, longitude: 14.65 },
      { latitude: 54.98, longitude: 15.15 },
      { latitude: 55.28, longitude: 15.15 },
      { latitude: 55.28, longitude: 14.65 },
      { latitude: 54.98, longitude: 14.65 },
    ],
    lowerLimit: { value: 0, datum: 'SFC' },
    upperLimit: { value: 3500, datum: 'AMSL' },
    lowerLimitLabel: 'SFC',
    upperLimitLabel: '3500 ft AMSL',
    active: false,
    activityNotes: 'MON-FRI 0700-1700 UTC',
    airacCycle: '2026-13',
    synthetic: true,
    label: 'OPEN',
  };

  it('matches exact source WGS-84 coordinates and converts vertical limits to ellipsoid metres', () => {
    const heightRef = new HeightReferenceService();
    const desc = buildAirspaceExtrusion(kastrupCtrActive, heightRef);

    // 4 unique corner vertices preserved without drift (< 1e-6 deg).
    expect(desc.positions).toHaveLength(4);
    for (let i = 0; i < 4; i++) {
      const expected = kastrupCtrActive.vertices[i];
      const pos = desc.positions[i];
      expect(expected).toBeDefined();
      expect(pos).toBeDefined();
      if (!expected || !pos) continue;
      const carto = Cartographic.fromCartesian(pos);
      expect(CesiumMath.toDegrees(carto.latitude)).toBeCloseTo(expected.latitude, 6);
      expect(CesiumMath.toDegrees(carto.longitude)).toBeCloseTo(expected.longitude, 6);
    }

    // Lower = SFC (0 m MSL + 36.6 m geoid), Upper = 1500 ft (457.2 m MSL + 36.6 m geoid).
    expect(desc.lowerHeightMetres).toBeCloseTo(36.6, 1);
    expect(desc.upperHeightMetres).toBeCloseTo(457.2 + 36.6, 1);

    // Label carries designator, class, limits, and active status.
    expect(desc.labelText).toContain('EKCH-CTR-SYN');
    expect(desc.labelText).toContain('Class D');
    expect(desc.labelText).toContain('SFC – 1500 ft AMSL');
    expect(desc.labelText).toContain('[ACTIVE]');
  });

  it('distinguishes inactive volumes without relying on colour (unfilled + dashed + [INACTIVE] label)', () => {
    const activeDesc = buildAirspaceExtrusion(kastrupCtrActive);
    const inactiveDesc = buildAirspaceExtrusion(bornholmRestrictedInactive);

    // Three independent non-colour distinctions:
    // 1. Fill vs wireframe-only
    expect(activeDesc.fill).toBe(true);
    expect(inactiveDesc.fill).toBe(false);

    // 2. Solid vs dashed outline
    expect(activeDesc.outlineStyle).toBe('solid');
    expect(inactiveDesc.outlineStyle).toBe('dashed');

    // 3. Explicit text badge in label
    expect(activeDesc.labelText).toContain('[ACTIVE]');
    expect(inactiveDesc.labelText).toContain('[INACTIVE]');
    expect(inactiveDesc.labelText).toContain('MON-FRI 0700-1700 UTC');
  });

  it('3.6.3: says who may see it, apart from the type RESTRICTED', () => {
    const open = buildAirspaceExtrusion(bornholmRestrictedInactive);
    expect(open.labelText).toContain('EKR-101-SYN [RESTRICTED]\n');
    const restricted = buildAirspaceExtrusion({ ...kastrupCtrActive, label: 'RESTRICTED' });
    expect(restricted.labelText).toContain('[CTR · Class D] [LABEL RESTRICTED]\n');
  });
});
