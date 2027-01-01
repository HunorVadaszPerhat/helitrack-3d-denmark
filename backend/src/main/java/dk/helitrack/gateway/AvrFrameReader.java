package dk.helitrack.gateway;

import java.io.IOException;
import java.io.InputStream;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Optional;

/**
 * Reads the AVR text format that {@code readsb} and {@code dump1090} serve on TCP port 30002
 * (Sub-Task 3.2.6).
 *
 * <p>One frame per line, either {@code *8D4840D6202CC371C32CE0576098;} or, with the receiver's
 * 48-bit counter in front, {@code @0123456789AB8D4840D6202CC371C32CE0576098;}. Line length is
 * bounded, so a peer that never sends a line break cannot exhaust memory ({@code HT-SUR-02}).
 */
final class AvrFrameReader {

  /** Longest valid line is 42 characters: marker, 12 timestamp digits, 28 frame digits, ';'. */
  static final int MAX_LINE_LENGTH = 64;

  private static final int TIMESTAMP_DIGITS = 12;

  private final InputStream in;

  /** The stream is read byte by byte, so pass a buffered one. */
  AvrFrameReader(InputStream in) {
    this.in = Objects.requireNonNull(in, "in must not be null");
  }

  /**
   * Returns the next non-empty line, or {@code null} at the end of the stream. A line that is too
   * long is consumed completely but returned cut off, so {@link #parse} rejects it.
   */
  String readLine() throws IOException {
    StringBuilder line = new StringBuilder(MAX_LINE_LENGTH);
    int next;
    while ((next = in.read()) != -1) {
      if (next == '\n' || next == '\r') {
        if (!line.isEmpty()) {
          return line.toString();
        }
      } else if (line.length() < MAX_LINE_LENGTH) {
        line.append((char) next);
      }
    }
    return line.isEmpty() ? null : line.toString();
  }

  /** Extracts the Mode S bytes from one line, or nothing if the line is not valid AVR text. */
  static Optional<byte[]> parse(String line) {
    if (line.length() < 2 || !line.endsWith(";")) {
      return Optional.empty();
    }
    int start =
        switch (line.charAt(0)) {
          case '*' -> 1;
          case '@' -> 1 + TIMESTAMP_DIGITS;
          default -> -1;
        };
    int end = line.length() - 1;
    if (start < 0 || start >= end) {
      return Optional.empty();
    }
    try {
      return Optional.of(HexFormat.of().parseHex(line, start, end));
    } catch (IllegalArgumentException ex) {
      return Optional.empty();
    }
  }
}
