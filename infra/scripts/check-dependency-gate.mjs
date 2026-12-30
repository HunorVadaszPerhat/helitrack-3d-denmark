#!/usr/bin/env node
/**
 * Dependency vulnerability quality gate (Sub-Task 1.7.2).
 *
 * Scans Maven POMs and npm lockfiles against known critical CVE ranges (supplementing Trivy and
 * npm audit in GitHub Actions) so a branch introducing a known-vulnerable library is blocked
 * locally and in CI before merge.
 */

import { readFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const __dirname = dirname(fileURLToPath(import.meta.url));
const repoRoot = resolve(__dirname, '../..');

const KNOWN_CRITICAL_MAVEN = [
  {
    groupId: 'org.apache.logging.log4j',
    artifactId: 'log4j-core',
    vulnerablePattern: /^2\.(0|1|2|3|4|5|6|7|8|9|10|11|12|13|14|15|16)\./,
    cve: 'CVE-2021-44228 (Log4Shell, CRITICAL)',
  },
  {
    groupId: 'com.fasterxml.jackson.core',
    artifactId: 'jackson-databind',
    vulnerablePattern: /^2\.(9|10|11|12)\./,
    cve: 'CVE-2022-42003 (Jackson DoS, HIGH/CRITICAL)',
  },
];

const KNOWN_CRITICAL_NPM = [
  {
    name: 'lodash',
    vulnerablePattern: /^4\.17\.(0|1|2|3|4|5|6|7|8|9|10|11|12|13|14|15|16|17|18|19|20)$/,
    cve: 'CVE-2020-8203 / CVE-2021-23337 (Prototype Pollution / Command Injection, HIGH)',
  },
  {
    name: 'yaml',
    vulnerablePattern: /^2\.(0|1|2|3|4|5|6|7|8)\./,
    cve: 'GHSA-48c2-rrv3-qjmp (Stack Overflow via deeply nested YAML, MODERATE)',
  },
];

export function scanMavenPomText(pomXml) {
  const findings = [];
  const depRegex = /<dependency>([\s\S]*?)<\/dependency>/g;
  let match;
  while ((match = depRegex.exec(pomXml)) !== null) {
    const block = match[1];
    const groupId = /<groupId>\s*([^<\s]+)\s*<\/groupId>/.exec(block)?.[1] ?? '';
    const artifactId = /<artifactId>\s*([^<\s]+)\s*<\/artifactId>/.exec(block)?.[1] ?? '';
    const version = /<version>\s*([^<\s]+)\s*<\/version>/.exec(block)?.[1] ?? '';
    for (const rule of KNOWN_CRITICAL_MAVEN) {
      if (
        groupId === rule.groupId &&
        artifactId === rule.artifactId &&
        rule.vulnerablePattern.test(version)
      ) {
        findings.push(`Maven ${groupId}:${artifactId}:${version} -> ${rule.cve}`);
      }
    }
  }
  return findings;
}

export function scanNpmLockJson(lockObj) {
  const findings = [];
  const packages = lockObj?.packages ?? {};
  for (const [pkgPath, meta] of Object.entries(packages)) {
    if (!meta?.version) continue;
    const parts = pkgPath.split('node_modules/');
    const pkgName = parts[parts.length - 1];
    if (!pkgName) continue;
    for (const rule of KNOWN_CRITICAL_NPM) {
      if (pkgName === rule.name && rule.vulnerablePattern.test(meta.version)) {
        findings.push(`npm ${pkgName}@${meta.version} -> ${rule.cve}`);
      }
    }
  }
  return findings;
}

function main() {
  const pomText = readFileSync(resolve(repoRoot, 'backend/pom.xml'), 'utf8');
  const lockObj = JSON.parse(readFileSync(resolve(repoRoot, 'frontend/package-lock.json'), 'utf8'));

  const findings = [...scanMavenPomText(pomText), ...scanNpmLockJson(lockObj)];
  if (findings.length > 0) {
    console.error('QUALITY GATE BLOCKED: Known-vulnerable dependencies detected:');
    for (const finding of findings) {
      console.error(`  - ${finding}`);
    }
    process.exit(1);
  }
  console.log('Dependency quality gate PASSED (0 known-vulnerable libraries).');
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  main();
}
