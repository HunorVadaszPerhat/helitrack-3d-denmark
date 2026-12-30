package dk.helitrack.adapter.in.simulator;

import dk.helitrack.domain.model.AttitudeProvenance;
import dk.helitrack.domain.model.AttitudeSample;
import dk.helitrack.domain.model.DomainValidationException;
import dk.helitrack.domain.model.Icao24;
import dk.helitrack.domain.model.RejectionCause;
import dk.helitrack.domain.model.SurveillanceSource;
import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Validates helicopter attitude JSON payloads directly against {@code
 * schemas/attitude-sample.schema.json} and converts valid payloads to/from {@link AttitudeSample}
 * (Sub-Task 1.4.5, HT-SIM-02).
 *
 * <p>Reads the required fields, allowed properties, enums, regex patterns, and numeric bounds
 * directly from the JSON Schema document on the classpath so the schema file is the single source
 * of truth. Any payload missing {@code provenance} (or supplying a null/unknown provenance) is
 * refused.
 */
public final class AttitudeSampleSchemaValidator {

  public static final String SCHEMA_RESOURCE = "schemas/attitude-sample.schema.json";

  private static final JsonMapper JSON_MAPPER = JsonMapper.builder().build();

  private final JsonNode schemaRoot;
  private final List<String> requiredFields;
  private final JsonNode propertiesNode;
  private final boolean allowAdditionalProperties;

  public AttitudeSampleSchemaValidator() {
    this(loadDefaultSchema());
  }

  AttitudeSampleSchemaValidator(JsonNode schemaRoot) {
    this.schemaRoot = Objects.requireNonNull(schemaRoot, "schemaRoot must not be null");
    this.propertiesNode = schemaRoot.path("properties");
    this.allowAdditionalProperties = schemaRoot.path("additionalProperties").asBoolean(true);

    List<String> required = new ArrayList<>();
    for (JsonNode req : schemaRoot.path("required")) {
      required.add(req.asString());
    }
    this.requiredFields = List.copyOf(required);
  }

  /** Returns the raw JSON Schema root loaded from {@value #SCHEMA_RESOURCE}. */
  public JsonNode schema() {
    return schemaRoot;
  }

  /** Serializes a validated {@link AttitudeSample} to JSON conforming to the schema. */
  public String toJson(AttitudeSample sample) {
    Objects.requireNonNull(sample, "sample must not be null");
    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("icao24", sample.icao24().hex());
    payload.put("timeOfApplicability", sample.timeOfApplicability().toString());
    payload.put("timeOfReceipt", sample.timeOfReceipt().toString());
    payload.put("sourceId", sample.source().sourceId());
    payload.put("provenance", sample.provenance().name());
    payload.put("pitchDegrees", sample.pitchDegrees());
    payload.put("rollDegrees", sample.rollDegrees());
    payload.put("yawDegrees", sample.yawDegrees());
    payload.put("mainRotorSpeedPercent", sample.mainRotorSpeedPercent());
    payload.put("tailRotorSpeedPercent", sample.tailRotorSpeedPercent());
    return JSON_MAPPER.writeValueAsString(payload);
  }

  /**
   * Validates {@code json} against {@code attitude-sample.schema.json} and returns a list of
   * human-readable schema violations (empty when valid).
   */
  public List<String> validateJson(String json) {
    if (json == null || json.isBlank()) {
      return List.of("Payload must be a non-empty JSON object");
    }
    JsonNode root;
    try {
      root = JSON_MAPPER.readTree(json);
    } catch (Exception ex) {
      return List.of("Malformed JSON: " + ex.getMessage());
    }
    return validateNode(root);
  }

  /** Validates {@code root} against the loaded JSON Schema. */
  public List<String> validateNode(JsonNode root) {
    if (root == null || !root.isObject()) {
      return List.of("Root value must be a JSON object");
    }

    List<String> errors = new ArrayList<>();

    // 1. Check all required fields from schema (including mandatory 'provenance').
    for (String field : requiredFields) {
      if (!root.has(field) || root.get(field).isNull()) {
        errors.add("Missing required property '" + field + "'");
      }
    }

    // 2. Check additionalProperties if forbidden.
    if (!allowAdditionalProperties) {
      Set<String> allowed = new HashSet<>();
      propertiesNode.propertyNames().forEach(allowed::add);
      for (String name : root.propertyNames()) {
        if (!allowed.contains(name)) {
          errors.add("Unexpected additional property '" + name + "'");
        }
      }
    }

    // 3. Validate each present property against its schema rules.
    for (String name : root.propertyNames()) {
      JsonNode propSchema = propertiesNode.get(name);
      if (propSchema == null) {
        continue;
      }
      JsonNode value = root.get(name);
      if (value == null || value.isNull()) {
        continue; // Already reported if required.
      }
      validateProperty(name, value, propSchema, errors);
    }

    return List.copyOf(errors);
  }

