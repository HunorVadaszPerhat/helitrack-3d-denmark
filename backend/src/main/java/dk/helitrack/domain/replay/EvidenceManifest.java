package dk.helitrack.domain.replay;

import dk.helitrack.domain.release.ReleaseLabel;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Signed manifest inside an exported investigation evidence package (Sub-Task 3.1.5; {@code
 * HT-RPL-03}).
 *
 * <p>Records the airspace version, software version, signing algorithm, public key, and a sorted
 * SHA-256 hash list of every payload file so the package can be verified offline without access to
 * HeliTrack.
 *
 * @param label the highest label in the package (Sub-Task 3.6.3). The signature covers it, together
 *     with the hashes, so nobody can take it off or put it on other data. STANAG 4778 calls this a
 *     cryptographic binding
 */
public record EvidenceManifest(
    String packageId,
    String caseId,
    String sessionId,
    Instant exportedAt,
    String airspaceVersion,
    String softwareVersion,
    ReleaseLabel label,
    String signingAlgorithm,
    String publicKeyBase64,
    Map<String, String> fileSha256Hashes) {

  public static final String SIGNING_ALGORITHM_ED25519 = "Ed25519";

  public EvidenceManifest {
    if (packageId == null || packageId.isBlank()) {
      throw new IllegalArgumentException("packageId must not be blank");
    }
    if (caseId == null || caseId.isBlank()) {
      throw new IllegalArgumentException("caseId must not be blank");
    }
    if (sessionId == null || sessionId.isBlank()) {
      throw new IllegalArgumentException("sessionId must not be blank");
    }
    Objects.requireNonNull(exportedAt, "exportedAt must not be null");
    if (airspaceVersion == null || airspaceVersion.isBlank()) {
      throw new IllegalArgumentException("airspaceVersion must not be blank");
    }
    if (softwareVersion == null || softwareVersion.isBlank()) {
      throw new IllegalArgumentException("softwareVersion must not be blank");
    }
    Objects.requireNonNull(label, "label must not be null");
    if (signingAlgorithm == null || signingAlgorithm.isBlank()) {
      throw new IllegalArgumentException("signingAlgorithm must not be blank");
    }
    if (publicKeyBase64 == null || publicKeyBase64.isBlank()) {
      throw new IllegalArgumentException("publicKeyBase64 must not be blank");
    }
    Objects.requireNonNull(fileSha256Hashes, "fileSha256Hashes must not be null");
    if (fileSha256Hashes.isEmpty()) {
      throw new IllegalArgumentException("fileSha256Hashes must not be empty");
    }
    // Always store in deterministic sorted key order for reproducible canonical signing.
    fileSha256Hashes = Collections.unmodifiableMap(new TreeMap<>(fileSha256Hashes));
  }

  /**
   * Produces deterministic UTF-8 canonical bytes of this manifest for Ed25519 signing and offline
   * verification.
   */
  public byte[] canonicalBytes() {
    StringBuilder sb = new StringBuilder();
    sb.append("packageId=").append(packageId).append('\n');
    sb.append("caseId=").append(caseId).append('\n');
    sb.append("sessionId=").append(sessionId).append('\n');
    sb.append("exportedAt=").append(exportedAt).append('\n');
    sb.append("airspaceVersion=").append(airspaceVersion).append('\n');
    sb.append("softwareVersion=").append(softwareVersion).append('\n');
    sb.append("label=").append(label).append('\n');
    sb.append("signingAlgorithm=").append(signingAlgorithm).append('\n');
    sb.append("publicKeyBase64=").append(publicKeyBase64).append('\n');
    for (Map.Entry<String, String> entry : fileSha256Hashes.entrySet()) {
      sb.append("sha256.").append(entry.getKey()).append('=').append(entry.getValue()).append('\n');
    }
    return sb.toString().getBytes(StandardCharsets.UTF_8);
  }

  /** Parses canonical manifest bytes back into an {@link EvidenceManifest}. */
  public static EvidenceManifest parseCanonical(byte[] canonicalBytes) {
    Objects.requireNonNull(canonicalBytes, "canonicalBytes must not be null");
    String text = new String(canonicalBytes, StandardCharsets.UTF_8);
    Map<String, String> props = new LinkedHashMap<>();
    Map<String, String> hashes = new TreeMap<>();

    for (String line : text.split("\n")) {
      if (line.isBlank()) {
        continue;
      }
      int eq = line.indexOf('=');
      if (eq <= 0) {
        throw new IllegalArgumentException("Malformed manifest line: " + line);
      }
      String key = line.substring(0, eq);
      String value = line.substring(eq + 1);
      if (key.startsWith("sha256.")) {
        hashes.put(key.substring("sha256.".length()), value);
      } else {
        props.put(key, value);
      }
    }

    return new EvidenceManifest(
        props.get("packageId"),
        props.get("caseId"),
        props.get("sessionId"),
        Instant.parse(Objects.requireNonNull(props.get("exportedAt"), "missing exportedAt")),
        props.get("airspaceVersion"),
        props.get("softwareVersion"),
        ReleaseLabel.valueOf(Objects.requireNonNull(props.get("label"), "missing label")),
        props.get("signingAlgorithm"),
        props.get("publicKeyBase64"),
        hashes);
  }
}
