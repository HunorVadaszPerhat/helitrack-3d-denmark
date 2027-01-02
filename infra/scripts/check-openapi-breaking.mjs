#!/usr/bin/env node
/**
 * Detects breaking changes between two OpenAPI 3.0 YAML specifications (Sub-Tasks 1.5.2 and 3.6.1).
 *
 * Usage:
 *   node infra/scripts/check-openapi-breaking.mjs <baseline.yaml> <candidate.yaml>
 *   node infra/scripts/check-openapi-breaking.mjs            # compares git HEAD vs docs/api/openapi.yaml
 *
 * Exit codes:
 *   0 - No breaking changes detected
 *   1 - One or more breaking changes detected (fails the pipeline before it breaks the screen)
 */

import { execFileSync } from 'node:child_process';
import { readFileSync } from 'node:fs';
import { createRequire } from 'node:module';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const __dirname = dirname(fileURLToPath(import.meta.url));
const repoRoot = resolve(__dirname, '../..');
const requireFromFrontend = createRequire(resolve(repoRoot, 'frontend/package.json'));
const YAML = requireFromFrontend('yaml');

export function detectBreakingChanges(baseline, candidate) {
  const issues = [];

  const basePaths = baseline?.paths ?? {};
  const candPaths = candidate?.paths ?? {};

  // 1. Paths, HTTP methods, parameters, and response status codes.
  for (const [pathKey, basePathItem] of Object.entries(basePaths)) {
    const candPathItem = candPaths[pathKey];
    if (!candPathItem) {
      issues.push(`Removed API path '${pathKey}'`);
      continue;
    }

    for (const method of ['get', 'post', 'put', 'patch', 'delete']) {
      if (!basePathItem?.[method]) continue;
      const baseOp = basePathItem[method];
      const candOp = candPathItem[method];
      if (!candOp) {
        issues.push(`Removed operation '${method.toUpperCase()} ${pathKey}'`);
        continue;
      }

      // Query/path parameters: removing an existing parameter or adding a new required parameter is breaking.
      const baseParams = indexParams(baseOp.parameters);
      const candParams = indexParams(candOp.parameters);

      for (const [pKey, baseParam] of baseParams.entries()) {
        const candParam = candParams.get(pKey);
        if (!candParam) {
          issues.push(`Removed parameter '${pKey}' on ${method.toUpperCase()} ${pathKey}`);
          continue;
        }
        if (!baseParam.required && candParam.required) {
          issues.push(`Parameter '${pKey}' became required on ${method.toUpperCase()} ${pathKey}`);
        }
      }
      for (const [pKey, candParam] of candParams.entries()) {
        if (!baseParams.has(pKey) && candParam.required) {
          issues.push(`Added new required parameter '${pKey}' on ${method.toUpperCase()} ${pathKey}`);
        }
      }

      // Response codes: removing an existing documented response code is breaking.
      const baseResponses = baseOp.responses ?? {};
      const candResponses = candOp.responses ?? {};
      for (const statusCode of Object.keys(baseResponses)) {
        if (!candResponses[statusCode]) {
          issues.push(`Removed response '${statusCode}' on ${method.toUpperCase()} ${pathKey}`);
        }
      }
    }
  }

  // 2. Component schemas: removed schemas, removed/renamed properties, type changes, removed enum values.
  const baseSchemas = baseline?.components?.schemas ?? {};
  const candSchemas = candidate?.components?.schemas ?? {};
  const baseUse = schemaUse(baseline);
  const candUse = schemaUse(candidate);

  for (const [schemaName, baseSchema] of Object.entries(baseSchemas)) {
    const candSchema = candSchemas[schemaName];
    // The server ignores what it does not know, so a request may still carry what nobody reads.
    const onlySent = baseUse.sent.has(schemaName) && !baseUse.received.has(schemaName);
    if (!candSchema) {
      if (onlySent) continue;
      issues.push(`Removed component schema '${schemaName}'`);
      continue;
    }

    if (baseSchema.type && candSchema.type && baseSchema.type !== candSchema.type) {
      issues.push(
        `Changed type of schema '${schemaName}' from '${baseSchema.type}' to '${candSchema.type}'`
      );
      continue;
    }

    // Enum values: removing any previously allowed value breaks clients.
    if (Array.isArray(baseSchema.enum)) {
      const candEnums = new Set(Array.isArray(candSchema.enum) ? candSchema.enum : []);
      for (const val of baseSchema.enum) {
        if (!candEnums.has(val)) {
          issues.push(`Removed enum value '${val}' from schema '${schemaName}'`);
        }
      }
    }

    // Object properties: removing or renaming any property, changing its type/$ref, or making a non-nullable property nullable.
    const baseProps = baseSchema.properties ?? {};
    const candProps = candSchema.properties ?? {};
    for (const [propName, baseProp] of Object.entries(baseProps)) {
      const candProp = candProps[propName];
      if (!candProp) {
        if (onlySent) continue;
        issues.push(`Removed or renamed property '${schemaName}.${propName}'`);
        continue;
      }
      if (baseProp.$ref !== candProp.$ref) {
        issues.push(
          `Changed $ref of '${schemaName}.${propName}' from '${baseProp.$ref ?? 'none'}' to '${candProp.$ref ?? 'none'}'`
        );
      }
      if (baseProp.type !== candProp.type) {
        issues.push(
          `Changed type of '${schemaName}.${propName}' from '${baseProp.type}' to '${candProp.type}'`
        );
      }
      if (!baseProp.nullable && candProp.nullable) {
        issues.push(`Property '${schemaName}.${propName}' became nullable`);
      }
    }

    // Required response fields becoming optional can break strict TypeScript consumers.
    const baseRequired = new Set(Array.isArray(baseSchema.required) ? baseSchema.required : []);
    const candRequired = new Set(Array.isArray(candSchema.required) ? candSchema.required : []);
    for (const reqField of baseRequired) {
      if (!candRequired.has(reqField) && candProps[reqField] && !onlySent) {
        issues.push(`Required property '${schemaName}.${reqField}' became optional`);
      }
    }

    // A client that exists does not send a field that is required only from now on.
    if (candUse.sent.has(schemaName)) {
      for (const reqField of candRequired) {
        if (!baseRequired.has(reqField)) {
          issues.push(`Requests now need the property '${schemaName}.${reqField}'`);
        }
      }
    }
  }

  return issues;
}

