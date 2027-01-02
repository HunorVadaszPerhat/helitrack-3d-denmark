package dk.helitrack.application.offshore;

import dk.helitrack.domain.offshore.AlertingPhase;
import java.time.Instant;
import java.util.UUID;

/**
 * Somebody has heard the alarm of a phase (Sub-Task 3.5.6).
 *
 * @param since start of the phase
 */
public record PhaseAcknowledged(
    UUID flightId, AlertingPhase phase, Instant since, String by, Instant at) {}
