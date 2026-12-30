package dk.helitrack.domain.asterix;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * EUROCONTROL ASTERIX Category 062 Edition 1.21 System Track encoder and decoder (Sub-Task 3.2.5).
 *
 * <p>Implements exact ICD scaling factors:
 * <ul>
 *   <li>{@code I062/070} Time of Track Information: {@code 1/128 s} since midnight UTC.</li>
 *   <li>{@code I062/105} Calculated Position in WGS-84: 32-bit signed lat/lon, LSB = {@code
 *       180 / 2^25 deg}.</li>
 *   <li>{@code I062/185} Calculated Track Velocity (Cartesian): 16-bit signed Vx/Vy, LSB = {@code
 *       0.25 m/s}.</li>
 *   <li>{@code I062/136} Measured Flight Level: 16-bit signed, LSB = {@code 1/4 FL = 25 ft}.</li>
 * </ul>
 */
public final class Cat062Codec {

  public static final int CATEGORY = 62;
  private static final double WGS84_I062_105_LSB_DEG = 180.0 / (double) (1L << 25);
  private static final double VELOCITY_LSB_MPS = 0.25;

  private Cat062Codec() {}

  /** Decodes a parsed {@link AsterixDataRecord} (CAT 62) into a {@link Cat062TrackMessage}. */
  public static Cat062TrackMessage decode(AsterixDataRecord record) {
    Objects.requireNonNull(record, "record must not be null");
    if (record.category() != CATEGORY) {
      throw new IllegalArgumentException("Expected ASTERIX CAT 62, got CAT " + record.category());
    }

    byte[] src = requireItem(record, "I062/010", 2);
    int sac = src[0] & 0xFF;
    int sic = src[1] & 0xFF;

    byte[] tot = requireItem(record, "I062/070", 3);
    int ticks = ((tot[0] & 0xFF) << 16) | ((tot[1] & 0xFF) << 8) | (tot[2] & 0xFF);
    double timeSec = ticks / 128.0;

    byte[] pos = requireItem(record, "I062/105", 8);
    int rawLat = Cat021Decoder.readSigned32(pos, 0);
    int rawLon = Cat021Decoder.readSigned32(pos, 4);
    double latDeg = rawLat * WGS84_I062_105_LSB_DEG;
    double lonDeg = rawLon * WGS84_I062_105_LSB_DEG;

    byte[] trk = requireItem(record, "I062/040", 2);
    int trackNumber = ((trk[0] & 0xFF) << 8) | (trk[1] & 0xFF);

    byte[] status = record.itemsById().get("I062/080");
    if (status == null || status.length < 1) {
      throw new IllegalArgumentException("Missing required item I062/080");
    }
    int statusPrimary = status[0] & 0xFF;

    Double vx = null;
    Double vy = null;
    byte[] vel = record.itemsById().get("I062/185");
    if (vel != null && vel.length == 4) {
      vx = Cat021Decoder.readSigned16(vel, 0) * VELOCITY_LSB_MPS;
      vy = Cat021Decoder.readSigned16(vel, 2) * VELOCITY_LSB_MPS;
    }

    Integer flFeet = null;
    byte[] fl = record.itemsById().get("I062/136");
    if (fl != null && fl.length == 2) {
      flFeet = Cat021Decoder.readSigned16(fl, 0) * 25;
    }

    return new Cat062TrackMessage(
        sac, sic, timeSec, latDeg, lonDeg, trackNumber, statusPrimary, flFeet, vx, vy);
  }

