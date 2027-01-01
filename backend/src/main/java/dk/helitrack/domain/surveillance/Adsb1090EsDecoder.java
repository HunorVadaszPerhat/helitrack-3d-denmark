package dk.helitrack.domain.surveillance;

import dk.helitrack.domain.surveillance.CprDecoder.CprPosition;
import dk.helitrack.domain.surveillance.DecodedAdsbMessage.AirbornePositionMessage;
import dk.helitrack.domain.surveillance.DecodedAdsbMessage.AirborneVelocityMessage;
import dk.helitrack.domain.surveillance.DecodedAdsbMessage.IdentificationMessage;
import dk.helitrack.domain.surveillance.DecodedAdsbMessage.OperationalStatusMessage;
import dk.helitrack.domain.surveillance.DecodedAdsbMessage.UnsupportedTypeCodeMessage;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Optional;

/**
 * Binary 1090 MHz Extended Squitter (Downlink Format 17) ADS-B decoder (Sub-Task 3.2.1; {@code
 * HT-SUR-01}).
 *
 * <p>Validates the 24-bit Mode S CRC parity on every frame before decoding callsign (TC 1–4),
 * airborne position and altitude (TC 9–18, 20–22), airborne velocity (TC 19), and global/local CPR
 * coordinates.
 */
public final class Adsb1090EsDecoder {

  private static final String CALLSIGN_CHARSET =
      "#ABCDEFGHIJKLMNOPQRSTUVWXYZ##### ###############0123456789######";

  public record DecodedPosition(
      String icao24,
      double latitudeDeg,
      double longitudeDeg,
      int altitudeFeet,
      boolean barometricAltitude) {}

  /** Parses a 28-hex-character DF17 frame string into 14 bytes. */
  public static byte[] parseHexFrame(String hex28) {
    Objects.requireNonNull(hex28, "hex28 must not be null");
    String clean = hex28.replaceAll("\\s+", "");
    if (clean.length() != 28) {
      throw new IllegalArgumentException(
          "DF17 1090ES frame must be 28 hex characters (14 bytes), got " + clean.length());
    }
    return HexFormat.of().parseHex(clean);
  }

  /** Convenience overload decoding a 28-hex-character DF17 frame. */
  public DecodedAdsbMessage decodeHex(String hex28) {
    return decode(parseHexFrame(hex28));
  }

  /**
   * Decodes a 14-byte DF17 1090ES frame.
   *
   * @throws ModeSParityException if the 24-bit CRC parity check fails ({@code HT-SUR-01})
   * @throws IllegalArgumentException if the frame is not 14 bytes or Downlink Format != 17
   */
  public DecodedAdsbMessage decode(byte[] frame14) {
    Objects.requireNonNull(frame14, "frame14 must not be null");
    if (frame14.length != 14) {
      throw new IllegalArgumentException("Expected 14-byte DF17 frame, got " + frame14.length);
    }

    int df = (frame14[0] >>> 3) & 0x1F;
    if (df != 17) {
      throw new IllegalArgumentException("Expected Downlink Format 17, got DF=" + df);
    }

    // HT-SUR-01: reject any frame failing its 24-bit Mode S parity check
    if (!ModeSCrc.isValidDf17Parity(frame14)) {
      throw new ModeSParityException("DF17 frame failed 24-bit Mode S CRC parity check (HT-SUR-01)");
    }

    String icao24 =
        String.format("%02X%02X%02X", frame14[1] & 0xFF, frame14[2] & 0xFF, frame14[3] & 0xFF);
    int typeCode = (frame14[4] >>> 3) & 0x1F;

    if (typeCode >= 1 && typeCode <= 4) {
      return decodeIdentification(icao24, typeCode, frame14);
    }
    if ((typeCode >= 9 && typeCode <= 18) || (typeCode >= 20 && typeCode <= 22)) {
      return decodeAirbornePosition(icao24, typeCode, frame14);
    }
    if (typeCode == 19) {
      return decodeAirborneVelocity(icao24, typeCode, frame14);
    }
    if (typeCode == 31) {
      return decodeOperationalStatus(icao24, typeCode, frame14);
    }
    return new UnsupportedTypeCodeMessage(icao24, typeCode);
  }

