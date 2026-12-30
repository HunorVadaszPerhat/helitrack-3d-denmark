#!/usr/bin/env node
/**
 * Builds and enforces the Phase 1 Requirements Traceability Matrix (Sub-Task 1.7.4, HT-ASR-01).
 *
 * Scans Java and TypeScript test files for requirement IDs (HT-*), correlates every linked test
 * suite against real Surefire JUnit XML and Vitest JUnit XML execution reports, checks inspection
 * and demonstration artifacts, publishes docs/traceability/phase1-traceability-matrix.md, and
 * exits with code 1 if ANY requirement in scope has no passing verification.
 */

import { existsSync, readdirSync, readFileSync, statSync, writeFileSync } from 'node:fs';
import { dirname, join, relative, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const __dirname = dirname(fileURLToPath(import.meta.url));
const repoRoot = resolve(__dirname, '../..');

function walkFiles(dir, predicate) {
  if (!existsSync(dir)) return [];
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

/** Parses JUnit XML testsuite elements into a Map<suiteName, { tests, failures, errors }>. */
export function parseJunitReports(xmlFiles) {
  const suites = new Map();
  const suiteTagRegex = /<testsuite\b([^>]+)>/g;

  for (const file of xmlFiles) {
    if (!existsSync(file)) continue;
    const xml = readFileSync(file, 'utf8');
    let match;
    while ((match = suiteTagRegex.exec(xml)) !== null) {
      const attrs = match[1];
      const name = /\bname="([^"]+)"/.exec(attrs)?.[1];
      const tests = Number(/\btests="(\d+)"/.exec(attrs)?.[1] ?? '0');
      const failures = Number(/\bfailures="(\d+)"/.exec(attrs)?.[1] ?? '0');
      const errors = Number(/\berrors="(\d+)"/.exec(attrs)?.[1] ?? '0');
      if (name) {
        suites.set(name, { tests, failures, errors });
      }
    }
  }
  return suites;
}

/** Extracts all HT-XXX-NN requirement IDs mentioned in a test file. */
export function scanRequirementLinks(files, rootDir) {
  const reqToFiles = new Map();
  const idRegex = /\bHT-[A-Z]{3}-\d{2}\b/g;

  for (const file of files) {
    const content = readFileSync(file, 'utf8');
    const rel = relative(rootDir, file).replace(/\\/g, '/');
    const found = new Set(content.match(idRegex) ?? []);
    for (const id of found) {
      const list = reqToFiles.get(id) ?? [];
      list.push(rel);
      reqToFiles.set(id, list);
    }
  }
  return reqToFiles;
}

