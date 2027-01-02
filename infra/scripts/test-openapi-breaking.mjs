#!/usr/bin/env node
/**
 * Automated verification of infra/scripts/check-openapi-breaking.mjs (Sub-Task 1.5.2).
 *
 * Proves the "Done when" contract: renaming a field breaks the pipeline before it breaks the screen.
 */

import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { createRequire } from 'node:module';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { detectBreakingChanges } from './check-openapi-breaking.mjs';

const __dirname = dirname(fileURLToPath(import.meta.url));
const repoRoot = resolve(__dirname, '../..');
const requireFromFrontend = createRequire(resolve(repoRoot, 'frontend/package.json'));
const YAML = requireFromFrontend('yaml');

const baselineText = readFileSync(resolve(repoRoot, 'docs/api/openapi.yaml'), 'utf8');
const baseline = YAML.parse(baselineText);

// 1. Identical spec -> 0 breaking changes.
assert.deepEqual(detectBreakingChanges(baseline, YAML.parse(baselineText)), []);

// 2. Non-breaking additive optional field -> 0 breaking changes.
const additive = YAML.parse(baselineText);
additive.components.schemas.TrackView.properties.operatorNote = {
  type: 'string',
  nullable: true,
};
assert.deepEqual(detectBreakingChanges(baseline, additive), []);

// 3. Renaming a field (pressureAltitudeFeet -> baroAltitudeFeet) -> MUST FAIL.
const renamed = YAML.parse(baselineText);
const oldProp = renamed.components.schemas.TrackView.properties.pressureAltitudeFeet;
delete renamed.components.schemas.TrackView.properties.pressureAltitudeFeet;
renamed.components.schemas.TrackView.properties.baroAltitudeFeet = oldProp;
const renameIssues = detectBreakingChanges(baseline, renamed);
assert.ok(
  renameIssues.some((msg) => msg.includes('TrackView.pressureAltitudeFeet')),
  `Expected breaking change for renamed TrackView.pressureAltitudeFeet, got: ${JSON.stringify(renameIssues)}`
);

// 4. Removing an enum value -> MUST FAIL.
const removedEnum = YAML.parse(baselineText);
removedEnum.components.schemas.DataProvenance.enum = ['LIVE', 'SIMULATED'];
const enumIssues = detectBreakingChanges(baseline, removedEnum);
assert.ok(
  enumIssues.some((msg) => msg.includes("Removed enum value 'REPLAY'")),
  `Expected breaking change for removed enum value REPLAY, got: ${JSON.stringify(enumIssues)}`
);

// 5. Removing an endpoint -> MUST FAIL.
const removedPath = YAML.parse(baselineText);
delete removedPath.paths['/api/v1/feeds/status'];
const pathIssues = detectBreakingChanges(baseline, removedPath);
assert.ok(
  pathIssues.some((msg) => msg.includes("Removed API path '/api/v1/feeds/status'")),
  `Expected breaking change for removed path, got: ${JSON.stringify(pathIssues)}`
);

// 6. A request field that nobody reads any more -> 0 breaking changes (Sub-Task 3.6.1).
const lessToSend = YAML.parse(baselineText);
const note = lessToSend.components.schemas.ShiftNoteRequest;
delete note.properties.text;
note.required = note.required.filter((name) => name !== 'text');
assert.deepEqual(detectBreakingChanges(baseline, lessToSend), []);

// 7. Renaming a required request field -> MUST FAIL, because clients do not send the new name.
const renamedRequest = YAML.parse(baselineText);
const renamedNote = renamedRequest.components.schemas.ShiftNoteRequest;
renamedNote.properties.remark = renamedNote.properties.text;
delete renamedNote.properties.text;
renamedNote.required = renamedNote.required.map((name) => (name === 'text' ? 'remark' : name));
assert.deepEqual(detectBreakingChanges(baseline, renamedRequest), [
  "Requests now need the property 'ShiftNoteRequest.remark'",
]);

console.log('test-openapi-breaking.mjs: all 7 assertions passed.');
