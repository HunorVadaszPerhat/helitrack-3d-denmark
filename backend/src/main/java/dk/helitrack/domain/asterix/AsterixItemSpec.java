package dk.helitrack.domain.asterix;

import java.util.Objects;

/**
 * Machine-readable specification for a single Field Reference Number (FRN) inside an ASTERIX
 * category User Application Profile (UAP) (Sub-Task 3.2.3).
 */
public record AsterixItemSpec(int frn, String itemId, String name, AsterixItemFormat format) {

  public AsterixItemSpec {
    if (frn <= 0) {
      throw new IllegalArgumentException("FRN must be >= 1, got " + frn);
    }
    if (itemId == null || itemId.isBlank()) {
      throw new IllegalArgumentException("itemId must not be blank");
    }
    if (name == null || name.isBlank()) {
      throw new IllegalArgumentException("name must not be blank");
    }
    Objects.requireNonNull(format, "format must not be null");
  }
}
