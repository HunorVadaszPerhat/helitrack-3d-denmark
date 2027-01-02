package dk.helitrack.application.offshore;

import dk.helitrack.domain.offshore.AlertingRules.Start;
import java.time.Instant;
import java.util.UUID;

/**
 * An alerting phase that has started, for the permanent record (Sub-Task 3.5.3).
 *
 * @param version of the flight when this was noticed
 * @param expectedAt when the missing call was due
 * @param noticedAt later than the start if the service was down at that time
 */
public record PhaseStart(
    UUID flightId, int version, Start start, Instant expectedAt, Instant noticedAt) {}
