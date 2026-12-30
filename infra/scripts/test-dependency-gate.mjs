#!/usr/bin/env node
/**
 * Verifies the Sub-Task 1.7.2 Done-when contract:
 * "A test branch with a known-vulnerable library cannot merge."
 */

import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { scanMavenPomText, scanNpmLockJson } from './check-dependency-gate.mjs';

const __dirname = dirname(fileURLToPath(import.meta.url));
const repoRoot = resolve(__dirname, '../..');

// 1. Real repository manifests must pass cleanly.
const realPom = readFileSync(resolve(repoRoot, 'backend/pom.xml'), 'utf8');
const realLock = JSON.parse(readFileSync(resolve(repoRoot, 'frontend/package-lock.json'), 'utf8'));
assert.deepEqual(scanMavenPomText(realPom), []);
assert.deepEqual(scanNpmLockJson(realLock), []);

// 2. Simulated test branch introducing Log4Shell (log4j-core 2.14.1) MUST be blocked.
const vulnerablePom = `
  <dependencies>
    <dependency>
      <groupId>org.apache.logging.log4j</groupId>
      <artifactId>log4j-core</artifactId>
      <version>2.14.1</version>
    </dependency>
  </dependencies>
`;
const mavenFindings = scanMavenPomText(vulnerablePom);
assert.equal(mavenFindings.length, 1);
assert.ok(mavenFindings[0].includes('CVE-2021-44228'));

// 3. Simulated test branch introducing vulnerable lodash@4.17.15 MUST be blocked.
const vulnerableLock = {
  packages: {
    'node_modules/lodash': { version: '4.17.15' },
  },
};
const npmFindings = scanNpmLockJson(vulnerableLock);
assert.equal(npmFindings.length, 1);
assert.ok(npmFindings[0].includes('CVE-2020-8203'));

console.log('test-dependency-gate.mjs: all 3 assertions passed (vulnerable test branch blocked).');
