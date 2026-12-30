#!/usr/bin/env node
/**
 * Verifies the Sub-Task 1.7.4 Done-when contract and HT-ASR-01:
 * "Every Phase 1 requirement links to a passing check. Removing one test fails the gate."
 */

import assert from 'node:assert/strict';
import { existsSync, readdirSync, readFileSync, statSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import {
  evaluateTraceability,
  parseJunitReports,
  scanRequirementLinks,
} from './generate-traceability-matrix.mjs';

const __dirname = dirname(fileURLToPath(import.meta.url));
const repoRoot = resolve(__dirname, '../..');

function walkFiles(dir, predicate) {
  const results = [];
  for (const entry of readdirSync(dir)) {
    const full = join(dir, entry);
    if (statSync(full).isDirectory()) {
      results.push(...walkFiles(full, predicate));
    } else if (predicate(full)) {
      results.push(full);
    }
  }
  return results;
}

const catalog = JSON.parse(
  readFileSync(resolve(repoRoot, 'docs/traceability/phase1-requirements.json'), 'utf8')
);
const javaTestFiles = walkFiles(resolve(repoRoot, 'backend/src/test/java'), (f) =>
  f.endsWith('.java')
);
const vitestTestFiles = walkFiles(resolve(repoRoot, 'frontend/src'), (f) =>
  /\.test\.(ts|tsx)$/.test(f)
);
const surefireXmls = walkFiles(resolve(repoRoot, 'backend/target/surefire-reports'), (f) =>
  f.endsWith('.xml')
);
const vitestXml = resolve(repoRoot, 'frontend/reports/vitest-junit.xml');
assert.ok(existsSync(vitestXml), 'Expected frontend/reports/vitest-junit.xml to exist');

const javaLinks = scanRequirementLinks(javaTestFiles, repoRoot);
const vitestLinks = scanRequirementLinks(vitestTestFiles, repoRoot);
const junitSuites = parseJunitReports(surefireXmls);
const vitestSuites = parseJunitReports([vitestXml]);

// 1. Full repository must verify all 21 Phase 1 requirements with 0 gaps.
const fullResult = evaluateTraceability({
  catalog,
  javaLinks,
  vitestLinks,
  junitSuites,
  vitestSuites,
  rootDir: repoRoot,
});
assert.equal(fullResult.rows.length, 21);
assert.deepEqual(fullResult.gaps, []);

// 2. Removing ONE backend test (RepeatableSimulationTest -> HT-SIM-01) MUST fail the gate.
const withoutSim01 = new Map(javaLinks);
withoutSim01.delete('HT-SIM-01');
const missingBackendResult = evaluateTraceability({
  catalog,
  javaLinks: withoutSim01,
  vitestLinks,
  junitSuites,
  vitestSuites,
  rootDir: repoRoot,
});
assert.ok(
  missingBackendResult.gaps.some((g) => g.startsWith('HT-SIM-01:')),
  `Expected HT-SIM-01 gap when RepeatableSimulationTest is removed, got: ${JSON.stringify(missingBackendResult.gaps)}`
);

// 3. Marking ONE frontend test suite as failed (renderPerformance.test.ts -> HT-GEO-03) MUST fail the gate.
const failingVitest = new Map(vitestSuites);
failingVitest.set('src/features/globe/renderPerformance.test.ts', {
  tests: 3,
  failures: 1,
  errors: 0,
});
const failedFrontendResult = evaluateTraceability({
  catalog,
  javaLinks,
  vitestLinks,
  junitSuites,
  vitestSuites: failingVitest,
  rootDir: repoRoot,
});
assert.ok(
  failedFrontendResult.gaps.some((g) => g.startsWith('HT-GEO-03:')),
  `Expected HT-GEO-03 gap when renderPerformance.test.ts fails, got: ${JSON.stringify(failedFrontendResult.gaps)}`
);

console.log(
  'test-traceability-gate.mjs: all 3 assertions passed (21/21 verified; removing or failing one test blocks the gate).'
);
