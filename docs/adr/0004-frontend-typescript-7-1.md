# ADR-0004: TypeScript 7.1.2 with `oxlint` and `orval` for the Operator Frontend

- **Status:** Accepted
- **Date:** 2026-12-29
- **Feature:** 1.1 (Engineering foundation and local infrastructure)
- **Linked Requirements:** `HT-PLT-03`

## Context

The HeliTrack operator web interface combines React `19.3.1`, Vite `8.4.6`, CesiumJS `1.148.1` + Resium `1.29.0` (3D Danish airspace globe), and Three.js `r187` + React Three Fiber `9.8.2` (3D helicopter attitude inspector), consuming a typed OpenAPI client generated from the backend contract (Sub-Task 1.5.2).

The original brief listed TypeScript 5.7. Baseline verification on 29 December 2026 showed that:
- TypeScript 5.7 was last patched in January 2025.
- Vite 8.4.6's React template already ships TypeScript `7.1.2`.
- `typescript-eslint` does not yet support TypeScript 7.x.
- React Three Fiber `9.8.2` requires React `< 19.4` (so React is pinned at `19.3.1`).
- The full frontend baseline (React 19.3.1, TypeScript 7.1.2, Vite 8.4.6, CesiumJS 1.148.1, Resium 1.29.0, Three.js r187, React Three Fiber 9.8.2) was installed, type-checked, and built together cleanly, with OpenAPI client generation verified using `orval`.

## Decision

Standardize the frontend toolchain on:
- **TypeScript `7.1.2`** in strict mode.
- **`oxlint`** for static linting in place of `typescript-eslint`.
- **`orval`** for OpenAPI-to-TypeScript client generation (with isolated `openapi-typescript` as a documented fallback if needed).
- **React `19.3.1`** pinned below `19.4` until React Three Fiber explicitly supports newer React minors.

## Rejected Options

1. **TypeScript 5.7 (original brief):**
   - *Why rejected:* Unpatched since January 2025 and misaligned with Vite 8's default React template. Downgrading a greenfield repository to an unmaintained compiler creates immediate upgrade debt before Feature 1.5 even starts.
2. **ESLint with `typescript-eslint`:**
   - *Why rejected:* Does not accept TypeScript 7.x yet; forcing it would require pinning an obsolete TypeScript compiler or weakening type-aware checks. `oxlint` runs cleanly alongside TypeScript 7.1.2 with significantly faster CI execution.
3. **Hand-written `fetch` DTOs without OpenAPI code generation:**
   - *Why rejected:* Allows backend field renames to pass backend tests and break the operator screen at runtime, violating Sub-Task `1.5.2`'s contract gate (*renaming a field breaks the pipeline before it breaks the screen*).
4. **Upgrading React floating to `^19.x`:**
   - *Why rejected:* React 19.4 would break React Three Fiber `9.8.2`'s peer dependency range. Pinning exact versions and upgrading only in one planned step per gate avoids lock-step breakage.

## Consequences

- **Positive:** Fast native-speed type checking (TypeScript 7.1.2) and linting (`oxlint`), verified to build cleanly with CesiumJS 1.148.1 and Three.js r187.
- **Positive:** Breaking API changes fail CI automatically via `orval`-generated client types.
- **Trade-off:** Any third-party TypeScript tool that still expects the legacy TypeScript 5.x compiler API must be isolated in its own directory or replaced (handled by selecting `oxlint` and `orval`).
- **Trade-off:** React stays held at `19.3.1` until Gate `G2` / `G3` upgrade reviews confirm React Three Fiber compatibility.

## Traceability

- Governs frontend scaffolding in Feature `1.5` (`1.5.2` OpenAPI client generation, `1.5.3` React/Vite/TypeScript shell), Feature `1.6` (CesiumJS/Resium), and Feature `2.8` (Three.js/React Three Fiber).
- Re-evaluated at Gate `G1` and Gate `G2` version-review checkpoints.
