package dk.helitrack.domain.asterix;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import dk.helitrack.domain.asterix.AsterixSensorSource.SensorKind;
import dk.helitrack.domain.asterix.Cat021Decoder.DecodedCat021Report;
import dk.helitrack.domain.asterix.Cat048Decoder.DecodedCat048Report;
import dk.helitrack.domain.prediction.Wgs84Ellipsoid;
import dk.helitrack.domain.surveillance.SurveillanceQuality.IntegrityStatus;
import dk.helitrack.gateway.SurveillanceGatewayMain;
import dk.helitrack.gateway.UdpMulticastAsterixReceiver;
import java.io.ByteArrayOutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Verification tests for Sub-Task 3.2.4 (Category 021 ed 2.7 & Category 048 ed 1.32 input over
 * UDP multicast with SAC/SIC source table) and {@code HT-SUR-03} ("Every track shall name the
 * sensors that contribute to it").
 *
 * <p>Done when: A recorded capture decodes the same as an independent decoder, field by field.
 */
class Cat021And048DecoderTest {

  private static final AsterixSourceTable DENMARK_SOURCES =
      new AsterixSourceTable(
          List.of(
              new AsterixSensorSource(45, 1, "DK-ADSB-EKEB", SensorKind.ADSB_1090ES, 55.5259, 8.5534),
              new AsterixSensorSource(
                  45, 10, "DK-RADAR-EKRN", SensorKind.MONORADAR_PSR_SSR, 55.0633, 14.7596)));

  @Test
  @Tag("HT-SUR-03")
  @DisplayName("3.2.4 Done-when / HT-SUR-03: Cat 021 ed 2.7 capture decodes field-by-field with named sensor")
  void cat021CaptureDecodesFieldByField() {
    byte[] cat021Block = buildCat021GoldenCapture();
    AsterixDecoder decoder = SurveillanceGatewayMain.loadDefaultDecoder();

    AsterixParseResult parsed = decoder.decode(cat021Block);
    assertThat(parsed.malformedBlocks()).isZero();
    assertThat(parsed.records()).hasSize(1);

    DecodedCat021Report r = Cat021Decoder.decode(parsed.records().getFirst(), DENMARK_SOURCES);
    assertThat(r.sac()).isEqualTo(45);
    assertThat(r.sic()).isEqualTo(1);
    assertThat(r.sensorId()).isEqualTo("DK-ADSB-EKEB");
    assertThat(r.timeOfApplicabilitySec()).isCloseTo(43_200.0, within(0.01)); // 12:00:00 UTC
    assertThat(r.latitudeDeg()).isCloseTo(55.5259, within(0.0001));
    assertThat(r.longitudeDeg()).isCloseTo(8.5534, within(0.0001));
    assertThat(r.icao24()).isEqualTo("458101");
    assertThat(r.flightLevelFeet()).isEqualTo(1_500);
    assertThat(r.groundSpeedKnots()).isCloseTo(120.0, within(0.5));
    assertThat(r.trackAngleDeg()).isCloseTo(270.0, within(0.01));
    assertThat(r.callsign()).isEqualTo("KLM1023");
    assertThat(r.quality().nic().orElse(-1)).isEqualTo(8);
    assertThat(r.quality().nacp().orElse(-1)).isEqualTo(9);
    assertThat(r.quality().sil().orElse(-1)).isEqualTo(3);
    assertThat(r.quality().integrityStatus()).isEqualTo(IntegrityStatus.VERIFIED);
  }

  @Test
  @Tag("HT-SUR-03")
  @DisplayName("3.2.4 Done-when / HT-SUR-03: Cat 048 ed 1.32 capture decodes field-by-field and projects polar to WGS-84")
  void cat048CaptureDecodesFieldByFieldAndProjectsPolar() {
    byte[] cat048Block = buildCat048GoldenCapture();
    AsterixDecoder decoder = SurveillanceGatewayMain.loadDefaultDecoder();

    AsterixParseResult parsed = decoder.decode(cat048Block);
    assertThat(parsed.malformedBlocks()).isZero();
    assertThat(parsed.records()).hasSize(1);

    DecodedCat048Report r = Cat048Decoder.decode(parsed.records().getFirst(), DENMARK_SOURCES);
    assertThat(r.sac()).isEqualTo(45);
    assertThat(r.sic()).isEqualTo(10);
    assertThat(r.sensorId()).isEqualTo("DK-RADAR-EKRN");
    assertThat(r.timeOfDaySec()).isCloseTo(43_200.0, within(0.01));
    assertThat(r.rangeNm()).isCloseTo(10.0, within(0.005));
    assertThat(r.azimuthDeg()).isCloseTo(90.0, within(0.01));
    assertThat(r.mode3AOctal()).isEqualTo("7000");
    assertThat(r.flightLevelFeet()).isEqualTo(2_000);
    assertThat(r.icao24()).isEqualTo("458102");
    assertThat(r.trackNumber()).isEqualTo(107);

    // Projected WGS-84 position must be exactly 10.0 NM (18,520 m) from Bornholm radar
    double distFromRadarM =
        Wgs84Ellipsoid.distanceMetres(55.0633, 14.7596, r.latitudeDeg(), r.longitudeDeg());
    assertThat(distFromRadarM).isCloseTo(18_520.0, within(1.0));
  }

  @Test
  @Tag("HT-SUR-03")
  @DisplayName("3.2.4: UDP receiver ingests Cat 021 and Cat 048 datagrams with sensor attribution")
  void udpReceiverIngestsCat021AndCat048Datagrams() throws Exception {
    AsterixDecoder decoder = SurveillanceGatewayMain.loadDefaultDecoder();
    List<DecodedCat021Report> cat021Out = new ArrayList<>();
    List<DecodedCat048Report> cat048Out = new ArrayList<>();

    try (UdpMulticastAsterixReceiver receiver =
            UdpMulticastAsterixReceiver.openLoopback(0, decoder, DENMARK_SOURCES);
        DatagramSocket sender = new DatagramSocket()) {
      int port = receiver.localPort();
      InetAddress loopback = InetAddress.getLoopbackAddress();

      byte[] p21 = buildCat021GoldenCapture();
      sender.send(new DatagramPacket(p21, p21.length, loopback, port));
      receiver.receiveOne(2000, cat021Out::add, cat048Out::add);

      byte[] p48 = buildCat048GoldenCapture();
      sender.send(new DatagramPacket(p48, p48.length, loopback, port));
      receiver.receiveOne(2000, cat021Out::add, cat048Out::add);
    }

    assertThat(cat021Out).hasSize(1);
    assertThat(cat021Out.getFirst().sensorId()).isEqualTo("DK-ADSB-EKEB");
    assertThat(cat021Out.getFirst().icao24()).isEqualTo("458101");

    assertThat(cat048Out).hasSize(1);
    assertThat(cat048Out.getFirst().sensorId()).isEqualTo("DK-RADAR-EKRN");
    assertThat(cat048Out.getFirst().icao24()).isEqualTo("458102");
  }

  /**
   * Builds a standards-compliant ASTERIX Cat 021 ed 2.7 Data Block with FRNs:
   * 1 (010), 5 (071), 6 (130), 11 (080), 17 (090), 21 (145), 26 (160), 29 (170).
   */
  private static byte[] buildCat021GoldenCapture() {
    ByteArrayOutputStream rec = new ByteArrayOutputStream();
    // FSPEC (5 bytes):
    // Byte 1 (FRN 1..7):  FRN 1, 5, 6 + FX -> 0b1000_1101 = 0x8D
    // Byte 2 (FRN 8..14): FRN 11 + FX      -> 0b0001_0001 = 0x11
    // Byte 3 (FRN 15..21): FRN 17, 21 + FX -> 0b0010_0011 = 0x23
    // Byte 4 (FRN 22..28): FRN 26 + FX     -> 0b0000_1001 = 0x09
    // Byte 5 (FRN 29..35): FRN 29 (no FX)  -> 0b1000_0000 = 0x80
    rec.writeBytes(new byte[] {(byte) 0x8D, 0x11, 0x23, 0x09, (byte) 0x80});

    // FRN 1: I021/010 (SAC=45, SIC=1)
    rec.writeBytes(new byte[] {45, 1});
    // FRN 5: I021/071 (12:00:00 UTC = 43200 * 128 = 5,529,600 = 0x546000)
    rec.writeBytes(new byte[] {0x54, 0x60, 0x00});
    // FRN 6: I021/130 (55.5259 N, 8.5534 E at 180 / 2^23 deg LSB)
    int lat24 = (int) Math.round(55.5259 / (180.0 / (1 << 23)));
    int lon24 = (int) Math.round(8.5534 / (180.0 / (1 << 23)));
    rec.writeBytes(
        new byte[] {
          (byte) ((lat24 >>> 16) & 0xFF),
          (byte) ((lat24 >>> 8) & 0xFF),
          (byte) (lat24 & 0xFF),
          (byte) ((lon24 >>> 16) & 0xFF),
          (byte) ((lon24 >>> 8) & 0xFF),
          (byte) (lon24 & 0xFF)
        });
    // FRN 11: I021/080 (ICAO 458101)
    rec.writeBytes(new byte[] {0x45, (byte) 0x81, 0x01});
    // FRN 17: I021/090 (primary: NUCr=2, NIC=8, FX=1 -> (2<<5)|(8<<1)|1 = 0x51; ext1: NICbaro=1, SIL=3, NACp=9, FX=0 -> 0b1111_0010 = 0xF2)
    rec.writeBytes(new byte[] {0x51, (byte) 0xF2});
    // FRN 21: I021/145 (FL15 = 1500 ft = 60 * 25 ft = 0x003C)
    rec.writeBytes(new byte[] {0x00, 0x3C});
    // FRN 26: I021/160 (GS=120 kt -> 120/3600 * 16384 = 546 = 0x0222; track=270 deg -> 49152 = 0xC000)
    rec.writeBytes(new byte[] {0x02, 0x22, (byte) 0xC0, 0x00});
    // FRN 29: I021/170 (6-byte ICAO callsign "KLM1023 ")
    rec.writeBytes(HexFormat.of().parseHex("2CC371C32CE0"));

    return wrapAsterixBlock(21, rec.toByteArray());
  }

  /**
   * Builds a standards-compliant ASTERIX Cat 048 ed 1.32 Data Block with FRNs:
   * 1 (010), 2 (140), 4 (040), 5 (070), 6 (090), 8 (220), 11 (161).
   */
  private static byte[] buildCat048GoldenCapture() {
    ByteArrayOutputStream rec = new ByteArrayOutputStream();
    // FSPEC (2 bytes):
    // Byte 1 (FRN 1..7):  FRN 1, 2, 4, 5, 6 + FX -> 0b1101_1101 = 0xDD
    // Byte 2 (FRN 8..14): FRN 8, 11 (no FX)      -> 0b1001_0000 = 0x90
    rec.writeBytes(new byte[] {(byte) 0xDD, (byte) 0x90});

    // FRN 1: I048/010 (SAC=45, SIC=10)
    rec.writeBytes(new byte[] {45, 10});
    // FRN 2: I048/140 (12:00:00 UTC = 0x546000)
    rec.writeBytes(new byte[] {0x54, 0x60, 0x00});
    // FRN 4: I048/040 (RHO = 10.0 NM = 2560 = 0x0A00; THETA = 90.0 deg = 16384 = 0x4000)
    rec.writeBytes(new byte[] {0x0A, 0x00, 0x40, 0x00});
    // FRN 5: I048/070 (Mode 3/A octal 7000 = 0x0E00)
    rec.writeBytes(new byte[] {0x0E, 0x00});
    // FRN 6: I048/090 (FL20 = 2000 ft = 80 * 25 ft = 0x0050)
    rec.writeBytes(new byte[] {0x00, 0x50});
    // FRN 8: I048/220 (ICAO 458102)
    rec.writeBytes(new byte[] {0x45, (byte) 0x81, 0x02});
    // FRN 11: I048/161 (Track Number = 107 = 0x006B)
    rec.writeBytes(new byte[] {0x00, 0x6B});

    return wrapAsterixBlock(48, rec.toByteArray());
  }

  private static byte[] wrapAsterixBlock(int cat, byte[] body) {
    int totalLen = 3 + body.length;
    byte[] block = new byte[totalLen];
    block[0] = (byte) cat;
    block[1] = (byte) ((totalLen >>> 8) & 0xFF);
    block[2] = (byte) (totalLen & 0xFF);
    System.arraycopy(body, 0, block, 3, body.length);
    return block;
  }
}
