package dk.helitrack.domain.classification;

import dk.helitrack.domain.model.Icao24;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * Classifies aircraft as {@link AircraftClass#HELICOPTER}, {@link AircraftClass#NON_HELICOPTER}, or
 * {@link AircraftClass#UNKNOWN} by combining OpenSky ADS-B emitter category (category {@code 8} =
 * Rotorcraft) with an ICAO Doc 8643 {@link AircraftTypeTable} (Sub-Task 1.3.4).
 *
 * <p>Design rules:
 *
 * <ul>
 *   <li>Every decision records a structured {@link ClassificationReason} and plain-English
 *       explanation.
 *   <li>When a known ICAO Doc 8643 airframe type conflicts with the broadcast ADS-B emitter
 *       category (for example a helicopter misconfigured as category 2 Light or a fixed-wing
 *       aircraft misconfigured as category 8), the physical airframe type takes precedence and the
 *       conflict is explicitly recorded in the reason and explanation.
 *   <li>When neither an informative emitter category nor a known ICAO type designator is available
 *       (category {@code null}, {@code 0}, {@code 1}, or {@code 13}), the aircraft remains {@link
 *       AircraftClass#UNKNOWN}.
 * </ul>
 */
public class HelicopterClassifier {

  public static final int OPENSKY_CATEGORY_NO_INFO = 0;
  public static final int OPENSKY_CATEGORY_NO_EMITTER_INFO = 1;
  public static final int OPENSKY_CATEGORY_ROTORCRAFT = 8;
  public static final int OPENSKY_CATEGORY_RESERVED = 13;
  public static final int OPENSKY_CATEGORY_MAX = 20;

  private final AircraftTypeTable typeTable;
  private final AircraftTypeLookup typeLookup;

  public HelicopterClassifier(AircraftTypeTable typeTable) {
    this(typeTable, AircraftTypeLookup.empty());
  }

  public HelicopterClassifier(AircraftTypeTable typeTable, AircraftTypeLookup typeLookup) {
    this.typeTable = Objects.requireNonNull(typeTable, "typeTable must not be null");
    this.typeLookup = Objects.requireNonNull(typeLookup, "typeLookup must not be null");
  }

  /**
   * Classifies an aircraft by resolving its ICAO type designator from {@link AircraftTypeLookup}
   * using {@code icao24}, then combining with OpenSky {@code emitterCategory}.
   */
  public AircraftClassification classify(Icao24 icao24, Integer emitterCategory) {
    Objects.requireNonNull(icao24, "icao24 must not be null");
    String resolvedType = typeLookup.findIcaoTypeDesignator(icao24).orElse(null);
    return classify(emitterCategory, resolvedType);
  }

  /**
   * Classifies an aircraft directly from its OpenSky {@code emitterCategory} (nullable) and known
   * {@code icaoTypeDesignator} (nullable).
   */
  public AircraftClassification classify(Integer emitterCategory, String icaoTypeDesignator) {
    String normalizedType = normalizeTypeDesignator(icaoTypeDesignator);
    Optional<AircraftTypeEntry> typeEntry =
        normalizedType != null ? typeTable.find(normalizedType) : Optional.empty();

    boolean isCategory8 =
        emitterCategory != null && emitterCategory == OPENSKY_CATEGORY_ROTORCRAFT;
    boolean isInformativeNonRotorcraftCategory = isInformativeNonRotorcraft(emitterCategory);

    if (typeEntry.isPresent()) {
      AircraftTypeEntry entry = typeEntry.get();
      if (entry.aircraftClass() == AircraftClass.HELICOPTER) {
        if (isCategory8) {
          return new AircraftClassification(
              AircraftClass.HELICOPTER,
              ClassificationConfidence.HIGH,
              ClassificationReason.AGREEMENT_CATEGORY_8_AND_TYPE_TABLE,
              String.format(
                  "OpenSky category 8 (Rotorcraft) and ICAO type %s (%s) both confirm rotorcraft",
                  entry.icaoTypeDesignator(), entry.modelName()),
              emitterCategory,
              entry.icaoTypeDesignator());
        }
        if (isInformativeNonRotorcraftCategory) {
          return new AircraftClassification(
              AircraftClass.HELICOPTER,
              ClassificationConfidence.MEDIUM,
              ClassificationReason.TYPE_TABLE_ROTORCRAFT_OVERRIDES_CATEGORY,
              String.format(
                  "ICAO type %s (%s) confirms rotorcraft, overriding conflicting OpenSky category %d",
                  entry.icaoTypeDesignator(), entry.modelName(), emitterCategory),
              emitterCategory,
              entry.icaoTypeDesignator());
        }
        return new AircraftClassification(
            AircraftClass.HELICOPTER,
            ClassificationConfidence.HIGH,
            ClassificationReason.TYPE_TABLE_ROTORCRAFT_CATEGORY_MISSING,
            String.format(
                "ICAO type %s (%s) confirms rotorcraft while OpenSky emitter category is %s",
                entry.icaoTypeDesignator(), entry.modelName(), formatCategory(emitterCategory)),
            emitterCategory,
            entry.icaoTypeDesignator());
      } else {
        // Known non-helicopter airframe type in ICAO Doc 8643 table.
        if (isCategory8) {
          return new AircraftClassification(
              AircraftClass.NON_HELICOPTER,
              ClassificationConfidence.MEDIUM,
              ClassificationReason.TYPE_TABLE_NON_ROTORCRAFT_OVERRIDES_CATEGORY_8,
              String.format(
                  "ICAO type %s (%s) confirms non-rotorcraft, overriding erroneous OpenSky category 8",
                  entry.icaoTypeDesignator(), entry.modelName()),
              emitterCategory,
              entry.icaoTypeDesignator());
        }
        if (isInformativeNonRotorcraftCategory) {
          return new AircraftClassification(
              AircraftClass.NON_HELICOPTER,
              ClassificationConfidence.HIGH,
              ClassificationReason.AGREEMENT_NON_ROTORCRAFT_CATEGORY_AND_TYPE_TABLE,
              String.format(
                  "OpenSky category %d and ICAO type %s (%s) both confirm non-rotorcraft",
                  emitterCategory, entry.icaoTypeDesignator(), entry.modelName()),
              emitterCategory,
              entry.icaoTypeDesignator());
        }
        return new AircraftClassification(
            AircraftClass.NON_HELICOPTER,
            ClassificationConfidence.HIGH,
            ClassificationReason.TYPE_TABLE_NON_ROTORCRAFT_CATEGORY_MISSING,
            String.format(
                "ICAO type %s (%s) confirms non-rotorcraft while OpenSky emitter category is %s",
                entry.icaoTypeDesignator(), entry.modelName(), formatCategory(emitterCategory)),
            emitterCategory,
            entry.icaoTypeDesignator());
      }
    }

    // No known ICAO type designator match: rely strictly on informative ADS-B emitter category.
    if (isCategory8) {
      return new AircraftClassification(
          AircraftClass.HELICOPTER,
          ClassificationConfidence.MEDIUM,
          ClassificationReason.OPENSKY_CATEGORY_8_ONLY,
          String.format(
              "OpenSky emitter category 8 (Rotorcraft) without a matching ICAO type entry (type=%s)",
              formatType(normalizedType)),
          emitterCategory,
          normalizedType);
    }

    if (isInformativeNonRotorcraftCategory) {
      return new AircraftClassification(
          AircraftClass.NON_HELICOPTER,
          ClassificationConfidence.MEDIUM,
          ClassificationReason.OPENSKY_NON_ROTORCRAFT_CATEGORY_ONLY,
          String.format(
              "OpenSky non-rotorcraft emitter category %d without a matching ICAO type entry (type=%s)",
              emitterCategory, formatType(normalizedType)),
          emitterCategory,
          normalizedType);
    }

    // Unknown stays unknown: neither emitter category nor type table provides usable evidence.
    return new AircraftClassification(
        AircraftClass.UNKNOWN,
        ClassificationConfidence.NONE,
        ClassificationReason.UNKNOWN_INSUFFICIENT_EVIDENCE,
        String.format(
            "Insufficient evidence to classify aircraft (emitterCategory=%s, icaoType=%s); keeping UNKNOWN",
            formatCategory(emitterCategory), formatType(normalizedType)),
        emitterCategory,
        normalizedType);
  }

  private static boolean isInformativeNonRotorcraft(Integer category) {
    if (category == null) {
      return false;
    }
    if (category < 0 || category > OPENSKY_CATEGORY_MAX) {
      return false;
    }
    return category != OPENSKY_CATEGORY_NO_INFO
        && category != OPENSKY_CATEGORY_NO_EMITTER_INFO
        && category != OPENSKY_CATEGORY_ROTORCRAFT
        && category != OPENSKY_CATEGORY_RESERVED;
  }

  private static String normalizeTypeDesignator(String raw) {
    if (raw == null) {
      return null;
    }
    String trimmed = raw.trim().toUpperCase(Locale.ROOT);
    return trimmed.isEmpty() ? null : trimmed;
  }

  private static String formatCategory(Integer category) {
    return category == null ? "null" : category.toString();
  }

  private static String formatType(String type) {
    return type == null ? "absent" : type;
  }
}
