package dk.helitrack.domain.replay;

import java.util.List;
import java.util.Objects;

/**
 * Outcome of offline cryptographic and hash-list verification of an {@link EvidencePackage}
 * (Sub-Task 3.1.5; {@code HT-RPL-03}).
 */
public record EvidenceVerificationResult(
    boolean valid,
    List<String> errors,
    String packageId,
    String airspaceVersion,
    String softwareVersion) {

  public EvidenceVerificationResult {
    errors = List.copyOf(Objects.requireNonNull(errors, "errors must not be null"));
    if (valid && !errors.isEmpty()) {
      throw new IllegalArgumentException("Valid verification result must not contain errors");
    }
    if (!valid && errors.isEmpty()) {
      throw new IllegalArgumentException("Invalid verification result must explain at least one error");
    }
  }
}
