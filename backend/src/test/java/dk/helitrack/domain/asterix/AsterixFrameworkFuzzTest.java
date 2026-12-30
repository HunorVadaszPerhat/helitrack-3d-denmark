package dk.helitrack.domain.asterix;

import static org.assertj.core.api.Assertions.assertThat;

import dk.helitrack.gateway.SurveillanceGatewayMain;
import java.util.HexFormat;
import java.util.SplittableRandom;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Verification tests for Sub-Task 3.2.3 (ASTERIX framework) and {@code HT-SUR-02} ("The gateway
 * shall keep running when it receives malformed or unknown input").
 *
 * <p>Done when: Unknown items are skipped safely, and 10 million fuzzed packets cause no crash or
 * hang.
 */
class AsterixFrameworkFuzzTest {

  private static final byte[] GOLDEN_CAT062_21B =
      HexFormat.of().parseHex("3E0015990C0001546000009E1C33002281D1002A00");

  @Test
  @DisplayName("3.2.3: definition-driven decoder parses 21-byte golden Cat 062 block into all 5 items")
  void definitionDrivenDecoderParsesGoldenCat062Block() {
    AsterixDecoder decoder = SurveillanceGatewayMain.loadDefaultDecoder();
    AsterixParseResult result = decoder.decode(GOLDEN_CAT062_21B);

    assertThat(result.blocksProcessed()).isEqualTo(1);
    assertThat(result.malformedBlocks()).isZero();
    assertThat(result.records()).hasSize(1);

    AsterixDataRecord rec = result.records().getFirst();
    assertThat(rec.category()).isEqualTo(62);
    assertThat(rec.skippedUnknownFrns()).isEmpty();
    assertThat(rec.itemsById().keySet())
        .containsExactly("I062/010", "I062/070", "I062/105", "I062/040", "I062/080");
    assertThat(HexFormat.of().formatHex(rec.itemsById().get("I062/010"))).isEqualTo("0001");
    assertThat(HexFormat.of().formatHex(rec.itemsById().get("I062/070"))).isEqualTo("546000");
    assertThat(HexFormat.of().formatHex(rec.itemsById().get("I062/105")))
        .isEqualTo("009e1c33002281d1");
    assertThat(HexFormat.of().formatHex(rec.itemsById().get("I062/040"))).isEqualTo("002a");
    assertThat(HexFormat.of().formatHex(rec.itemsById().get("I062/080"))).isEqualTo("00");
  }

  @Test
  @Tag("HT-SUR-02")
  @DisplayName("HT-SUR-02 / 3.2.3: unknown categories and unknown FRN items are skipped safely")
  void unknownCategoriesAndUnknownItemsAreSkippedSafely() {
    SurveillanceGatewayMain gateway =
        new SurveillanceGatewayMain(SurveillanceGatewayMain.loadDefaultDecoder());

    // 1. Unknown category CAT=250 (len=6) immediately followed by valid golden CAT=62 (len=21)
    byte[] combined = new byte[6 + GOLDEN_CAT062_21B.length];
    combined[0] = (byte) 250; // unknown CAT
    combined[1] = 0x00;
    combined[2] = 0x06; // LEN = 6
    combined[3] = 0x01;
    combined[4] = 0x02;
    combined[5] = 0x03;
    System.arraycopy(GOLDEN_CAT062_21B, 0, combined, 6, GOLDEN_CAT062_21B.length);

    AsterixParseResult res = gateway.handleDatagram(combined);
    assertThat(res.blocksProcessed()).isEqualTo(2);
    assertThat(res.malformedBlocks()).isZero();
    assertThat(res.records()).hasSize(1);
    assertThat(res.records().getFirst().category()).isEqualTo(62);
    assertThat(res.diagnostics()).anyMatch(d -> d.contains("CAT=250"));

    // 2. CAT=62 record with known FRN 1 (I062/010) followed by unknown spare FRN 2 (FSPEC = 0xC0)
    byte[] withUnknownFrn = HexFormat.of().parseHex("3E0008C00001DEAD");
    AsterixParseResult unknownFrnRes = gateway.handleDatagram(withUnknownFrn);
    assertThat(unknownFrnRes.blocksProcessed()).isEqualTo(1);
    assertThat(unknownFrnRes.records()).hasSize(1);
    assertThat(unknownFrnRes.records().getFirst().itemsById()).containsKey("I062/010");
    assertThat(unknownFrnRes.records().getFirst().skippedUnknownFrns()).containsExactly(2);
  }

  @Test
  @Tag("HT-SUR-02")
  @DisplayName("3.2.3 Done-when / HT-SUR-02: 10,000,000 fuzzed packets cause no crash or hang")
  void tenMillionFuzzedPacketsCauseNoCrashOrHang() {
    AsterixDecoder decoder = SurveillanceGatewayMain.loadDefaultDecoder();
    final int totalPackets = 10_000_000;
    SplittableRandom rng = new SplittableRandom(20261230L);
    byte[] buf = new byte[48];

    long startNs = System.nanoTime();
    long parsedRecords = 0;
    long malformedCount = 0;

    for (int i = 0; i < totalPackets; i++) {
      int mode = i & 0x03;
      int len;
      if (mode == 0) {
        // Mutated Cat 062 header with random FSPEC & payload
        len = 3 + rng.nextInt(32);
        buf[0] = 62;
        buf[1] = 0;
        buf[2] = (byte) len;
        for (int b = 3; b < len; b++) {
          buf[b] = (byte) rng.nextInt(256);
        }
      } else if (mode == 1) {
        // Hostile FX-chain (all 0xFF FSPEC / extended octets) or zero/overflow lengths
        len = 3 + rng.nextInt(24);
        buf[0] = 62;
        buf[1] = (byte) ((i & 0x10) == 0 ? 0 : 0xFF);
        buf[2] = (byte) len;
        for (int b = 3; b < len; b++) {
          buf[b] = (byte) 0xFF;
        }
      } else if (mode == 2) {
        // Single-byte mutation of the valid 21-byte golden Cat 062 frame
        len = GOLDEN_CAT062_21B.length;
        System.arraycopy(GOLDEN_CAT062_21B, 0, buf, 0, len);
        buf[rng.nextInt(len)] ^= (byte) (1 + rng.nextInt(255));
      } else {
        // Pure random bytes of length 0..24
        len = rng.nextInt(25);
        for (int b = 0; b < len; b++) {
          buf[b] = (byte) rng.nextInt(256);
        }
      }

      AsterixParseResult res = decoder.decode(buf, 0, len);
      parsedRecords += res.records().size();
      malformedCount += res.malformedBlocks();
    }

    double elapsedSec = (System.nanoTime() - startNs) / 1_000_000_000.0;
    System.out.printf(
        "[3.2.3 ASTERIX fuzz harness] %,d packets processed in %.2f s (%.2f M pkt/s), records=%,d, malformed=%,d%n",
        totalPackets, elapsedSec, (totalPackets / 1_000_000.0) / elapsedSec, parsedRecords, malformedCount);

    assertThat(parsedRecords).isGreaterThan(0);
    assertThat(malformedCount).isGreaterThan(0);
  }
}
