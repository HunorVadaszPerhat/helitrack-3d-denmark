package dk.helitrack.application.offshore;

import dk.helitrack.domain.model.Wgs84Position;
import java.time.Instant;

/**
 * The newest position of an active flight in the air picture (Sub-Task 3.5.4).
 *
 * @param groundSpeedKnots null if unknown
 */
public record SeenPosition(
    Wgs84Position position, Instant at, String icao24, Double groundSpeedKnots) {}
