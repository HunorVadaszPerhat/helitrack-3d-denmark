package dk.helitrack.application.replay;

import static org.assertj.core.api.Assertions.assertThat;

import dk.helitrack.domain.replay.EvidencePackage;
import dk.helitrack.domain.replay.EvidenceVerificationResult;
import dk.helitrack.domain.replay.RecordedEventType;
import dk.helitrack.domain.replay.RecordedSurveillanceEvent;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Verification tests for Sub-Task 3.1.5 (Evidence export) and {@code HT-RPL-03} ("An exported
 * package shall be verifiable without access to the system").
 *
 * <p>Done when: Changing one byte makes verification fail.
 */
class EvidenceExportVerificationTest {

  private static final Instant T0 = Instant.parse("2026-12-29T09:00:00Z");

  private final EvidenceExportService exportService = new EvidenceExportService();

  @Test
  @Tag("HT-RPL-03")
  @DisplayName("HT-RPL-03 / 3.1.5: exported ZIP verifies offline with only the Ed25519 public key")
  void exportedPackageVerifiesOfflineWithoutSystemAccess() {
    KeyPair signingKey = EvidenceExportService.generateSigningKeyPair();
    ReplaySession session = buildScenarioS6Session();

    EvidencePackage pkg =
        exportService.exportSignedPackage(
            "EVD-2026-001",
            "CASE-2026-001",
            session,
            "AIRAC-2026-13",
            "0.2.0",
            T0.plus(Duration.ofHours(1)),
            signingKey);

    byte[] portableZip = pkg.toZipBytes();

    // Offline verification uses ONLY the ZIP bytes and the Ed25519 public key — zero system access
    EvidenceVerificationResult result =
        StandaloneEvidenceVerifier.verifyZip(portableZip, signingKey.getPublic());

    assertThat(result.valid()).isTrue();
    assertThat(result.errors()).isEmpty();
    assertThat(result.packageId()).isEqualTo("EVD-2026-001");
    assertThat(result.airspaceVersion()).isEqualTo("AIRAC-2026-13");
    assertThat(result.softwareVersion()).isEqualTo("0.2.0");
  }

  @Test
  @Tag("HT-RPL-03")
  @DisplayName("3.1.5 Done-when: changing one byte in positions, alerts, metadata, manifest, or signature makes verification fail")
  void changingOneByteMakesVerificationFail() throws IOException {
    KeyPair signingKey = EvidenceExportService.generateSigningKeyPair();
    EvidencePackage pkg =
        exportService.exportSignedPackage(
            "EVD-2026-002",
            "CASE-2026-001",
            buildScenarioS6Session(),
            "AIRAC-2026-13",
            "0.2.0",
            T0.plus(Duration.ofHours(1)),
            signingKey);

    byte[] cleanZip = pkg.toZipBytes();
    assertThat(StandaloneEvidenceVerifier.verifyZip(cleanZip, signingKey.getPublic()).valid())
        .isTrue();

    // Flip 1 single byte in every entry of the archive and confirm verification fails each time
    List<String> protectedEntries =
        List.of(
            EvidenceExportService.POSITIONS_FILE,
            EvidenceExportService.ALERTS_FILE,
            EvidenceExportService.METADATA_FILE,
            EvidencePackage.MANIFEST_ENTRY,
            EvidencePackage.SIGNATURE_ENTRY);

    for (String entryName : protectedEntries) {
      byte[] tamperedZip = flipOneByteInZipEntry(cleanZip, entryName);
      EvidenceVerificationResult res =
          StandaloneEvidenceVerifier.verifyZip(tamperedZip, signingKey.getPublic());
      assertThat(res.valid())
          .as("Tampering 1 byte in %s must fail verification", entryName)
          .isFalse();
      assertThat(res.errors()).isNotEmpty();
    }

    // Wrong public key must also fail
    KeyPair attackerKey = EvidenceExportService.generateSigningKeyPair();
    assertThat(StandaloneEvidenceVerifier.verifyZip(cleanZip, attackerKey.getPublic()).valid())
        .isFalse();

    // Injecting an unlisted rogue file into the archive must also fail
    Map<String, byte[]> injected = new TreeMap<>(EvidencePackage.readRawZipEntries(cleanZip));
    injected.put("rogue.txt", "injected".getBytes(StandardCharsets.UTF_8));
    byte[] injectedZip = rezip(injected);
    EvidenceVerificationResult injectedRes =
        StandaloneEvidenceVerifier.verifyZip(injectedZip, signingKey.getPublic());
    assertThat(injectedRes.valid()).isFalse();
    assertThat(injectedRes.errors()).anyMatch(e -> e.contains("Unexpected unlisted file"));
  }

  private static ReplaySession buildScenarioS6Session() {
    List<RecordedSurveillanceEvent> events =
        List.of(
            new RecordedSurveillanceEvent(
                "pos-1",
                RecordedEventType.POSITION_REPORT,
                T0,
                "458101",
                "{\"lat\":55.605,\"lon\":12.480,\"altFt\":1250}",
                "helitrack-simulator"),
            new RecordedSurveillanceEvent(
                "alt-1",
                RecordedEventType.ALERT_EVENT,
                T0.plusSeconds(120),
                "458101",
                "{\"alertType\":\"APPROACHING_EKCH_CTR\",\"severity\":\"WARNING\"}",
                "alert-engine"),
            new RecordedSurveillanceEvent(
                "alt-2",
                RecordedEventType.ALERT_EVENT,
                T0.plusSeconds(180),
                "458101",
                "{\"alertType\":\"ENTRY_EKCH_CTR\",\"severity\":\"CRITICAL\"}",
                "alert-engine"));
    return new ReplaySession(
        "rpl-s6-export", T0, T0.plus(Duration.ofMinutes(10)), events, (dest, env) -> {});
  }

  private static byte[] flipOneByteInZipEntry(byte[] zipBytes, String targetEntry)
      throws IOException {
    Map<String, byte[]> entries = new TreeMap<>(EvidencePackage.readRawZipEntries(zipBytes));
    byte[] original = entries.get(targetEntry);
    assertThat(original).as("Entry %s must exist", targetEntry).isNotEmpty();
    byte[] mutated = original.clone();
    mutated[0] = (byte) (mutated[0] ^ 0x01); // flip exactly 1 bit (1 byte changed)
    entries.put(targetEntry, mutated);
    return rezip(entries);
  }

  private static byte[] rezip(Map<String, byte[]> entries) throws IOException {
    ByteArrayOutputStream baos = new ByteArrayOutputStream();
    try (ZipOutputStream zos = new ZipOutputStream(baos, StandardCharsets.UTF_8)) {
      for (Map.Entry<String, byte[]> e : entries.entrySet()) {
        ZipEntry ze = new ZipEntry(e.getKey());
        ze.setTime(0L);
        zos.putNextEntry(ze);
        zos.write(e.getValue());
        zos.closeEntry();
      }
    }
    return baos.toByteArray();
  }
}
