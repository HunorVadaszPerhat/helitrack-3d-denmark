package dk.helitrack.adapter.in.web;

import dk.helitrack.application.surveillance.DeadLetterRecord;
import dk.helitrack.application.surveillance.DeadLetterViewer;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Simple operator diagnostics endpoint for inspecting recent poison messages isolated in the
 * dead-letter topic (Sub-Task 2.1.4, HT-EVT-03).
 */
@RestController
@RequestMapping("/api/v1/diagnostics/dead-letters")
public class DeadLetterController {

  private final ObjectProvider<DeadLetterViewer> viewerProvider;

  public DeadLetterController(ObjectProvider<DeadLetterViewer> viewerProvider) {
    this.viewerProvider = viewerProvider;
  }

  @GetMapping
  public DeadLetterListResponse listRecent(
      @RequestParam(name = "limit", defaultValue = "50") int limit) {
    DeadLetterViewer viewer = viewerProvider.getIfAvailable();
    if (viewer == null) {
      return new DeadLetterListResponse(false, 0, List.of());
    }
    List<DeadLetterRecord> records = viewer.recent(limit);
    return new DeadLetterListResponse(true, records.size(), records);
  }

  public record DeadLetterListResponse(
      boolean kafkaEnabled, int count, List<DeadLetterRecord> items) {}
}
