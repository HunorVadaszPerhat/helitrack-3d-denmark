package dk.helitrack.adapter.in.simulator;

import static org.assertj.core.api.Assertions.assertThat;

import dk.helitrack.adapter.in.opensky.GeoBoundingBox;
import dk.helitrack.adapter.in.opensky.OpenSkyStateObservation;
import dk.helitrack.adapter.in.opensky.OpenSkyStateVectorMapper;
import dk.helitrack.adapter.out.terrain.TerrainBlockFiles;
import dk.helitrack.application.terrain.MadeDangerous;
import dk.helitrack.application.terrain.RecordedTraffic;
import dk.helitrack.application.terrain.TerrainWarningPicture;
import dk.helitrack.application.terrain.TerrainWarningService;
import dk.helitrack.application.weather.WeatherCatalogService;
import dk.helitrack.domain.altimetry.Aerodrome;
import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.model.PositionReport;
import dk.helitrack.domain.model.RejectionCounter;
import dk.helitrack.domain.model.SurveillanceSource;
import dk.helitrack.domain.model.Wgs84Position;
import dk.helitrack.domain.obstacle.Utm32Projection;
import dk.helitrack.domain.terrain.PathAhead;
import dk.helitrack.domain.terrain.TerrainBlock;
import dk.helitrack.domain.terrain.TerrainGrid;
import dk.helitrack.domain.terrain.TerrainRule;
import dk.helitrack.domain.terrain.TerrainRule.Kind;
import dk.helitrack.domain.terrain.TerrainRule.Level;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.DoubleStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/**
 * Sub-Task 3.4.5: nobody changes a limit of the terrain warnings without publishing the new
 * nuisance rate in {@code docs/verification/terrain-nuisance-rate.md}.
 *
 * <p>The recorded traffic may not be in the repository. Whoever changes a limit runs {@link
 * #publish()} with it, see the runbook. The pipeline checks that this has been done.
 */
class TerrainNuisanceRateTest {

  private static final Path DOCUMENT = Path.of("../docs/verification/terrain-nuisance-rate.md");
  private static final String HOW_TO =
      "A limit or a rule of the terrain warnings has changed. Measure the nuisance rate again and"
          + " publish it, see docs/runbooks/terrain-warnings.md, \"Change a limit\"";
  private static final String TO_DESCRIBE = "(describe the change)";

  private static final Instant START = Instant.parse("2027-01-01T08:00:00Z");
  private static final GeoBoundingBox DENMARK = new GeoBoundingBox(54.0, 58.0, 3.0, 15.3);

  /** An offshore flight has land below it only here, about as far as the coast. */
  private static final double NEAR_AERODROME_METRES = 25_000;

  // --- The gate ------------------------------------------------------------------------------

  @Test
  @DisplayName("3.4.5: the published nuisance rate belongs to the present limits")
  void rateIsPublished() throws Exception {
    String document = Files.readString(DOCUMENT);
    assertThat(block(document, "limits")).as(HOW_TO).isEqualTo(limits());
    String start = "| `" + fingerprint() + "` |";
    List<String> rows = rows(document).filter(row -> row.startsWith(start)).toList();
    assertThat(rows).as(HOW_TO).hasSize(1);
    assertThat(rows.getFirst()).as(HOW_TO).endsWith(" " + simulated() + " |");
    assertThat(rows.getFirst()).doesNotContain(TO_DESCRIBE);
  }

  // --- Measure and publish -------------------------------------------------------------------

  @Test
  @DisplayName("3.4.5: measure the nuisance rate with recorded traffic, and publish it")
  @EnabledIfSystemProperty(named = "helitrack.recordings", matches = ".+")
  void publish() throws Exception {
    TerrainGrid terrain =
        new TerrainGrid(
            new TerrainBlockFiles(Path.of(System.getProperty("helitrack.terrain"))).loadAll());
    List<Path> days;
    try (Stream<Path> list = Files.list(Path.of(System.getProperty("helitrack.recordings")))) {
      days = list.sorted().toList();
    }
    List<Recorded> flights =
        days.stream()
            .map(RecordedTraffic::new)
            .flatMap(day -> day.traces().stream().map(trace -> new Trace(day, trace)))
            .parallel()
            .flatMap(trace -> trace.day.flights(trace.file).stream()
                .map(reports -> recorded(trace.day, reports, terrain)))
            .toList();
    double hours = flights.stream().mapToDouble(Recorded::hours).sum();
    long alerts = flights.stream().mapToLong(Recorded::alerts).sum();
    double[] warning =
        flights.stream().flatMapToDouble(flight -> Arrays.stream(flight.warning)).toArray();
    String result =
        String.format(
            Locale.ROOT,
            "%d in %.0f h | **%.2f** | %s | %s | %s |",
            alerts,
            hours,
            alerts / hours,
            share(warning, 20),
            share(warning, 10),
            simulated());

    String document = Files.readString(DOCUMENT);
    String start = "| `" + fingerprint() + "` | ";
    List<String> rows = new ArrayList<>(rows(document).toList());
    String change =
        rows.stream()
            .filter(row -> row.startsWith(start))
            .map(row -> row.substring(start.length()).split(" \\| ")[0])
            .findFirst()
            .orElse(TO_DESCRIBE);
    rows.removeIf(row -> row.startsWith(start));
    rows.add(start + change + " | " + result);
    document = replace(document, "limits", limits());
    String history = block(document, "history");
    String head = history.lines().limit(2).collect(Collectors.joining("\n"));
    document = replace(document, "history", head + "\n" + String.join("\n", rows));
    Files.writeString(DOCUMENT, document);
  }

