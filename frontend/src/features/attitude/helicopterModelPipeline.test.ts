import { existsSync, readFileSync, statSync } from 'node:fs';
import { resolve } from 'node:path';
import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  assertLocalAssetUrl,
  HELICOPTER_MODEL_LICENSE_URL,
  HELICOPTER_MODEL_URL,
  inspectGlbBuffer,
  loadHelicopterRigFromBuffer,
  MAX_MODEL_BYTES,
  REQUIRED_HELICOPTER_NODES,
} from './helicopterModelPipeline';

const PUBLIC_DIR = resolve(__dirname, '../../../public');
const GLB_PATH = resolve(PUBLIC_DIR, 'models/helitrack-aw139.glb');
const LICENSE_PATH = resolve(PUBLIC_DIR, 'models/LICENSE-helitrack-aw139.txt');

describe('Helicopter glTF 2.0 model pipeline (Sub-Task 2.8.1, HT-ATT-03)', () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('ships a local <= 2 MB binary glTF 2.0 helicopter with licence on file and zero external URIs', () => {
    expect(existsSync(GLB_PATH)).toBe(true);
    expect(existsSync(LICENSE_PATH)).toBe(true);

    const licenseText = readFileSync(LICENSE_PATH, 'utf8');
    expect(licenseText).toContain('CC0-1.0');

    assertLocalAssetUrl(HELICOPTER_MODEL_URL);
    assertLocalAssetUrl(HELICOPTER_MODEL_LICENSE_URL);
    expect(() => assertLocalAssetUrl('https://cdn.example.com/heli.glb')).toThrow(/HT-ATT-03/);

    const sizeBytes = statSync(GLB_PATH).size;
    expect(sizeBytes).toBeGreaterThan(1024);
    expect(sizeBytes).toBeLessThanOrEqual(MAX_MODEL_BYTES);

    const raw = readFileSync(GLB_PATH);
    const arrayBuffer = raw.buffer.slice(raw.byteOffset, raw.byteOffset + raw.byteLength);
    const inspection = inspectGlbBuffer(arrayBuffer);

    expect(inspection.version).toBe(2);
    expect(inspection.externalUris).toHaveLength(0);
    for (const nodeName of REQUIRED_HELICOPTER_NODES) {
      expect(inspection.nodeNames).toContain(nodeName);
    }
  });

  it('loads the helicopter rig and all named rotor nodes with external network completely blocked (HT-ATT-03)', async () => {
    // Block all outbound fetch calls to prove zero network dependence.
    vi.spyOn(globalThis, 'fetch').mockImplementation(() => {
      throw new Error('Network disabled in offline test (HT-ATT-03)');
    });

    const raw = readFileSync(GLB_PATH);
    const arrayBuffer = raw.buffer.slice(raw.byteOffset, raw.byteOffset + raw.byteLength);
    const rig = await loadHelicopterRigFromBuffer(arrayBuffer);

    expect(rig.airframeRoot.name).toBe('AirframeRoot');
    expect(rig.mainRotorHub.name).toBe('MainRotorHub');
    expect(rig.mainRotorBlades.name).toBe('MainRotorBlades');
    expect(rig.mainRotorBlurDisc.name).toBe('MainRotorBlurDisc');
    expect(rig.tailRotorHub.name).toBe('TailRotorHub');
    expect(rig.tailRotorBlades.name).toBe('TailRotorBlades');
    expect(rig.tailRotorBlurDisc.name).toBe('TailRotorBlurDisc');
  });
});
