package dk.helitrack.application.surveillance;

import java.util.List;

/**
 * Read-only port for inspecting recent poison messages isolated in the dead-letter topic
 * (Sub-Task 2.1.4, HT-EVT-03).
 */
public interface DeadLetterViewer {

  /**
   * Returns up to {@code limit} most recent dead-letter records ordered newest-first.
   *
   * @param limit maximum number of records to return (clamped to {@code [1, 200]})
   */
  List<DeadLetterRecord> recent(int limit);
}
