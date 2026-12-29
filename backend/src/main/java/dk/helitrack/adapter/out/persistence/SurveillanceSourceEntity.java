package dk.helitrack.adapter.out.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** JPA entity mapping the {@code surveillance_source} reference table. */
@Entity
@Table(name = "surveillance_source")
public class SurveillanceSourceEntity {

  @Id
  @Column(name = "source_id", nullable = false, length = 64)
  private String sourceId;

  @Column(name = "provenance", nullable = false, length = 16)
  private String provenance;

  @Column(name = "description")
  private String description;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  protected SurveillanceSourceEntity() {}

  public SurveillanceSourceEntity(
      String sourceId, String provenance, String description, Instant createdAt) {
    this.sourceId = sourceId;
    this.provenance = provenance;
    this.description = description;
    this.createdAt = createdAt;
  }

  public String getSourceId() {
    return sourceId;
  }

  public String getProvenance() {
    return provenance;
  }

  public String getDescription() {
    return description;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }
}
