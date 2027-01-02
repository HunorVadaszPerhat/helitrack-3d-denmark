package dk.helitrack.adapter.out.airspace;

import dk.helitrack.domain.airspace.ActivitySchedule;
import dk.helitrack.domain.airspace.AirspaceClass;
import dk.helitrack.domain.airspace.AirspaceType;
import dk.helitrack.domain.airspace.AirspaceVolume;
import dk.helitrack.domain.airspace.PolygonRing;
import dk.helitrack.domain.airspace.ValidityWindow;
import dk.helitrack.domain.airspace.VerticalDatum;
import dk.helitrack.domain.airspace.VerticalLimit;
import dk.helitrack.domain.release.ReleaseLabel;
import java.io.IOException;
import java.io.InputStream;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Loads versioned airspace JSON datasets into validated {@link AirspaceVolume} domain records
 * (Sub-Task 2.5.1; {@code HT-AIR-02}).
 *
 * <p>Strictly refuses any volume whose lower or upper vertical limit omits an explicit {@link
 * VerticalDatum}, and any volume without a label (Sub-Task 3.6.3). A label can also stand at the top
 * of the file, for all volumes that have none of their own.
 */
public final class AirspaceDatasetLoader {

  public static final String DEFAULT_SYNTHETIC_RESOURCE =
      "/airspace/danish-synthetic-airspace.json";

  private final ObjectMapper objectMapper;

  public AirspaceDatasetLoader() {
    this(new ObjectMapper());
  }

  public AirspaceDatasetLoader(ObjectMapper objectMapper) {
    this.objectMapper = objectMapper;
  }

  /** Loads the built-in public synthetic Danish airspace dataset from the classpath. */
  public List<AirspaceVolume> loadDefaultSyntheticDataset() {
    try (InputStream stream = getClass().getResourceAsStream(DEFAULT_SYNTHETIC_RESOURCE)) {
      if (stream == null) {
        throw new IllegalStateException(
            "Missing classpath airspace dataset: " + DEFAULT_SYNTHETIC_RESOURCE);
      }
      return parse(stream);
    } catch (IOException ex) {
      throw new IllegalStateException(
          "Failed to read airspace dataset " + DEFAULT_SYNTHETIC_RESOURCE, ex);
    }
  }

  /** Parses an airspace dataset JSON stream into validated {@link AirspaceVolume} instances. */
  public List<AirspaceVolume> parse(InputStream jsonStream) {
    JsonNode root = objectMapper.readTree(jsonStream);
    return parseNode(root);
  }

  /** Parses an airspace dataset JSON string into validated {@link AirspaceVolume} instances. */
  public List<AirspaceVolume> parseString(String json) {
    JsonNode root = objectMapper.readTree(json);
    return parseNode(root);
  }

  private List<AirspaceVolume> parseNode(JsonNode root) {
    String airacCycle = requireText(root, "airacCycle");
    LocalDate effectiveFrom = LocalDate.parse(requireText(root, "effectiveFrom"));
    LocalDate effectiveUntil =
        root.hasNonNull("effectiveUntil") ? LocalDate.parse(root.get("effectiveUntil").asString()) : null;
    boolean synthetic = !root.has("synthetic") || root.get("synthetic").asBoolean();
    ValidityWindow datasetValidity = new ValidityWindow(airacCycle, effectiveFrom, effectiveUntil);

    ReleaseLabel datasetLabel = parseLabel(root, "dataset");

    JsonNode volumesNode = root.get("volumes");
    if (volumesNode == null || !volumesNode.isArray() || volumesNode.isEmpty()) {
      throw new IllegalArgumentException("Airspace dataset must contain a non-empty 'volumes' array");
    }

    List<AirspaceVolume> volumes = new ArrayList<>(volumesNode.size());
    for (JsonNode node : volumesNode) {
      String designator = requireText(node, "designator");
      String name = requireText(node, "name");
      AirspaceType type = AirspaceType.valueOf(requireText(node, "type").toUpperCase(Locale.ROOT));
      AirspaceClass airspaceClass =
          AirspaceClass.valueOf(requireText(node, "airspaceClass").toUpperCase(Locale.ROOT));
      VerticalLimit lowerLimit = parseLimit(node.get("lowerLimit"), designator + ".lowerLimit");
      VerticalLimit upperLimit = parseLimit(node.get("upperLimit"), designator + ".upperLimit");
      ActivitySchedule activity = parseActivity(node.get("activity"), designator);
      PolygonRing boundary = parsePolygon(node.get("polygon"), designator);

      volumes.add(
          new AirspaceVolume(
              designator,
              name,
              type,
              airspaceClass,
              boundary,
              lowerLimit,
              upperLimit,
              activity,
              datasetValidity,
              synthetic,
              parseLabel(node, designator, datasetLabel)));
    }
    return List.copyOf(volumes);
  }

