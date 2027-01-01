package dk.helitrack.elevation;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/**
 * Reads heights from a GeoTIFF file (Sub-Task 3.4.1).
 *
 * <p>It understands what elevation models use: one band of 32-bit floating point numbers in strips
 * or tiles, uncompressed or with Deflate or LZW, with any of the three predictors. Java's own
 * reader has no predictors for such numbers. Everything else is refused and never guessed.
 */
final class GeoTiff {

  /** ETRS89 / UTM zone 32N, alone or together with DVR90 heights. */
  private static final int UTM32 = 25832;

  private static final int UTM32_WITH_DVR90 = 7416;

  private static final int WIDTH = 256;
  private static final int HEIGHT = 257;
  private static final int BITS_PER_SAMPLE = 258;
  private static final int COMPRESSION = 259;
  private static final int STRIP_OFFSETS = 273;
  private static final int SAMPLES_PER_PIXEL = 277;
  private static final int ROWS_PER_STRIP = 278;
  private static final int STRIP_BYTE_COUNTS = 279;
  private static final int PREDICTOR = 317;
  private static final int TILE_WIDTH = 322;
  private static final int TILE_HEIGHT = 323;
  private static final int TILE_OFFSETS = 324;
  private static final int TILE_BYTE_COUNTS = 325;
  private static final int SAMPLE_FORMAT = 339;
  private static final int PIXEL_SCALE = 33550;
  private static final int TIE_POINT = 33922;
  private static final int TRANSFORMATION = 34264;
  private static final int GEO_KEYS = 34735;
  private static final int NO_DATA = 42113;

  private static final int GEO_KEY_RASTER_TYPE = 1025;
  private static final int GEO_KEY_PROJECTION = 3072;
  private static final int PIXEL_IS_POINT = 2;

  /** All heights of a file are in memory at once: 400 MB for this many. */
  private static final int MAX_PIXELS = 100_000_000;

  /** Position of the values of a tag in the file. */
  private record Tag(int type, int count, int position) {}

  private final Path file;
  private final ByteBuffer data;
  private final Map<Integer, Tag> tags = new HashMap<>();

  private final int width;
  private final int height;
  private final double pixelWidth;
  private final double pixelHeight;
  private final double west;
  private final double north;
  private final double noData;

  private GeoTiff(Path file, ByteBuffer data) throws IOException {
    this.file = file;
    this.data = data;
    readTags();

    width = integer(WIDTH, -1);
    height = integer(HEIGHT, -1);
    require(width > 0 && height > 0, "size");
    require((long) width * height <= MAX_PIXELS, "more than 100 million pixels, split the file");
    require(
        integer(SAMPLES_PER_PIXEL, 1) == 1
            && integer(BITS_PER_SAMPLE, 1) == 32
            && integer(SAMPLE_FORMAT, 1) == 3,
        "anything but one band of 32-bit floating point numbers");

    checkProjection();
    require(!tags.containsKey(TRANSFORMATION), "a rotated image");
    double[] scale = doubles(PIXEL_SCALE);
    double[] tie = doubles(TIE_POINT);
    require(scale.length >= 2 && tie.length == 6, "missing or complex position information");
    pixelWidth = scale[0];
    pixelHeight = scale[1];
    require(pixelWidth > 0 && pixelHeight > 0, "pixel size");
    west = tie[3] - tie[0] * pixelWidth;
    north = tie[4] + tie[1] * pixelHeight;
    noData = noDataValue();
  }

  /** Reads the description of the image. The heights stay on disk until {@link #readHeights}. */
  static GeoTiff open(Path file) throws IOException {
    try (FileChannel channel = FileChannel.open(file)) {
      if (channel.size() > Integer.MAX_VALUE) {
        throw new IOException(file + ": larger than 2 GB");
      }
      return new GeoTiff(file, channel.map(FileChannel.MapMode.READ_ONLY, 0, channel.size()));
    } catch (RuntimeException ex) {
      throw new IOException(file + ": damaged or not a TIFF file", ex);
    }
  }

  Path file() {
    return file;
  }

  int width() {
    return width;
  }

  int height() {
    return height;
  }

  double pixelWidth() {
    return pixelWidth;
  }

  double pixelHeight() {
    return pixelHeight;
  }

  double west() {
    return west;
  }

  /** Northern edge: images are stored from the top. */
  double north() {
    return north;
  }

