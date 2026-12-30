package dk.helitrack.domain.asterix;

/**
 * Sealed hierarchy describing how an ASTERIX Data Item's wire length is determined (Sub-Task
 * 3.2.3).
 */
public sealed interface AsterixItemFormat
    permits AsterixItemFormat.Fixed,
        AsterixItemFormat.Extended,
        AsterixItemFormat.Repetitive,
        AsterixItemFormat.Explicit {

  /** Fixed-length item occupying exactly {@code lengthBytes} octets. */
  record Fixed(int lengthBytes) implements AsterixItemFormat {
    public Fixed {
      if (lengthBytes <= 0) {
        throw new IllegalArgumentException("Fixed item lengthBytes must be > 0");
      }
    }
  }

  /**
   * Variable-length extended item: {@code primaryBytes} followed by zero or more {@code
   * extensionBytes} chunks while bit 0 (FX) of the last byte is 1.
   */
  record Extended(int primaryBytes, int extensionBytes) implements AsterixItemFormat {
    public Extended {
      if (primaryBytes <= 0 || extensionBytes <= 0) {
        throw new IllegalArgumentException("Extended primaryBytes and extensionBytes must be > 0");
      }
    }
  }

  /** Repetitive item: 1-byte unsigned REP count followed by {@code REP * itemLengthBytes} octets. */
  record Repetitive(int itemLengthBytes) implements AsterixItemFormat {
    public Repetitive {
      if (itemLengthBytes <= 0) {
        throw new IllegalArgumentException("Repetitive itemLengthBytes must be > 0");
      }
    }
  }

  /** Self-describing explicit-length item (e.g. RE / SP): 1-byte LEN (including itself) + payload. */
  record Explicit() implements AsterixItemFormat {}
}
