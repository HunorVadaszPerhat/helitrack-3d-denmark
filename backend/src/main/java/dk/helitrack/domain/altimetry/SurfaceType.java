package dk.helitrack.domain.altimetry;

/** Underlying surface classification for height-above-ground (AGL) calculation (Sub-Task 2.4.4). */
public enum SurfaceType {
  /** Danish landmass sampled from the coarse terrain grid. */
  LAND,
  /** Open sea or coastal water treated strictly as 0 m / 0 ft Mean Sea Level. */
  WATER
}
