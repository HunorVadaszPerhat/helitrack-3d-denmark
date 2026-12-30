package dk.helitrack.application.weather;

import dk.helitrack.application.live.AirspaceRegion;
import dk.helitrack.domain.weather.RegionalWeatherSnapshot;
import dk.helitrack.domain.weather.WeatherObservation;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Maintains the latest weather observation per operational Danish airspace region (Sub-Task 2.4.1).
 *
 * <p>Maps each {@link AirspaceRegion} to ordered primary and fallback Danish DMI synoptic stations
 * so every region exposes a current sea-level pressure (QNH stand-in), age in seconds, station
 * identity, and DMI CC BY 4.0 attribution.
 */
public class WeatherCatalogService {

  /** Canonical DMI synoptic station IDs covering each Danish helicopter operating region. */
  public static final String STATION_KASTRUP = "06180";

  public static final String STATION_ROSKILDE = "06170";
  public static final String STATION_ESBJERG = "06080";
  public static final String STATION_THYBORON = "06052";

  private static final Map<AirspaceRegion, List<String>> REGION_STATIONS =
      new EnumMap<>(AirspaceRegion.class);
  private static final Map<AirspaceRegion, String> REGION_DISPLAY_NAMES =
      new EnumMap<>(AirspaceRegion.class);

  static {
    REGION_STATIONS.put(
        AirspaceRegion.DENMARK,
        List.of(STATION_KASTRUP, STATION_ROSKILDE, STATION_ESBJERG, STATION_THYBORON));
    REGION_STATIONS.put(
        AirspaceRegion.ZEALAND, List.of(STATION_KASTRUP, STATION_ROSKILDE, STATION_ESBJERG));
    REGION_STATIONS.put(
        AirspaceRegion.JUTLAND, List.of(STATION_ESBJERG, STATION_THYBORON, STATION_KASTRUP));
    REGION_STATIONS.put(
        AirspaceRegion.NORTH_SEA, List.of(STATION_THYBORON, STATION_ESBJERG, STATION_KASTRUP));

    REGION_DISPLAY_NAMES.put(AirspaceRegion.DENMARK, "Denmark (FIR København)");
    REGION_DISPLAY_NAMES.put(AirspaceRegion.ZEALAND, "Zealand (Kastrup / Roskilde)");
    REGION_DISPLAY_NAMES.put(AirspaceRegion.JUTLAND, "Jutland (Esbjerg / Karup)");
    REGION_DISPLAY_NAMES.put(AirspaceRegion.NORTH_SEA, "North Sea (Offshore Helidecks)");
  }

  private final WeatherObservationPort observationPort;
  private final Clock clock;
  private final Map<String, WeatherObservation> observationsByStation = new ConcurrentHashMap<>();

  public WeatherCatalogService(WeatherObservationPort observationPort, Clock clock) {
    this.observationPort = Objects.requireNonNull(observationPort, "observationPort must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  /** Pulls fresh observations from the configured port and updates the station cache. */
  public int refresh() {
    Map<String, WeatherObservation> fetched = observationPort.fetchLatestObservations();
    if (fetched != null && !fetched.isEmpty()) {
      observationsByStation.putAll(fetched);
    }
    return observationsByStation.size();
  }

  /** Returns the current weather snapshot for every operational Danish airspace region. */
  public List<RegionalWeatherSnapshot> allRegions() {
    if (observationsByStation.isEmpty()) {
      refresh();
    }
    Instant now = clock.instant();
    List<RegionalWeatherSnapshot> snapshots = new ArrayList<>(AirspaceRegion.values().length);
    for (AirspaceRegion region : AirspaceRegion.values()) {
      resolveForRegion(region, now).ifPresent(snapshots::add);
    }
    return List.copyOf(snapshots);
  }

  /** Returns the current weather snapshot for a single region, if a station report is available. */
  public Optional<RegionalWeatherSnapshot> forRegion(AirspaceRegion region) {
    Objects.requireNonNull(region, "region must not be null");
    if (observationsByStation.isEmpty()) {
      refresh();
    }
    return resolveForRegion(region, clock.instant());
  }

  private Optional<RegionalWeatherSnapshot> resolveForRegion(AirspaceRegion region, Instant now) {
    List<String> preferredStations = REGION_STATIONS.getOrDefault(region, List.of());
    for (String stationId : preferredStations) {
      WeatherObservation obs = observationsByStation.get(stationId);
      if (obs != null) {
        return Optional.of(
            new RegionalWeatherSnapshot(
                region.id(),
                REGION_DISPLAY_NAMES.getOrDefault(region, region.id()),
                obs,
                obs.ageSeconds(now),
                obs.isPressureStale(now),
                RegionalWeatherSnapshot.DMI_ATTRIBUTION));
      }
    }
    return Optional.empty();
  }
}
