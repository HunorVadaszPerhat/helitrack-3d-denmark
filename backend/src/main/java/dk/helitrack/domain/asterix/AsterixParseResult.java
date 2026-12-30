package dk.helitrack.domain.asterix;

import java.util.List;

/**
 * Total, non-throwing parse result returned by {@link AsterixDecoder} ({@code HT-SUR-02}; Sub-Task
 * 3.2.3).
 */
public record AsterixParseResult(
    List<AsterixDataRecord> records,
    List<String> diagnostics,
    int blocksProcessed,
    int malformedBlocks) {

  public static final AsterixParseResult EMPTY_MALFORMED =
      new AsterixParseResult(List.of(), List.of("Malformed or truncated ASTERIX header"), 0, 1);

  public AsterixParseResult {
    records = List.copyOf(records);
    diagnostics = List.copyOf(diagnostics);
  }
}
