package dk.helitrack.adapter.in.web;

import dk.helitrack.application.alert.AlertLifecycleService;
import dk.helitrack.domain.alert.OperationalAlert;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoint for operational alert life-cycle management (Sub-Task 2.7.5; {@code HT-PRD-03}).
 */
@RestController
@RequestMapping("/api/v1/alerts")
public class AlertController {

  private final AlertLifecycleService alertService;
  private final Clock clock;

  public AlertController(AlertLifecycleService alertService, Clock clock) {
    this.alertService = alertService;
    this.clock = clock;
  }

  /** Lists alerts (defaults to all alerts for auditability; pass {@code openOnly=true} for active queue). */
  @GetMapping
  public ResponseEntity<List<OperationalAlert>> listAlerts(
      @RequestParam(defaultValue = "false") boolean openOnly) {
    alertService.checkEscalations(clock.instant());
    return ResponseEntity.ok(openOnly ? alertService.listOpen() : alertService.listAll());
  }

  /** Acknowledges an open alert and records {@code acknowledgedAt} ({@code HT-PRD-03}). */
  @PostMapping("/{id}/acknowledge")
  public ResponseEntity<OperationalAlert> acknowledge(
      @PathVariable String id, @RequestBody AcknowledgeRequest request) {
    if (request == null || request.operatorId() == null || request.operatorId().isBlank()) {
      return ResponseEntity.badRequest().build();
    }
    try {
      return alertService
          .acknowledge(id, request.operatorId(), clock.instant())
          .map(ResponseEntity::ok)
          .orElseGet(() -> ResponseEntity.notFound().build());
    } catch (IllegalStateException | IllegalArgumentException ex) {
      return ResponseEntity.badRequest().build();
    }
  }

  /** Clears an alert and records {@code clearedAt} ({@code HT-PRD-03}). */
  @PostMapping("/{id}/clear")
  public ResponseEntity<OperationalAlert> clear(@PathVariable String id) {
    Instant now = clock.instant();
    return alertService
        .clear(id, now)
        .map(ResponseEntity::ok)
        .orElseGet(() -> ResponseEntity.notFound().build());
  }

  /** Suppresses an alert with an explicit operational reason. */
  @PostMapping("/{id}/suppress")
  public ResponseEntity<OperationalAlert> suppress(
      @PathVariable String id, @RequestBody SuppressRequest request) {
    if (request == null || request.reason() == null || request.reason().isBlank()) {
      return ResponseEntity.badRequest().build();
    }
    try {
      return alertService
          .suppress(id, request.reason(), clock.instant())
          .map(ResponseEntity::ok)
          .orElseGet(() -> ResponseEntity.notFound().build());
    } catch (IllegalStateException | IllegalArgumentException ex) {
      return ResponseEntity.badRequest().build();
    }
  }

  public record AcknowledgeRequest(String operatorId) {}

  public record SuppressRequest(String reason) {}
}
