package dk.helitrack.adapter.in.web;

import dk.helitrack.application.audit.AuditCheck;
import dk.helitrack.application.audit.AuditTrail;
import dk.helitrack.domain.audit.AuditCheckpoint;
import dk.helitrack.domain.audit.AuditRecord;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The audit trail for the auditor (Sub-Task 3.6.4; {@code HT-SEC-02}, {@code HT-SEC-03}). */
@RestController
@RequestMapping("/api/v1/audit")
public class AuditController {

  static final int PAGE = 100;

  private final AuditTrail trail;

  public AuditController(AuditTrail trail) {
    this.trail = Objects.requireNonNull(trail, "trail must not be null");
  }

  public record AuditRecordView(
      long sequence,
      Instant at,
      String userName,
      String role,
      String action,
      String target,
      String detail,
      String hash) {

    static AuditRecordView of(AuditRecord record) {
      return new AuditRecordView(
          record.sequence(),
          record.entry().at(),
          record.entry().actor().userName(),
          record.entry().actor().role(),
          record.entry().action(),
          record.entry().target(),
          record.entry().detail(),
          record.hash());
    }
  }

  /**
   * @param records newest first
   * @param older whether there are more
   */
  public record AuditRecordsView(List<AuditRecordView> records, boolean older) {}

  public record AuditCheckpointView(long sequence, String hash, Instant at) {

    static AuditCheckpointView of(AuditCheckpoint checkpoint) {
      return new AuditCheckpointView(
          checkpoint.position().sequence(), checkpoint.position().hash(), checkpoint.at());
    }
  }

  /**
   * @param waiting records that are not in the database yet
   * @param newestCheckpoint null if there is none
   */
  public record AuditCheckView(
      Instant checkedAt,
      boolean intact,
      List<String> problems,
      long records,
      int waiting,
      AuditCheckpointView newestCheckpoint) {

    static AuditCheckView of(AuditCheck check) {
      return new AuditCheckView(
          check.at(),
          check.intact(),
          check.problems(),
          check.records(),
          check.waiting(),
          check.newestCheckpoint() == null
              ? null
              : AuditCheckpointView.of(check.newestCheckpoint()));
    }
  }

  /**
   * @param before only records with a lower number
   * @param userName only what this user did
   * @param role only with exactly this role in the record. An emergency access has one of its own
   */
  @GetMapping
  public AuditRecordsView records(
      @RequestParam(required = false) Long before,
      @RequestParam(required = false) String userName,
      @RequestParam(required = false) String role) {
    List<AuditRecord> found =
        trail.before(
            before == null ? Long.MAX_VALUE : before,
            userName == null || userName.isBlank() ? null : userName.strip(),
            role == null || role.isBlank() ? null : role,
            PAGE + 1);
    return new AuditRecordsView(
        found.stream().limit(PAGE).map(AuditRecordView::of).toList(), found.size() > PAGE);
  }

  /** Looks at every record, now. */
  @GetMapping("/check")
  public AuditCheckView check() {
    return AuditCheckView.of(trail.check());
  }
}
