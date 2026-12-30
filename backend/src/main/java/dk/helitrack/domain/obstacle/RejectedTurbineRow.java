package dk.helitrack.domain.obstacle;

/**
 * Audit record for a single row rejected during Danish Energy Agency turbine register import
 * (Sub-Task 2.6.1).
 */
public record RejectedTurbineRow(int rowNumber, String rawGsrnId, String reason) {

  public RejectedTurbineRow {
    if (rowNumber < 1) {
      throw new IllegalArgumentException("rowNumber must be >= 1: " + rowNumber);
    }
    rawGsrnId = rawGsrnId == null ? "" : rawGsrnId.trim();
    if (reason == null || reason.isBlank()) {
      throw new IllegalArgumentException("Rejection reason must not be blank");
    }
  }
}