  /** Returns all heights, row by row from the north-west, with NaN where none is known. */
  float[] readHeights() throws IOException {
    try {
      boolean tiled = tags.containsKey(TILE_WIDTH);
      int partWidth = tiled ? integer(TILE_WIDTH, -1) : width;
      int partHeight = tiled ? integer(TILE_HEIGHT, -1) : integer(ROWS_PER_STRIP, height);
      require(partWidth > 0 && partHeight > 0, "size of its parts");
      partHeight = tiled ? partHeight : Math.min(partHeight, height);
      require((long) partWidth * partHeight <= MAX_PIXELS, "size of its parts");
      long[] offsets = integers(tiled ? TILE_OFFSETS : STRIP_OFFSETS);
      long[] sizes = integers(tiled ? TILE_BYTE_COUNTS : STRIP_BYTE_COUNTS);
      int across = (width + partWidth - 1) / partWidth;
      int down = (height + partHeight - 1) / partHeight;
      require(offsets.length == across * down && sizes.length == offsets.length, "missing parts");

      float[] heights = new float[width * height];
      for (int part = 0; part < offsets.length; part++) {
        int firstRow = part / across * partHeight;
        int firstColumn = part % across * partWidth;
        int rows = Math.min(partHeight, height - firstRow);
        int columns = Math.min(partWidth, width - firstColumn);
        if (sizes[part] == 0) { // How some programs write a part without any data.
          for (int row = 0; row < rows; row++) {
            int start = (firstRow + row) * width + firstColumn;
            Arrays.fill(heights, start, start + columns, Float.NaN);
          }
          continue;
        }
        byte[] stored = new byte[Math.toIntExact(sizes[part])];
        data.get(Math.toIntExact(offsets[part]), stored);
        byte[] raw = decompress(stored, rows * partWidth * Float.BYTES);
        float[] line = new float[partWidth];
        for (int row = 0; row < rows; row++) {
          readLine(raw, row * partWidth * Float.BYTES, line);
          int start = (firstRow + row) * width + firstColumn;
          for (int column = 0; column < columns; column++) {
            float value = line[column];
            heights[start + column] = value == noData ? Float.NaN : value;
          }
        }
      }
      return heights;
    } catch (RuntimeException | DataFormatException ex) {
      throw new IOException(file + ": damaged", ex);
    }
  }

  private byte[] decompress(byte[] stored, int expected) throws IOException, DataFormatException {
    byte[] raw =
        switch (integer(COMPRESSION, 1)) {
          case 1 -> stored;
          case 5 -> lzw(stored, expected);
          case 8, 32946 -> inflate(stored, expected);
          default -> throw refused("compression " + integer(COMPRESSION, 1));
        };
    require(raw.length >= expected, "a part that is too short");
    return raw;
  }

  private static byte[] inflate(byte[] stored, int expected) throws DataFormatException {
    Inflater inflater = new Inflater();
    try {
      inflater.setInput(stored);
      byte[] raw = new byte[expected];
      int length = 0;
      while (length < expected) {
        int read = inflater.inflate(raw, length, expected - length);
        if (read == 0) {
          return Arrays.copyOf(raw, length);
        }
        length += read;
      }
      return raw;
    } finally {
      inflater.end();
    }
  }

  /** LZW as in TIFF: highest bit first, and the code grows one entry early. */
  private static byte[] lzw(byte[] stored, int expected) {
    final int clear = 256;
    final int end = 257;
    int[] previous = new int[4096];
    byte[] last = new byte[4096];
    int[] length = new int[4096];
    for (int i = 0; i < 256; i++) {
      last[i] = (byte) i;
      length[i] = 1;
    }
    byte[] raw = new byte[expected];
    int written = 0;
    int next = 258;
    int bits = 9;
    int old = -1;
    int buffer = 0;
    int available = 0;
    for (byte input : stored) {
      buffer = buffer << 8 | input & 0xFF;
      available += 8;
      if (available < bits) {
        continue;
      }
      available -= bits;
      int code = buffer >>> available & (1 << bits) - 1;
      if (code == end || written == expected) {
        break;
      }
      if (code == clear) {
        next = 258;
        bits = 9;
        old = -1;
        continue;
      }
      if (code > next || code == next && old < 0) {
        throw new IllegalArgumentException("invalid LZW code");
      }
      if (old >= 0 && next < 4096) {
        // The new entry is the old text and the first byte of this one.
        int first = code == next ? old : code;
        while (length[first] > 1) {
          first = previous[first];
        }
        previous[next] = old;
        last[next] = last[first];
        length[next] = length[old] + 1;
        next++;
      }
      int textLength = length[code];
      for (int i = textLength - 1, entry = code; i >= 0; i--, entry = previous[entry]) {
        if (written + i < expected) {
          raw[written + i] = last[entry];
        }
      }
      written = Math.min(expected, written + textLength);
      old = code;
      if (next == (1 << bits) - 1 && bits < 12) {
        bits++;
      }
    }
    return Arrays.copyOf(raw, written);
  }

