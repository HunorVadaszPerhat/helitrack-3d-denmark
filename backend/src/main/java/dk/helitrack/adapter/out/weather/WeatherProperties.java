package dk.helitrack.adapter.out.weather;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration for regional weather ingest (Sub-Task 2.4.1).
 *
 * <p>Supports {@code source=local} (offline stand-in, default for local dev and CI) and {@code
 * source=dmi} (live DMI Open Data MetObs API v2 — no API key required since 2 December 2025).
 */
@ConfigurationProperties(prefix = "helitrack.weather")
public class WeatherProperties {

  private String source = "local";
  private String dmiBaseUrl =
      "https://opendataapi.dmi.dk/v2/metObs/collections/observation/items";
  private Duration connectTimeout = Duration.ofSeconds(5);
  private Duration readTimeout = Duration.ofSeconds(10);
  private double localQnhHpa = 1013.25;

  public String getSource() {
    return source;
  }

  public void setSource(String source) {
    this.source = source;
  }

  public String getDmiBaseUrl() {
    return dmiBaseUrl;
  }

  public void setDmiBaseUrl(String dmiBaseUrl) {
    this.dmiBaseUrl = dmiBaseUrl;
  }

  public Duration getConnectTimeout() {
    return connectTimeout;
  }

  public void setConnectTimeout(Duration connectTimeout) {
    this.connectTimeout = connectTimeout;
  }

  public Duration getReadTimeout() {
    return readTimeout;
  }

  public void setReadTimeout(Duration readTimeout) {
    this.readTimeout = readTimeout;
  }

  public double getLocalQnhHpa() {
    return localQnhHpa;
  }

  public void setLocalQnhHpa(double localQnhHpa) {
    this.localQnhHpa = localQnhHpa;
  }
}
