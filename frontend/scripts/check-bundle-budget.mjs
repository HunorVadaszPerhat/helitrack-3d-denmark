#!/usr/bin/env node
/**
 * Verifies the Sub-Task 1.5.3 startup bundle budget:
 *   1. The initial startup bundle (entry JS + CSS + static imports, excluding lazy globe/Cesium
 *      chunks) stays strictly under 250 kB compressed (gzip).
 *   2. The 3D globe feature (src/features/globe/GlobePage.tsx) is emitted as a separate dynamic
 *      chunk rather than bundled into the entry chunk.
 */

import { existsSync, readFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { gzipSync } from 'node:zlib';

const MAX_COMPRESSED_BYTES = 250 * 1024; // 250 kB

const __dirname = dirname(fileURLToPath(import.meta.url));
const distDir = resolve(__dirname, '../dist');
const manifestPath = resolve(distDir, '.vite/manifest.json');
const manifest = JSON.parse(readFileSync(manifestPath, 'utf8'));

const entry = Object.values(manifest).find((chunk) => chunk.isEntry);
if (!entry) {
  console.error('No entry chunk found in dist/.vite/manifest.json');
  process.exit(1);
}

// Verify GlobePage is a separate dynamic import, NOT statically bundled in the entry.
const globeChunk = Object.entries(manifest).find(([key]) => key.includes('GlobePage'));
if (!globeChunk || !globeChunk[1].isDynamicEntry) {
  console.error('Expected GlobePage to be a separate dynamic chunk (React.lazy)');
  process.exit(1);
}

// Verify Cesium static assets are copied locally to dist/cesium/ (Sub-Task 1.6.1).
for (const dir of ['Workers', 'ThirdParty', 'Assets', 'Widgets']) {
  const fullPath = resolve(distDir, 'cesium', dir);
  if (!existsSync(fullPath)) {
    console.error(`Missing local Cesium asset directory: ${fullPath}`);
    process.exit(1);
  }
}

// Collect all assets loaded on initial startup (entry + static imports + entry CSS).
const startupFiles = new Set();
function collectStatic(chunk) {
  if (!chunk || startupFiles.has(chunk.file)) return;
  startupFiles.add(chunk.file);
  for (const css of chunk.css ?? []) {
    startupFiles.add(css);
  }
  for (const imp of chunk.imports ?? []) {
    collectStatic(manifest[imp]);
  }
}
collectStatic(entry);

let totalRaw = 0;
let totalGzip = 0;
for (const relFile of startupFiles) {
  const buf = readFileSync(resolve(distDir, relFile));
  const gz = gzipSync(buf, { level: 9 });
  totalRaw += buf.length;
  totalGzip += gz.length;
  console.log(
    `  startup asset: ${relFile} (${(buf.length / 1024).toFixed(2)} kB raw, ${(gz.length / 1024).toFixed(2)} kB gzip)`
  );
}

const globeBuf = readFileSync(resolve(distDir, globeChunk[1].file));
const globeGz = gzipSync(globeBuf, { level: 9 });
console.log(
  `  lazy chunk:    ${globeChunk[1].file} (${(globeBuf.length / 1024).toFixed(2)} kB raw, ${(globeGz.length / 1024).toFixed(2)} kB gzip) [loaded on demand]`
);
console.log(
  `Startup bundle total: ${(totalRaw / 1024).toFixed(2)} kB raw, ${(totalGzip / 1024).toFixed(2)} kB gzip (limit: 250.00 kB gzip)`
);

if (totalGzip >= MAX_COMPRESSED_BYTES) {
  console.error(
    `FAIL: Startup bundle ${(totalGzip / 1024).toFixed(2)} kB gzip exceeds 250 kB budget!`
  );
  process.exit(1);
}
console.log('Local Cesium assets verified (dist/cesium/{Workers,ThirdParty,Assets,Widgets}).');
console.log('Bundle budget check PASSED.');
