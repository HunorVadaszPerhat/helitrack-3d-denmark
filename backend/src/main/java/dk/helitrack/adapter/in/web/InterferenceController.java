package dk.helitrack.adapter.in.web;

import dk.helitrack.adapter.in.security.Clearance;
import dk.helitrack.application.interference.InterferenceService;
import dk.helitrack.domain.interference.InterferenceArea;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Areas of suspected satellite navigation interference (Sub-Task 3.3.4). */
@RestController
@RequestMapping("/api/v1/interference")
public class InterferenceController {

  private final InterferenceService interferenceService;

  public InterferenceController(InterferenceService interferenceService) {
    this.interferenceService =
        Objects.requireNonNull(interferenceService, "interferenceService must not be null");
  }

  /** {@code evaluatedAt} is null until the monitor has run once. */
  public record InterferenceResponse(Instant evaluatedAt, List<InterferenceAreaView> areas) {}

  public record InterferenceAreaView(
      String provenance,
      String suspicion,
      double south,
      double west,
      double north,
      double east,
      int integrityDrops,
      int positionJumps,
      Instant since,
      Instant lastSignAt) {

    static InterferenceAreaView from(InterferenceArea area) {
      return new InterferenceAreaView(
          area.provenance().name(),
          area.suspicion().name(),
          area.cell().south(),
          area.cell().west(),
          area.cell().north(),
          area.cell().east(),
          area.integrityDrops(),
          area.positionJumps(),
          area.since(),
          area.lastSignAt());
    }
  }

  @GetMapping
  public InterferenceResponse interference(Authentication user) {
    InterferenceService.Status status = interferenceService.status(Clearance.of(user));
    return new InterferenceResponse(
        status.evaluatedAt(), status.areas().stream().map(InterferenceAreaView::from).toList());
  }
}
