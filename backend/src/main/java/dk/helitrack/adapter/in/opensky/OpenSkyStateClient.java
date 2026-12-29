package dk.helitrack.adapter.in.opensky;

/** Typed client contract for polling state vectors from OpenSky Network {@code /states/all}. */
public interface OpenSkyStateClient {

  /** Polls the configured default Danish bounding box. */
  OpenSkyPollResult fetchStates();

  /** Polls an explicit WGS-84 bounding box. */
  OpenSkyPollResult fetchStates(GeoBoundingBox boundingBox);
}
