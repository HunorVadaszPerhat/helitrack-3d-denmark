package dk.helitrack.adapter.in.opensky;

import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Configuration properties for the OpenSky Network {@code /states/all} REST client (1.3.2). */
@ConfigurationProperties(prefix = "helitrack.opensky.api")
public record OpenSkyApiProperties(
    URI baseUrl,
    String sourceId,
    boolean extended,
    double minLat,
    double maxLat,
    double minLon,
    double maxLon,
    Duration connectTimeout,
    Duration readTimeout) {

  public static final URI DEFAULT_BASE_URL = URI.create("https://opensky-network.org/api");
  public static final String DEFAULT_SOURCE_ID = "opensky-live";
  public static final Duration DEFAULT_CONNECT_TIMEOUT = Duration.ofSeconds(5);
  public static final Duration DEFAULT_READ_TIMEOUT = Duration.ofSeconds(10);

  public OpenSkyApiProperties {
    baseUrl = baseUrl != null ? baseUrl : DEFAULT_BASE_URL;
    sourceId = (sourceId == null || sourceId.isBlank()) ? DEFAULT_SOURCE_ID : sourceId.trim();
    connectTimeout = connectTimeout != null ? connectTimeout : DEFAULT_CONNECT_TIMEOUT;
    readTimeout = readTimeout != null ? readTimeout : DEFAULT_READ_TIMEOUT;

    if (!baseUrl.isAbsolute()) {
      throw new IllegalArgumentException("helitrack.opensky.api.base-url must be absolute");
    }
    if (connectTimeout.isZero() || connectTimeout.isNegative()) {
      throw new IllegalArgumentException("helitrack.opensky.api.connect-timeout must be positive");
    }
    if (readTimeout.isZero() || readTimeout.isNegative()) {
      throw new IllegalArgumentException("helitrack.opensky.api.read-timeout must be positive");
    }
    // Validate the configured bounding box eagerly at startup.
    new GeoBoundingBox(minLat, maxLat, minLon, maxLon);
  }

  /** Returns the validated configured geographic bounding box. */
  public GeoBoundingBox boundingBox() {
    return new GeoBoundingBox(minLat, maxLat, minLon, maxLon);
  }
}
