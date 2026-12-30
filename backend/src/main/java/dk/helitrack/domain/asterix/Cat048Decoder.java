package dk.helitrack.domain.asterix;

import dk.helitrack.domain.prediction.Wgs84Ellipsoid;
import dk.helitrack.domain.prediction.Wgs84Ellipsoid.DirectResult;
import java.util.Objects;
import java.util.Optional;

/**
 * EUROCONTROL ASTERIX Category 048 Edition 1.32 (Monoradar Target Reports) field decoder with
 * polar-to-WGS-84 projection via the SAC/SIC source table (Sub-Task 3.2.4; {@code HT-SUR-03}).
 */
public final class Cat048Decoder {

  private static final double RHO_LSB_NM = 1.0 / 256.0;
  private static final double THETA_LSB_DEG = 360.0 / 65536.0;
  private static final double GROUND_SPEED_LSB_KT = (1.0 / (1 << 14)) * 3600.0;
  private static final double METRES_PER_NM = 1852.0;

  public record DecodedCat048Report(
      int sac,
      int sic,
      String sensorId,
      Double timeOfDaySec,
      Double rangeNm,
      Double azimuthDeg,
      Double latitudeDeg,
      Double longitudeDeg,
      String mode3AOctal,
      Integer flightLevelFeet,
      String icao24,
      String callsign,
      Integer trackNumber,
      Double groundSpeedKnots,
      Double headingDeg) {}

  private Cat048Decoder() {}

  public static DecodedCat048Report decode(
      AsterixDataRecord record, AsterixSourceTable sourceTable) {
    Objects.requireNonNull(record, "record must not be null");
    Objects.requireNonNull(sourceTable, "sourceTable must not be null");
    if (record.category() != 48) {
      throw new IllegalArgumentException("Expected ASTERIX CAT 48, got CAT " + record.category());
    }

    int sac = 0;
    int sic = 0;
    byte[] src = record.itemsById().get("I048/010");
    if (src != null && src.length == 2) {
      sac = src[0] & 0xFF;
      sic = src[1] & 0xFF;
    }
    Optional<AsterixSensorSource> sensorOpt = sourceTable.lookup(sac, sic);
    String sensorId = sourceTable.resolveSensorName(sac, sic);

    Double timeSec = null;
    byte[] tod = record.itemsById().get("I048/140");
    if (tod != null && tod.length == 3) {
      int ticks = ((tod[0] & 0xFF) << 16) | ((tod[1] & 0xFF) << 8) | (tod[2] & 0xFF);
      timeSec = ticks / 128.0;
    }

    Double rangeNm = null;
    Double azimuthDeg = null;
    Double latDeg = null;
    Double lonDeg = null;
    byte[] polar = record.itemsById().get("I048/040");
    if (polar != null && polar.length == 4) {
      int rhoRaw = ((polar[0] & 0xFF) << 8) | (polar[1] & 0xFF);
      int thetaRaw = ((polar[2] & 0xFF) << 8) | (polar[3] & 0xFF);
      rangeNm = rhoRaw * RHO_LSB_NM;
      azimuthDeg = thetaRaw * THETA_LSB_DEG;
      if (sensorOpt.isPresent()) {
        AsterixSensorSource radar = sensorOpt.get();
        DirectResult projected =
            Wgs84Ellipsoid.direct(
                radar.siteLatitudeDeg(),
                radar.siteLongitudeDeg(),
                azimuthDeg,
                rangeNm * METRES_PER_NM);
        latDeg = projected.latitudeDegrees();
        lonDeg = projected.longitudeDegrees();
      }
    }

    String mode3A = null;
    byte[] m3a = record.itemsById().get("I048/070");
    if (m3a != null && m3a.length == 2) {
      int code12 = ((m3a[0] & 0x0F) << 8) | (m3a[1] & 0xFF);
      mode3A = String.format("%04o", code12);
    }

    Integer flFeet = null;
    byte[] fl = record.itemsById().get("I048/090");
    if (fl != null && fl.length == 2) {
      int raw14 = ((fl[0] & 0x3F) << 8) | (fl[1] & 0xFF);
      // 14-bit two's complement sign extension
      int signed14 = (raw14 & 0x2000) != 0 ? (raw14 | 0xFFFFC000) : raw14;
      flFeet = signed14 * 25;
    }

    String icao24 = null;
    byte[] addr = record.itemsById().get("I048/220");
    if (addr != null && addr.length == 3) {
      icao24 = String.format("%02X%02X%02X", addr[0] & 0xFF, addr[1] & 0xFF, addr[2] & 0xFF);
    }

    String callsign = null;
    byte[] ident = record.itemsById().get("I048/240");
    if (ident != null && ident.length == 6) {
      callsign = Cat021Decoder.decodeIcao6BitCallsign(ident);
    }

    Integer trackNumber = null;
    byte[] trk = record.itemsById().get("I048/161");
    if (trk != null && trk.length == 2) {
      trackNumber = ((trk[0] & 0x0F) << 8) | (trk[1] & 0xFF);
    }

    Double gsKt = null;
    Double hdgDeg = null;
    byte[] vel = record.itemsById().get("I048/200");
    if (vel != null && vel.length == 4) {
      int gsRaw = ((vel[0] & 0xFF) << 8) | (vel[1] & 0xFF);
      int hdgRaw = ((vel[2] & 0xFF) << 8) | (vel[3] & 0xFF);
      gsKt = gsRaw * GROUND_SPEED_LSB_KT;
      hdgDeg = hdgRaw * THETA_LSB_DEG;
    }

    return new DecodedCat048Report(
        sac,
        sic,
        sensorId,
        timeSec,
        rangeNm,
        azimuthDeg,
        latDeg,
        lonDeg,
        mode3A,
        flFeet,
        icao24,
        callsign,
        trackNumber,
        gsKt,
        hdgDeg);
  }
}
