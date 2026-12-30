package dk.helitrack.domain.asterix;

import dk.helitrack.domain.surveillance.SurveillanceQuality;
import java.util.Objects;

/**
 * EUROCONTROL ASTERIX Category 021 Edition 2.7 (ADS-B Target Reports) field decoder (Sub-Task
 * 3.2.4; {@code HT-SUR-03}).
 */
public final class Cat021Decoder {

  private static final String ICAO_6BIT_CHARSET =
      "#ABCDEFGHIJKLMNOPQRSTUVWXYZ##### ###############0123456789######";
  private static final double WGS84_24BIT_LSB = 180.0 / (1 << 23);
  private static final double WGS84_32BIT_LSB = 180.0 / (double) (1L << 30);
  private static final double GROUND_SPEED_LSB_KT = (1.0 / (1 << 14)) * 3600.0; // NM/s -> kt
  private static final double TRACK_ANGLE_LSB_DEG = 360.0 / 65536.0;

  public record DecodedCat021Report(
      int sac,
      int sic,
      String sensorId,
      String icao24,
      String callsign,
      Double timeOfApplicabilitySec,
      Double latitudeDeg,
      Double longitudeDeg,
      Integer flightLevelFeet,
      Double geometricHeightFeet,
      Double groundSpeedKnots,
      Double trackAngleDeg,
      SurveillanceQuality quality) {}

  private Cat021Decoder() {}

  public static DecodedCat021Report decode(
      AsterixDataRecord record, AsterixSourceTable sourceTable) {
    Objects.requireNonNull(record, "record must not be null");
    Objects.requireNonNull(sourceTable, "sourceTable must not be null");
    if (record.category() != 21) {
      throw new IllegalArgumentException("Expected ASTERIX CAT 21, got CAT " + record.category());
    }

    int sac = 0;
    int sic = 0;
    byte[] src = record.itemsById().get("I021/010");
    if (src != null && src.length == 2) {
      sac = src[0] & 0xFF;
      sic = src[1] & 0xFF;
    }
    String sensorId = sourceTable.resolveSensorName(sac, sic);

    String icao24 = null;
    byte[] addr = record.itemsById().get("I021/080");
    if (addr != null && addr.length == 3) {
      icao24 = String.format("%02X%02X%02X", addr[0] & 0xFF, addr[1] & 0xFF, addr[2] & 0xFF);
    }

    Double timeSec = null;
    byte[] toa = record.itemsById().get("I021/071");
    if (toa == null) {
      toa = record.itemsById().get("I021/073");
    }
    if (toa != null && toa.length == 3) {
      int ticks = ((toa[0] & 0xFF) << 16) | ((toa[1] & 0xFF) << 8) | (toa[2] & 0xFF);
      timeSec = ticks / 128.0;
    }

    Double latDeg = null;
    Double lonDeg = null;
    byte[] hiPos = record.itemsById().get("I021/131");
    byte[] stdPos = record.itemsById().get("I021/130");
    if (hiPos != null && hiPos.length == 8) {
      int rawLat = readSigned32(hiPos, 0);
      int rawLon = readSigned32(hiPos, 4);
      latDeg = rawLat * WGS84_32BIT_LSB;
      lonDeg = rawLon * WGS84_32BIT_LSB;
    } else if (stdPos != null && stdPos.length == 6) {
      int rawLat = readSigned24(stdPos, 0);
      int rawLon = readSigned24(stdPos, 3);
      latDeg = rawLat * WGS84_24BIT_LSB;
      lonDeg = rawLon * WGS84_24BIT_LSB;
    }

    Integer flFeet = null;
    byte[] fl = record.itemsById().get("I021/145");
    if (fl != null && fl.length == 2) {
      int rawFl = readSigned16(fl, 0);
      flFeet = rawFl * 25; // LSB = 1/4 FL = 25 ft
    }

    Double geoHeightFt = null;
    byte[] gh = record.itemsById().get("I021/140");
    if (gh != null && gh.length == 2) {
      geoHeightFt = readSigned16(gh, 0) * 6.25;
    }

    Double gsKt = null;
    Double trackDeg = null;
    byte[] agv = record.itemsById().get("I021/160");
    if (agv != null && agv.length == 4) {
      int gsRaw = ((agv[0] & 0x7F) << 8) | (agv[1] & 0xFF);
      int taRaw = ((agv[2] & 0xFF) << 8) | (agv[3] & 0xFF);
      gsKt = gsRaw * GROUND_SPEED_LSB_KT;
      trackDeg = taRaw * TRACK_ANGLE_LSB_DEG;
    }

    String callsign = null;
    byte[] ident = record.itemsById().get("I021/170");
    if (ident != null && ident.length == 6) {
      callsign = decodeIcao6BitCallsign(ident);
    }

    SurveillanceQuality quality = SurveillanceQuality.missing();
    byte[] qi = record.itemsById().get("I021/090");
    if (qi != null && qi.length >= 1) {
      int nic = (qi[0] >>> 1) & 0x0F;
      Integer nacp = null;
      Integer sil = null;
      if (qi.length >= 2) {
        // First extension: bits 8=NICbaro, 7..6=SIL, 5..2=NACp, 1=FX
        sil = (qi[1] >>> 5) & 0x03;
        nacp = (qi[1] >>> 1) & 0x0F;
      }
      quality = SurveillanceQuality.of(nic, nacp, sil);
    }

    return new DecodedCat021Report(
        sac,
        sic,
        sensorId,
        icao24,
        callsign,
        timeSec,
        latDeg,
        lonDeg,
        flFeet,
        geoHeightFt,
        gsKt,
        trackDeg,
        quality);
  }

  static String decodeIcao6BitCallsign(byte[] sixBytes) {
    long bits = 0L;
    for (int i = 0; i < 6; i++) {
      bits = (bits << 8) | (sixBytes[i] & 0xFFL);
    }
    StringBuilder sb = new StringBuilder(8);
    for (int c = 7; c >= 0; c--) {
      int code = (int) ((bits >>> (c * 6)) & 0x3F);
      char ch = ICAO_6BIT_CHARSET.charAt(code);
      if (ch != '#') {
        sb.append(ch);
      }
    }
    return sb.toString().trim();
  }

  static int readSigned16(byte[] b, int off) {
    return (short) (((b[off] & 0xFF) << 8) | (b[off + 1] & 0xFF));
  }

  static int readSigned24(byte[] b, int off) {
    int v = ((b[off] & 0xFF) << 16) | ((b[off + 1] & 0xFF) << 8) | (b[off + 2] & 0xFF);
    return (v & 0x800000) != 0 ? (v | 0xFF000000) : v;
  }

  static int readSigned32(byte[] b, int off) {
    return ((b[off] & 0xFF) << 24)
        | ((b[off + 1] & 0xFF) << 16)
        | ((b[off + 2] & 0xFF) << 8)
        | (b[off + 3] & 0xFF);
  }
}
