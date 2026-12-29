package dk.helitrack.domain.classification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import dk.helitrack.adapter.in.opensky.OpenSkyClassificationConfiguration;
import dk.helitrack.domain.model.Icao24;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Verifies Sub-Task 1.3.4 (Helicopter classification): combining OpenSky emitter category 8 with an
 * ICAO Doc 8643 aircraft type table, preserving auditable decision reasons, keeping unknown
 * aircraft unknown, and reporting precision and recall on 50 labelled aircraft.
 */
class HelicopterClassifierTest {

  private static final Logger log = LoggerFactory.getLogger(HelicopterClassifierTest.class);

  private static AircraftTypeTable referenceTypeTable;

  @BeforeAll
  static void loadReferenceTypeTable() throws IOException {
    try (InputStream in =
        HelicopterClassifierTest.class.getResourceAsStream("/reference/icao-aircraft-types.csv")) {
      assertThat(in).as("Curated ICAO Doc 8643 type table").isNotNull();
      referenceTypeTable = AircraftTypeTable.fromCsv(in);
    }
    assertThat(referenceTypeTable.size()).isGreaterThanOrEqualTo(50);
  }

  @Test
  void reportsPrecisionAndRecallOn50LabelledAircraftAndKeepsUnknownUnknown() throws Exception {
    List<LabelledRow> dataset = loadBenchmarkDataset("/classification/labelled-50-aircraft.csv");
    assertThat(dataset).hasSize(50);

    // Build an Icao24 -> ICAO type lookup from the labelled dataset's known registry entries.
    Map<Icao24, String> registry = new HashMap<>();
    for (LabelledRow row : dataset) {
      if (row.icaoType() != null) {
        registry.put(row.icao24(), row.icaoType());
      }
    }

    SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    HelicopterClassifier classifier =
        new OpenSkyClassificationConfiguration.MeteredHelicopterClassifier(
            referenceTypeTable,
            icao24 -> Optional.ofNullable(registry.get(icao24)),
            meterRegistry);

    List<ClassificationEvaluationReport.SampleEvaluation> evaluations = new ArrayList<>(50);
    for (LabelledRow row : dataset) {
      AircraftClassification decision = classifier.classify(row.icao24(), row.emitterCategory());
      assertThat(decision.reason()).isNotNull();
      assertThat(decision.explanation()).isNotBlank();
      evaluations.add(
          new ClassificationEvaluationReport.SampleEvaluation(
              row.sampleId(), row.expected(), decision));
    }

    ClassificationEvaluationReport report = ClassificationEvaluationReport.evaluate(evaluations);
    log.info("1.3.4 Benchmark -> {}", report.summary());

    assertThat(report.totalSamples()).isEqualTo(50);
    assertThat(report.truePositives()).isEqualTo(19);
    assertThat(report.falsePositives()).isEqualTo(1);
    assertThat(report.falseNegatives()).isEqualTo(1);
    assertThat(report.trueNegatives()).isEqualTo(21);
    assertThat(report.precision()).isCloseTo(0.95, within(1e-6));
    assertThat(report.recall()).isCloseTo(0.95, within(1e-6));
    assertThat(report.f1Score()).isCloseTo(0.95, within(1e-6));

    // Contract: Unknown stays unknown (8 of 8 labelled unknowns must remain UNKNOWN).
    assertThat(report.labelledUnknowns()).isEqualTo(8);
    assertThat(report.preservedUnknowns()).isEqualTo(8);
    assertThat(report.unknownPreservationRate()).isEqualTo(1.0);

    // Every classification decision is metered by class and reason.
    double totalMetered =
        meterRegistry
            .find(OpenSkyClassificationConfiguration.METRIC_CLASSIFICATION_DECISIONS)
            .counters()
            .stream()
            .mapToDouble(c -> c.count())
            .sum();
    assertThat(totalMetered).isEqualTo(50.0);
  }

