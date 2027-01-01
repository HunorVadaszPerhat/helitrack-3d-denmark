package dk.helitrack.adapter.out.terrain;

import dk.helitrack.domain.terrain.TerrainBlock;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.CRC32C;

/**
 * Keeps the terrain grid as one file of 2 MB for each block (Sub-Task 3.4.1).
 *
 * <p>A file holds a magic number, the key of the block, its cells in decimetres, and a checksum,
 * all big-endian. A damaged or misplaced file is refused, because wrong terrain is worse than none.
 */
public final class TerrainBlockFiles {

  /** "HTG1": HeliTrack terrain grid, version 1. */
  private static final int MAGIC = 0x48544731;

  private static final int HEADER_BYTES = 3 * Integer.BYTES;
  private static final int CELL_BYTES = TerrainBlock.CELLS * TerrainBlock.CELLS * Short.BYTES;
  private static final int FILE_BYTES = HEADER_BYTES + CELL_BYTES + Integer.BYTES;

  private static final Pattern FILE_NAME =
      Pattern.compile("terrain_10km_(-?\\d{1,6})_(-?\\d{1,6})\\.bin");

  private final Path directory;

  public TerrainBlockFiles(Path directory) {
    this.directory = directory;
  }

  /** Returns the block, or empty if there is none. */
  public Optional<TerrainBlock> load(TerrainBlock.Key key) throws IOException {
    Path file = file(key);
    if (!Files.exists(file)) {
      return Optional.empty();
    }
    if (Files.size(file) != FILE_BYTES) {
      throw new IOException("Damaged terrain file (size): " + file);
    }
    ByteBuffer data = ByteBuffer.wrap(Files.readAllBytes(file));
    if (data.getInt(FILE_BYTES - Integer.BYTES) != checksum(data)) {
      throw new IOException("Damaged terrain file (checksum): " + file);
    }
    if (data.getInt() != MAGIC || !new TerrainBlock.Key(data.getInt(), data.getInt()).equals(key)) {
      throw new IOException("Not the terrain file that its name says: " + file);
    }
    short[] cells = new short[TerrainBlock.CELLS * TerrainBlock.CELLS];
    data.asShortBuffer().get(cells);
    return Optional.of(TerrainBlock.fromDecimetres(key, cells));
  }

  /** Loads all blocks. One damaged file stops it, so that a hill cannot go missing unnoticed. */
  public List<TerrainBlock> loadAll() throws IOException {
    List<TerrainBlock> blocks = new ArrayList<>();
    try (DirectoryStream<Path> files = Files.newDirectoryStream(directory, "terrain_10km_*.bin")) {
      for (Path file : files) {
        Matcher name = FILE_NAME.matcher(file.getFileName().toString());
        if (!name.matches()) {
          throw new IOException("Not the name of a terrain file: " + file);
        }
        int north = Integer.parseInt(name.group(1));
        int east = Integer.parseInt(name.group(2));
        blocks.add(load(new TerrainBlock.Key(east, north)).orElseThrow());
      }
    }
    return blocks;
  }

  /** Replaces the file of the block. Anyone who reads meanwhile sees the old or the new one. */
  public void save(TerrainBlock block) throws IOException {
    ByteBuffer data = ByteBuffer.allocate(FILE_BYTES);
    data.putInt(MAGIC).putInt(block.key().east()).putInt(block.key().north());
    data.asShortBuffer().put(block.toDecimetres());
    data.putInt(FILE_BYTES - Integer.BYTES, checksum(data));

    Files.createDirectories(directory);
    Path file = file(block.key());
    Path unfinished = file.resolveSibling(file.getFileName() + ".unfinished");
    try {
      Files.write(unfinished, data.array());
      Files.move(
          unfinished, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    } finally {
      Files.deleteIfExists(unfinished);
    }
  }

  /** Named as in the Danish square grid: northing first, for example terrain_10km_617_72.bin. */
  Path file(TerrainBlock.Key key) {
    return directory.resolve("terrain_10km_" + key.north() + "_" + key.east() + ".bin");
  }

  private static int checksum(ByteBuffer data) {
    CRC32C checksum = new CRC32C();
    checksum.update(data.array(), 0, FILE_BYTES - Integer.BYTES);
    return (int) checksum.getValue();
  }
}
