package dk.helitrack.application.replay;

import dk.helitrack.domain.replay.RecordedSurveillanceEvent;
import dk.helitrack.domain.replay.ReplayAlertRecord;

/**
 * Port that normalizes a recorded {@code ALERT_EVENT} into a {@link ReplayAlertRecord} representing
 * what the operator originally saw ({@code AS_SEEN}; Sub-Task 3.1.3).
 */
@FunctionalInterface
public interface ReplayAlertExtractor {
  ReplayAlertRecord extract(RecordedSurveillanceEvent alertEvent, String baselineRuleVersion);
}