  /**
   * Globally decodes latitude, longitude, and altitude from an even + odd DF17 position frame pair.
   */
  public Optional<DecodedPosition> decodeGlobalPosition(
      byte[] evenFrame14, byte[] oddFrame14, boolean mostRecentIsOdd) {
    DecodedAdsbMessage evenMsg = decode(evenFrame14);
    DecodedAdsbMessage oddMsg = decode(oddFrame14);
    if (!(evenMsg instanceof AirbornePositionMessage evenPos)
        || !(oddMsg instanceof AirbornePositionMessage oddPos)) {
      throw new IllegalArgumentException("Both frames must be DF17 airborne position messages");
    }
    if (!evenPos.icao24().equals(oddPos.icao24())) {
      throw new IllegalArgumentException(
          "Even and odd frames belong to different ICAO24 addresses: "
              + evenPos.icao24()
              + " vs "
              + oddPos.icao24());
    }
    if (evenPos.oddFlag() || !oddPos.oddFlag()) {
      throw new IllegalArgumentException("Expected evenFrame oddFlag=false and oddFrame oddFlag=true");
    }

    Optional<CprPosition> cpr =
        CprDecoder.decodeGlobal(
            evenPos.cprLatRaw(),
            evenPos.cprLonRaw(),
            oddPos.cprLatRaw(),
            oddPos.cprLonRaw(),
            mostRecentIsOdd);

    AirbornePositionMessage latest = mostRecentIsOdd ? oddPos : evenPos;
    return cpr.map(
        p ->
            new DecodedPosition(
                latest.icao24(),
                p.latitudeDeg(),
                p.longitudeDeg(),
                latest.altitudeFeet(),
                latest.barometricAltitude()));
  }

  /** Locally decodes a single DF17 position frame relative to a reference position. */
  public DecodedPosition decodeLocalPosition(
      byte[] frame14, double refLatDeg, double refLonDeg) {
    DecodedAdsbMessage msg = decode(frame14);
    if (!(msg instanceof AirbornePositionMessage pos)) {
      throw new IllegalArgumentException("Frame is not a DF17 airborne position message");
    }
    CprPosition cpr =
        CprDecoder.decodeLocal(
            pos.cprLatRaw(), pos.cprLonRaw(), pos.oddFlag(), refLatDeg, refLonDeg);
    return new DecodedPosition(
        pos.icao24(),
        cpr.latitudeDeg(),
        cpr.longitudeDeg(),
        pos.altitudeFeet(),
        pos.barometricAltitude());
  }

  private static IdentificationMessage decodeIdentification(
      String icao24, int typeCode, byte[] frame) {
    int emitterCategory = frame[4] & 0x07;
    long bits = 0L;
    for (int i = 5; i <= 10; i++) {
      bits = (bits << 8) | (frame[i] & 0xFFL);
    }
    StringBuilder cs = new StringBuilder(8);
    for (int c = 7; c >= 0; c--) {
      int code = (int) ((bits >>> (c * 6)) & 0x3F);
      char ch = CALLSIGN_CHARSET.charAt(code);
      if (ch != '#') {
        cs.append(ch);
      }
    }
    return new IdentificationMessage(icao24, typeCode, emitterCategory, cs.toString().trim());
  }

  private static AirbornePositionMessage decodeAirbornePosition(
      String icao24, int typeCode, byte[] frame) {
    int ss = (frame[4] >>> 1) & 0x03;
    boolean nicSupplementB = (frame[4] & 0x01) == 1;
    int nic = SurveillanceQuality.nicFromTypeCode(typeCode, nicSupplementB);
    int alt12 = ((frame[5] & 0xFF) << 4) | ((frame[6] >>> 4) & 0x0F);
    boolean barometric = typeCode <= 18;
    int altitudeFeet = decodeAltitude12(alt12, barometric);

    boolean oddFlag = ((frame[6] >>> 2) & 0x01) == 1;
    int cprLatRaw =
        ((frame[6] & 0x03) << 15) | ((frame[7] & 0xFF) << 7) | ((frame[8] >>> 1) & 0x7F);
    int cprLonRaw = ((frame[8] & 0x01) << 16) | ((frame[9] & 0xFF) << 8) | (frame[10] & 0xFF);

    return new AirbornePositionMessage(
        icao24, typeCode, ss, nic, altitudeFeet, barometric, oddFlag, cprLatRaw, cprLonRaw);
  }

  /** Decodes TC 31 Aircraft Operational Status (ADS-B version, NIC-a, NACp, SIL; Sub-Task 3.2.2). */
  private static OperationalStatusMessage decodeOperationalStatus(
      String icao24, int typeCode, byte[] frame) {
    int subtype = frame[4] & 0x07;
    int version = (frame[9] >>> 5) & 0x07;
    boolean nicSupplementA = ((frame[9] >>> 4) & 0x01) == 1;
    int nacp = frame[9] & 0x0F;
    int sil = (frame[10] >>> 4) & 0x03;
    boolean silPerSample = ((frame[10] >>> 1) & 0x01) == 1;
    return new OperationalStatusMessage(
        icao24, typeCode, subtype, version, nicSupplementA, nacp, sil, silPerSample);
  }

