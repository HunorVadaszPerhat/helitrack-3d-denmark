#!/usr/bin/env node
/**
 * Generates the self-contained binary glTF 2.0 (.glb) offshore helicopter asset for HeliTrack 3D
 * Denmark (Sub-Task 2.8.1, HT-ATT-03).
 *
 * Axis convention (standard glTF 2.0 right-handed):
 *   +Y = Up, +Z = Forward (nose), +X = Left (port) / -X = Right (starboard)
 *
 * Named scene graph nodes:
 *   AirframeRoot
 *     ├── Fuselage
 *     ├── MainRotorHub
 *     │     ├── MainRotorBlades
 *     │     └── MainRotorBlurDisc
 *     └── TailRotorHub
 *           ├── TailRotorBlades
 *           └── TailRotorBlurDisc
 */
import { mkdirSync, writeFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import * as THREE from 'three';
import { GLTFExporter } from 'three/examples/jsm/exporters/GLTFExporter.js';

// Polyfill FileReader in Node so GLTFExporter binary export works completely offline without a DOM.
if (typeof globalThis.FileReader === 'undefined') {
  globalThis.FileReader = class NodeFileReader {
    result = null;
    onloadend = null;
    onload = null;
    async readAsArrayBuffer(blob) {
      this.result = await blob.arrayBuffer();
      if (typeof this.onload === 'function') this.onload({ target: this });
      if (typeof this.onloadend === 'function') this.onloadend({ target: this });
    }
  };
}

const __dirname = dirname(fileURLToPath(import.meta.url));
const outPath = resolve(__dirname, '../public/models/helitrack-aw139.glb');

function buildHelicopterScene() {
  const scene = new THREE.Scene();
  scene.name = 'HeliTrackAW139Scene';

  const airframeRoot = new THREE.Group();
  airframeRoot.name = 'AirframeRoot';
  scene.add(airframeRoot);

  // Materials (PBR metallic/roughness, zero external textures).
  const bodyMat = new THREE.MeshStandardMaterial({
    name: 'OffshoreOrangeWhite',
    color: 0xf05a28,
    roughness: 0.35,
    metalness: 0.25,
  });
  const cabinWhiteMat = new THREE.MeshStandardMaterial({
    name: 'FuselageWhite',
    color: 0xeef2f6,
    roughness: 0.35,
    metalness: 0.2,
  });
  const glassMat = new THREE.MeshStandardMaterial({
    name: 'CockpitGlass',
    color: 0x1a2b3c,
    roughness: 0.15,
    metalness: 0.7,
  });
  const metalMat = new THREE.MeshStandardMaterial({
    name: 'TitaniumDark',
    color: 0x2b3038,
    roughness: 0.45,
    metalness: 0.8,
  });
  const bladeMat = new THREE.MeshStandardMaterial({
    name: 'CompositeBlade',
    color: 0x1e2229,
    roughness: 0.5,
    metalness: 0.3,
  });
  const blurDiscMat = new THREE.MeshStandardMaterial({
    name: 'RotorBlurDisc',
    color: 0x8fa8bd,
    transparent: true,
    opacity: 0.22,
    roughness: 0.2,
    metalness: 0.1,
    side: THREE.DoubleSide,
  });

  // 1. Fuselage group
  const fuselage = new THREE.Group();
  fuselage.name = 'Fuselage';
  airframeRoot.add(fuselage);

  const mainCabin = new THREE.Mesh(new THREE.BoxGeometry(1.75, 1.35, 3.8), cabinWhiteMat);
  mainCabin.position.set(0, 0.2, 0.3);
  fuselage.add(mainCabin);

  const stripe = new THREE.Mesh(new THREE.BoxGeometry(1.79, 0.32, 3.6), bodyMat);
  stripe.position.set(0, 0.1, 0.3);
  fuselage.add(stripe);

  const nose = new THREE.Mesh(new THREE.ConeGeometry(0.88, 1.7, 12), bodyMat);
  nose.rotation.x = Math.PI / 2;
  nose.position.set(0, 0.05, 3.0);
  fuselage.add(nose);

  const windscreen = new THREE.Mesh(new THREE.BoxGeometry(1.55, 0.65, 1.0), glassMat);
  windscreen.position.set(0, 0.5, 2.05);
  windscreen.rotation.x = -0.35;
  fuselage.add(windscreen);

  const engineCowling = new THREE.Mesh(new THREE.BoxGeometry(1.1, 0.55, 2.4), bodyMat);
  engineCowling.position.set(0, 1.05, -0.1);
  fuselage.add(engineCowling);

  const tailBoom = new THREE.Mesh(new THREE.CylinderGeometry(0.2, 0.42, 4.8, 10), cabinWhiteMat);
  tailBoom.rotation.x = Math.PI / 2;
  tailBoom.position.set(0, 0.35, -3.55);
  fuselage.add(tailBoom);

  const verticalFin = new THREE.Mesh(new THREE.BoxGeometry(0.16, 1.45, 0.85), bodyMat);
  verticalFin.position.set(0, 0.85, -5.75);
  verticalFin.rotation.x = -0.25;
  fuselage.add(verticalFin);

  const horizStab = new THREE.Mesh(new THREE.BoxGeometry(2.1, 0.09, 0.45), bodyMat);
  horizStab.position.set(0, 0.42, -5.15);
  fuselage.add(horizStab);

  // Landing skids
  for (const side of [-0.95, 0.95]) {
    const skid = new THREE.Mesh(new THREE.CylinderGeometry(0.055, 0.055, 3.6, 8), metalMat);
    skid.rotation.x = Math.PI / 2;
    skid.position.set(side, -0.82, 0.35);
    fuselage.add(skid);

    for (const zStrut of [-0.6, 1.2]) {
      const strut = new THREE.Mesh(new THREE.CylinderGeometry(0.04, 0.04, 0.65, 6), metalMat);
      strut.position.set(side * 0.82, -0.55, zStrut);
      strut.rotation.z = side > 0 ? 0.35 : -0.35;
      fuselage.add(strut);
    }
  }

  // Main rotor mast
  const mast = new THREE.Mesh(new THREE.CylinderGeometry(0.12, 0.14, 0.55, 10), metalMat);
  mast.position.set(0, 1.35, 0.25);
  fuselage.add(mast);

  // 2. MainRotorHub (rotates around +Y)
  const mainRotorHub = new THREE.Group();
  mainRotorHub.name = 'MainRotorHub';
  mainRotorHub.position.set(0, 1.65, 0.25);
  airframeRoot.add(mainRotorHub);

  const hubCap = new THREE.Mesh(new THREE.CylinderGeometry(0.28, 0.28, 0.2, 12), metalMat);
  mainRotorHub.add(hubCap);

  const mainRotorBlades = new THREE.Group();
  mainRotorBlades.name = 'MainRotorBlades';
  mainRotorHub.add(mainRotorBlades);

  const bladeLen = 6.2;
  for (let i = 0; i < 4; i++) {
    const angle = (i * Math.PI) / 2;
    const blade = new THREE.Mesh(new THREE.BoxGeometry(0.32, 0.035, bladeLen), bladeMat);
    blade.position.set(
      Math.sin(angle) * (bladeLen / 2 + 0.2),
      0,
      Math.cos(angle) * (bladeLen / 2 + 0.2)
    );
    blade.rotation.y = angle;
    mainRotorBlades.add(blade);
  }

  const mainRotorBlurDisc = new THREE.Mesh(
    new THREE.CylinderGeometry(6.4, 6.4, 0.02, 32),
    blurDiscMat
  );
  mainRotorBlurDisc.name = 'MainRotorBlurDisc';
  mainRotorHub.add(mainRotorBlurDisc);

  // 3. TailRotorHub (rotates around +X)
  const tailRotorHub = new THREE.Group();
  tailRotorHub.name = 'TailRotorHub';
  tailRotorHub.position.set(-0.22, 1.15, -5.8);
  airframeRoot.add(tailRotorHub);

  const tailHubCap = new THREE.Mesh(new THREE.CylinderGeometry(0.1, 0.1, 0.14, 10), metalMat);
  tailHubCap.rotation.z = Math.PI / 2;
  tailRotorHub.add(tailHubCap);

  const tailRotorBlades = new THREE.Group();
  tailRotorBlades.name = 'TailRotorBlades';
  tailRotorHub.add(tailRotorBlades);

  const tailBladeLen = 1.05;
  for (let i = 0; i < 4; i++) {
    const angle = (i * Math.PI) / 2;
    const blade = new THREE.Mesh(new THREE.BoxGeometry(0.025, 0.12, tailBladeLen), bladeMat);
    blade.position.set(
      0,
      Math.sin(angle) * (tailBladeLen / 2 + 0.06),
      Math.cos(angle) * (tailBladeLen / 2 + 0.06)
    );
    blade.rotation.x = angle;
    tailRotorBlades.add(blade);
  }

  const tailRotorBlurDisc = new THREE.Mesh(
    new THREE.CylinderGeometry(1.12, 1.12, 0.015, 24),
    blurDiscMat
  );
  tailRotorBlurDisc.name = 'TailRotorBlurDisc';
  tailRotorBlurDisc.rotation.z = Math.PI / 2;
  tailRotorHub.add(tailRotorBlurDisc);

  return scene;
}

const scene = buildHelicopterScene();
const exporter = new GLTFExporter();

exporter.parse(
  scene,
  (result) => {
    if (!(result instanceof ArrayBuffer)) {
      throw new Error('Expected binary GLB ArrayBuffer from GLTFExporter');
    }
    mkdirSync(dirname(outPath), { recursive: true });
    const buf = Buffer.from(result);
    writeFileSync(outPath, buf);
    console.log(
      `Generated ${outPath} (${buf.byteLength} bytes, ${(buf.byteLength / 1024).toFixed(1)} kB)`
    );
  },
  (err) => {
    console.error('Failed to export helicopter GLB:', err);
    process.exit(1);
  },
  { binary: true }
);