  private record Trace(RecordedTraffic day, Path file) {}

  /**
   * @param warning seconds from the first alert to the impact, for each dangerous variant
   */
  private record Recorded(double hours, long alerts, double[] warning) {}

  private static Recorded recorded(
      RecordedTraffic day, List<PositionReport> reports, TerrainGrid terrain) {
    Instant start = reports.getFirst().timeOfApplicability();
    TerrainWarningPicture picture = new TerrainWarningPicture(start, terrain);
    picture.recordedWeather = day::weatherAt;
    MadeDangerous.replay(picture, reports);

    double qnh = day.weatherAt(start).get(WeatherCatalogService.STATION_ESBJERG).pressureHpa();
    double[] warning =
        Stream.of(
                MadeDangerous.lowered(reports, terrain, qnh),
                MadeDangerous.sinking(reports, terrain, qnh, 1_000),
                MadeDangerous.sinking(reports, terrain, qnh, 2_000))
            .flatMap(List::stream)
            .mapToDouble(
                flight -> {
                  TerrainWarningPicture dangerous =
                      new TerrainWarningPicture(
                          flight.reports().getFirst().timeOfApplicability(), terrain);
                  dangerous.weatherInvented = false;
                  return flight.secondsOfWarning(dangerous);
                })
            .toArray();
    return new Recorded(
        picture.service.hoursWatched(DataProvenance.REPLAY),
        alerts(picture.service, DataProvenance.REPLAY),
        warning);
  }

  private static String share(double[] seconds, int limit) {
    long less = DoubleStream.of(seconds).filter(value -> value < limit).count();
    return String.format(
        Locale.ROOT, "%d of %,d (%.1f%%)", less, seconds.length, 100.0 * less / seconds.length);
  }

  private static long alerts(TerrainWarningService service, DataProvenance provenance) {
    long sum = 0;
    for (Kind kind : Kind.values()) {
      for (Level level : Level.values()) {
        sum += service.alertsRaised(provenance, kind, level);
      }
    }
    return sum;
  }

  // --- Simulated traffic ---------------------------------------------------------------------

  /** The five built-in scenarios, one hour each with four seeds, over invented hills. */
  private static String simulated() throws Exception {
    TerrainGrid hills = hills();
    long alerts = 0;
    double hours = 0;
    for (String scenario : DanishScenarioCatalog.BUILT_IN_SCENARIO_IDS) {
      for (long seed = 1; seed <= 4; seed++) {
        TerrainWarningPicture picture = new TerrainWarningPicture(START, hills);
        SimulatedOpenSkyStateClient client =
            new SimulatedOpenSkyStateClient(
                List.of(DanishScenarioCatalog.loadById(scenario)),
                new SensorModel(SensorModelProperties.defaults(), new Random(seed)),
                new OpenSkyStateVectorMapper(
                    SurveillanceSource.simulated("helitrack-simulator"),
                    new RejectionCounter(),
                    new SimpleMeterRegistry()),
                picture.clock,
                DENMARK);
        for (int second = 0; second < 3_600; second++) {
          picture.advance(1);
          for (OpenSkyStateObservation seen : client.fetchStates(DENMARK).observations()) {
            picture.see(seen.report());
          }
          picture.evaluate();
        }
        alerts += alerts(picture.service, DataProvenance.SIMULATED);
        hours += picture.service.hoursWatched(DataProvenance.SIMULATED);
      }
    }
    return String.format(Locale.ROOT, "%d in %.1f h", alerts, hours);
  }

  /** Hills of up to 55 m along the routes over land, but level ground around the aerodromes. */
  private static TerrainGrid hills() throws Exception {
    Set<TerrainBlock.Key> keys = new HashSet<>();
    for (ScenarioDefinition scenario : DanishScenarioCatalog.loadAll()) {
      for (ScenarioFlightPlan flight : scenario.flights()) {
        Wgs84Position from = flight.initialPosition();
        for (ScenarioWaypoint to : flight.waypoints()) {
          for (double part = 0; part <= 1; part += 0.02) {
            addBlocksAround(
                keys,
                scenario.offshore() ? NEAR_AERODROME_METRES : Double.POSITIVE_INFINITY,
                from.latitudeDegrees()
                    + part * (to.position().latitudeDegrees() - from.latitudeDegrees()),
                from.longitudeDegrees()
                    + part * (to.position().longitudeDegrees() - from.longitudeDegrees()));
          }
          from = to.position();
        }
      }
    }
    List<Place> aerodromes = aerodromes();
    return TerrainWarningPicture.terrain(
        List.copyOf(keys),
        (east, north) -> {
          double hill =
              30
                  + 15 * Math.sin(east / 1_500) * Math.cos(north / 1_700)
                  + 10 * Math.sin(east / 400) * Math.cos(north / 500);
          for (Place aerodrome : aerodromes) {
            double distance = aerodrome.distanceTo(east, north);
            if (distance < 3_000) {
              double share = Math.clamp((distance - 1_500) / 1_500, 0, 1);
              return share * hill + (1 - share) * aerodrome.height();
            }
          }
          return hill;
        });
  }