  /**
   * Encodes a single {@link Cat062TrackMessage} into a complete EUROCONTROL ASTERIX Cat 062 Data
   * Block ({@code CAT | LEN | FSPEC | DATA ITEMS}).
   */
  public static byte[] encodeBlock(Cat062TrackMessage msg) {
    Objects.requireNonNull(msg, "msg must not be null");
    List<Integer> frns = new ArrayList<>();
    frns.add(1); // I062/010
    frns.add(4); // I062/070
    frns.add(5); // I062/105
    boolean hasVel = msg.vxMetresPerSec() != null && msg.vyMetresPerSec() != null;
    if (hasVel) {
      frns.add(7); // I062/185
    }
    frns.add(12); // I062/040
    frns.add(13); // I062/080
    boolean hasFl = msg.measuredFlightLevelFeet() != null;
    if (hasFl) {
      frns.add(17); // I062/136
    }

    byte[] fspec = buildFspec(frns);
    ByteArrayOutputStream recordBody = new ByteArrayOutputStream();
    recordBody.writeBytes(fspec);

    // FRN 1: I062/010 (SAC, SIC)
    recordBody.write(msg.sac() & 0xFF);
    recordBody.write(msg.sic() & 0xFF);

    // FRN 4: I062/070 (Time of Track Information, 1/128 s)
    int ticks = (int) Math.round(msg.timeOfTrackSec() * 128.0);
    recordBody.write((ticks >>> 16) & 0xFF);
    recordBody.write((ticks >>> 8) & 0xFF);
    recordBody.write(ticks & 0xFF);

    // FRN 5: I062/105 (WGS-84 lat/lon, 180 / 2^25 deg)
    int rawLat = (int) Math.round(msg.latitudeDeg() / WGS84_I062_105_LSB_DEG);
    int rawLon = (int) Math.round(msg.longitudeDeg() / WGS84_I062_105_LSB_DEG);
    writeInt32(recordBody, rawLat);
    writeInt32(recordBody, rawLon);

    // FRN 7 (optional): I062/185 (Vx, Vy at 0.25 m/s)
    if (hasVel) {
      int rawVx = (int) Math.round(msg.vxMetresPerSec() / VELOCITY_LSB_MPS);
      int rawVy = (int) Math.round(msg.vyMetresPerSec() / VELOCITY_LSB_MPS);
      writeInt16(recordBody, rawVx);
      writeInt16(recordBody, rawVy);
    }

    // FRN 12: I062/040 (Track Number)
    writeInt16(recordBody, msg.trackNumber());

    // FRN 13: I062/080 (Track Status primary octet, FX=0)
    recordBody.write(msg.trackStatusPrimaryByte() & 0xFE);

    // FRN 17 (optional): I062/136 (Measured Flight Level, 25 ft LSB)
    if (hasFl) {
      int rawFl = Math.round(msg.measuredFlightLevelFeet() / 25.0f);
      writeInt16(recordBody, rawFl);
    }

    byte[] body = recordBody.toByteArray();
    int totalLen = 3 + body.length;
    byte[] block = new byte[totalLen];
    block[0] = (byte) CATEGORY;
    block[1] = (byte) ((totalLen >>> 8) & 0xFF);
    block[2] = (byte) (totalLen & 0xFF);
    System.arraycopy(body, 0, block, 3, body.length);
    return block;
  }

  private static byte[] buildFspec(List<Integer> frns) {
    int maxFrn = frns.stream().mapToInt(Integer::intValue).max().orElse(1);
    int octets = (maxFrn + 6) / 7;
    byte[] fspec = new byte[octets];
    for (int frn : frns) {
      int octetIdx = (frn - 1) / 7;
      int bitPos = 7 - ((frn - 1) % 7); // FRN 1 -> bit 7 (0x80), FRN 7 -> bit 1 (0x02)
      fspec[octetIdx] |= (byte) (1 << bitPos);
    }
    for (int i = 0; i < octets - 1; i++) {
      fspec[i] |= 0x01; // FX continuation bit
    }
    return fspec;
  }

  private static byte[] requireItem(AsterixDataRecord record, String itemId, int expectedLen) {
    byte[] bytes = record.itemsById().get(itemId);
    if (bytes == null || bytes.length != expectedLen) {
      throw new IllegalArgumentException(
          "Missing or invalid length for " + itemId + " (expected " + expectedLen + " bytes)");
    }
    return bytes;
  }

  private static void writeInt16(ByteArrayOutputStream out, int v) {
    out.write((v >>> 8) & 0xFF);
    out.write(v & 0xFF);
  }

  private static void writeInt32(ByteArrayOutputStream out, int v) {
    out.write((v >>> 24) & 0xFF);
    out.write((v >>> 16) & 0xFF);
    out.write((v >>> 8) & 0xFF);
    out.write(v & 0xFF);
  }
}
