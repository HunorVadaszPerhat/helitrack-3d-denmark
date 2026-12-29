package dk.helitrack.domain.classification;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable lookup table of ICAO Doc 8643 aircraft type designators mapped to {@link
 * AircraftClass#HELICOPTER} or {@link AircraftClass#NON_HELICOPTER} (Sub-Task 1.3.4).
 *
 * <p>Kept strictly in pure Java with zero Spring or persistence imports so it can be reused across
 * live OpenSky ingest, the simulator, and Phase 3 ASTERIX surveillance feeds.
 */
public final class AircraftTypeTable {

  private final Map<String, AircraftTypeEntry> entriesByDesignator;

  private AircraftTypeTable(Map<String, AircraftTypeEntry> entriesByDesignator) {
    this.entriesByDesignator = Collections.unmodifiableMap(entriesByDesignator);
  }

  /** Builds a table from an explicit map of {@link AircraftTypeEntry} items. */
  public static AircraftTypeTable of(Iterable<AircraftTypeEntry> entries) {
    Objects.requireNonNull(entries, "entries must not be null");
    Map<String, AircraftTypeEntry> map = new LinkedHashMap<>();
    for (AircraftTypeEntry entry : entries) {
      Objects.requireNonNull(entry, "entry must not be null");
      map.put(entry.icaoTypeDesignator(), entry);
    }
    return new AircraftTypeTable(map);
  }

  /**
   * Loads an ICAO Doc 8643 CSV table with columns {@code icao_type,model_name,aircraft_class}.
   * Blank lines and {@code #} comments are ignored.
   */
  public static AircraftTypeTable fromCsv(InputStream inputStream) throws IOException {
    Objects.requireNonNull(inputStream, "inputStream must not be null");
    Map<String, AircraftTypeEntry> map = new LinkedHashMap<>();
    try (BufferedReader reader =
        new BufferedReader(new InputStreamReader(inputStream, StandardCharsets.UTF_8))) {
      String line;
      boolean headerSeen = false;
      int lineNumber = 0;
      while ((line = reader.readLine()) != null) {
        lineNumber++;
        String trimmed = line.trim();
        if (trimmed.isEmpty() || trimmed.startsWith("#")) {
          continue;
        }
        if (!headerSeen && trimmed.toLowerCase(Locale.ROOT).startsWith("icao_type,")) {
          headerSeen = true;
          continue;
        }
        String[] parts = trimmed.split(",", -1);
        if (parts.length != 3) {
          throw new IllegalArgumentException(
              "Invalid ICAO aircraft type CSV at line " + lineNumber + ": expected 3 columns");
        }
        AircraftClass aircraftClass = AircraftClass.valueOf(parts[2].trim().toUpperCase(Locale.ROOT));
        AircraftTypeEntry entry = new AircraftTypeEntry(parts[0], parts[1], aircraftClass);
        map.put(entry.icaoTypeDesignator(), entry);
      }
    }
    return new AircraftTypeTable(map);
  }

  /** Looks up an ICAO type designator (case-insensitive, trimmed). */
  public Optional<AircraftTypeEntry> find(String icaoTypeDesignator) {
    if (icaoTypeDesignator == null || icaoTypeDesignator.isBlank()) {
      return Optional.empty();
    }
    return Optional.ofNullable(
        entriesByDesignator.get(icaoTypeDesignator.trim().toUpperCase(Locale.ROOT)));
  }

  public int size() {
    return entriesByDesignator.size();
  }
}
