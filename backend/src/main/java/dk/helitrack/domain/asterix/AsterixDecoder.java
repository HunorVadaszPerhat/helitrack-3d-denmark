package dk.helitrack.domain.asterix;

import dk.helitrack.domain.asterix.AsterixItemFormat.Explicit;
import dk.helitrack.domain.asterix.AsterixItemFormat.Extended;
import dk.helitrack.domain.asterix.AsterixItemFormat.Fixed;
import dk.helitrack.domain.asterix.AsterixItemFormat.Repetitive;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Definition-driven EUROCONTROL ASTERIX binary frame decoder hardened against hostile and
 * malformed packets (Sub-Task 3.2.3; {@code HT-SUR-02}).
 *
 * <p>Guarantees:
 * <ul>
 *   <li>Never throws on arbitrary, truncated, or fuzzed byte arrays.</li>
 *   <li>Strictly advances the read cursor on every loop iteration (impossible to hang).</li>
 *   <li>Skips unknown categories, unknown FRNs, and explicit SP/RE items safely.</li>
 * </ul>
 */
public final class AsterixDecoder {

  private static final int MAX_FSPEC_OCTETS = 16;
  private static final int MAX_EXTENDED_OCTETS = 32;
  private static final int MAX_RECORDS_PER_BLOCK = 2048;

  private final AsterixCategoryDefinition[] definitionsByCat = new AsterixCategoryDefinition[256];

  public AsterixDecoder(List<AsterixCategoryDefinition> definitions) {
    if (definitions != null) {
      for (AsterixCategoryDefinition def : definitions) {
        if (def != null) {
          definitionsByCat[def.category()] = def;
        }
      }
    }
  }

  /** Decodes one or more ASTERIX Data Blocks from a raw datagram without ever throwing. */
  public AsterixParseResult decode(byte[] packet) {
    if (packet == null || packet.length < 3) {
      return AsterixParseResult.EMPTY_MALFORMED;
    }
    return decode(packet, 0, packet.length);
  }

