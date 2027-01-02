package dk.helitrack.application.terrain;

import dk.helitrack.application.alert.AlertLifecycleService;
import dk.helitrack.application.altimetry.RegionalAltimetryService;
import dk.helitrack.application.obstacle.HoistExceptionRegistry;
import dk.helitrack.application.obstacle.ObstacleClearanceService;
import dk.helitrack.application.obstacle.ObstacleRepository;
import dk.helitrack.application.traffic.InMemoryTrackStore;
import dk.helitrack.application.weather.WeatherCatalogService;
import dk.helitrack.domain.altimetry.DanishGeoidService;
import dk.helitrack.domain.model.PositionReport;
import dk.helitrack.domain.obstacle.Utm32Projection;
import dk.helitrack.domain.obstacle.WindTurbine;
import dk.helitrack.domain.release.ReleaseLabel;
import dk.helitrack.domain.terrain.Helideck;
import dk.helitrack.domain.terrain.TerrainBlock;
import dk.helitrack.domain.terrain.TerrainGrid;
import dk.helitrack.domain.weather.WeatherObservation;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.DoubleBinaryOperator;
import java.util.function.Function;
import java.util.stream.IntStream;
import org.mockito.Mockito;

/** Everything from the track store to the alerts, with a clock that tests can move. */
public final class TerrainWarningPicture {

  /** Time of the test. */
  public final class TestClock extends Clock {
    @Override
    public Instant instant() {
      return now;
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }
  }

  private Instant now;
  public final Clock clock = new TestClock();
  public final InMemoryTrackStore store = new InMemoryTrackStore(clock);
  public final AlertLifecycleService alerts = new AlertLifecycleService();
  public final HoistExceptionRegistry hoisting = new HoistExceptionRegistry();
  public final TerrainWarningService service;

  /** Air pressure at sea level; the observation is always new, unless this is null. */
  public Double qnh = 1013.25;

  /** Wind as the weather station measures it; may be null. */
  public Double windKnots = 10.0;

  public double windFromDegrees = 270;

  public boolean weatherInvented = true;

  /** Replaces the weather above, if it is not null. */
  public Function<Instant, Map<String, WeatherObservation>> recordedWeather;

  public TerrainWarningPicture(Instant start, TerrainGrid terrain, WindTurbine... turbines) {
    this(start, terrain, List.of(), turbines);
  }

  public TerrainWarningPicture(
      Instant start, TerrainGrid terrain, List<Helideck> helidecks, WindTurbine... turbines) {
    now = start;
    ObstacleRepository repository = Mockito.mock(ObstacleRepository.class);
    Mockito.when(repository.findAllOffshore()).thenReturn(List.of(turbines));
    WeatherCatalogService weather = new WeatherCatalogService(this::weather, clock);
    RegionalAltimetryService altimetry =
        new RegionalAltimetryService(weather, clock) {
          @Override
          public Optional<WeatherObservation> observationAt(double latitude, double longitude) {
            weather.refresh();
            return super.observationAt(latitude, longitude);
          }
        };
    service =
        new TerrainWarningService(
            store,
            terrain,
            helidecks,
            altimetry,
            new DanishGeoidService(),
            new ObstacleClearanceService(repository, hoisting),
            alerts,
            clock);
  }

  public void advance(double seconds) {
    now = now.plus(Duration.ofNanos(Math.round(seconds * 1e9)));
  }

  public void see(PositionReport report) {
    store.upsert(report, null);
  }

  /** Runs one round and returns the warnings. */
  public List<TerrainWarningService.Warning> evaluate() {
    service.update();
    return service.status(ReleaseLabel.RESTRICTED).warnings();
  }

  private Map<String, WeatherObservation> weather() {
    if (recordedWeather != null) {
      return recordedWeather.apply(now);
    }
    if (qnh == null) {
      return Map.of();
    }
    Map<String, WeatherObservation> observations = new java.util.HashMap<>();
    for (String station :
        List.of(WeatherCatalogService.STATION_KASTRUP, WeatherCatalogService.STATION_ESBJERG)) {
      observations.put(
          station,
          new WeatherObservation(
              station,
              station,
              55.6,
              12.6,
              qnh,
              windKnots,
              windFromDegrees,
              9_999.0,
              50.0,
              5.0,
              now,
              now,
              "test",
              weatherInvented));
    }
    return observations;
  }

  /** Blocks of terrain around a place. {@code height} takes the UTM coordinates in metres. */
  public static TerrainGrid terrain(
      double latitude, double longitude, int blocksAround, DoubleBinaryOperator height) {
    Utm32Projection.Utm32Point centre = Utm32Projection.wgs84ToUtm32(latitude, longitude);
    TerrainBlock.Key middle =
        TerrainBlock.Key.at(centre.eastingMetres(), centre.northingMetres());
    List<TerrainBlock.Key> keys = new ArrayList<>();
    for (int east = -blocksAround; east <= blocksAround; east++) {
      for (int north = -blocksAround; north <= blocksAround; north++) {
        keys.add(new TerrainBlock.Key(middle.east() + east, middle.north() + north));
      }
    }
    return terrain(keys, height);
  }

  public static TerrainGrid terrain(List<TerrainBlock.Key> keys, DoubleBinaryOperator height) {
    return new TerrainGrid(
        IntStream.range(0, keys.size())
            .parallel()
            .mapToObj(
                number -> {
                  TerrainBlock block = new TerrainBlock(keys.get(number));
                  for (int row = 0; row < TerrainBlock.CELLS; row++) {
                    for (int column = 0; column < TerrainBlock.CELLS; column++) {
                      block.raise(
                          column,
                          row,
                          height.applyAsDouble(
                              block.key().westMetres() + (column + 0.5) * TerrainBlock.CELL_METRES,
                              block.key().southMetres() + (row + 0.5) * TerrainBlock.CELL_METRES));
                    }
                  }
                  return block;
                })
            .toList());
  }
}
