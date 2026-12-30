# HeliTrack 3D Denmark — Phase 1 Requirements Traceability Matrix

Generated automatically by `infra/scripts/generate-traceability-matrix.mjs` (2026-12-30T11:25:19Z).

| Requirement | Feature | Proven by | Evidence | Result |
|---|---|---|---|---|
| `HT-PLT-01` | 1.1 | Test | compose.yaml, .github/workflows/ci.yml, backend/src/test/java/dk/helitrack/HeliTrackApplicationTests.java | **ACCEPTED** |
| `HT-PLT-02` | 1.1 | Inspection | .githooks/pre-commit, infra/scripts/scan-staged-secrets.py, .gitleaks.toml | **ACCEPTED** |
| `HT-PLT-03` | 1.1 | Inspection | docs/adr/0001-monorepo-repository-shape.md, docs/adr/0002-event-platform-apache-kafka-4-4.md, docs/adr/0003-spatial-database-postgresql-17-postgis-3-7.md, docs/adr/0004-frontend-typescript-7-1.md | **ACCEPTED** |
| `HT-DOM-01` | 1.2 | Test | OpenSkyStateClientTest (7 tests), SpatialSchemaMigrationTest (4 tests), AviationValueObjectsTest (48 tests), TrackStateAndTimeRulesTest (14 tests) | **PASSED** |
| `HT-DOM-02` | 1.2 | Test | OpenSkyStateClientTest (7 tests), SpatialSchemaMigrationTest (4 tests), AviationValueObjectsTest (48 tests) | **PASSED** |
| `HT-DOM-03` | 1.2 | Test | TrackStateAndTimeRulesTest (14 tests) | **PASSED** |
| `HT-ING-01` | 1.3 | Test | OpenSkyCreditBudgetSchedulerTest (5 tests) | **PASSED** |
| `HT-ING-02` | 1.3 | Test | HeliTrackApplicationTests (3 tests), OpenSkyFeedHealthTest (4 tests) | **PASSED** |
| `HT-ING-03` | 1.3 | Test | OpenSkyStateClientTest (7 tests) | **PASSED** |
| `HT-SIM-01` | 1.4 | Test | RepeatableSimulationTest (14 tests) | **PASSED** |
| `HT-SIM-02` | 1.4 | Test | AttitudeAndRotorDataTest (11 tests) | **PASSED** |
| `HT-SIM-03` | 1.4 | Demonstration | DanishScenariosTest (2 tests) | **PASSED** |
| `HT-HMI-01` | 1.5 | Test | TrafficList.test.tsx (5 tests) | **PASSED** |
| `HT-HMI-02` | 1.5 | Inspection | TrafficList.test.tsx (5 tests) | **PASSED** |
| `HT-HMI-03` | 1.5 | Test | TracksControllerContractTest (5 tests) | **PASSED** |
| `HT-GEO-01` | 1.6 | Inspection | heightReferenceService.test.ts (3 tests) | **PASSED** |
| `HT-GEO-02` | 1.6 | Test | helicopterGlobe.test.ts (4 tests) | **PASSED** |
| `HT-GEO-03` | 1.6 | Test | renderPerformance.test.ts (3 tests) | **PASSED** |
| `HT-ASR-01` | 1.7 | Test | infra/scripts/generate-traceability-matrix.mjs, infra/scripts/test-traceability-gate.mjs, .github/workflows/ci.yml | **ACCEPTED** |
| `HT-ASR-02` | 1.7 | Inspection | infra/scripts/generate-image-sbom.mjs, infra/scripts/sign-and-verify-sbom.sh, .github/workflows/ci.yml | **ACCEPTED** |
| `HT-ASR-03` | 1.7 | Demonstration | backend/Dockerfile, frontend/Dockerfile, backend/pom.xml, frontend/package-lock.json | **ACCEPTED** |
