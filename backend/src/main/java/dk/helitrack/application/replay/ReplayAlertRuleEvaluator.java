package dk.helitrack.application.replay;

import dk.helitrack.domain.replay.RecordedSurveillanceEvent;
import dk.helitrack.domain.replay.ReplayAlertRecord;
import java.util.List;

/**
 * Port that runs today's alert rules (or a candidate threshold / airspace version) over historical
 * non-alert surveillance events to produce {@code AS_RECOMPUTED} alerts (Sub-Task 3.1.3).
 */
@FunctionalInterface
public interface ReplayAlertRuleEvaluator {
  List<ReplayAlertRecord> evaluate(
      List<RecordedSurveillanceEvent> surveillanceEvents, String ruleVersion);
}
