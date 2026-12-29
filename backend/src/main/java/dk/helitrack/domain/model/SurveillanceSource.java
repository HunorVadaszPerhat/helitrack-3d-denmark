package dk.helitrack.domain.model;

import java.util.Locale;

/**
 * Identifies the surveillance sensor or feed that produced a report, together with its {@link
 * DataProvenance} (live, simulated, or replay).
 */
public record SurveillanceSource(String sourceId, DataProvenance provenance) {

  public SurveillanceSource {
    if (sourceId == null || sourceId.isBlank()) {
      throw new DomainValidationException(
          RejectionCause.INVALID_SOURCE, "SurveillanceSource sourceId must not be blank");
    }
    if (provenance == null) {
      throw new DomainValidationException(
          RejectionCause.INVALID_SOURCE, "SurveillanceSource provenance must not be null");
    }
    sourceId = sourceId.trim().toLowerCase(Locale.ROOT);
  }

  public static SurveillanceSource live(String sourceId) {
    return new SurveillanceSource(sourceId, DataProvenance.LIVE);
  }

  public static SurveillanceSource simulated(String sourceId) {
    return new SurveillanceSource(sourceId, DataProvenance.SIMULATED);
  }

  public static SurveillanceSource replay(String sourceId) {
    return new SurveillanceSource(sourceId, DataProvenance.REPLAY);
  }

  public boolean isSimulated() {
    return provenance == DataProvenance.SIMULATED;
  }
}
