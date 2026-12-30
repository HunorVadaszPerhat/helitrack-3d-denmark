#!/usr/bin/env node
/**
 * Detects breaking changes between two OpenAPI 3.0 YAML specifications (Sub-Task 1.5.2).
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

  for (const [schemaName, baseSchema] of Object.entries(baseSchemas)) {
    const candSchema = candSchemas[schemaName];
    if (!candSchema) {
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
      if (!candRequired.has(reqField) && candProps[reqField]) {
        issues.push(`Required property '${schemaName}.${reqField}' became optional`);
      }
    }
  }

  return issues;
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
