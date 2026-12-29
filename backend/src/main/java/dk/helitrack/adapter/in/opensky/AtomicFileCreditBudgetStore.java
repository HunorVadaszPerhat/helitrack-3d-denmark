package dk.helitrack.adapter.in.opensky;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * File-backed {@link OpenSkyCreditBudgetStore} that writes updates via temp-file + atomic rename so
 * sudden restarts never corrupt or lose daily OpenSky quota state (HT-ING-01).
 */
public class AtomicFileCreditBudgetStore implements OpenSkyCreditBudgetStore {

  private static final Logger log = LoggerFactory.getLogger(AtomicFileCreditBudgetStore.class);

  private final Path stateFile;

  public AtomicFileCreditBudgetStore(Path stateFile) {
    this.stateFile = Objects.requireNonNull(stateFile, "stateFile must not be null");
  }

  @Override
  public Optional<CreditBudgetSnapshot> load() {
    if (!Files.exists(stateFile)) {
      return Optional.empty();
    }
    Properties props = new Properties();
    try (InputStream in = Files.newInputStream(stateFile)) {
      props.load(in);
      LocalDate utcDay = LocalDate.parse(requireProperty(props, "utcDay"));
      int dailyQuota = Integer.parseInt(requireProperty(props, "dailyQuota"));
      int spentCreditsToday = Integer.parseInt(requireProperty(props, "spentCreditsToday"));
      int remainingCredits = Integer.parseInt(requireProperty(props, "remainingCredits"));
      Instant lastPollAt = parseOptionalInstant(props.getProperty("lastPollAt"));
      Instant nextEligiblePollAt = parseOptionalInstant(props.getProperty("nextEligiblePollAt"));
      Instant pausedUntil = parseOptionalInstant(props.getProperty("pausedUntil"));
      Duration currentInterval =
          Duration.ofSeconds(Long.parseLong(requireProperty(props, "currentIntervalSeconds")));

      return Optional.of(
          new CreditBudgetSnapshot(
              utcDay,
              dailyQuota,
              spentCreditsToday,
              remainingCredits,
              lastPollAt,
              nextEligiblePollAt,
              pausedUntil,
              currentInterval));
    } catch (Exception ex) {
      log.warn(
          "Could not load OpenSky credit budget state from {} ({}); starting fresh",
          stateFile,
          ex.getMessage());
      return Optional.empty();
    }
  }

  @Override
  public void save(CreditBudgetSnapshot snapshot) {
    Objects.requireNonNull(snapshot, "snapshot must not be null");
    Properties props = new Properties();
    props.setProperty("utcDay", snapshot.utcDay().toString());
    props.setProperty("dailyQuota", Integer.toString(snapshot.dailyQuota()));
    props.setProperty("spentCreditsToday", Integer.toString(snapshot.spentCreditsToday()));
    props.setProperty("remainingCredits", Integer.toString(snapshot.remainingCredits()));
    if (snapshot.lastPollAt() != null) {
      props.setProperty("lastPollAt", snapshot.lastPollAt().toString());
    }
    if (snapshot.nextEligiblePollAt() != null) {
      props.setProperty("nextEligiblePollAt", snapshot.nextEligiblePollAt().toString());
    }
    if (snapshot.pausedUntil() != null) {
      props.setProperty("pausedUntil", snapshot.pausedUntil().toString());
    }
    props.setProperty(
        "currentIntervalSeconds", Long.toString(snapshot.currentInterval().toSeconds()));

    try {
      Path parent = stateFile.toAbsolutePath().getParent();
      if (parent != null) {
        Files.createDirectories(parent);
      }
      Path tempFile = stateFile.resolveSibling(stateFile.getFileName() + ".tmp");
      try (OutputStream out = Files.newOutputStream(tempFile)) {
        props.store(out, "HeliTrack 3D Denmark OpenSky daily credit budget state");
      }
      try {
        Files.move(
            tempFile, stateFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
      } catch (AtomicMoveNotSupportedException ex) {
        Files.move(tempFile, stateFile, StandardCopyOption.REPLACE_EXISTING);
      }
    } catch (IOException ex) {
      log.warn(
          "Failed to persist OpenSky credit budget state to {}: {}", stateFile, ex.getMessage());
    }
  }

  private static String requireProperty(Properties props, String key) {
    String value = props.getProperty(key);
    if (value == null || value.isBlank()) {
      throw new IllegalStateException("Missing required budget property: " + key);
    }
    return value.trim();
  }

  private static Instant parseOptionalInstant(String value) {
    if (value == null || value.isBlank()) {
      return null;
    }
    return Instant.parse(value.trim());
  }
}