  private static int decodeAltitude12(int alt12, boolean barometric) {
    if (!barometric) {
      // TC 20..22: GNSS height in metres (12-bit unsigned) converted to feet
      return (int) Math.round(alt12 * 3.280839895);
    }
    boolean qBit = ((alt12 >>> 4) & 0x01) == 1;
    if (qBit) {
      // Remove Q-bit at bit position 4 to obtain 11-bit unsigned integer N (25 ft increments, -1000 ft offset)
      int n = ((alt12 & 0xFE0) >>> 1) | (alt12 & 0x00F);
      return n * 25 - 1000;
    }
    // Q=0: 100-ft Gillham Gray-coded altitude
    return decodeGillham100Ft(alt12);
  }

  /** Standard ICAO Annex 10 Gillham 100-ft Gray-code altitude decoder (when Q-bit == 0). */
  private static int decodeGillham100Ft(int alt12) {
    // Bit ordering in 12-bit field (MSB..LSB): C1 A1 C2 A2 C4 A4 M B1 Q B2 D2 B4
    // (Note: bit 5 is M=0, bit 4 is Q=0)
    int c1 = (alt12 >>> 11) & 1;
    int a1 = (alt12 >>> 10) & 1;
    int c2 = (alt12 >>> 9) & 1;
    int a2 = (alt12 >>> 8) & 1;
    int c4 = (alt12 >>> 7) & 1;
    int a4 = (alt12 >>> 6) & 1;
    int b1 = (alt12 >>> 3) & 1;
    int b2 = (alt12 >>> 2) & 1;
    int d2 = (alt12 >>> 1) & 1;
    int b4 = alt12 & 1;

    int gray500 = (d2 << 6) | (a1 << 5) | (a2 << 4) | (a4 << 3) | (b1 << 2) | (b2 << 1) | b4;
    int bin500 = grayToBinary(gray500);
    int gray100 = (c1 << 2) | (c2 << 1) | c4;
    int bin100 = grayToBinary(gray100);
    if (bin100 == 7) {
      bin100 = 5;
    }
    if ((bin500 & 1) == 1) {
      bin100 = 6 - bin100;
    }
    return (bin500 * 500) + (bin100 * 100) - 1300;
  }

  private static int grayToBinary(int gray) {
    int bin = gray;
    for (int shift = 1; shift < 16; shift <<= 1) {
      bin ^= (bin >>> shift);
    }
    return bin;
  }

  private static AirborneVelocityMessage decodeAirborneVelocity(
      String icao24, int typeCode, byte[] frame) {
    int subtype = frame[4] & 0x07;
    boolean vrSourceBaro = ((frame[8] >>> 4) & 0x01) == 1;
    boolean vrSignDown = ((frame[8] >>> 3) & 0x01) == 1;
    int vrRaw = ((frame[8] & 0x07) << 6) | ((frame[9] >>> 2) & 0x3F);
    // Raw 0 means "no information", which is not level flight.
    Integer vrFpm = vrRaw == 0 ? null : (Integer) ((vrRaw - 1) * 64 * (vrSignDown ? -1 : 1));

    if (subtype == 1 || subtype == 2) {
      int scale = (subtype == 2) ? 4 : 1;
      boolean ewWest = ((frame[5] >>> 2) & 0x01) == 1;
      int ewRaw = ((frame[5] & 0x03) << 8) | (frame[6] & 0xFF);
      boolean nsSouth = ((frame[7] >>> 7) & 0x01) == 1;
      int nsRaw = ((frame[7] & 0x7F) << 3) | ((frame[8] >>> 5) & 0x07);

      // Raw 0 means "no information"; 1 means 0 kt. Mixing them up turns a flight into a hover.
      double vEw = ewRaw == 0 ? Double.NaN : (ewRaw - 1) * scale * (ewWest ? -1.0 : 1.0);
      double vNs = nsRaw == 0 ? Double.NaN : (nsRaw - 1) * scale * (nsSouth ? -1.0 : 1.0);
      double speedKt = Math.hypot(vEw, vNs);
      double trackDeg = (Math.toDegrees(Math.atan2(vEw, vNs)) + 360.0) % 360.0;

      return new AirborneVelocityMessage(
          icao24, typeCode, subtype, speedKt, trackDeg, false, vrFpm, vrSourceBaro);
    }

    if (subtype == 3 || subtype == 4) {
      int scale = (subtype == 4) ? 4 : 1;
      boolean headingAvailable = ((frame[5] >>> 2) & 0x01) == 1;
      int headingRaw = ((frame[5] & 0x03) << 8) | (frame[6] & 0xFF);
      double headingDeg = headingAvailable ? (headingRaw * 360.0 / 1024.0) : Double.NaN;
      int airspeedRaw = ((frame[7] & 0x7F) << 3) | ((frame[8] >>> 5) & 0x07);
      double airspeedKt = airspeedRaw == 0 ? 0.0 : (airspeedRaw - 1) * scale;

      return new AirborneVelocityMessage(
          icao24, typeCode, subtype, airspeedKt, headingDeg, true, vrFpm, vrSourceBaro);
    }

    throw new IllegalArgumentException("Unsupported TC19 velocity subtype: " + subtype);
  }
}
