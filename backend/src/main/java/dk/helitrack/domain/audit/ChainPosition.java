package dk.helitrack.domain.audit;

import java.util.Objects;

/**
 * The end of the chain after some record. The hash stands for this record and for all before it.
 *
 * @param sequence 0 before the first record
 */
public record ChainPosition(long sequence, String hash) {

  public static final ChainPosition START = new ChainPosition(0, "0".repeat(64));

  public ChainPosition {
    Objects.requireNonNull(hash, "hash must not be null");
  }
}
