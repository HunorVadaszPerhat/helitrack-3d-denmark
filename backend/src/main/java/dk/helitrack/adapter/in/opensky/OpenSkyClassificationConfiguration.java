package dk.helitrack.adapter.in.opensky;

import dk.helitrack.domain.classification.AircraftClassification;
import dk.helitrack.domain.classification.AircraftTypeLookup;
import dk.helitrack.domain.classification.AircraftTypeTable;
import dk.helitrack.domain.classification.HelicopterClassifier;
import dk.helitrack.domain.model.Icao24;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;

/**
 * Spring wiring for helicopter classification (Sub-Task 1.3.4): loads the curated ICAO Doc 8643
 * aircraft type table and wraps {@link HelicopterClassifier} with Micrometer decision metrics.
 */
@Configuration
public class OpenSkyClassificationConfiguration {

  public static final String REFERENCE_TABLE_RESOURCE = "reference/icao-aircraft-types.csv";
  public static final String METRIC_CLASSIFICATION_DECISIONS =
      "helitrack.aircraft.classification.decisions";

  @Bean
  AircraftTypeTable aircraftTypeTable() throws IOException {
    ClassPathResource resource = new ClassPathResource(REFERENCE_TABLE_RESOURCE);
    try (InputStream in = resource.getInputStream()) {
      return AircraftTypeTable.fromCsv(in);
    }
  }

  @Bean
  @ConditionalOnMissingBean
  AircraftTypeLookup aircraftTypeLookup() {
    return AircraftTypeLookup.empty();
  }

  @Bean
  HelicopterClassifier helicopterClassifier(
      AircraftTypeTable typeTable, AircraftTypeLookup typeLookup, MeterRegistry meterRegistry) {
    return new MeteredHelicopterClassifier(typeTable, typeLookup, meterRegistry);
  }

  /**
   * Metered decorator around {@link HelicopterClassifier} emitting per-class and per-reason
   * Micrometer counters so operators can observe classification coverage and transponder mismatches.
   */
  public static final class MeteredHelicopterClassifier extends HelicopterClassifier {

    private final MeterRegistry meterRegistry;

    public MeteredHelicopterClassifier(
        AircraftTypeTable typeTable, AircraftTypeLookup typeLookup, MeterRegistry meterRegistry) {
      super(typeTable, typeLookup);
      this.meterRegistry = Objects.requireNonNull(meterRegistry, "meterRegistry must not be null");
    }

    @Override
    public AircraftClassification classify(Integer emitterCategory, String icaoTypeDesignator) {
      AircraftClassification result = super.classify(emitterCategory, icaoTypeDesignator);
      Counter.builder(METRIC_CLASSIFICATION_DECISIONS)
          .description("Aircraft classification decisions tagged by class and audit reason")
          .tag("aircraft_class", result.aircraftClass().name().toLowerCase())
          .tag("reason", result.reason().name().toLowerCase())
          .register(meterRegistry)
          .increment();
      return result;
    }

    @Override
    public AircraftClassification classify(Icao24 icao24, Integer emitterCategory) {
      // Delegates to classify(Integer, String), so metrics are recorded exactly once per call.
      return super.classify(icao24, emitterCategory);
    }
  }
}
