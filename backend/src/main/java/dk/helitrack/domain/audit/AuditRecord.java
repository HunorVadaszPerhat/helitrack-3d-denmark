package dk.helitrack.domain.audit;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

/**
 * An entry in the chain (Sub-Task 3.6.4, {@code HT-SEC-03}). Its hash covers the entry, its number
 * and the hash of the record before. Whoever changes one has to change all that follow.
 */
public record AuditRecord(long sequence, AuditEntry entry, String previousHash, String hash) {

  /** In front of everything that is hashed. A later format gets another one. */
  private static final String FORMAT = "helitrack-audit-1";

  public AuditRecord {
    Objects.requireNonNull(entry, "entry must not be null");
    Objects.requireNonNull(previousHash, "previousHash must not be null");
    Objects.requireNonNull(hash, "hash must not be null");
  }

  public static AuditRecord after(ChainPosition previous, AuditEntry entry) {
    long sequence = previous.sequence() + 1;
    return new AuditRecord(
        sequence, entry, previous.hash(), hash(sequence, previous.hash(), entry));
  }

  public ChainPosition position() {
    return new ChainPosition(sequence, hash);
  }

  /** Whether the hash belongs to this content. */
  public boolean isConsistent() {
    return hash.equals(hash(sequence, previousHash, entry));
  }

  private static String hash(long sequence, String previousHash, AuditEntry entry) {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      for (String part :
          List.of(
              FORMAT,
              Long.toString(sequence),
              previousHash,
              entry.at().toString(),
              entry.actor().userName(),
              entry.actor().role(),
              entry.action(),
              entry.target(),
              entry.detail())) {
        byte[] bytes = part.getBytes(StandardCharsets.UTF_8);
        // With the length, no text can move from one field to the next without a new hash.
        digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(bytes.length).array());
        digest.update(bytes);
      }
      return HexFormat.of().formatHex(digest.digest());
    } catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException("Every Java has SHA-256", ex);
    }
  }
}
