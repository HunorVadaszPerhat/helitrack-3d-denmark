#!/usr/bin/env node
/**
 * Wraps an application CycloneDX 1.5 SBOM with OCI container image metadata from `docker inspect`
 * to emit a container-image CycloneDX 1.5 JSON SBOM (Sub-Task 1.7.3, HT-ASR-02).
 *
 * Usage:
 *   node infra/scripts/generate-image-sbom.mjs <image-ref> <app-bom.json> <out-image-bom.cdx.json>
 */

import { execFileSync } from 'node:child_process';
import { randomUUID } from 'node:crypto';
import { readFileSync, writeFileSync } from 'node:fs';

const [imageRef, appBomPath, outPath] = process.argv.slice(2);
if (!imageRef || !appBomPath || !outPath) {
  console.error(
    'Usage: generate-image-sbom.mjs <image-ref> <app-bom.json> <out-image-bom.cdx.json>'
  );
  process.exit(2);
}

const appBom = JSON.parse(readFileSync(appBomPath, 'utf8'));
const inspectRaw = execFileSync('docker', ['image', 'inspect', imageRef], {
  encoding: 'utf8',
});
const [imageInfo] = JSON.parse(inspectRaw);
if (!imageInfo) {
  console.error(`Docker image not found: ${imageRef}`);
  process.exit(1);
}

const imageDigest = imageInfo.Id ?? '';
const shaHex = imageDigest.replace(/^sha256:/, '');

const imageBom = {
  bomFormat: 'CycloneDX',
  specVersion: '1.5',
  serialNumber: `urn:uuid:${randomUUID()}`,
  version: 1,
  metadata: {
    timestamp: new Date().toISOString(),
    component: {
      type: 'container',
      name: imageRef,
      version: imageInfo.Created ?? 'unknown',
      hashes: shaHex ? [{ alg: 'SHA-256', content: shaHex }] : [],
      properties: [
        { name: 'oci:image:id', value: imageDigest },
        { name: 'oci:image:os', value: imageInfo.Os ?? 'linux' },
        { name: 'oci:image:architecture', value: imageInfo.Architecture ?? 'amd64' },
      ],
    },
  },
  components: appBom.components ?? [],
  dependencies: appBom.dependencies ?? [],
};

writeFileSync(outPath, JSON.stringify(imageBom, null, 2));
console.log(
  `Wrote CycloneDX 1.5 image SBOM ${outPath} (${imageBom.components.length} components, image=${imageDigest.slice(0, 19)}...)`
);
