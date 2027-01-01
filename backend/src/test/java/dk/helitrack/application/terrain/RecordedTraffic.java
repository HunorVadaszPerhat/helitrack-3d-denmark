package dk.helitrack.application.terrain;

import dk.helitrack.application.weather.WeatherCatalogService;
import dk.helitrack.domain.model.AltitudeUnit;
import dk.helitrack.domain.model.Callsign;
import dk.helitrack.domain.model.GeometricAltitude;
import dk.helitrack.domain.model.GroundSpeed;
import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.model.PositionReport;
import dk.helitrack.domain.model.PressureAltitude;
import dk.helitrack.domain.model.ReportQuality;
import dk.helitrack.domain.model.SpeedUnit;
import dk.helitrack.domain.model.SurveillanceSource;
import dk.helitrack.domain.model.TrueTrack;
import dk.helitrack.domain.model.VerticalRate;
import dk.helitrack.domain.model.Wgs84Position;
import dk.helitrack.domain.weather.WeatherObservation;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * One day of real traffic, as {@code infra/scripts/fetch-recorded-traffic.py} saves it (Sub-Task
 * 3.4.5). The traces have the format of readsb, so those of an own receiver can be read as well.
 */
public final class RecordedTraffic {

  private static final SurveillanceSource SOURCE = SurveillanceSource.replay("recorded-traffic");

  /** After such a gap a new flight begins. */
  private static final Duration NEW_FLIGHT_AFTER = Duration.ofMinutes(5);

  /** Around Denmark without Bornholm, longitude and latitude, half-way to the other shores. */
  private static final double[][] DENMARK = {
    {3.0, 55.9}, {3.0, 55.2}, {8.0, 55.0}, {8.67, 54.91}, {9.25, 54.80}, {9.45, 54.83},
    {9.95, 54.83}, {10.2, 54.70}, {11.2, 54.57}, {11.8, 54.50}, {12.6, 54.85}, {12.8, 55.3},
    {12.80, 55.65}, {12.72, 55.90}, {12.66, 56.07}, {12.4, 56.25}, {11.9, 56.6}, {11.5, 57.2},
    {11.0, 57.8}, {10.2, 57.8}, {8.0, 57.3}
  };

  private static final ObjectMapper JSON = new ObjectMapper();

  private final Path day;
  private final Map<String, TreeMap<Instant, WeatherObservation>> weather;

  public RecordedTraffic(Path day) {
    this.day = day;
    this.weather = readWeather(read(day.resolve("weather.json")));
  }

  public List<Path> traces() {
    try (Stream<Path> files = Files.list(day)) {
      return files.filter(file -> !file.endsWith("weather.json")).sorted().toList();
    } catch (IOException ex) {
      throw new UncheckedIOException(ex);
    }
  }

  /** The newest observation of every station at that time. */
  public Map<String, WeatherObservation> weatherAt(Instant time) {
    Map<String, WeatherObservation> newest = new HashMap<>();
    weather.forEach(
        (station, observations) -> {
          Map.Entry<Instant, WeatherObservation> entry = observations.floorEntry(time);
          if (entry != null) {
            newest.put(station, entry.getValue());
          }
        });
    return newest;
  }

  /** The flights of one aircraft on that day, each in order of time. */
  public List<List<PositionReport>> flights(Path trace) {
    JsonNode root = read(trace);
    Icao24 address = Icao24.of(root.get("icao").asString());
    long start = Math.round(root.get("timestamp").asDouble() * 1_000);
    List<List<PositionReport>> flights = new ArrayList<>();
    Instant last = Instant.MIN;
    JsonNode details = JSON.createObjectNode();
    for (JsonNode point : root.get("trace")) {
      if (point.path(8).isObject()) {
        details = point.get(8);
      }
      double latitude = point.get(1).asDouble();
      double longitude = point.get(2).asDouble();
      Instant time =
          Instant.ofEpochMilli(start + Math.round(point.get(0).asDouble() * 1_000));
      if (!point.path(9).asString("").startsWith("adsb") // Others are positions by multilateration.
          || !isDenmark(longitude, latitude)
          || !time.isAfter(last)) {
        continue;
      }
      if (last.equals(Instant.MIN) || last.plus(NEW_FLIGHT_AFTER).isBefore(time)) {
        flights.add(new ArrayList<>());
      }
      last = time;
      flights.getLast().add(report(address, time, latitude, longitude, point, details));
    }
    return flights;
  }

