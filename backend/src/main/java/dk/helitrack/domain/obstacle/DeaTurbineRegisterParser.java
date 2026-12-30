package dk.helitrack.domain.obstacle;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Pure-domain parser for the Danish Energy Agency (Energistyrelsen) wind turbine register
 * (Sub-Task 2.6.1).
 *
 * <p>Key data-quality rules:
 * <ul>
 *   <li>DEA's own specification codes unknown heights/diameters as {@code 0.1 m}. Any value equal
 *       to {@code 0.1 m} (or {@code <= 0}) is treated as missing: missing required {@code
 *       hub_height_m} or {@code rotor_diameter_m} rejects the row with an explicit reason; a
 *       missing {@code foundation_top_m} is preserved as {@code null} (never coerced to zero).
 *   <li>Supports both projected {@code EPSG:25832} ({@code utm32_easting_m}, {@code
 *       utm32_northing_m}) and geographic {@code EPSG:4326} ({@code latitude}, {@code longitude})
 *       columns, computing the complementary representation via {@link Utm32Projection}.
 *   <li>Guarantees {@code loaded.size() + rejected.size() == totalRows} for every file.
 * </ul>
 */
public final class DeaTurbineRegisterParser {

  private static final double SENTINEL_EPSILON = 1e-6;
  private static final double MIN_DENMARK_LAT = 53.0;
  private static final double MAX_DENMARK_LAT = 59.0;
  private static final double MIN_DENMARK_LON = 3.0;
  private static final double MAX_DENMARK_LON = 16.0;

  private DeaTurbineRegisterParser() {}

  /** Returns {@code true} if {@code metres} represents a missing value or DEA's {@code 0.1 m} sentinel. */
  public static boolean isMissingOrSentinelHeight(Double metres) {
    return metres == null
        || !Double.isFinite(metres)
        || metres <= 0.0
        || Math.abs(metres - WindTurbine.DEA_UNKNOWN_SENTINEL_METRES) < SENTINEL_EPSILON;
  }

