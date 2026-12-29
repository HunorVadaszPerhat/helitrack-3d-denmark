package dk.helitrack.adapter.out.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import org.locationtech.jts.geom.Point;

/**
 * JPA / Hibernate Spatial entity mapping the {@code position_report} table with a 3D WGS-84 {@code
 * geometry(PointZ, 4326)} column and explicit altitude unit and reference metadata (HT-DOM-02).
 */
@Entity
@Table(name = "position_report")
public class PositionReportEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "id")
  private Long id;

  @Column(name = "icao24", nullable = false, length = 6)
  private String icao24;

  @Column(name = "source_id", nullable = false, length = 64)
  private String sourceId;

  @Column(name = "time_of_applicability", nullable = false)
  private Instant timeOfApplicability;

  @Column(name = "time_of_receipt", nullable = false)
  private Instant timeOfReceipt;

  @Column(name = "position", nullable = false, columnDefinition = "geometry(PointZ, 4326)")
  private Point position;

  @Column(name = "position_z_reference", nullable = false, length = 32)
  private String positionZReference;

  @Column(name = "pressure_altitude_value")
  private Double pressureAltitudeValue;

  @Column(name = "pressure_altitude_unit", length = 16)
  private String pressureAltitudeUnit;

  @Column(name = "pressure_altitude_reference", length = 32)
  private String pressureAltitudeReference;

  @Column(name = "geometric_altitude_value")
  private Double geometricAltitudeValue;

  @Column(name = "geometric_altitude_unit", length = 16)
  private String geometricAltitudeUnit;

  @Column(name = "geometric_altitude_reference", length = 32)
  private String geometricAltitudeReference;

  @Column(name = "callsign", length = 8)
  private String callsign;

  @Column(name = "squawk", length = 4)
  private String squawk;

  @Column(name = "ground_speed_knots")
  private Double groundSpeedKnots;

  @Column(name = "true_track_deg")
  private Double trueTrackDeg;

  @Column(name = "nic")
  private Short nic;

  @Column(name = "nac_p")
  private Short nacP;

  @Column(name = "sil")
  private Short sil;

  @Column(name = "on_ground", nullable = false)
  private boolean onGround;

  protected PositionReportEntity() {}

  public PositionReportEntity(
      String icao24,
      String sourceId,
      Instant timeOfApplicability,
      Instant timeOfReceipt,
      Point position,
      String positionZReference,
      Double pressureAltitudeValue,
      String pressureAltitudeUnit,
      String pressureAltitudeReference,
      Double geometricAltitudeValue,
      String geometricAltitudeUnit,
      String geometricAltitudeReference,
      String callsign,
      String squawk,
      Double groundSpeedKnots,
      Double trueTrackDeg,
      Short nic,
      Short nacP,
      Short sil,
      boolean onGround) {
    this.icao24 = icao24;
    this.sourceId = sourceId;
    this.timeOfApplicability = timeOfApplicability;
    this.timeOfReceipt = timeOfReceipt;
    this.position = position;
    this.positionZReference = positionZReference;
    this.pressureAltitudeValue = pressureAltitudeValue;
    this.pressureAltitudeUnit = pressureAltitudeUnit;
    this.pressureAltitudeReference = pressureAltitudeReference;
    this.geometricAltitudeValue = geometricAltitudeValue;
    this.geometricAltitudeUnit = geometricAltitudeUnit;
    this.geometricAltitudeReference = geometricAltitudeReference;
    this.callsign = callsign;
    this.squawk = squawk;
    this.groundSpeedKnots = groundSpeedKnots;
    this.trueTrackDeg = trueTrackDeg;
    this.nic = nic;
    this.nacP = nacP;
    this.sil = sil;
    this.onGround = onGround;
  }

  public Long getId() {
    return id;
  }

  public String getIcao24() {
    return icao24;
  }

  public String getSourceId() {
    return sourceId;
  }

  public Instant getTimeOfApplicability() {
    return timeOfApplicability;
  }

  public Instant getTimeOfReceipt() {
    return timeOfReceipt;
  }

  public Point getPosition() {
    return position;
  }

  public String getPositionZReference() {
    return positionZReference;
  }

  public Double getPressureAltitudeValue() {
    return pressureAltitudeValue;
  }

  public String getPressureAltitudeUnit() {
    return pressureAltitudeUnit;
  }

  public String getPressureAltitudeReference() {
    return pressureAltitudeReference;
  }

  public Double getGeometricAltitudeValue() {
    return geometricAltitudeValue;
  }

  public String getGeometricAltitudeUnit() {
    return geometricAltitudeUnit;
  }

  public String getGeometricAltitudeReference() {
    return geometricAltitudeReference;
  }

  public String getCallsign() {
    return callsign;
  }

  public String getSquawk() {
    return squawk;
  }

  public Double getGroundSpeedKnots() {
    return groundSpeedKnots;
  }

  public Double getTrueTrackDeg() {
    return trueTrackDeg;
  }

  public Short getNic() {
    return nic;
  }

  public Short getNacP() {
    return nacP;
  }

  public Short getSil() {
    return sil;
  }

  public boolean isOnGround() {
    return onGround;
  }
}
