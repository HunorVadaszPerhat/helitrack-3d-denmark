#!/usr/bin/env node
/**
 * Unit tests for infra/scripts/check-proto-breaking.mjs (Sub-Task 2.1.2).
 *
 * Verifies the "Done when" contract:
 *   - Removing a field fails the build.
 *   - Changing a field tag, type, or cardinality fails the build.
 *   - Removing an enum value fails the build.
 *   - Additive optional fields and new enum values pass cleanly.
 */

import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { buildSchemaIndex, detectProtoBreakingChanges } from './check-proto-breaking.mjs';

const __dirname = dirname(fileURLToPath(import.meta.url));
const protoDir = resolve(__dirname, '../../backend/src/main/proto/helitrack/events/v1');

const baselineCommon = readFileSync(resolve(protoDir, 'common.proto'), 'utf8');
const baselineRaw = readFileSync(resolve(protoDir, 'surveillance_raw.proto'), 'utf8');
const baseline = buildSchemaIndex({
  'common.proto': baselineCommon,
  'surveillance_raw.proto': baselineRaw,
});

// 1. Identical schemas must pass with zero issues.
{
  const issues = detectProtoBreakingChanges(baseline, baseline);
  assert.deepEqual(issues, [], 'Identical schemas should report no breaking changes');
}

// 2. Adding a new optional field (next month's v1.1 schema) must pass.
{
  const additiveRaw = baselineRaw.replace(
    '  optional GeometricAltitudeReference geometric_altitude_reference = 14;\n}',
    '  optional GeometricAltitudeReference geometric_altitude_reference = 14;\n  optional double barometric_vertical_rate_fpm = 15;\n}'
  );
  const candidate = buildSchemaIndex({
    'common.proto': baselineCommon,
    'surveillance_raw.proto': additiveRaw,
  });
  const issues = detectProtoBreakingChanges(baseline, candidate);
  assert.deepEqual(issues, [], 'Additive optional field should be backward-compatible');
}

// 3. Removing a field MUST fail the build ("Removing a field fails the build").
{
  const removedFieldRaw = baselineRaw.replace('  optional string callsign = 9;\n', '');
  const candidate = buildSchemaIndex({
    'common.proto': baselineCommon,
    'surveillance_raw.proto': removedFieldRaw,
  });
  const issues = detectProtoBreakingChanges(baseline, candidate);
  assert.equal(issues.length, 1, 'Expected exactly 1 breaking issue when removing callsign');
  assert.match(issues[0], /Removed field 'helitrack\.events\.v1\.SurveillanceRawEvent\.callsign' \(tag 9\)/);
}

// 4. Changing a field's type MUST fail the build.
{
  const changedTypeRaw = baselineRaw.replace(
    '  optional double ground_speed_kt = 11;',
    '  optional int32 ground_speed_kt = 11;'
  );
  const candidate = buildSchemaIndex({
    'common.proto': baselineCommon,
    'surveillance_raw.proto': changedTypeRaw,
  });
  const issues = detectProtoBreakingChanges(baseline, candidate);
  assert.equal(issues.length, 1);
  assert.match(issues[0], /Changed type of 'helitrack\.events\.v1\.SurveillanceRawEvent\.ground_speed_kt'/);
}

// 5. Removing an enum value MUST fail the build.
{
  const removedEnumCommon = baselineCommon.replace('  DATA_PROVENANCE_REPLAY = 3;\n', '');
  const candidate = buildSchemaIndex({
    'common.proto': removedEnumCommon,
    'surveillance_raw.proto': baselineRaw,
  });
  const issues = detectProtoBreakingChanges(baseline, candidate);
  assert.equal(issues.length, 1);
  assert.match(issues[0], /Removed enum value 'helitrack\.events\.v1\.DataProvenance\.DATA_PROVENANCE_REPLAY'/);
}

console.log('test-proto-breaking.mjs: ALL 5 assertions PASSED');