  /** Parses a CSV or semicolon-separated DEA turbine register export into a {@link TurbineImportReport}. */
  public static TurbineImportReport parseCsv(
      String csvContent, String source, LocalDate registerDate) {
    Objects.requireNonNull(csvContent, "csvContent must not be null");
    if (source == null || source.isBlank()) {
      throw new IllegalArgumentException("source must not be blank");
    }
    Objects.requireNonNull(registerDate, "registerDate must not be null");

    List<String> lines =
        csvContent
            .lines()
            .map(String::trim)
            .filter(line -> !line.isEmpty() && !line.startsWith("#"))
            .toList();

    if (lines.isEmpty()) {
      return new TurbineImportReport(source, registerDate, 0, List.of(), List.of());
    }

    String headerLine = lines.getFirst();
    String delimiter = headerLine.contains(";") ? ";" : ",";
    Map<String, Integer> columns = parseHeader(headerLine, delimiter);

    List<WindTurbine> loaded = new ArrayList<>();
    List<RejectedTurbineRow> rejected = new ArrayList<>();
    Set<String> seenGsrn = new HashSet<>();

    int totalDataRows = lines.size() - 1;
    for (int i = 1; i < lines.size(); i++) {
      int rowNumber = i + 1; // 1-indexed file line number (header is row 1)
      String[] cells = lines.get(i).split(delimiter, -1);
      String gsrn = cell(cells, columns, "gsrn_id", "gsrn");

      if (gsrn.isBlank()) {
        rejected.add(new RejectedTurbineRow(rowNumber, "", "Missing GSRN turbine identifier"));
        continue;
      }
      if (!seenGsrn.add(gsrn)) {
        rejected.add(
            new RejectedTurbineRow(rowNumber, gsrn, "Duplicate GSRN turbine identifier in file"));
        continue;
      }

      String windFarm = cell(cells, columns, "wind_farm", "wind_farm_name", "farm");
      if (windFarm.isBlank()) {
        rejected.add(new RejectedTurbineRow(rowNumber, gsrn, "Missing wind farm name"));
        continue;
      }

      boolean offshore = parseBoolean(cell(cells, columns, "offshore", "placement"), true);

      // Parse coordinates (prefer EPSG:25832 when present, else WGS-84).
      Double easting = parseOptionalDouble(cell(cells, columns, "utm32_easting_m", "x_utm32"));
      Double northing = parseOptionalDouble(cell(cells, columns, "utm32_northing_m", "y_utm32"));
      Double lat = parseOptionalDouble(cell(cells, columns, "latitude", "lat"));
      Double lon = parseOptionalDouble(cell(cells, columns, "longitude", "lon"));

      double resolvedLat;
      double resolvedLon;
      double resolvedEasting;
      double resolvedNorthing;

      if (easting != null && northing != null) {
        if (Double.isNaN(easting) || Double.isNaN(northing)) {
          rejected.add(
              new RejectedTurbineRow(rowNumber, gsrn, "Non-numeric EPSG:25832 coordinates"));
          continue;
        }
        Utm32Projection.Wgs84Point wgs = Utm32Projection.utm32ToWgs84(easting, northing);
        resolvedLat = wgs.latitudeDegrees();
        resolvedLon = wgs.longitudeDegrees();
        resolvedEasting = easting;
        resolvedNorthing = northing;
      } else if (lat != null && lon != null) {
        if (Double.isNaN(lat) || Double.isNaN(lon)) {
          rejected.add(new RejectedTurbineRow(rowNumber, gsrn, "Non-numeric WGS-84 coordinates"));
          continue;
        }
        Utm32Projection.Utm32Point utm = Utm32Projection.wgs84ToUtm32(lat, lon);
        resolvedLat = lat;
        resolvedLon = lon;
        resolvedEasting = utm.eastingMetres();
        resolvedNorthing = utm.northingMetres();
      } else {
        rejected.add(
            new RejectedTurbineRow(
                rowNumber, gsrn, "Missing turbine coordinates (need EPSG:25832 or WGS-84)"));
        continue;
      }

      if (resolvedLat < MIN_DENMARK_LAT
          || resolvedLat > MAX_DENMARK_LAT
          || resolvedLon < MIN_DENMARK_LON
          || resolvedLon > MAX_DENMARK_LON) {
        rejected.add(
            new RejectedTurbineRow(
                rowNumber,
                gsrn,
                String.format(
                    Locale.ROOT,
                    "Coordinates (%.4f, %.4f) outside Danish/North Sea bounds",
                    resolvedLat,
                    resolvedLon)));
        continue;
      }

      // Hub height (DEA codes unknown as 0.1 m -> treat as missing and reject).
      String rawHub = cell(cells, columns, "hub_height_m", "navhoejde_m");
      Double hubHeight = parseOptionalDouble(rawHub);
      if (hubHeight != null && Double.isNaN(hubHeight)) {
        rejected.add(
            new RejectedTurbineRow(rowNumber, gsrn, "Non-numeric hub height: '" + rawHub + "'"));
        continue;
      }
      if (isMissingOrSentinelHeight(hubHeight)) {
        rejected.add(
            new RejectedTurbineRow(
                rowNumber,
                gsrn,
                "Missing or unknown hub height (DEA 0.1 m sentinel treated as missing)"));
        continue;
      }

      // Rotor diameter (DEA codes unknown as 0.1 m -> treat as missing and reject).
      String rawRotor = cell(cells, columns, "rotor_diameter_m", "rotordiameter_m");
      Double rotorDiameter = parseOptionalDouble(rawRotor);
      if (rotorDiameter != null && Double.isNaN(rotorDiameter)) {
        rejected.add(
            new RejectedTurbineRow(
                rowNumber, gsrn, "Non-numeric rotor diameter: '" + rawRotor + "'"));
        continue;
      }
      if (isMissingOrSentinelHeight(rotorDiameter)) {
        rejected.add(
            new RejectedTurbineRow(
                rowNumber,
                gsrn,
                "Missing or unknown rotor diameter (DEA 0.1 m sentinel treated as missing)"));
        continue;
      }

      // Foundation top height (optional at import; 0.1 m sentinel -> null, NEVER 0.0).
      String rawFoundation = cell(cells, columns, "foundation_top_m", "fundament_top_m");
      Double foundationTop = parseOptionalDouble(rawFoundation);
      if (foundationTop != null && Double.isNaN(foundationTop)) {
        rejected.add(
            new RejectedTurbineRow(
                rowNumber, gsrn, "Non-numeric foundation top height: '" + rawFoundation + "'"));
        continue;
      }
      if (isMissingOrSentinelHeight(foundationTop)) {
        foundationTop = null;
      }

      loaded.add(
          new WindTurbine(
              gsrn,
              windFarm,
              offshore,
              resolvedLat,
              resolvedLon,
              resolvedEasting,
              resolvedNorthing,
              hubHeight,
              rotorDiameter,
              foundationTop,
              source,
              registerDate));
    }

    return new TurbineImportReport(source, registerDate, totalDataRows, loaded, rejected);
  }

  private static Map<String, Integer> parseHeader(String headerLine, String delimiter) {
    String[] cols = headerLine.split(delimiter, -1);
    Map<String, Integer> map = new HashMap<>();
    for (int i = 0; i < cols.length; i++) {
      String normalized = cols[i].replace("\uFEFF", "").trim().toLowerCase(Locale.ROOT);
      map.put(normalized, i);
    }
    return map;
  }

  private static String cell(String[] cells, Map<String, Integer> columns, String... aliases) {
    for (String alias : aliases) {
      Integer idx = columns.get(alias);
      if (idx != null && idx < cells.length) {
        return cells[idx].trim();
      }
    }
    return "";
  }

  /**
   * Parses an optional numeric string (accepts dot or Danish comma decimal separator). Returns
   * {@code null} if blank, or {@code Double.NaN} if non-numeric.
   */
  private static Double parseOptionalDouble(String raw) {
    if (raw == null || raw.isBlank()) {
      return null;
    }
    String normalized = raw.trim().replace(',', '.');
    try {
      return Double.parseDouble(normalized);
    } catch (NumberFormatException ex) {
      return Double.NaN;
    }
  }

  private static boolean parseBoolean(String raw, boolean defaultValue) {
    if (raw == null || raw.isBlank()) {
      return defaultValue;
    }
    String lower = raw.trim().toLowerCase(Locale.ROOT);
    return switch (lower) {
      case "true", "1", "yes", "offshore", "hav" -> true;
      case "false", "0", "no", "onshore", "land" -> false;
      default -> defaultValue;
    };
  }
}
