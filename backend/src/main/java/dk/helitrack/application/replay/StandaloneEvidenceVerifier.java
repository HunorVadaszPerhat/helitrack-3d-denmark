package dk.helitrack.application.replay;

import dk.helitrack.domain.replay.EvidenceManifest;
import dk.helitrack.domain.replay.EvidencePackage;
import dk.helitrack.domain.replay.EvidenceVerificationResult;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Stateless, offline evidence verifier that requires ZERO access to HeliTrack, its database, or
 * its network — only the portable ZIP archive and the trusted Ed25519 public key (Sub-Task 3.1.5;
 * {@code HT-RPL-03}).
 */
public final class StandaloneEvidenceVerifier {

  private StandaloneEvidenceVerifier() {}

  /**
   * Verifies a portable evidence ZIP archive offline using only {@code trustedPublicKey}.
   *
   * <p>Any single-byte modification to any payload file, the manifest, or the signature — or any
   * missing/injected file — causes verification to fail.
   */
  public static EvidenceVerificationResult verifyZip(byte[] zipBytes, PublicKey trustedPublicKey) {
    Objects.requireNonNull(zipBytes, "zipBytes must not be null");
    Objects.requireNonNull(trustedPublicKey, "trustedPublicKey must not be null");

    Map<String, byte[]> entries;
    try {
      entries = EvidencePackage.readRawZipEntries(zipBytes);
    } catch (IllegalArgumentException e) {
      return new EvidenceVerificationResult(false, List.of("Corrupt ZIP archive: " + e.getMessage()), null, null, null);
    }

    List<String> errors = new ArrayList<>();
    byte[] manifestBytes = entries.get(EvidencePackage.MANIFEST_ENTRY);
    byte[] sigBytesUtf8 = entries.get(EvidencePackage.SIGNATURE_ENTRY);

    if (manifestBytes == null) {
      errors.add("Missing required entry: " + EvidencePackage.MANIFEST_ENTRY);
    }
    if (sigBytesUtf8 == null) {
      errors.add("Missing required entry: " + EvidencePackage.SIGNATURE_ENTRY);
    }
    if (!errors.isEmpty()) {
      return new EvidenceVerificationResult(false, errors, null, null, null);
    }

    // 1. Verify Ed25519 signature over the exact raw manifest bytes FIRST.
    String sigBase64 = new String(sigBytesUtf8, StandardCharsets.UTF_8).trim();
    if (!verifyEd25519(manifestBytes, sigBase64, trustedPublicKey)) {
      errors.add("Ed25519 signature verification failed for " + EvidencePackage.MANIFEST_ENTRY);
    }

    // 2. Parse manifest metadata and hash list.
    EvidenceManifest manifest;
    try {
      manifest = EvidenceManifest.parseCanonical(manifestBytes);
    } catch (RuntimeException e) {
      errors.add("Malformed manifest: " + e.getMessage());
      return new EvidenceVerificationResult(false, errors, null, null, null);
    }

    // 3. Verify embedded public key matches the caller's trusted key.
    String expectedKeyB64 = Base64.getEncoder().encodeToString(trustedPublicKey.getEncoded());
    if (!expectedKeyB64.equals(manifest.publicKeyBase64())) {
      errors.add("Manifest publicKeyBase64 does not match trusted public key");
    }

    // 4. Verify every file in the manifest exists and its SHA-256 matches byte-for-byte.
    for (Map.Entry<String, String> hashEntry : manifest.fileSha256Hashes().entrySet()) {
      String fileName = hashEntry.getKey();
      String expectedHash = hashEntry.getValue();
      byte[] content = entries.get(fileName);
      if (content == null) {
        errors.add("Missing payload file listed in manifest: " + fileName);
      } else {
        String actualHash = sha256Hex(content);
        if (!expectedHash.equals(actualHash)) {
          errors.add(
              "SHA-256 mismatch for " + fileName + " (expected " + expectedHash + ", got " + actualHash + ")");
        }
      }
    }

    // 5. Reject any extra unlisted / injected files in the archive.
    for (String entryName : entries.keySet()) {
      if (entryName.equals(EvidencePackage.MANIFEST_ENTRY)
          || entryName.equals(EvidencePackage.SIGNATURE_ENTRY)) {
        continue;
      }
      if (!manifest.fileSha256Hashes().containsKey(entryName)) {
        errors.add("Unexpected unlisted file in evidence archive: " + entryName);
      }
    }

    return new EvidenceVerificationResult(
        errors.isEmpty(),
        errors,
        manifest.packageId(),
        manifest.airspaceVersion(),
        manifest.softwareVersion());
  }

  private static boolean verifyEd25519(byte[] data, String sigBase64, PublicKey publicKey) {
    try {
      byte[] sigBytes = Base64.getDecoder().decode(sigBase64);
      Signature sig = Signature.getInstance(EvidenceManifest.SIGNING_ALGORITHM_ED25519);
      sig.initVerify(publicKey);
      sig.update(data);
      return sig.verify(sigBytes);
    } catch (IllegalArgumentException | GeneralSecurityException e) {
      return false;
    }
  }

  private static String sha256Hex(byte[] bytes) {
    try {
      MessageDigest md = MessageDigest.getInstance("SHA-256");
      return HexFormat.of().formatHex(md.digest(bytes));
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("SHA-256 unavailable", e);
    }
  }
}
