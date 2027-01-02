package dk.helitrack.adapter.in.security;

import dk.helitrack.application.emergency.EmergencyAccessException;
import dk.helitrack.application.emergency.EmergencyAccessService;
import dk.helitrack.application.traffic.ApiErrorCode;
import dk.helitrack.domain.emergency.EmergencyAccess;
import dk.helitrack.domain.emergency.EmergencyAccess.Review;
import java.security.Principal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Emergency access: start and end it, see who has it, and review it (Sub-Task 3.6.5). */
@RestController
@RequestMapping("/api/v1/emergency-access")
public class EmergencyAccessController {

  private final EmergencyAccessService service;
  private final Clock clock;

  public EmergencyAccessController(EmergencyAccessService service, Clock clock) {
    this.service = Objects.requireNonNull(service, "service must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  public record EmergencyAccessRequest(String reason, int minutes) {}

  public record EmergencyReviewRequest(Boolean justified, String comment) {}

  /** Without the reason: that can say more than every colleague should know. */
  public record EmergencyNotice(
      long number, String userName, String role, String workingAs, Instant endsAt) {

    static EmergencyNotice of(EmergencyAccess access) {
      return new EmergencyNotice(
          access.number(),
          access.userName(),
          access.role(),
          access.workingAs(),
          access.endsAt());
    }
  }

  public record EmergencyReviewView(
      Instant at, String by, boolean justified, String comment) {

    static EmergencyReviewView of(Review review) {
      return review == null
          ? null
          : new EmergencyReviewView(
              review.at(), review.by(), review.justified(), review.comment());
    }
  }

  /**
   * @param over when it was or will be over
   * @param active whether it still goes on
   * @param recordedRole what the audit trail has as the role for everything that was done with it
   * @param review null if nobody has reviewed it
   */
  public record EmergencyAccessView(
      long number,
      String userName,
      String role,
      String workingAs,
      String reason,
      Instant startedAt,
      Instant over,
      boolean active,
      String recordedRole,
      EmergencyReviewView review) {

    static EmergencyAccessView of(EmergencyAccess access, Instant now) {
      return new EmergencyAccessView(
          access.number(),
          access.userName(),
          access.role(),
          access.workingAs(),
          access.reason(),
          access.startedAt(),
          access.over(),
          access.isActive(now),
          EmergencyUser.recordedRole(access),
          EmergencyReviewView.of(access.review()));
    }
  }

  /** Who has it right now. */
  @GetMapping
  public List<EmergencyNotice> active() {
    return service.active().stream().map(EmergencyNotice::of).toList();
  }

  @PostMapping
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void start(@RequestBody EmergencyAccessRequest request, Authentication user) {
    // The access rules let only those in who have a next role.
    Role role = Role.of(user).orElseThrow();
    service.start(
        user.getName(),
        role.name(),
        role.inEmergency().orElseThrow().name(),
        request.reason(),
        request.minutes());
  }

  @PostMapping("/end")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void end(Principal user) {
    service.end(user.getName());
  }

  /** What the auditor has to review, oldest first, and then the last reviewed ones. */
  @GetMapping("/queue")
  public List<EmergencyAccessView> queue() {
    Instant now = clock.instant();
    return service.queue().stream().map(access -> EmergencyAccessView.of(access, now)).toList();
  }

  @PostMapping("/{number}/review")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void review(
      @PathVariable long number, @RequestBody EmergencyReviewRequest request, Principal auditor) {
    if (request.justified() == null) {
      throw new EmergencyAccessException(
          ApiErrorCode.HT_INVALID_EMERGENCY_ACCESS, "Say if it was justified", null);
    }
    service.review(number, auditor.getName(), request.justified(), request.comment());
  }
}
