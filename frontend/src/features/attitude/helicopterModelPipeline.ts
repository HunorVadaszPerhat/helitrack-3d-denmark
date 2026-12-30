import type * as THREE from 'three';
import { GLTFLoader, type GLTF } from 'three/examples/jsm/loaders/GLTFLoader.js';

/** Strictly local asset URL served from frontend/public/models (HT-ATT-03: no external network). */
export const HELICOPTER_MODEL_URL = '/models/helitrack-aw139.glb';

/** Licence file on disk documenting the model provenance and reuse terms (Sub-Task 2.8.1). */
export const HELICOPTER_MODEL_LICENSE_URL = '/models/LICENSE-helitrack-aw139.txt';

/** Maximum permitted binary glTF asset size (2 MB per Sub-Task 2.8.1). */
export const MAX_MODEL_BYTES = 2 * 1024 * 1024;

/** Required named scene-graph nodes for attitude & rotor animation (Sub-Tasks 2.8.1–2.8.3). */
export const REQUIRED_HELICOPTER_NODES = [
  'AirframeRoot',
  'Fuselage',
  'MainRotorHub',
  'MainRotorBlades',
  'MainRotorBlurDisc',
  'TailRotorHub',
  'TailRotorBlades',
  'TailRotorBlurDisc',
] as const;

export interface GlbInspectionResult {
  version: number;
  byteLength: number;
  nodeNames: string[];
  externalUris: string[];
}

export interface LoadedHelicopterRig {
  scene: THREE.Group;
  airframeRoot: THREE.Object3D;
  mainRotorHub: THREE.Object3D;
  mainRotorBlades: THREE.Object3D;
  mainRotorBlurDisc: THREE.Object3D;
  tailRotorHub: THREE.Object3D;
  tailRotorBlades: THREE.Object3D;
  tailRotorBlurDisc: THREE.Object3D;
}

const GLB_MAGIC_ASCII = 0x46546c67; // "glTF" little-endian
const GLB_CHUNK_JSON = 0x4e4f534a; // "JSON" little-endian

/**
 * Enforces HT-ATT-03: rejects any external HTTP(S) or protocol-relative asset URL so the 3D
 * helicopter inspector never contacts external hosts.
 */
export function assertLocalAssetUrl(url: string): void {
  const trimmed = url.trim();
  if (
    trimmed.startsWith('http://') ||
    trimmed.startsWith('https://') ||
    trimmed.startsWith('//')
  ) {
    throw new Error(`External asset URL forbidden (HT-ATT-03): ${url}`);
  }
  if (!trimmed.startsWith('/')) {
    throw new Error(`Asset URL must be a local root-relative path: ${url}`);
  }
}

/**
 * Parses and validates the binary glTF 2.0 header and JSON chunk:
 * - Verifies magic ("glTF"), version === 2, and byteLength <= 2 MB.
 * - Extracts all scene node names and verifies zero external buffer/image URIs.
 */
export function inspectGlbBuffer(buffer: ArrayBuffer): GlbInspectionResult {
  if (buffer.byteLength < 20) {
    throw new Error('Buffer too small to be a valid binary glTF 2.0 (.glb) file');
  }
  if (buffer.byteLength > MAX_MODEL_BYTES) {
    throw new Error(
      `Model size (${buffer.byteLength} bytes) exceeds 2 MB limit (${MAX_MODEL_BYTES} bytes)`
    );
  }

  const view = new DataView(buffer);
  const magic = view.getUint32(0, true);
  const version = view.getUint32(4, true);
  const declaredLength = view.getUint32(8, true);

  if (magic !== GLB_MAGIC_ASCII) {
    throw new Error(`Invalid GLB magic header: 0x${magic.toString(16)}`);
  }
  if (version !== 2) {
    throw new Error(`Unsupported glTF version: ${version} (expected 2)`);
  }
  if (declaredLength !== buffer.byteLength) {
    throw new Error(
      `GLB declared length (${declaredLength}) does not match buffer size (${buffer.byteLength})`
    );
  }

  const jsonChunkLength = view.getUint32(12, true);
  const jsonChunkType = view.getUint32(16, true);
  if (jsonChunkType !== GLB_CHUNK_JSON) {
    throw new Error(`First GLB chunk must be JSON, got 0x${jsonChunkType.toString(16)}`);
  }

  const jsonBytes = new Uint8Array(buffer, 20, jsonChunkLength);
  const jsonText = new TextDecoder('utf-8').decode(jsonBytes);
  const parsed = JSON.parse(jsonText) as {
    nodes?: Array<{ name?: string }>;
    buffers?: Array<{ uri?: string }>;
    images?: Array<{ uri?: string }>;
  };

  const nodeNames = (parsed.nodes ?? [])
    .map((n) => n.name)
    .filter((n): n is string => typeof n === 'string' && n.length > 0);

  const externalUris: string[] = [];
  for (const buf of parsed.buffers ?? []) {
    if (buf.uri && !buf.uri.startsWith('data:')) {
      externalUris.push(buf.uri);
    }
  }
  for (const img of parsed.images ?? []) {
    if (img.uri && !img.uri.startsWith('data:')) {
      externalUris.push(img.uri);
    }
  }

  return {
    version,
    byteLength: buffer.byteLength,
    nodeNames,
    externalUris,
  };
}

/**
 * Loads a binary glTF 2.0 helicopter model directly from an {@link ArrayBuffer} using Three.js
 * {@link GLTFLoader.parse} (zero network requests) and binds all required named rotor nodes.
 */
export async function loadHelicopterRigFromBuffer(
  buffer: ArrayBuffer
): Promise<LoadedHelicopterRig> {
  const inspection = inspectGlbBuffer(buffer);
  if (inspection.externalUris.length > 0) {
    throw new Error(
      `glTF model references external URIs (forbidden by HT-ATT-03): ${inspection.externalUris.join(', ')}`
    );
  }

  // Ensure ArrayBuffer belongs to the current JS realm (prevents Node vs jsdom instanceof mismatch).
  const srcBytes = new Uint8Array(buffer);
  const realmBuffer = new ArrayBuffer(srcBytes.byteLength);
  new Uint8Array(realmBuffer).set(srcBytes);

  const loader = new GLTFLoader();
  const gltf = await new Promise<GLTF>((resolve, reject) => {
    loader.parse(realmBuffer, '', resolve, reject);
  });

  const requireNode = (name: string): THREE.Object3D => {
    const found = gltf.scene.getObjectByName(name);
    if (!found) {
      throw new Error(`Required named glTF node missing: ${name}`);
    }
    return found;
  };

  return {
    scene: gltf.scene,
    airframeRoot: requireNode('AirframeRoot'),
    mainRotorHub: requireNode('MainRotorHub'),
    mainRotorBlades: requireNode('MainRotorBlades'),
    mainRotorBlurDisc: requireNode('MainRotorBlurDisc'),
    tailRotorHub: requireNode('TailRotorHub'),
    tailRotorBlades: requireNode('TailRotorBlades'),
    tailRotorBlurDisc: requireNode('TailRotorBlurDisc'),
  };
}
