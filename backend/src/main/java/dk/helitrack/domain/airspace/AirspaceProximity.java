package dk.helitrack.domain.airspace;

/** 3D spatial classification of an aircraft relative to an airspace volume (Sub-Task 2.5.3). */
public enum AirspaceProximity {
  /** Horizontally inside (or on the boundary via ST_Intersects) AND vertically within limits. */
  INSIDE,
  /** Horizontally outside but within the geography approach buffer (ST_DWithin) AND vertically inside. */
  APPROACHING,
  /** Horizontally inside (or on the boundary) but vertically above the upper limit. */
  ABOVE,
  /** Horizontally inside (or on the boundary) but vertically below the lower limit. */
  BELOW,
  /** Outside horizontal bounds/buffer or vertically separated outside the polygon. */
  OUTSIDE
}