  /** Decodes one or more ASTERIX Data Blocks from {@code packet[offset..offset+length)}. */
  public AsterixParseResult decode(byte[] packet, int offset, int length) {
    if (packet == null || offset < 0 || length < 3 || offset + length > packet.length) {
      return AsterixParseResult.EMPTY_MALFORMED;
    }

    int end = offset + length;
    int pos = offset;

    // Fast-path validation for single-block packets with invalid header length
    int firstLen = ((packet[pos + 1] & 0xFF) << 8) | (packet[pos + 2] & 0xFF);
    if (firstLen < 3 || pos + firstLen > end) {
      return AsterixParseResult.EMPTY_MALFORMED;
    }

    List<AsterixDataRecord> records = null;
    List<String> diagnostics = null;
    int blocksProcessed = 0;
    int malformedBlocks = 0;

    while (pos + 3 <= end) {
      int cat = packet[pos] & 0xFF;
      int blockLen = ((packet[pos + 1] & 0xFF) << 8) | (packet[pos + 2] & 0xFF);
      if (blockLen < 3 || pos + blockLen > end) {
        malformedBlocks++;
        diagnostics = addDiag(diagnostics, "Invalid ASTERIX block length " + blockLen + " at offset " + pos);
        break;
      }

      int blockEnd = pos + blockLen;
      blocksProcessed++;

      AsterixCategoryDefinition def = definitionsByCat[cat];
      if (def == null) {
        // Unknown category: skip whole block safely and continue to next block
        diagnostics = addDiag(diagnostics, "Skipped unknown ASTERIX category CAT=" + cat);
        pos = blockEnd;
        continue;
      }

      int recPos = pos + 3;
      int recordCount = 0;
      while (recPos < blockEnd && recordCount < MAX_RECORDS_PER_BLOCK) {
        int startOfRecord = recPos;
        recordCount++;

        // 1. Read FSPEC (bounded by MAX_FSPEC_OCTETS and blockEnd)
        int fspecStart = recPos;
        int fspecOctets = 0;
        boolean fx = true;
        while (fx && recPos < blockEnd && fspecOctets < MAX_FSPEC_OCTETS) {
          int b = packet[recPos++] & 0xFF;
          fspecOctets++;
          fx = (b & 0x01) != 0;
        }
        if (fx) {
          // Unterminated or oversized FSPEC -> skip remainder of block safely
          malformedBlocks++;
          diagnostics = addDiag(diagnostics, "Unterminated/oversized FSPEC in CAT=" + cat);
          break;
        }

        Map<String, byte[]> items = new LinkedHashMap<>();
        List<Integer> unknownFrns = null;
        boolean recordAborted = false;

        // 2. Walk every set FRN bit in ascending order
        for (int f = 0; f < fspecOctets && !recordAborted; f++) {
          int fspecByte = packet[fspecStart + f] & 0xFF;
          for (int bit = 7; bit >= 1; bit--) {
            if ((fspecByte & (1 << bit)) == 0) {
              continue;
            }
            int frn = f * 7 + (8 - bit);
            AsterixItemSpec spec = def.specForFrn(frn);
            if (spec == null) {
              // Unknown FRN without wire-length metadata -> record & safely stop this record
              if (unknownFrns == null) {
                unknownFrns = new ArrayList<>(2);
              }
              unknownFrns.add(frn);
              diagnostics = addDiag(diagnostics, "Skipped unknown FRN=" + frn + " in CAT=" + cat);
              recordAborted = true;
              break;
            }

            int itemStart = recPos;
            int itemEnd = advanceItem(packet, recPos, blockEnd, spec.format());
            if (itemEnd < 0 || itemEnd > blockEnd) {
              malformedBlocks++;
              diagnostics = addDiag(diagnostics, "Truncated item " + spec.itemId() + " in CAT=" + cat);
              recordAborted = true;
              break;
            }
            items.put(spec.itemId(), Arrays.copyOfRange(packet, itemStart, itemEnd));
            recPos = itemEnd;
          }
        }

        if (!items.isEmpty() || unknownFrns != null) {
          if (records == null) {
            records = new ArrayList<>(4);
          }
          records.add(
              new AsterixDataRecord(
                  cat, items, unknownFrns == null ? List.of() : unknownFrns));
        }

        if (recordAborted || recPos <= startOfRecord) {
          // Strict forward progress guarantee: never spin on malformed record
          break;
        }
      }

      pos = blockEnd;
    }

    return new AsterixParseResult(
        records == null ? List.of() : records,
        diagnostics == null ? List.of() : diagnostics,
        blocksProcessed,
        malformedBlocks);
  }

  private static int advanceItem(byte[] buf, int pos, int limit, AsterixItemFormat format) {
    if (format instanceof Fixed fixed) {
      int next = pos + fixed.lengthBytes();
      return next <= limit ? next : -1;
    }
    if (format instanceof Extended ext) {
      int next = pos + ext.primaryBytes();
      if (next > limit) {
        return -1;
      }
      int extensions = 0;
      while ((buf[next - 1] & 0x01) != 0) {
        if (++extensions > MAX_EXTENDED_OCTETS) {
          return -1;
        }
        next += ext.extensionBytes();
        if (next > limit) {
          return -1;
        }
      }
      return next;
    }
    if (format instanceof Repetitive rep) {
      if (pos >= limit) {
        return -1;
      }
      int count = buf[pos] & 0xFF;
      int next = pos + 1 + count * rep.itemLengthBytes();
      return next <= limit ? next : -1;
    }
    if (format instanceof Explicit) {
      if (pos >= limit) {
        return -1;
      }
      int len = buf[pos] & 0xFF;
      if (len < 1) {
        return -1;
      }
      int next = pos + len;
      return next <= limit ? next : -1;
    }
    return -1;
  }

  private static List<String> addDiag(List<String> list, String message) {
    List<String> out = (list == null) ? new ArrayList<>(2) : list;
    out.add(message);
    return out;
  }
}
