package dk.helitrack.domain.asterix;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Single decoded ASTERIX Data Record extracted by {@link AsterixDecoder} (Sub-Task 3.2.3).
 */
public record AsterixDataRecord(
    int category,
    Map<String, byte[]> itemsById,
    List<Integer> skippedUnknownFrns) {

  public AsterixDataRecord {
    Map<String, byte[]> copy = new LinkedHashMap<>();
    for (Map.Entry<String, byte[]> e : itemsById.entrySet()) {
      copy.put(e.getKey(), e.getValue().clone());
    }
    itemsById = Collections.unmodifiableMap(copy);
    skippedUnknownFrns = List.copyOf(skippedUnknownFrns);
  }
}