function javaTestClassName(relPath) {
  const marker = 'backend/src/test/java/';
  if (!relPath.startsWith(marker) || !relPath.endsWith('.java')) return null;
  return relPath.slice(marker.length, -'.java'.length).replace(/\//g, '.');
}

function vitestSuiteName(relPath) {
  const marker = 'frontend/';
  if (!relPath.startsWith(marker)) return null;
  return relPath.slice(marker.length);
}

/**
 * Evaluates all requirements in {@code catalog} against discovered test links and JUnit reports.
 * Pure & testable so test-traceability-gate.mjs can simulate removing or failing a test.
 */
export function evaluateTraceability({
  catalog,
  javaLinks,
  vitestLinks,
  junitSuites,
  vitestSuites,
  rootDir = repoRoot,
}) {
  const rows = [];
  const gaps = [];

  for (const req of catalog.requirements) {
    const vType = req.verification.type;

    if (vType === 'junit') {
      const linkedFiles = (javaLinks.get(req.id) ?? []).sort();
      const passing = [];
      const failing = [];

      for (const file of linkedFiles) {
        const cls = javaTestClassName(file);
        const suite = cls ? junitSuites.get(cls) : null;
        if (suite && suite.tests > 0 && suite.failures === 0 && suite.errors === 0) {
          passing.push(`${cls.split('.').pop()} (${suite.tests} tests)`);
        } else if (suite) {
          failing.push(`${cls} (failures=${suite.failures}, errors=${suite.errors})`);
        }
      }

      if (passing.length > 0 && failing.length === 0) {
        rows.push({ ...req, evidence: passing.join(', '), status: 'PASSED' });
      } else {
        const reason =
          failing.length > 0
            ? `Failing tests: ${failing.join(', ')}`
            : 'No passing JUnit test linked to requirement';
        rows.push({ ...req, evidence: reason, status: 'FAILED' });
        gaps.push(`${req.id}: ${reason}`);
      }
    } else if (vType === 'vitest') {
      const linkedFiles = (vitestLinks.get(req.id) ?? []).sort();
      const passing = [];
      const failing = [];

      for (const file of linkedFiles) {
        const suiteKey = vitestSuiteName(file);
        const suite = suiteKey ? vitestSuites.get(suiteKey) : null;
        if (suite && suite.tests > 0 && suite.failures === 0 && suite.errors === 0) {
          passing.push(`${suiteKey.split('/').pop()} (${suite.tests} tests)`);
        } else if (suite) {
          failing.push(`${suiteKey} (failures=${suite.failures}, errors=${suite.errors})`);
        }
      }

      if (passing.length > 0 && failing.length === 0) {
        rows.push({ ...req, evidence: passing.join(', '), status: 'PASSED' });
      } else {
        const reason =
          failing.length > 0
            ? `Failing Vitest suites: ${failing.join(', ')}`
            : 'No passing Vitest test linked to requirement';
        rows.push({ ...req, evidence: reason, status: 'FAILED' });
        gaps.push(`${req.id}: ${reason}`);
      }
    } else if (vType === 'artifact') {
      const paths = req.verification.paths ?? [];
      const missing = paths.filter((p) => !existsSync(resolve(rootDir, p)));
      if (paths.length > 0 && missing.length === 0) {
        rows.push({ ...req, evidence: paths.join(', '), status: 'ACCEPTED' });
      } else {
        const reason = `Missing verification artifacts: ${missing.join(', ')}`;
        rows.push({ ...req, evidence: reason, status: 'FAILED' });
        gaps.push(`${req.id}: ${reason}`);
      }
    }
  }

  return { rows, gaps };
}

export function renderMarkdownMatrix(rows, generatedAt) {
  const lines = [
    '# HeliTrack 3D Denmark — Phase 1 Requirements Traceability Matrix',
    '',
    `Generated automatically by \`infra/scripts/generate-traceability-matrix.mjs\` (${generatedAt}).`,
    '',
    '| Requirement | Feature | Proven by | Evidence | Result |',
    '|---|---|---|---|---|',
  ];
  for (const r of rows) {
    lines.push(`| \`${r.id}\` | ${r.feature} | ${r.method} | ${r.evidence} | **${r.status}** |`);
  }
  lines.push('');
  return lines.join('\n');
}

function main() {
  const catalogPath = resolve(repoRoot, 'docs/traceability/phase1-requirements.json');
  const catalog = JSON.parse(readFileSync(catalogPath, 'utf8'));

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

  const javaLinks = scanRequirementLinks(javaTestFiles, repoRoot);
  const vitestLinks = scanRequirementLinks(vitestTestFiles, repoRoot);
  const junitSuites = parseJunitReports(surefireXmls);
  const vitestSuites = parseJunitReports(existsSync(vitestXml) ? [vitestXml] : []);

  const { rows, gaps } = evaluateTraceability({
    catalog,
    javaLinks,
    vitestLinks,
    junitSuites,
    vitestSuites,
    rootDir: repoRoot,
  });

  const generatedAt = new Date().toISOString().replace(/\.\d{3}Z$/, 'Z');
  const mdPath = resolve(repoRoot, 'docs/traceability/phase1-traceability-matrix.md');
  writeFileSync(mdPath, renderMarkdownMatrix(rows, generatedAt));

  if (gaps.length > 0) {
    console.error(`TRACEABILITY GATE FAILED (HT-ASR-01): ${gaps.length} uncovered/failing requirement(s):`);
    for (const gap of gaps) {
      console.error(`  - ${gap}`);
    }
    process.exit(1);
  }

  console.log(
    `Traceability gate PASSED: ${rows.length}/${catalog.requirements.length} Phase 1 requirements verified -> docs/traceability/phase1-traceability-matrix.md`
  );
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  main();
}
