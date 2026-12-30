package dk.helitrack.domain.airspace;

/** ICAO airspace classification (Sub-Task 2.5.1). */
public enum AirspaceClass {
  A,
  B,
  C,
  D,
  E,
  F,
  G,
  /** Special-use volumes (restricted, danger, military) outside ICAO A–G classes. */
  UNCLASSIFIED
}
