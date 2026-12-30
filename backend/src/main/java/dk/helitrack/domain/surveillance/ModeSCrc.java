package dk.helitrack.domain.surveillance;

import java.util.Objects;

/**
 * ICAO Annex 10 Mode S 24-bit CRC parity check using generator polynomial {@code 0x1FFF409}
 * (Sub-Task 3.2.1; {@code HT-SUR-01}).
 */
public final class ModeSCrc {

  /** Standard 24-bit Mode S generator polynomial (implicit x^24 term = 0x1000000). */
  public static final int GENERATOR_POLY = 0xFFF409;

  private ModeSCrc() {}

  /**
   * Computes the 24-bit CRC remainder over all bytes of a Mode S frame. For an uncorrupted DF17
   * (112-bit / 14-byte) Extended Squitter frame, the remainder over all 14 bytes is {@code 0}.
   */
  public static int computeRemainder(byte[] frame) {
    Objects.requireNonNull(frame, "frame must not be null");
    if (frame.length != 14 && frame.length != 7) {
      throw new IllegalArgumentException(
          "Mode S frame must be 7 or 14 bytes, got " + frame.length);
    }

    int crc = 0;
    for (byte b : frame) {
      crc ^= (b & 0xFF) << 16;
      for (int bit = 0; bit < 8; bit++) {
        if ((crc & 0x800000) != 0) {
          crc = ((crc << 1) ^ GENERATOR_POLY) & 0xFFFFFF;
        } else {
          crc = (crc << 1) & 0xFFFFFF;
        }
      }
    }
    return crc;
  }

  /**
   * Computes the 24-bit parity bytes for the first {@code frame.length - 3} payload bytes (useful
   * for constructing valid synthetic test frames).
   */
  public static int computeParityForPayload(byte[] payload11) {
    Objects.requireNonNull(payload11, "payload11 must not be null");
    if (payload11.length != 11) {
      throw new IllegalArgumentException("DF17 payload must be 11 bytes, got " + payload11.length);
    }
    int crc = 0;
    for (byte b : payload11) {
      crc ^= (b & 0xFF) << 16;
      for (int bit = 0; bit < 8; bit++) {
        if ((crc & 0x800000) != 0) {
          crc = ((crc << 1) ^ GENERATOR_POLY) & 0xFFFFFF;
        } else {
          crc = (crc << 1) & 0xFFFFFF;
        }
      }
    }
    return crc;
  }

  /** Returns {@code true} iff the 14-byte DF17 frame passes its 24-bit CRC parity check. */
  public static boolean isValidDf17Parity(byte[] frame14) {
    if (frame14 == null || frame14.length != 14) {
      return false;
    }
    return computeRemainder(frame14) == 0;
  }
}
