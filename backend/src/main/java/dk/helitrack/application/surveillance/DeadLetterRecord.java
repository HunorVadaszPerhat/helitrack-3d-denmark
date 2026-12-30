package dk.helitrack.application.surveillance;

import java.time.Instant;

/**
 * Operator-facing summary of one isolated poison message read from the dead-letter topic
 * (Sub-Task 2.1.4, HT-EVT-03).
 */
public record DeadLetterRecord(
    int dltPartition,
    long dltOffset,
    String key,
    String reason,
    String exceptionClass,
    String originalTopic,
    Integer originalPartition,
    Long originalOffset,
    Integer attempts,
    Instant failedAt,
    int payloadSizeBytes,
    String payloadHexPreview) {}
