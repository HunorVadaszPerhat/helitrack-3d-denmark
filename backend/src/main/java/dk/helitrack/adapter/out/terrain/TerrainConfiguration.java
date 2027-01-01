package dk.helitrack.adapter.out.terrain;

import dk.helitrack.application.alert.AlertLifecycleService;
import dk.helitrack.application.altimetry.RegionalAltimetryService;
import dk.helitrack.application.obstacle.ObstacleClearanceService;
import dk.helitrack.application.terrain.TerrainWarningService;
import dk.helitrack.application.traffic.TrackStore;
import dk.helitrack.domain.altimetry.DanishGeoidService;
import dk.helitrack.domain.terrain.Helideck;
import dk.helitrack.domain.terrain.TerrainBlock;
import dk.helitrack.domain.terrain.TerrainGrid;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Loads the terrain and wires the terrain warnings (Sub-Task 3.4.3). */
@Configuration
public class TerrainConfiguration {

  private static final Logger log = LoggerFactory.getLogger(TerrainConfiguration.class);

  /**
   * A missing directory, a directory without terrain, or a damaged file stops the backend: whoever
   * asks for terrain warnings must not run without them unnoticed.
   */
  @Bean
  TerrainGrid terrainGrid(@Value("${helitrack.terrain.directory}") String directory)
      throws IOException {
    if (directory.isBlank()) {
      log.info("No terrain is loaded (helitrack.terrain.directory is not set)");
      return new TerrainGrid(List.of());
    }
    List<TerrainBlock> blocks = new TerrainBlockFiles(Path.of(directory.strip())).loadAll();
    if (blocks.isEmpty()) {
      throw new IOException("There are no terrain files in " + directory);
    }
    log.info("Loaded {} terrain blocks of 10 by 10 km from {}", blocks.size(), directory);
    return new TerrainGrid(blocks);
  }

  @Bean
  TerrainWarningService terrainWarningService(
      TrackStore trackStore,
      TerrainGrid terrainGrid,
      @Value("${helitrack.terrain.helidecks}") String helidecks,
      RegionalAltimetryService altimetry,
      DanishGeoidService geoid,
      ObstacleClearanceService obstacles,
      AlertLifecycleService alerts,
      Clock clock) {
    return new TerrainWarningService(
        trackStore,
        terrainGrid,
        Helideck.parse(helidecks),
        altimetry,
        geoid,
        obstacles,
        alerts,
        clock);
  }
}
