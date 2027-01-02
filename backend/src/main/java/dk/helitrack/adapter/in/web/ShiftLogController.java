package dk.helitrack.adapter.in.web;

import dk.helitrack.application.offshore.ShiftLogService;
import dk.helitrack.application.offshore.ShiftLogService.RunningShift;
import dk.helitrack.application.offshore.ShiftReport.Event;
import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.offshore.Handover;
import java.security.Principal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The log of the operations room, and the handover to the next shift (Sub-Task 3.5.6). */
@RestController
@RequestMapping("/api/v1/offshore-log")
public class ShiftLogController {

  /** The page shows the newest ones. The report has all of them. */
  static final int SHOWN_ENTRIES = 200;

  private final ShiftLogService service;

  public ShiftLogController(ShiftLogService service) {
    this.service = Objects.requireNonNull(service, "service must not be null");
  }

  public record LogEntryView(
      Instant at, String callsign, DataProvenance provenance, String text, String by) {

    static LogEntryView of(Event event) {
      return new LogEntryView(
          event.at(), event.callsign(), event.provenance(), event.text(), event.by());
    }
  }

  public record HandoverView(
      int number, Instant from, Instant at, String handedOverBy, String takenOverBy, String remarks) {

    static HandoverView of(Handover handover) {
      return new HandoverView(
          handover.number(),
          handover.from(),
          handover.until(),
          handover.handedOverBy(),
          handover.takenOverBy(),
          handover.remarks());
    }
  }

  /**
   * @param entries newest first
   * @param entryCount more than the entries if there are too many to show
   * @param handovers newest first
   */
  public record ShiftLogView(
      Instant since, List<LogEntryView> entries, int entryCount, List<HandoverView> handovers) {

    static ShiftLogView of(RunningShift shift) {
      List<Event> events = shift.report().events();
      return new ShiftLogView(
          shift.since(),
          events.reversed().stream().limit(SHOWN_ENTRIES).map(LogEntryView::of).toList(),
          events.size(),
          shift.handovers().stream().map(HandoverView::of).toList());
    }
  }

  public record ShiftNoteRequest(UUID flightId, String text) {}

  /**
   * @param lastHandover its number on the operator's screen, 0 if there is none
   */
  public record HandoverRequest(
      int lastHandover, String takenOverBy, String remarks) {}

  @GetMapping
  public ShiftLogView running() {
    return ShiftLogView.of(service.running());
  }

  @PostMapping("/notes")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void note(@RequestBody ShiftNoteRequest request, Principal operator) {
    service.note(request.flightId(), request.text(), operator.getName());
  }

  @PostMapping("/handovers")
  public HandoverView handOver(@RequestBody HandoverRequest request, Principal operator) {
    return HandoverView.of(
        service.handOver(
            request.lastHandover(),
            operator.getName(),
            request.takenOverBy(),
            request.remarks()));
  }

  /** Made from the log each time. There is no stored file. */
  @GetMapping("/handovers/{number}/report.pdf")
  public ResponseEntity<byte[]> report(@PathVariable int number) {
    return ResponseEntity.ok()
        .contentType(MediaType.APPLICATION_PDF)
        .header(
            HttpHeaders.CONTENT_DISPOSITION,
            ContentDisposition.attachment()
                .filename("shift-handover-" + number + ".pdf")
                .build()
                .toString())
        .body(HandoverPdf.write(service.report(number)));
  }
}
