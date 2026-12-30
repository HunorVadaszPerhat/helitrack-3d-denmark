# ADR 0010 — ASTERIX Decoder Strategy (Own Definition-Driven Parser)

- **Status:** Accepted
- **Date:** 2026-12-30
- **Sub-task:** 3.2.3 — ASTERIX framework

## Context
HeliTrack must ingest EUROCONTROL ASTERIX Category 021 (ADS-B, edition 2.7) and Category 048 (Monoradar, edition 1.32) over UDP multicast and emit Category 062 (System Track, edition 1.21) for external displays, while surviving hostile or malformed binary input in an isolated surveillance gateway process (`HT-SUR-02`).

## Options Considered
1. **Own definition-driven parser in pure Java 25** built directly from published EUROCONTROL UAP (User Application Profile) tables and machine-readable item definitions.
2. **Third-party C/C++ or Java ASTERIX library** (e.g., `libasterix` via JNI/FFM or community Maven wrappers).

## Decision
Build our **own definition-driven ASTERIX parser in pure Java 25** (`dk.helitrack.domain.asterix`), driven by machine-readable category definition files (`cat021-ed2.7.def`, `cat048-ed1.32.def`, `cat062-ed1.21.def`) and executed inside a dedicated standalone gateway entry point (`dk.helitrack.gateway.SurveillanceGatewayMain`).

## Rationale
- **Memory safety & fuzz resilience:** Pure Java 25 bytecode eliminates buffer overflows, use-after-free bugs, and native segfaults when processing untrusted UDP multicast packets (`10,000,000` fuzzed packets with zero crash or hang).
- **Exact edition control:** EUROCONTROL updates UAPs per edition; declarative `.def` files make adding or updating an item or edition an inspectable, diffable data change rather than hunting through opaque binary bindings.
- **Air-gapped supply chain:** Zero extra native or transitive dependencies to audit, mirror, and package in Zarf (Feature 3.7).
- **Traceability:** Every decoded field and safety bound (`MAX_FSPEC_BYTES`, `MAX_EXTENDED_OCTETS`, strict cursor progress) is directly inspectable for the DO-278A assurance case (Feature 3.9).

## Consequences
- We own unit and golden-capture tests for each item we decode (verified against the 21-byte Cat 062 golden vector in `3.2.5` and independent captures in `3.2.4`).
- Unknown categories and unknown/unmapped FRNs are skipped safely with structured diagnostics rather than throwing unhandled exceptions.