  private static boolean isDenmark(double x, double y) {
    if (x > 14.5 && x < 15.3 && y > 54.9 && y < 55.4) {
      return true; // Bornholm
    }
    boolean inside = false;
    for (int i = 0, j = DENMARK.length - 1; i < DENMARK.length; j = i++) {
      double[] a = DENMARK[i];
      double[] b = DENMARK[j];
      if (a[1] > y != b[1] > y && x < (b[0] - a[0]) * (y - a[1]) / (b[1] - a[1]) + a[0]) {
        inside = !inside;
      }
    }
    return inside;
  }

  private static PositionReport report(
      Icao24 address,
      Instant time,
      double latitude,
      double longitude,
      JsonNode point,
      JsonNode details) {
    boolean onGround = point.get(3).isString();
    String callsign = details.path("flight").asString("").strip();
    return new PositionReport(
        address,
        time,
        time,
        SOURCE,
        Wgs84Position.of(latitude, longitude),
        point.get(3).isNumber()
            ? PressureAltitude.of(point.get(3).asDouble(), AltitudeUnit.FEET)
            : null,
        point.path(10).isNumber()
            ? GeometricAltitude.aboveEllipsoid(point.get(10).asDouble(), AltitudeUnit.FEET)
            : null,
        callsign.matches("[A-Z0-9]{1,8}") ? Callsign.of(callsign) : null,
        null,
        point.get(4).isNumber()
            ? GroundSpeed.of(point.get(4).asDouble(), SpeedUnit.KNOTS)
            : null,
        point.get(5).isNumber() ? TrueTrack.ofDegrees(point.get(5).asDouble() % 360) : null,
        point.get(7).isNumber()
            ? VerticalRate.ofFeetPerMinute(point.get(7).asDouble())
            : null,
        ReportQuality.of(
            number(details, "nic"), number(details, "nac_p"), number(details, "sil"), onGround));
  }

  private static Integer number(JsonNode details, String name) {
    return details.path(name).isNumber() ? details.get(name).asInt() : null;
  }

  private static Map<String, TreeMap<Instant, WeatherObservation>> readWeather(JsonNode file) {
    Map<String, TreeMap<Instant, Map<String, Double>>> values = new HashMap<>();
    for (JsonNode observation : file) {
      values
          .computeIfAbsent(observation.get("stationId").asString(), ignored -> new TreeMap<>())
          .computeIfAbsent(
              Instant.parse(observation.get("observed").asString()), ignored -> new HashMap<>())
          .put(observation.get("parameterId").asString(), observation.get("value").asDouble());
    }
    Map<String, TreeMap<Instant, WeatherObservation>> weather = new HashMap<>();
    values.forEach(
        (station, observations) ->
            observations.forEach(
                (time, value) -> {
                  if (value.containsKey("pressure_at_sea")) {
                    weather
                        .computeIfAbsent(station, ignored -> new TreeMap<>())
                        .put(time, observation(station, time, value));
                  }
                }));
    if (!weather.containsKey(WeatherCatalogService.STATION_ESBJERG)) {
      throw new IllegalArgumentException("The weather of Esbjerg is missing");
    }
    return weather;
  }

  private static WeatherObservation observation(
      String station, Instant time, Map<String, Double> value) {
    Double wind = value.get("wind_speed");
    return new WeatherObservation(
        station,
        station,
        55.6,
        12.6,
        value.get("pressure_at_sea"),
        wind == null ? null : SpeedUnit.METRES_PER_SECOND.toKnots(wind),
        value.get("wind_dir"),
        null,
        null,
        null,
        time,
        time,
        "DMI",
        false);
  }

  private static JsonNode read(Path file) {
    return JSON.readTree(file);
  }
}
