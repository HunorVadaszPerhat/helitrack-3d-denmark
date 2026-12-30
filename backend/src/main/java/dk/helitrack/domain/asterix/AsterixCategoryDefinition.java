package dk.helitrack.domain.asterix;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Machine-readable ASTERIX category UAP definition mapping Field Reference Numbers (FRN) to item
 * formats (Sub-Task 3.2.3).
 */
public final class AsterixCategoryDefinition {

  private final int category;
  private final String edition;
  private final String name;
  private final Map<Integer, AsterixItemSpec> itemsByFrn;
  private final AsterixItemSpec[] fastFrnTable;

  public AsterixCategoryDefinition(
      int category, String edition, String name, Map<Integer, AsterixItemSpec> itemsByFrn) {
    if (category < 0 || category > 255) {
      throw new IllegalArgumentException("ASTERIX category must be 0..255, got " + category);
    }
    if (edition == null || edition.isBlank()) {
      throw new IllegalArgumentException("edition must not be blank");
    }
    if (name == null || name.isBlank()) {
      throw new IllegalArgumentException("name must not be blank");
    }
    this.category = category;
    this.edition = edition;
    this.name = name;
    this.itemsByFrn = Collections.unmodifiableMap(new HashMap<>(Objects.requireNonNull(itemsByFrn)));

    int maxFrn = itemsByFrn.keySet().stream().mapToInt(Integer::intValue).max().orElse(0);
    AsterixItemSpec[] table = new AsterixItemSpec[maxFrn + 1];
    for (Map.Entry<Integer, AsterixItemSpec> e : itemsByFrn.entrySet()) {
      table[e.getKey()] = e.getValue();
    }
    this.fastFrnTable = table;
  }

  public int category() {
    return category;
  }

  public String edition() {
    return edition;
  }

  public String name() {
    return name;
  }

  public Map<Integer, AsterixItemSpec> itemsByFrn() {
    return itemsByFrn;
  }

  /** Fast O(1) array lookup used inside the hot parsing loop. Returns {@code null} if unknown. */
  public AsterixItemSpec specForFrn(int frn) {
    if (frn <= 0 || frn >= fastFrnTable.length) {
      return null;
    }
    return fastFrnTable[frn];
  }

  /** Parses a machine-readable {@code .def} category definition text. */
  public static AsterixCategoryDefinition parseDefinition(String content) {
    Objects.requireNonNull(content, "content must not be null");
    int category = -1;
    String edition = null;
    String name = null;
    Map<Integer, AsterixItemSpec> items = new HashMap<>();

    for (String rawLine : content.split("\\R")) {
      String line = rawLine.trim();
      if (line.isEmpty() || line.startsWith("#")) {
        continue;
      }
      if (line.startsWith("CATEGORY=")) {
        category = Integer.parseInt(line.substring("CATEGORY=".length()).trim());
      } else if (line.startsWith("EDITION=")) {
        edition = line.substring("EDITION=".length()).trim();
      } else if (line.startsWith("NAME=")) {
        name = line.substring("NAME=".length()).trim();
      } else {
        String[] parts = line.split("\\|", 4);
        if (parts.length != 4) {
          throw new IllegalArgumentException("Malformed ASTERIX definition line: " + line);
        }
        int frn = Integer.parseInt(parts[0].trim());
        String itemId = parts[1].trim();
        AsterixItemFormat fmt = parseFormat(parts[2].trim());
        String itemName = parts[3].trim();
        items.put(frn, new AsterixItemSpec(frn, itemId, itemName, fmt));
      }
    }
    return new AsterixCategoryDefinition(category, edition, name, items);
  }

  private static AsterixItemFormat parseFormat(String raw) {
    if (raw.equals("EXPLICIT")) {
      return new AsterixItemFormat.Explicit();
    }
    if (raw.startsWith("FIXED:")) {
      return new AsterixItemFormat.Fixed(Integer.parseInt(raw.substring("FIXED:".length())));
    }
    if (raw.startsWith("REPETITIVE:")) {
      return new AsterixItemFormat.Repetitive(
          Integer.parseInt(raw.substring("REPETITIVE:".length())));
    }
    if (raw.startsWith("EXTENDED:")) {
      String[] segs = raw.substring("EXTENDED:".length()).split(":");
      if (segs.length != 2) {
        throw new IllegalArgumentException("Malformed EXTENDED format: " + raw);
      }
      return new AsterixItemFormat.Extended(
          Integer.parseInt(segs[0]), Integer.parseInt(segs[1]));
    }
    throw new IllegalArgumentException("Unsupported ASTERIX item format: " + raw);
  }
}