/** Which schemas are in request bodies, and which ones are in responses, also through others. */
function schemaUse(spec) {
  const sent = new Set();
  const received = new Set();
  const visit = (node, found) => {
    if (node === null || typeof node !== 'object') return;
    if (typeof node.$ref === 'string') {
      const [, kind, name] = /^#\/components\/(\w+)\/(.+)$/.exec(node.$ref) ?? [];
      if (kind === 'schemas' && !found.has(name)) {
        found.add(name);
        visit(spec.components?.schemas?.[name], found);
      } else if (kind && kind !== 'schemas') {
        visit(spec.components?.[kind]?.[name], found);
      }
    }
    Object.values(node).forEach((child) => visit(child, found));
  };
  for (const pathItem of Object.values(spec?.paths ?? {})) {
    for (const operation of Object.values(pathItem ?? {})) {
      visit(operation?.requestBody, sent);
      visit(operation?.responses, received);
    }
  }
  return { sent, received };
}

function indexParams(params) {
  const map = new Map();
  if (!Array.isArray(params)) return map;
  for (const p of params) {
    if (p?.name && p?.in) {
      map.set(`${p.in}:${p.name}`, p);
    }
  }
  return map;
}

function loadBaselineFromGit(specRelativePath) {
  try {
    const text = execFileSync('git', ['show', `HEAD:${specRelativePath}`], {
      cwd: repoRoot,
      encoding: 'utf8',
      stdio: ['ignore', 'pipe', 'pipe'],
    });
    return YAML.parse(text);
  } catch {
    return null; // Spec does not exist in HEAD yet (first commit introducing the spec).
  }
}

function main() {
  const args = process.argv.slice(2);
  let baseline;
  let candidate;

  if (args.length === 2) {
    baseline = YAML.parse(readFileSync(args[0], 'utf8'));
    candidate = YAML.parse(readFileSync(args[1], 'utf8'));
  } else if (args.length === 0) {
    const relPath = 'docs/api/openapi.yaml';
    baseline = loadBaselineFromGit(relPath);
    candidate = YAML.parse(readFileSync(resolve(repoRoot, relPath), 'utf8'));
    if (!baseline) {
      console.log('OpenAPI baseline not in git HEAD yet; skipping diff check.');
      process.exit(0);
    }
  } else {
    console.error('Usage: check-openapi-breaking.mjs [<baseline.yaml> <candidate.yaml>]');
    process.exit(2);
  }

  const issues = detectBreakingChanges(baseline, candidate);
  if (issues.length > 0) {
    console.error('BREAKING OpenAPI changes detected:');
    for (const issue of issues) {
      console.error(`  - ${issue}`);
    }
    process.exit(1);
  }
  console.log('OpenAPI breaking-change check passed (0 breaking changes).');
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  main();
}
