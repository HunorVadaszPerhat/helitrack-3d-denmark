package dk.helitrack.adapter.out.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** JPA entity mapping the {@code aircraft} registry table. */
@Entity
@Table(name = "aircraft")
public class AircraftEntity {

  @Id
  @Column(name = "icao24", nullable = false, length = 6)
  private String icao24;

  @Column(name = "last_callsign", length = 8)
  private String lastCallsign;

  @Column(name = "icao_type_designator", length = 8)
  private String icaoTypeDesignator;

  @Column(name = "emitter_category")
  private Short emitterCategory;

  @Column(name = "first_seen_at", nullable = false)
  private Instant firstSeenAt;

  @Column(name = "last_seen_at", nullable = false)
  private Instant lastSeenAt;

  protected AircraftEntity() {}

  public AircraftEntity(
      String icao24,
      String lastCallsign,
      String icaoTypeDesignator,
      Short emitterCategory,
      Instant firstSeenAt,
      Instant lastSeenAt) {
    this.icao24 = icao24;
    this.lastCallsign = lastCallsign;
    this.icaoTypeDesignator = icaoTypeDesignator;
    this.emitterCategory = emitterCategory;
    this.firstSeenAt = firstSeenAt;
    this.lastSeenAt = lastSeenAt;
  }

  public String getIcao24() {
    return icao24;
  }

  public String getLastCallsign() {
    return lastCallsign;
  }

  public String getIcaoTypeDesignator() {
    return icaoTypeDesignator;
  }

  public Short getEmitterCategory() {
    return emitterCategory;
  }

  public Instant getFirstSeenAt() {
    return firstSeenAt;
  }

  public Instant getLastSeenAt() {
    return lastSeenAt;
  }
}
