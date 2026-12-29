package dk.helitrack.domain.model;

/**
 * Origin classification that travels with every surveillance report from ingest to operator screen
 * (Design Rules 3 and 6; HT-SIM-02).
 */
public enum DataProvenance {
  /** Live operational or research surveillance feed (e.g., OpenSky or local 1090ES receiver). */
  LIVE,

  /** Synthetic telemetry emitted by the HeliTrack traffic simulator (always labelled SIMULATED). */
  SIMULATED,

  /** Historical event replayed inside an isolated investigation session (Feature 3.1). */
  REPLAY
}