  /**
   * Validates {@code json} against the schema and parses it into a domain {@link AttitudeSample}.
   *
   * @throws DomainValidationException with {@link RejectionCause#MISSING_PROVENANCE} if {@code
   *     provenance} is missing/invalid, or {@link RejectionCause#INVALID_ATTITUDE} for other schema
   *     violations.
   */
  public AttitudeSample validateAndParse(String json) {
    List<String> violations = validateJson(json);
    if (!violations.isEmpty()) {
      boolean provenanceIssue =
          violations.stream().anyMatch(msg -> msg.contains("'provenance'"));
      RejectionCause cause =
          provenanceIssue ? RejectionCause.MISSING_PROVENANCE : RejectionCause.INVALID_ATTITUDE;
      throw new DomainValidationException(
          cause, "Attitude sample failed schema validation: " + String.join("; ", violations));
    }

    JsonNode root = JSON_MAPPER.readTree(json);
    AttitudeProvenance provenance = AttitudeProvenance.valueOf(root.get("provenance").asString());
    String sourceId = root.get("sourceId").asString();
    SurveillanceSource source =
        provenance == AttitudeProvenance.SIMULATED
            ? SurveillanceSource.simulated(sourceId)
            : SurveillanceSource.live(sourceId);

    return new AttitudeSample(
        Icao24.of(root.get("icao24").asString()),
        Instant.parse(root.get("timeOfApplicability").asString()),
        Instant.parse(root.get("timeOfReceipt").asString()),
        source,
        provenance,
        root.get("pitchDegrees").asDouble(),
        root.get("rollDegrees").asDouble(),
        root.get("yawDegrees").asDouble(),
        root.get("mainRotorSpeedPercent").asDouble(),
        root.get("tailRotorSpeedPercent").asDouble());
  }

  private static void validateProperty(
      String name, JsonNode value, JsonNode propSchema, List<String> errors) {
    String expectedType = propSchema.path("type").asString("");
    if ("string".equals(expectedType)) {
      if (!value.isString()) {
        errors.add("Property '" + name + "' must be a string");
        return;
      }
      String text = value.asString();
      if (propSchema.has("minLength") && text.length() < propSchema.get("minLength").asInt()) {
        errors.add("Property '" + name + "' is shorter than minLength");
      }
      if (propSchema.has("pattern")) {
        String regex = propSchema.get("pattern").asString();
        if (!Pattern.matches(regex, text)) {
          errors.add("Property '" + name + "' does not match pattern " + regex);
        }
      }
      if (propSchema.has("enum")) {
        List<String> allowedValues = new ArrayList<>();
        for (JsonNode enumNode : propSchema.get("enum")) {
          allowedValues.add(enumNode.asString());
        }
        if (!allowedValues.contains(text)) {
          errors.add(
              "Property '" + name + "' value '" + text + "' not in allowed enum " + allowedValues);
        }
      }
      if ("date-time".equals(propSchema.path("format").asString(""))) {
        try {
          Instant.parse(text);
        } catch (DateTimeParseException ex) {
          errors.add("Property '" + name + "' must be a valid ISO-8601 UTC date-time");
        }
      }
    } else if ("number".equals(expectedType)) {
      if (!value.isNumber()) {
        errors.add("Property '" + name + "' must be a number");
        return;
      }
      double num = value.asDouble();
      if (!Double.isFinite(num)) {
        errors.add("Property '" + name + "' must be finite");
        return;
      }
      if (propSchema.has("minimum") && num < propSchema.get("minimum").asDouble()) {
        errors.add("Property '" + name + "' (" + num + ") < minimum " + propSchema.get("minimum"));
      }
      if (propSchema.has("maximum") && num > propSchema.get("maximum").asDouble()) {
        errors.add("Property '" + name + "' (" + num + ") > maximum " + propSchema.get("maximum"));
      }
      if (propSchema.has("exclusiveMaximum")
          && num >= propSchema.get("exclusiveMaximum").asDouble()) {
        errors.add(
            "Property '"
                + name
                + "' ("
                + num
                + ") >= exclusiveMaximum "
                + propSchema.get("exclusiveMaximum"));
      }
    }
  }

  private static JsonNode loadDefaultSchema() {
    try (InputStream in =
        AttitudeSampleSchemaValidator.class.getClassLoader().getResourceAsStream(SCHEMA_RESOURCE)) {
      if (in == null) {
        throw new IllegalStateException("Missing classpath schema resource: " + SCHEMA_RESOURCE);
      }
      return JSON_MAPPER.readTree(in);
    } catch (IOException ex) {
      throw new IllegalStateException("Failed to load schema resource: " + SCHEMA_RESOURCE, ex);
    }
  }
}