  /** Undoes the predictor, which stores differences because they compress better. */
  private void readLine(byte[] raw, int start, float[] line) throws IOException {
    int count = line.length;
    switch (integer(PREDICTOR, 1)) {
      case 1 -> {
        ByteBuffer values = ByteBuffer.wrap(raw).order(data.order());
        for (int i = 0; i < count; i++) {
          line[i] = values.getFloat(start + i * Float.BYTES);
        }
      }
      case 2 -> { // Differences of the numbers, taken as integers
        ByteBuffer values = ByteBuffer.wrap(raw).order(data.order());
        int value = 0;
        for (int i = 0; i < count; i++) {
          value += values.getInt(start + i * Float.BYTES);
          line[i] = Float.intBitsToFloat(value);
        }
      }
      case 3 -> { // Differences of bytes; first the highest byte of all numbers, then the next
        for (int i = 1; i < count * Float.BYTES; i++) {
          raw[start + i] += raw[start + i - 1];
        }
        for (int i = 0; i < count; i++) {
          line[i] =
              Float.intBitsToFloat(
                  (raw[start + i] & 0xFF) << 24
                      | (raw[start + count + i] & 0xFF) << 16
                      | (raw[start + 2 * count + i] & 0xFF) << 8
                      | raw[start + 3 * count + i] & 0xFF);
        }
      }
      default -> throw refused("predictor " + integer(PREDICTOR, 1));
    }
  }

  private void readTags() throws IOException {
    int order = data.getShort(0);
    require(order == 0x4949 || order == 0x4D4D, "a file that is not TIFF");
    data.order(order == 0x4949 ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN);
    require(data.getShort(2) == 42, "BigTIFF, or a file that is not TIFF");
    int directory = data.getInt(4);
    int count = data.getShort(directory) & 0xFFFF;
    for (int i = 0; i < count; i++) {
      int entry = directory + 2 + i * 12;
      int type = data.getShort(entry + 2);
      int values = data.getInt(entry + 4);
      long bytes = (long) values * typeBytes(type);
      tags.put(
          data.getShort(entry) & 0xFFFF,
          new Tag(type, values, bytes <= 4 ? entry + 8 : data.getInt(entry + 8)));
    }
  }

  private static int typeBytes(int type) {
    return switch (type) {
      case 3 -> 2; // SHORT
      case 4 -> 4; // LONG
      case 12 -> 8; // DOUBLE
      default -> 1; // Text, or a type that we never ask for
    };
  }

  private long[] integers(int number) throws IOException {
    Tag tag = tags.get(number);
    if (tag == null) {
      return new long[0];
    }
    require(tag.type == 3 || tag.type == 4, "type of tag " + number);
    long[] values = new long[checkedCount(tag)];
    for (int i = 0; i < values.length; i++) {
      values[i] =
          tag.type == 3
              ? data.getShort(tag.position + 2 * i) & 0xFFFF
              : data.getInt(tag.position + 4 * i) & 0xFFFFFFFFL;
    }
    return values;
  }

  private int integer(int number, int missing) throws IOException {
    long[] values = integers(number);
    return values.length == 0 ? missing : (int) Math.min(values[0], Integer.MAX_VALUE);
  }

  private double[] doubles(int number) throws IOException {
    Tag tag = tags.get(number);
    if (tag == null) {
      return new double[0];
    }
    require(tag.type == 12, "type of tag " + number);
    double[] values = new double[checkedCount(tag)];
    for (int i = 0; i < values.length; i++) {
      values[i] = data.getDouble(tag.position + 8 * i);
    }
    return values;
  }

  private int checkedCount(Tag tag) throws IOException {
    require(tag.count >= 0 && tag.count <= data.capacity(), "count of values");
    return tag.count;
  }

  private double noDataValue() throws IOException {
    Tag tag = tags.get(NO_DATA);
    if (tag == null) {
      return Double.NaN;
    }
    byte[] text = new byte[checkedCount(tag)];
    data.get(tag.position, text);
    // The heights are 32-bit numbers, so the value has to be rounded as they are.
    return Float.parseFloat(new String(text, StandardCharsets.US_ASCII).replace('\0', ' ').strip());
  }

  private void checkProjection() throws IOException {
    long[] keys = integers(GEO_KEYS);
    long projection = 0;
    for (int i = 4; i + 3 < keys.length; i += 4) {
      if (keys[i] == GEO_KEY_PROJECTION) {
        projection = keys[i + 3];
      }
      require(
          keys[i] != GEO_KEY_RASTER_TYPE || keys[i + 3] != PIXEL_IS_POINT,
          "heights at points instead of areas");
    }
    require(
        projection == UTM32 || projection == UTM32_WITH_DVR90,
        "projection " + projection + " instead of EPSG:" + UTM32);
  }

  private void require(boolean condition, String otherwise) throws IOException {
    if (!condition) {
      throw refused(otherwise);
    }
  }

  private IOException refused(String what) {
    return new IOException(file + ": not supported: " + what);
  }
}
