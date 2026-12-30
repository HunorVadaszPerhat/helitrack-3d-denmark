#!/usr/bin/env node
/**
 * Detects backward-incompatible changes between two sets of Protobuf (.proto) event schemas
 * (Sub-Task 2.1.2, ADR-0006).
 *
 * Usage:
 *   node infra/scripts/check-proto-breaking.mjs <baseline-dir> <candidate-dir>
 *   node infra/scripts/check-proto-breaking.mjs   # compares git HEAD vs backend/src/main/proto
 *
 * Exit codes:
 *   0 - All changes are backward-compatible (or no baseline schemas exist yet in git HEAD)
 *   1 - One or more breaking changes detected (fails CI before breaking existing consumers)
 */

import { execFileSync } from 'node:child_process';
import { readdirSync, readFileSync, statSync } from 'node:fs';
import { dirname, join, relative, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const __dirname = dirname(fileURLToPath(import.meta.url));
const repoRoot = resolve(__dirname, '../..');
const DEFAULT_PROTO_REL_DIR = 'backend/src/main/proto';

/**
 * Strips C-style line (`//`) and block (`/* ... *\/`) comments while preserving line structure.
 */
function stripComments(source) {
  return source
    .replace(/\/\*[\s\S]*?\*\//g, '')
    .replace(/\/\/[^\n]*/g, '');
}

/**
 * Parses a `.proto` file into a normalized structural model of packages, messages, fields, and enums.
 */
export function parseProtoFile(source, fileLabel = '<memory>') {
  const clean = stripComments(source);
  const pkgMatch = clean.match(/\bpackage\s+([a-zA-Z0-9_.]+)\s*;/);
  const pkg = pkgMatch ? pkgMatch[1] : '';

  const messages = new Map();
  const enums = new Map();

  // Tokenize braces and declarations line-by-line with a scope stack to support nested messages/enums.
  const lines = clean
    .replace(/\{/g, ' {\n')
    .replace(/\}/g, '\n}\n')
    .split('\n')
    .map((line) => line.trim())
    .filter(Boolean);

  const stack = []; // entries: { kind: 'message'|'enum'|'oneof'|'other', fullName: string }

  const currentMessage = () => {
    for (let i = stack.length - 1; i >= 0; i--) {
      if (stack[i].kind === 'message') return messages.get(stack[i].fullName);
    }
    return null;
  };

  const currentEnum = () => {
    const top = stack[stack.length - 1];
    return top && top.kind === 'enum' ? enums.get(top.fullName) : null;
  };

  const qualify = (name) => {
    const prefixParts = [];
    if (pkg) prefixParts.push(pkg);
    for (const entry of stack) {
      if (entry.kind === 'message') prefixParts.push(entry.shortName);
    }
    prefixParts.push(name);
    return prefixParts.join('.');
  };

  for (const line of lines) {
    if (line === '}') {
      stack.pop();
      continue;
    }

    const msgMatch = line.match(/^message\s+([A-Za-z_][A-Za-z0-9_]*)\s*\{$/);
    if (msgMatch) {
      const shortName = msgMatch[1];
      const fullName = qualify(shortName);
      messages.set(fullName, { fullName, file: fileLabel, fieldsByTag: new Map() });
      stack.push({ kind: 'message', shortName, fullName });
      continue;
    }

    const enumMatch = line.match(/^enum\s+([A-Za-z_][A-Za-z0-9_]*)\s*\{$/);
    if (enumMatch) {
      const shortName = enumMatch[1];
      const fullName = qualify(shortName);
      enums.set(fullName, { fullName, file: fileLabel, valuesByName: new Map(), valuesByNumber: new Map() });
      stack.push({ kind: 'enum', shortName, fullName });
      continue;
    }

    const oneofMatch = line.match(/^oneof\s+([A-Za-z_][A-Za-z0-9_]*)\s*\{$/);
    if (oneofMatch) {
      stack.push({ kind: 'oneof', shortName: oneofMatch[1], fullName: oneofMatch[1] });
      continue;
    }

    if (line.endsWith('{')) {
      stack.push({ kind: 'other', shortName: '', fullName: '' });
      continue;
    }

    // Enum value declaration: ENUM_VALUE = 1;
    const activeEnum = currentEnum();
    if (activeEnum) {
      if (/^(option|reserved)\b/.test(line)) continue;
      const valMatch = line.match(/^([A-Za-z_][A-Za-z0-9_]*)\s*=\s*(-?\d+)\s*(?:\[.*\])?\s*;$/);
      if (valMatch) {
        const name = valMatch[1];
        const number = Number(valMatch[2]);
        activeEnum.valuesByName.set(name, number);
        activeEnum.valuesByNumber.set(number, name);
      }
      continue;
    }

    // Message field declaration (including inside oneof): [optional|repeated] <type> <name> = <tag>;
    const activeMsg = currentMessage();
    if (activeMsg) {
      if (/^(option|reserved|extensions)\b/.test(line)) continue;
      // Map field: map<K, V> name = tag;
      const mapMatch = line.match(/^map\s*<\s*([^,>]+)\s*,\s*([^>]+)\s*>\s+([A-Za-z_][A-Za-z0-9_]*)\s*=\s*(\d+)\s*(?:\[.*\])?\s*;$/);
      if (mapMatch) {
        const type = `map<${mapMatch[1].trim()},${mapMatch[2].trim()}>`;
        const name = mapMatch[3];
        const tag = Number(mapMatch[4]);
        activeMsg.fieldsByTag.set(tag, { tag, name, type, repeated: true });
        continue;
      }

      const fieldMatch = line.match(
        /^(?:(optional|repeated|required)\s+)?([A-Za-z_.][A-Za-z0-9_.]*)\s+([A-Za-z_][A-Za-z0-9_]*)\s*=\s*(\d+)\s*(?:\[.*\])?\s*;$/
      );
      if (fieldMatch) {
        const label = fieldMatch[1] ?? 'singular';
        const type = fieldMatch[2];
        const name = fieldMatch[3];
        const tag = Number(fieldMatch[4]);
        activeMsg.fieldsByTag.set(tag, {
          tag,
          name,
          type,
          repeated: label === 'repeated',
        });
      }
    }
  }

  return { messages, enums };
}

/**
 * Merges multiple parsed `.proto` files into a single schema map.
 */
export function buildSchemaIndex(fileContentsByPath) {
  const messages = new Map();
  const enums = new Map();
  for (const [filePath, content] of Object.entries(fileContentsByPath)) {
    const parsed = parseProtoFile(content, filePath);
    for (const [k, v] of parsed.messages) messages.set(k, v);
    for (const [k, v] of parsed.enums) enums.set(k, v);
  }
  return { messages, enums };
}

/**
 * Compares baseline vs candidate Protobuf schema indexes and returns a list of breaking changes.
 */
export function detectProtoBreakingChanges(baselineIndex, candidateIndex) {
  const issues = [];

  // 1. Messages and fields: removing a message, removing/renaming a field, changing tag/type/repeated.
  for (const [msgName, baseMsg] of baselineIndex.messages) {
    const candMsg = candidateIndex.messages.get(msgName);
    if (!candMsg) {
      issues.push(`Removed message '${msgName}'`);
      continue;
    }

    for (const [tag, baseField] of baseMsg.fieldsByTag) {
      const candField = candMsg.fieldsByTag.get(tag);
      if (!candField) {
        issues.push(`Removed field '${msgName}.${baseField.name}' (tag ${tag})`);
        continue;
      }
      if (candField.name !== baseField.name) {
        issues.push(
          `Renamed field tag ${tag} on '${msgName}' from '${baseField.name}' to '${candField.name}'`
        );
      }
      if (candField.type !== baseField.type) {
        issues.push(
          `Changed type of '${msgName}.${baseField.name}' (tag ${tag}) from '${baseField.type}' to '${candField.type}'`
        );
      }
      if (candField.repeated !== baseField.repeated) {
        issues.push(
          `Changed cardinality of '${msgName}.${baseField.name}' (tag ${tag}) from '${baseField.repeated ? 'repeated' : 'singular'}' to '${candField.repeated ? 'repeated' : 'singular'}'`
        );
      }
    }
  }

  // 2. Enums: removing an enum, removing an enum value, or renumbering an enum value.
  for (const [enumName, baseEnum] of baselineIndex.enums) {
    const candEnum = candidateIndex.enums.get(enumName);
    if (!candEnum) {
      issues.push(`Removed enum '${enumName}'`);
      continue;
    }

    for (const [valName, baseNum] of baseEnum.valuesByName) {
      if (!candEnum.valuesByName.has(valName)) {
        issues.push(`Removed enum value '${enumName}.${valName}' (${baseNum})`);
        continue;
      }
      const candNum = candEnum.valuesByName.get(valName);
      if (candNum !== baseNum) {
        issues.push(
          `Renumbered enum value '${enumName}.${valName}' from ${baseNum} to ${candNum}`
        );
      }
    }
  }

  return issues;
}

function readProtoDir(dirPath) {
  const result = {};
  const walk = (current) => {
    for (const entry of readdirSync(current)) {
      const full = join(current, entry);
      const st = statSync(full);
      if (st.isDirectory()) {
        walk(full);
      } else if (entry.endsWith('.proto')) {
        result[relative(dirPath, full)] = readFileSync(full, 'utf8');
      }
    }
  };
  walk(dirPath);
  return result;
}

function readProtoFromGitHead(protoRelDir) {
  const result = {};
  let filesOutput = '';
  try {
    filesOutput = execFileSync(
      'git',
      ['ls-tree', '-r', '--name-only', 'HEAD', protoRelDir],
      { cwd: repoRoot, encoding: 'utf8', stdio: ['ignore', 'pipe', 'pipe'] }
    ).trim();
  } catch {
    return result;
  }

  if (!filesOutput) return result;

  for (const gitPath of filesOutput.split('\n').filter((p) => p.endsWith('.proto'))) {
    const content = execFileSync('git', ['show', `HEAD:${gitPath}`], {
      cwd: repoRoot,
      encoding: 'utf8',
    });
    result[relative(protoRelDir, gitPath)] = content;
  }
  return result;
}

function main() {
  const args = process.argv.slice(2);
  let baselineFiles;
  let candidateFiles;

  if (args.length === 2) {
    baselineFiles = readProtoDir(resolve(args[0]));
    candidateFiles = readProtoDir(resolve(args[1]));
  } else if (args.length === 0) {
    baselineFiles = readProtoFromGitHead(DEFAULT_PROTO_REL_DIR);
    candidateFiles = readProtoDir(resolve(repoRoot, DEFAULT_PROTO_REL_DIR));
    if (Object.keys(baselineFiles).length === 0) {
      console.log(
        `Protobuf backward-compatibility check: no baseline schemas in git HEAD under ${DEFAULT_PROTO_REL_DIR}; validated ${Object.keys(candidateFiles).length} new schema file(s).`
      );
      process.exit(0);
    }
  } else {
    console.error(
      'Usage: node infra/scripts/check-proto-breaking.mjs [<baseline-dir> <candidate-dir>]'
    );
    process.exit(2);
  }

  const baselineIndex = buildSchemaIndex(baselineFiles);
  const candidateIndex = buildSchemaIndex(candidateFiles);
  const issues = detectProtoBreakingChanges(baselineIndex, candidateIndex);

  if (issues.length > 0) {
    console.error('Protobuf backward-compatibility check FAILED:');
    for (const issue of issues) {
      console.error(`  - ${issue}`);
    }
    process.exit(1);
  }

  console.log(
    `Protobuf backward-compatibility check PASSED (${baselineIndex.messages.size} messages, ${baselineIndex.enums.size} enums verified).`
  );
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  main();
}
