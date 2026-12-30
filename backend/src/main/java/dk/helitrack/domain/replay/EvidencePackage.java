package dk.helitrack.domain.replay;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Self-contained signed evidence package containing positions, alerts, metadata (airspace and
 * software versions), a canonical SHA-256 hash list ({@code manifest.txt}), and an Ed25519
 * signature ({@code manifest.sig}) (Sub-Task 3.1.5; {@code HT-RPL-03}).
 */
public final class EvidencePackage {

  public static final String MANIFEST_ENTRY = "manifest.txt";
  public static final String SIGNATURE_ENTRY = "manifest.sig";

  private final EvidenceManifest manifest;
  private final byte[] manifestBytes;
  private final String manifestSignatureBase64;
  private final Map<String, byte[]> payloadFiles;

  public EvidencePackage(
      EvidenceManifest manifest,
      byte[] manifestBytes,
      String manifestSignatureBase64,
      Map<String, byte[]> payloadFiles) {
    this.manifest = Objects.requireNonNull(manifest, "manifest must not be null");
    this.manifestBytes = Objects.requireNonNull(manifestBytes, "manifestBytes must not be null").clone();
    if (manifestSignatureBase64 == null || manifestSignatureBase64.isBlank()) {
      throw new IllegalArgumentException("manifestSignatureBase64 must not be blank");
    }
    this.manifestSignatureBase64 = manifestSignatureBase64;
    Objects.requireNonNull(payloadFiles, "payloadFiles must not be null");
    Map<String, byte[]> copy = new TreeMap<>();
    for (Map.Entry<String, byte[]> e : payloadFiles.entrySet()) {
      copy.put(e.getKey(), e.getValue().clone());
    }
    this.payloadFiles = Collections.unmodifiableMap(copy);
  }

  public EvidenceManifest manifest() {
    return manifest;
  }

  public byte[] manifestBytes() {
    return manifestBytes.clone();
  }

  public String manifestSignatureBase64() {
    return manifestSignatureBase64;
  }

  public Map<String, byte[]> payloadFiles() {
    Map<String, byte[]> copy = new TreeMap<>();
    for (Map.Entry<String, byte[]> e : payloadFiles.entrySet()) {
      copy.put(e.getKey(), e.getValue().clone());
    }
    return Collections.unmodifiableMap(copy);
  }

  /** Serializes this evidence package into a portable ZIP archive for offline transfer. */
  public byte[] toZipBytes() {
    ByteArrayOutputStream baos = new ByteArrayOutputStream();
    try (ZipOutputStream zos = new ZipOutputStream(baos, StandardCharsets.UTF_8)) {
      for (Map.Entry<String, byte[]> entry : payloadFiles.entrySet()) {
        writeZipEntry(zos, entry.getKey(), entry.getValue());
      }
      writeZipEntry(zos, MANIFEST_ENTRY, manifestBytes);
      writeZipEntry(zos, SIGNATURE_ENTRY, manifestSignatureBase64.getBytes(StandardCharsets.UTF_8));
    } catch (IOException e) {
      throw new IllegalStateException("Failed to serialize EvidencePackage to ZIP", e);
    }
    return baos.toByteArray();
  }

  /** Reads raw entries from a portable evidence ZIP archive without trusting its contents yet. */
  public static Map<String, byte[]> readRawZipEntries(byte[] zipBytes) {
    Objects.requireNonNull(zipBytes, "zipBytes must not be null");
    Map<String, byte[]> entries = new TreeMap<>();
    try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zipBytes), StandardCharsets.UTF_8)) {
      ZipEntry ze;
      while ((ze = zis.getNextEntry()) != null) {
        if (!ze.isDirectory()) {
          entries.put(ze.getName(), zis.readAllBytes());
        }
        zis.closeEntry();
      }
    } catch (IOException e) {
      throw new IllegalArgumentException("Invalid evidence ZIP archive", e);
    }
    return entries;
  }

  private static void writeZipEntry(ZipOutputStream zos, String name, byte[] content)
      throws IOException {
    ZipEntry entry = new ZipEntry(name);
    entry.setTime(0L); // deterministic ZIP timestamps for reproducible evidence bundles
    zos.putNextEntry(entry);
    zos.write(content);
    zos.closeEntry();
  }
}