  private record Place(double east, double north, double height) {
    double distanceTo(double otherEast, double otherNorth) {
      return Math.hypot(otherEast - east, otherNorth - north);
    }
  }

  private static List<Place> aerodromes() {
    return Aerodrome.DANISH.stream()
        .map(
            aerodrome -> {
              Utm32Projection.Utm32Point place =
                  Utm32Projection.wgs84ToUtm32(
                      aerodrome.latitudeDegrees(), aerodrome.longitudeDegrees());
              return new Place(
                  place.eastingMetres(), place.northingMetres(), aerodrome.elevationMetres());
            })
        .toList();
  }

  private static void addBlocksAround(
      Set<TerrainBlock.Key> keys, double nearAerodrome, double latitude, double longitude) {
    Utm32Projection.Utm32Point place = Utm32Projection.wgs84ToUtm32(latitude, longitude);
    if (aerodromes().stream()
        .noneMatch(
            aerodrome ->
                aerodrome.distanceTo(place.eastingMetres(), place.northingMetres())
                    < nearAerodrome)) {
      return;
    }
    for (int east = -1; east <= 1; east++) {
      for (int north = -1; north <= 1; north++) {
        keys.add(
            TerrainBlock.Key.at(
                place.eastingMetres() + 10_000 * east, place.northingMetres() + 10_000 * north));
      }
    }
  }

  // --- The document --------------------------------------------------------------------------

  /** Every limit there is, so that a new one cannot be forgotten. */
  private static String limits() throws Exception {
    List<String> lines = new ArrayList<>(List.of("| Limit | Value |", "|---|---|"));
    for (TerrainRule.Phase phase : TerrainRule.Phase.values()) {
      for (Field field : TerrainRule.Phase.class.getDeclaredFields()) {
        if (!field.isSynthetic() && !Modifier.isStatic(field.getModifiers())) {
          lines.add(line(phase + " " + field.getName(), field, phase));
        }
      }
    }
    for (Class<?> type :
        List.of(
            TerrainRule.class,
            Class.forName("dk.helitrack.domain.terrain.OffshoreRule"),
            PathAhead.class,
            TerrainWarningService.class)) {
      for (Field field : type.getDeclaredFields()) {
        Class<?> value = field.getType();
        boolean number =
            value.isPrimitive()
                || value == Duration.class
                || value == TerrainRule.Limits.class
                || value.getSimpleName().equals("Limit");
        if (Modifier.isStatic(field.getModifiers())
            && !field.isSynthetic()
            && number
            && !field.getName().equals("METRES_PER_FOOT")) {
          lines.add(line(type.getSimpleName() + " " + field.getName(), field, null));
        }
      }
    }
    return String.join("\n", lines);
  }

  private static String line(String name, Field field, Object of) throws Exception {
    field.setAccessible(true);
    return "| " + name + " | " + text(field.get(of)) + " |";
  }

  private static String text(Object value) throws Exception {
    if (value instanceof TerrainRule.Limits limits) {
      return limits.cautionSeconds() + " s / " + limits.warningSeconds() + " s";
    }
    if (value.getClass().getSimpleName().equals("Limit")) {
      Field points = value.getClass().getDeclaredField("points");
      points.setAccessible(true);
      return text(points.get(value));
    }
    if (value.getClass().isArray()) {
      List<String> parts = new ArrayList<>();
      for (int i = 0; i < Array.getLength(value); i++) {
        parts.add(text(Array.get(value, i)));
      }
      return "(" + String.join(", ", parts) + ")";
    }
    return value instanceof Double number
        ? String.format(Locale.ROOT, "%.3f", number).replaceAll("\\.?0+$", "")
        : value.toString();
  }

  private static String fingerprint() throws Exception {
    byte[] hash =
        MessageDigest.getInstance("SHA-256").digest(limits().getBytes(StandardCharsets.UTF_8));
    return HexFormat.of().formatHex(hash, 0, 3);
  }

  private static Stream<String> rows(String document) {
    return block(document, "history").lines().skip(2);
  }

  private static String block(String document, String name) {
    String from = "<!-- " + name + " -->\n";
    int start = document.indexOf(from) + from.length();
    return document.substring(start, document.indexOf("\n<!-- end -->", start));
  }

  private static String replace(String document, String name, String content) {
    return document.replace(block(document, name), content);
  }
}