  @Test
  void recordsExplicitAuditableReasonForEveryDecisionPath() {
    HelicopterClassifier classifier = new HelicopterClassifier(referenceTypeTable);

    // 1. Both category 8 and rotorcraft type agree.
    AircraftClassification agreementHeli = classifier.classify(8, "AW39");
    assertThat(agreementHeli.aircraftClass()).isEqualTo(AircraftClass.HELICOPTER);
    assertThat(agreementHeli.confidence()).isEqualTo(ClassificationConfidence.HIGH);
    assertThat(agreementHeli.reason())
        .isEqualTo(ClassificationReason.AGREEMENT_CATEGORY_8_AND_TYPE_TABLE);
    assertThat(agreementHeli.explanation()).contains("AW39").contains("Leonardo AW139");

    // 2. Missing category rescued by rotorcraft type table.
    AircraftClassification typeOnlyHeli = classifier.classify(null, "ec35");
    assertThat(typeOnlyHeli.aircraftClass()).isEqualTo(AircraftClass.HELICOPTER);
    assertThat(typeOnlyHeli.confidence()).isEqualTo(ClassificationConfidence.HIGH);
    assertThat(typeOnlyHeli.reason())
        .isEqualTo(ClassificationReason.TYPE_TABLE_ROTORCRAFT_CATEGORY_MISSING);

    // 3. Rotorcraft type overrides misconfigured non-8 category (e.g., Light = 2).
    AircraftClassification heliOverride = classifier.classify(2, "R44");
    assertThat(heliOverride.aircraftClass()).isEqualTo(AircraftClass.HELICOPTER);
    assertThat(heliOverride.confidence()).isEqualTo(ClassificationConfidence.MEDIUM);
    assertThat(heliOverride.reason())
        .isEqualTo(ClassificationReason.TYPE_TABLE_ROTORCRAFT_OVERRIDES_CATEGORY);
    assertThat(heliOverride.explanation()).contains("overriding conflicting OpenSky category 2");

    // 4. Category 8 alone without a type-table match.
    AircraftClassification cat8Only = classifier.classify(8, null);
    assertThat(cat8Only.aircraftClass()).isEqualTo(AircraftClass.HELICOPTER);
    assertThat(cat8Only.confidence()).isEqualTo(ClassificationConfidence.MEDIUM);
    assertThat(cat8Only.reason()).isEqualTo(ClassificationReason.OPENSKY_CATEGORY_8_ONLY);

    // 5. Both non-8 category and fixed-wing type agree.
    AircraftClassification agreementFixed = classifier.classify(4, "A320");
    assertThat(agreementFixed.aircraftClass()).isEqualTo(AircraftClass.NON_HELICOPTER);
    assertThat(agreementFixed.confidence()).isEqualTo(ClassificationConfidence.HIGH);
    assertThat(agreementFixed.reason())
        .isEqualTo(ClassificationReason.AGREEMENT_NON_ROTORCRAFT_CATEGORY_AND_TYPE_TABLE);

    // 6. Missing category resolved as non-helicopter by type table.
    AircraftClassification typeOnlyFixed = classifier.classify(0, "C172");
    assertThat(typeOnlyFixed.aircraftClass()).isEqualTo(AircraftClass.NON_HELICOPTER);
    assertThat(typeOnlyFixed.confidence()).isEqualTo(ClassificationConfidence.HIGH);
    assertThat(typeOnlyFixed.reason())
        .isEqualTo(ClassificationReason.TYPE_TABLE_NON_ROTORCRAFT_CATEGORY_MISSING);

    // 7. Fixed-wing type overrides erroneous category 8 broadcast.
    AircraftClassification fixedOverride = classifier.classify(8, "C172");
    assertThat(fixedOverride.aircraftClass()).isEqualTo(AircraftClass.NON_HELICOPTER);
    assertThat(fixedOverride.confidence()).isEqualTo(ClassificationConfidence.MEDIUM);
    assertThat(fixedOverride.reason())
        .isEqualTo(ClassificationReason.TYPE_TABLE_NON_ROTORCRAFT_OVERRIDES_CATEGORY_8);

    // 8. Non-rotorcraft emitter category alone (e.g., category 9 Glider).
    AircraftClassification catOnlyNonHeli = classifier.classify(9, null);
    assertThat(catOnlyNonHeli.aircraftClass()).isEqualTo(AircraftClass.NON_HELICOPTER);
    assertThat(catOnlyNonHeli.confidence()).isEqualTo(ClassificationConfidence.MEDIUM);
    assertThat(catOnlyNonHeli.reason())
        .isEqualTo(ClassificationReason.OPENSKY_NON_ROTORCRAFT_CATEGORY_ONLY);

    // 9. Uninformative category and unknown type MUST stay UNKNOWN.
    for (Integer uninformativeCategory : new Integer[] {null, 0, 1, 13, -1, 99}) {
      AircraftClassification unknown = classifier.classify(uninformativeCategory, "ZZZZ");
      assertThat(unknown.aircraftClass()).isEqualTo(AircraftClass.UNKNOWN);
      assertThat(unknown.isUnknown()).isTrue();
      assertThat(unknown.confidence()).isEqualTo(ClassificationConfidence.NONE);
      assertThat(unknown.reason()).isEqualTo(ClassificationReason.UNKNOWN_INSUFFICIENT_EVIDENCE);
    }
  }

  private static List<LabelledRow> loadBenchmarkDataset(String classpathResource)
      throws IOException {
    List<LabelledRow> rows = new ArrayList<>();
    try (InputStream in = HelicopterClassifierTest.class.getResourceAsStream(classpathResource)) {
      assertThat(in).as("Benchmark dataset %s", classpathResource).isNotNull();
      try (BufferedReader reader =
          new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
        String line;
        boolean headerSeen = false;
        while ((line = reader.readLine()) != null) {
          String trimmed = line.trim();
          if (trimmed.isEmpty() || trimmed.startsWith("#")) {
            continue;
          }
          if (!headerSeen && trimmed.startsWith("sample_id,")) {
            headerSeen = true;
            continue;
          }
          String[] cols = trimmed.split(",", -1);
          assertThat(cols).hasSize(6);
          String sampleId = cols[0].trim();
          Icao24 icao24 = Icao24.of(cols[1].trim());
          Integer category = cols[2].trim().isEmpty() ? null : Integer.parseInt(cols[2].trim());
          String icaoType = cols[3].trim().isEmpty() ? null : cols[3].trim();
          AircraftClass expected = AircraftClass.valueOf(cols[4].trim());
          rows.add(new LabelledRow(sampleId, icao24, category, icaoType, expected));
        }
      }
    }
    return rows;
  }

  private record LabelledRow(
      String sampleId,
      Icao24 icao24,
      Integer emitterCategory,
      String icaoType,
      AircraftClass expected) {}
}
