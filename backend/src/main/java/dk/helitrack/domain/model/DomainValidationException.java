package dk.helitrack.domain.model;

import java.util.Objects;

/**
 * Raised when a raw surveillance field fails aviation domain validation. Always carries a
 * {@link RejectionCause} so callers and metrics can count rejections by cause (HT-DOM-01).
 */
public final class DomainValidationException extends IllegalArgumentException {

  private final RejectionCause cause;

  public DomainValidationException(RejectionCause cause, String message) {
    super(Objects.requireNonNull(message, "message must not be null"));
    this.cause = Objects.requireNonNull(cause, "cause must not be null");
  }

  public RejectionCause rejectionCause() {
    return cause;
  }
}
