package dk.helitrack.adapter.out.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dk.helitrack.domain.audit.AuditCheckpoint;
import dk.helitrack.domain.audit.ChainPosition;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SignedCheckpointFileTest {

  private static final String SECRET = "a".repeat(40);
  private static final Instant NOW = Instant.parse("2027-01-02T10:00:00Z");
  private static final AuditCheckpoint FIRST = new AuditCheckpoint(ChainPosition.START, NOW);
  private static final AuditCheckpoint SECOND =
      new AuditCheckpoint(new ChainPosition(7, "b".repeat(64)), NOW.plusSeconds(60));

  @TempDir private Path directory;

  @Test
  @DisplayName("3.6.4: checkpoints are still there after a restart, and only added")
  void keepsThem() throws Exception {
    Path inside = directory.resolve("new/directory");
    try (SignedCheckpointFile file = new SignedCheckpointFile(inside, SECRET)) {
      assertThat(file.read().genuine()).isEmpty();
      file.append(FIRST);
    }
    byte[] copy = Files.readAllBytes(inside.resolve(SignedCheckpointFile.FILE));
    try (SignedCheckpointFile file = new SignedCheckpointFile(inside, SECRET)) {
      file.append(SECOND);
      assertThat(file.read().genuine()).containsExactly(FIRST, SECOND);
      assertThat(file.read().problems()).isEmpty();
    }
    assertThat(Files.readAllBytes(inside.resolve(SignedCheckpointFile.FILE))).startsWith(copy);
  }

  @Test
  @DisplayName("3.6.4, HT-SEC-03: a line that somebody else has written or changed is not genuine")
  void forged() throws Exception {
    Path path = directory.resolve(SignedCheckpointFile.FILE);
    try (SignedCheckpointFile other = new SignedCheckpointFile(directory, "c".repeat(40))) {
      other.append(FIRST);
    }
    try (SignedCheckpointFile file = new SignedCheckpointFile(directory, SECRET)) {
      file.append(SECOND);
      Files.writeString(path, "ÿ\n\nx y", StandardOpenOption.APPEND);
      file.append(FIRST);
      assertThat(file.read().genuine()).containsExactly(SECOND, FIRST);
      assertThat(file.read().problems())
          .containsExactly(
              "Line 1 of the checkpoints is not signed by this system",
              "Line 3 of the checkpoints is not signed by this system",
              "Line 4 of the checkpoints is not signed by this system",
              "Line 5 of the checkpoints is not signed by this system");
      Files.writeString(path, Files.readString(path).replace(" 7 ", " 8 "));
      assertThat(file.read().genuine()).containsExactly(FIRST);
      Files.delete(path);
      assertThat(file.read().problems()).hasSize(1);
    }
  }

  @Test
  @DisplayName("3.6.4: without a key, or next to another backend, there is no start")
  void refusesToStart() throws Exception {
    for (String secret : new String[] {null, "", "short"}) {
      assertThatThrownBy(() -> new SignedCheckpointFile(directory, secret))
          .hasMessageContaining("init-local-secrets.sh");
    }
    try (SignedCheckpointFile first = new SignedCheckpointFile(directory, SECRET)) {
      assertThatThrownBy(() -> new SignedCheckpointFile(directory, SECRET))
          .hasMessageContaining("There can only be one");
      first.append(FIRST);
    }
    Path notADirectory = Files.writeString(directory.resolve("file"), "x");
    assertThatThrownBy(() -> new SignedCheckpointFile(notADirectory, SECRET))
        .hasMessageContaining("HELITRACK_AUDIT_DIRECTORY");
  }
}
