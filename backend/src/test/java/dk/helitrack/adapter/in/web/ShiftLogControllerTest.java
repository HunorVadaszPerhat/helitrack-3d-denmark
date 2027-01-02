package dk.helitrack.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dk.helitrack.application.offshore.FakeOffshoreFlightLog;
import dk.helitrack.application.offshore.ShiftLog;
import dk.helitrack.application.offshore.ShiftLog.Logged;
import dk.helitrack.application.offshore.ShiftLog.Records;
import dk.helitrack.application.offshore.ShiftLogService;
import dk.helitrack.domain.offshore.Handover;
import dk.helitrack.domain.offshore.ShiftNote;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class ShiftLogControllerTest {

  private static final Instant NOW = Instant.parse("2027-01-02T10:00:00Z");
  private static final Handover FIRST =
      new Handover(1, NOW.minusSeconds(7_200), NOW.minusSeconds(3_600), "op-6", "op-7", "");

  private final ShiftLog log = mock(ShiftLog.class);
  private final MockMvc mockMvc =
      MockMvcBuilders.standaloneSetup(
              new ShiftLogController(
                  new ShiftLogService(
                      log, new FakeOffshoreFlightLog(), Clock.fixed(NOW, ZoneOffset.UTC))))
          .setControllerAdvice(new ApiProblemExceptionHandler())
          .build();

  @BeforeEach
  void oneHandover() {
    List<Logged<ShiftNote>> notes =
        IntStream.range(0, 201)
            .mapToObj(i -> new ShiftNote(null, "note " + i, "op-7", NOW.minusSeconds(300 - i)))
            .map(note -> new Logged<>(note, note.writtenAt()))
            .toList();
    when(log.newestHandovers(anyInt())).thenReturn(List.of(FIRST));
    when(log.read(any(), any(), any()))
        .thenReturn(new Records(List.of(), List.of(), List.of(), List.of(), notes, Map.of()));
  }

  @Test
  @DisplayName("The log begins with the last handover, newest entry first, and says what is hidden")
  void running() throws Exception {
    mockMvc
        .perform(get("/api/v1/offshore-log"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.since").value("2027-01-02T09:00:00Z"))
        .andExpect(jsonPath("$.entryCount").value(201))
        .andExpect(jsonPath("$.entries.length()").value(200))
        .andExpect(jsonPath("$.entries[0].text").value("Note: note 200"))
        .andExpect(jsonPath("$.handovers[0].takenOverBy").value("op-7"));
  }

  @Test
  void note() throws Exception {
    send("/notes", "{\"text\": \" Radio 2 is out of order\", \"operatorId\": \"op-7\"}", 204, null);
    verify(log).append(new ShiftNote(null, "Radio 2 is out of order", "op-7", NOW));
    send("/notes", "{\"text\": \"x\", \"operatorId\": \"\"}", 400, "HT_INVALID_LOG_ENTRY");
  }

  @Test
  @DisplayName("3.5.6: a handover, one that came too late, and a database that is down")
  void handover() throws Exception {
    String request =
        """
        {"lastHandover": 1, "operatorId": "op-7", "takenOverBy": "op-8", "remarks": "none"}""";
    when(log.handOver(2, "op-7", "op-8", "none"))
        .thenReturn(Optional.of(new Handover(2, FIRST.until(), NOW, "op-7", "op-8", "none")));
    send("/handovers", request, 200, null);
    when(log.handOver(2, "op-7", "op-8", "none")).thenReturn(Optional.empty());
    send("/handovers", request, 409, "HT_HANDOVER_CHANGED");
    when(log.handOver(2, "op-7", "op-8", "none")).thenThrow(new IllegalStateException("down"));
    send("/handovers", request, 503, "HT_FLIGHT_LOG_UNAVAILABLE");
    send("/handovers", request.replace("op-8", "op-7"), 400, "HT_INVALID_LOG_ENTRY");
  }

  @Test
  void report() throws Exception {
    when(log.findHandover(1)).thenReturn(Optional.of(FIRST));
    byte[] pdf =
        mockMvc
            .perform(get("/api/v1/offshore-log/handovers/1/report.pdf"))
            .andExpect(status().isOk())
            .andExpect(header().string("Content-Type", "application/pdf"))
            .andExpect(
                header()
                    .string(
                        "Content-Disposition", "attachment; filename=\"shift-handover-1.pdf\""))
            .andReturn()
            .getResponse()
            .getContentAsByteArray();
    assertThat(pdf).startsWith('%', 'P', 'D', 'F');
    verify(log).read(eq(FIRST.from()), eq(FIRST.until()), eq(1));
    mockMvc
        .perform(get("/api/v1/offshore-log/handovers/2/report.pdf"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.errorCode").value("HT_HANDOVER_NOT_FOUND"));
  }

  private void send(String path, String body, int status, String errorCode) throws Exception {
    var result =
        mockMvc
            .perform(
                post("/api/v1/offshore-log" + path)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body))
            .andExpect(status().is(status));
    if (errorCode != null) {
      result.andExpect(jsonPath("$.errorCode").value(errorCode));
    }
  }
}
