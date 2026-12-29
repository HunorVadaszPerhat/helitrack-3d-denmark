package dk.helitrack.adapter.in.opensky;

/**
 * Provides thread-safe OpenSky Network OAuth2 bearer access tokens to surveillance feed clients
 * (Sub-Task 1.3.1).
 */
public interface OpenSkyTokenProvider {

  /**
   * Returns a valid bearer token value, sharing one cached token across threads and proactively
   * refreshing before expiry.
   */
  String getAccessToken();

  /**
   * Invalidates the cached token only if it still matches {@code rejectedToken}, forcing the next
   * caller to fetch a fresh token without clobbering a token already refreshed by another thread.
   */
  void invalidate(String rejectedToken);
}