  /** Without a label nobody would know who may see it, and a wrong guess cannot be taken back. */
  private static ReleaseLabel parseLabel(
      JsonNode node, String designator, ReleaseLabel datasetLabel) {
    ReleaseLabel label = parseLabel(node, designator);
    if (label == null && datasetLabel == null) {
      throw new IllegalArgumentException(
          designator
              + ".label is missing. Expected one of "
              + Arrays.toString(ReleaseLabel.values()));
    }
    return label == null ? datasetLabel : label;
  }

  private static ReleaseLabel parseLabel(JsonNode node, String where) {
    if (!node.hasNonNull("label")) {
      return null;
    }
    String label = node.get("label").asString().trim();
    try {
      return ReleaseLabel.valueOf(label.toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException ex) {
      throw new IllegalArgumentException(where + ".label is invalid: '" + label + "'", ex);
    }
  }

  private static VerticalLimit parseLimit(JsonNode node, String fieldPath) {
    if (node == null || !node.isObject()) {
      throw new IllegalArgumentException(fieldPath + " is required");
    }
    if (!node.hasNonNull("datum") || node.get("datum").asString().isBlank()) {
      throw new IllegalArgumentException(
          fieldPath + ".datum is mandatory — a vertical limit without a datum is refused");
    }
    VerticalDatum datum;
    try {
      datum = VerticalDatum.valueOf(node.get("datum").asString().trim().toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException ex) {
      throw new IllegalArgumentException(
          fieldPath + ".datum is invalid: '" + node.get("datum").asString() + "'", ex);
    }
    double value = node.hasNonNull("value") ? node.get("value").asDouble() : 0.0;
    return new VerticalLimit(value, datum);
  }

  private static ActivitySchedule parseActivity(JsonNode node, String designator) {
    if (node == null || !node.isObject()) {
      throw new IllegalArgumentException(designator + ".activity is required");
    }
    boolean alwaysActive = node.has("alwaysActive") && node.get("alwaysActive").asBoolean();
    String notes = requireText(node, "notes");
    if (alwaysActive) {
      return new ActivitySchedule(true, null, null, Set.of(), notes);
    }
    LocalTime from = LocalTime.parse(requireText(node, "activeFromUtc"));
    LocalTime until = LocalTime.parse(requireText(node, "activeUntilUtc"));
    Set<DayOfWeek> days = EnumSet.noneOf(DayOfWeek.class);
    JsonNode daysNode = node.get("activeDays");
    if (daysNode != null && daysNode.isArray()) {
      for (JsonNode d : daysNode) {
        days.add(DayOfWeek.valueOf(d.asString().trim().toUpperCase(Locale.ROOT)));
      }
    }
    return new ActivitySchedule(false, from, until, days, notes);
  }

  private static PolygonRing parsePolygon(JsonNode node, String designator) {
    if (node == null || !node.isArray() || node.size() < 4) {
      throw new IllegalArgumentException(
          designator + ".polygon must be a closed array of at least 4 [lat, lon] pairs");
    }
    List<PolygonRing.Vertex> vertices = new ArrayList<>(node.size());
    for (JsonNode pt : node) {
      if (!pt.isArray() || pt.size() < 2) {
        throw new IllegalArgumentException(designator + ".polygon vertex must be [lat, lon]");
      }
      vertices.add(new PolygonRing.Vertex(pt.get(0).asDouble(), pt.get(1).asDouble()));
    }
    return new PolygonRing(vertices);
  }

  private static String requireText(JsonNode node, String field) {
    if (node == null || !node.hasNonNull(field) || node.get(field).asString().isBlank()) {
      throw new IllegalArgumentException("Required text field '" + field + "' is missing or blank");
    }
    return node.get(field).asString().trim();
  }
}
