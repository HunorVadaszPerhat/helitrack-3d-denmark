package dk.helitrack.adapter.out.audit;

import dk.helitrack.application.audit.CheckpointStore;
import dk.helitrack.domain.audit.AuditCheckpoint;
import dk.helitrack.domain.audit.ChainPosition;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.EdECPrivateKeySpec;
import java.security.spec.NamedParameterSpec;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Objects;

/**
 * Checkpoints as lines of a file (Sub-Task 3.6.4): number and hash of the record, time, signature.
 * Lines are only added. So an older copy has to be the beginning of the file.
 *
 * <p>Whoever controls the database does not have the key. So they cannot write a line that fits to
 * a chain which they have changed.
 */
public final class SignedCheckpointFile implements CheckpointStore, AutoCloseable {

  public static final String FILE = "checkpoints.txt";

  private static final String ALGORITHM = "Ed25519";
  private static final String FORMAT = "helitrack-checkpoint-1";
  private static final int MIN_SECRET_LENGTH = 32;

  private final Path file;
  private final PrivateKey key;
  private final FileChannel channel;

  /**
   * @param directory is created if there is none
   * @param secret random text. The same one is needed to check the signatures later
   */
  public SignedCheckpointFile(Path directory, String secret) {
    this.key = key(secret);
    this.file = Objects.requireNonNull(directory, "directory must not be null").resolve(FILE);
    try {
      Files.createDirectories(directory);
      this.channel =
          FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
      if (!lock()) {
        channel.close();
        throw new IllegalStateException(
            "Another backend writes " + file.toAbsolutePath() + ". There can only be one");
      }
    } catch (IOException ex) {
      throw new IllegalStateException(
          "The checkpoints of the audit trail cannot be written to "
              + file.toAbsolutePath().normalize()
              + ". Set HELITRACK_AUDIT_DIRECTORY",
          ex);
    }
  }

  private boolean lock() throws IOException {
    try {
      // Until this process ends.
      return channel.tryLock() != null;
    } catch (OverlappingFileLockException ex) {
      return false;
    }
  }

  @Override
  public synchronized void append(AuditCheckpoint checkpoint) {
    String content = content(checkpoint);
    String line = content + " " + signature(content) + "\n";
    try {
      // After a power failure, the last line can be incomplete.
      if (!endsWithNewLine()) {
        line = "\n" + line;
      }
      ByteBuffer bytes = ByteBuffer.wrap(line.getBytes(StandardCharsets.US_ASCII));
      while (bytes.hasRemaining()) {
        channel.write(bytes);
      }
      channel.force(true);
    } catch (IOException ex) {
      throw new UncheckedIOException("A checkpoint cannot be written to " + file, ex);
    }
  }

  private boolean endsWithNewLine() throws IOException {
    try (FileChannel reader = FileChannel.open(file, StandardOpenOption.READ)) {
      if (reader.size() == 0) {
        return true;
      }
      ByteBuffer last = ByteBuffer.allocate(1);
      reader.read(last, reader.size() - 1);
      return last.get(0) == '\n';
    }
  }

  @Override
  public synchronized Checkpoints read() {
    List<AuditCheckpoint> genuine = new ArrayList<>();
    List<String> problems = new ArrayList<>();
    try {
      // Every character is allowed here. What does not belong there is found by the signature.
      List<String> lines = Files.readAllLines(file, StandardCharsets.ISO_8859_1);
      for (int i = 0; i < lines.size(); i++) {
        AuditCheckpoint checkpoint = parse(lines.get(i));
        if (checkpoint == null) {
          problems.add("Line %d of the checkpoints is not signed by this system".formatted(i + 1));
        } else {
          genuine.add(checkpoint);
        }
      }
    } catch (IOException ex) {
      problems.add("The checkpoints cannot be read: " + ex);
    }
    return new Checkpoints(List.copyOf(genuine), List.copyOf(problems));
  }

  /** Null if it is not genuine. */
  private AuditCheckpoint parse(String line) {
    int end = line.lastIndexOf(' ');
    // The same content always gets the same signature with Ed25519 (RFC 8032).
    if (end < 0
        || !MessageDigest.isEqual(
            signature(line.substring(0, end)).getBytes(StandardCharsets.UTF_8),
            line.substring(end + 1).getBytes(StandardCharsets.UTF_8))) {
      return null;
    }
    String[] parts = line.split(" ");
    return new AuditCheckpoint(
        new ChainPosition(Long.parseLong(parts[1]), parts[2]), Instant.parse(parts[3]));
  }

  private static String content(AuditCheckpoint checkpoint) {
    return String.join(
        " ",
        FORMAT,
        Long.toString(checkpoint.position().sequence()),
        checkpoint.position().hash(),
        checkpoint.at().toString());
  }

  private String signature(String content) {
    try {
      Signature signature = Signature.getInstance(ALGORITHM);
      signature.initSign(key);
      signature.update(content.getBytes(StandardCharsets.UTF_8));
      return Base64.getEncoder().encodeToString(signature.sign());
    } catch (GeneralSecurityException ex) {
      throw new IllegalStateException("Every Java has Ed25519", ex);
    }
  }

  private static PrivateKey key(String secret) {
    if (secret == null || secret.strip().length() < MIN_SECRET_LENGTH) {
      throw new IllegalStateException(
          "The key for the audit trail is missing or too short. Run"
              + " ./infra/scripts/init-local-secrets.sh, and see docs/runbooks/audit.md");
    }
    try {
      // A private key of Ed25519 is any 32 random bytes.
      byte[] seed =
          MessageDigest.getInstance("SHA-256")
              .digest(secret.strip().getBytes(StandardCharsets.UTF_8));
      return KeyFactory.getInstance(ALGORITHM)
          .generatePrivate(new EdECPrivateKeySpec(NamedParameterSpec.ED25519, seed));
    } catch (GeneralSecurityException ex) {
      throw new IllegalStateException("Every Java has Ed25519", ex);
    }
  }

  @Override
  public void close() throws IOException {
    channel.close();
  }
}
