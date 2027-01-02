package dk.helitrack.application.replay;

import dk.helitrack.domain.replay.EvidenceManifest;
import dk.helitrack.domain.replay.EvidencePackage;
import dk.helitrack.domain.replay.RecordedEventType;
import dk.helitrack.domain.replay.RecordedSurveillanceEvent;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.Signature;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Exports a cryptographically signed evidence package (positions, alerts, airspace version,
 * software version, SHA-256 hash list, and Ed25519 signature) for offline incident investigation
 * (Sub-Task 3.1.5; {@code HT-RPL-03}; Scenario S6).
 */
public final class EvidenceExportService {

  public static final String POSITIONS_FILE = "positions.ndjson";
  public static final String ALERTS_FILE = "alerts.ndjson";
  public static final String METADATA_FILE = "metadata.json";

  /** Generates a fresh Ed25519 signing key pair for evidence export. */
  public static KeyPair generateSigningKeyPair() {
    try {
      KeyPairGenerator kpg = KeyPairGenerator.getInstance(EvidenceManifest.SIGNING_ALGORITHM_ED25519);
      return kpg.generateKeyPair();
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("Ed25519 KeyPairGenerator unavailable", e);
    }
  }

  /**
   * Builds and signs a self-contained {@link EvidencePackage} from a replay session.
   *
   * <p>Outside of this system nobody checks a role, so the labels go with the data: one in every
   * line, and the highest in the signed manifest. The metadata says for which clearance the events
   * were chosen. Below the highest one, the package may be incomplete (Sub-Task 3.6.3).
   */
  public EvidencePackage exportSignedPackage(
      String packageId,
      String caseId,
      ReplaySession session,
      String airspaceVersion,
      String softwareVersion,
      Instant exportedAt,
      KeyPair signingKeyPair) {
    Objects.requireNonNull(session, "session must not be null");
    Objects.requireNonNull(signingKeyPair, "signingKeyPair must not be null");

    StringBuilder positionsNdjson = new StringBuilder();
    StringBuilder alertsNdjson = new StringBuilder();

    for (RecordedSurveillanceEvent evt : session.recordedEvents()) {
      String line =
          "{\"eventId\":\""
              + escapeJson(evt.eventId())
              + "\",\"type\":\""
              + evt.type().name()
              + "\",\"occurredAt\":\""
              + evt.occurredAt()
              + "\",\"subjectId\":\""
              + escapeJson(evt.subjectId())
              + "\",\"source\":\""
              + escapeJson(evt.originalSource())
              + "\",\"label\":\""
              + evt.label()
              + "\",\"payload\":"
              + evt.payloadJson()
              + "}\n";
      if (evt.type() == RecordedEventType.ALERT_EVENT) {
        alertsNdjson.append(line);
      } else {
        positionsNdjson.append(line);
      }
    }

    String metadataJson =
        "{\n"
            + "  \"packageId\": \"" + escapeJson(packageId) + "\",\n"
            + "  \"caseId\": \"" + escapeJson(caseId) + "\",\n"
            + "  \"sessionId\": \"" + escapeJson(session.sessionId()) + "\",\n"
            + "  \"exportedAt\": \"" + exportedAt + "\",\n"
            + "  \"airspaceVersion\": \"" + escapeJson(airspaceVersion) + "\",\n"
            + "  \"softwareVersion\": \"" + escapeJson(softwareVersion) + "\",\n"
            + "  \"label\": \"" + session.label() + "\",\n"
            + "  \"clearance\": \"" + session.clearance() + "\",\n"
            + "  \"totalEvents\": " + session.totalEvents() + ",\n"
            + "  \"totalAlerts\": " + session.totalAlerts() + "\n"
            + "}\n";

    Map<String, byte[]> payloadFiles = new TreeMap<>();
    payloadFiles.put(POSITIONS_FILE, positionsNdjson.toString().getBytes(StandardCharsets.UTF_8));
    payloadFiles.put(ALERTS_FILE, alertsNdjson.toString().getBytes(StandardCharsets.UTF_8));
    payloadFiles.put(METADATA_FILE, metadataJson.getBytes(StandardCharsets.UTF_8));

    Map<String, String> hashes = new TreeMap<>();
    for (Map.Entry<String, byte[]> entry : payloadFiles.entrySet()) {
      hashes.put(entry.getKey(), sha256Hex(entry.getValue()));
    }

    String publicKeyBase64 =
        Base64.getEncoder().encodeToString(signingKeyPair.getPublic().getEncoded());

    EvidenceManifest manifest =
        new EvidenceManifest(
            packageId,
            caseId,
            session.sessionId(),
            exportedAt,
            airspaceVersion,
            softwareVersion,
            session.label(),
            EvidenceManifest.SIGNING_ALGORITHM_ED25519,
            publicKeyBase64,
            hashes);

    byte[] manifestBytes = manifest.canonicalBytes();
    String signatureBase64 = signEd25519(manifestBytes, signingKeyPair);

    return new EvidencePackage(manifest, manifestBytes, signatureBase64, payloadFiles);
  }

  static String sha256Hex(byte[] bytes) {
    try {
      MessageDigest md = MessageDigest.getInstance("SHA-256");
      return HexFormat.of().formatHex(md.digest(bytes));
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("SHA-256 unavailable", e);
    }
  }

  private static String signEd25519(byte[] data, KeyPair keyPair) {
    try {
      Signature sig = Signature.getInstance(EvidenceManifest.SIGNING_ALGORITHM_ED25519);
      sig.initSign(keyPair.getPrivate());
      sig.update(data);
      return Base64.getEncoder().encodeToString(sig.sign());
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("Ed25519 signing failed", e);
    }
  }

  private static String escapeJson(String raw) {
    return raw.replace("\\", "\\\\").replace("\"", "\\\"");
  }
}
