package dk.helitrack.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dk.helitrack.adapter.out.persistence.JdbcOffshoreFlightLog;
import dk.helitrack.adapter.out.persistence.JdbcShiftLog;
import dk.helitrack.application.offshore.OffshoreFlightException;
import dk.helitrack.application.offshore.OffshoreFlightLog;
import dk.helitrack.application.offshore.PhaseAcknowledged;
import dk.helitrack.application.offshore.PhaseStart;
import dk.helitrack.application.offshore.SearchLog;
import dk.helitrack.application.offshore.SeenPosition;
import dk.helitrack.application.offshore.ShiftLog;
import dk.helitrack.application.offshore.ShiftLogService;
import dk.helitrack.application.offshore.ShiftReport.Event;
import dk.helitrack.domain.model.Callsign;
import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.model.Wgs84Position;
import dk.helitrack.domain.offshore.AlertingPhase;
import dk.helitrack.domain.offshore.AlertingRules;
import dk.helitrack.domain.offshore.FlightPlan;
import dk.helitrack.domain.offshore.FlightReport;
import dk.helitrack.domain.offshore.FlightReport.Kind;
import dk.helitrack.domain.offshore.Handover;
import dk.helitrack.domain.offshore.OffshoreFlight;
import dk.helitrack.domain.offshore.Place;
import dk.helitrack.domain.offshore.RouteStop;
import dk.helitrack.domain.offshore.SearchConditions;
import dk.helitrack.domain.offshore.SearchObject;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * The handover report from a real database to the PDF (Sub-Task 3.5.6). The tests are in order,
 * because the log of a database only grows.
 */
@Testcontainers
@SpringBootTest(
    properties = {"spring.config.import=", "helitrack.simulator.feeder.enabled=false"})
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class HandoverReportTest {

  private static final DockerImageName POSTGIS_IMAGE =
      DockerImageName.parse("postgis/postgis:17-3.7").asCompatibleSubstituteFor("postgres");

  /** An hour before midnight, so that some times need a date. */
  private static final Instant OFF = Instant.parse("2026-12-01T23:00:00Z");

  @Container
  static final PostgreSQLContainer POSTGRES =
      new PostgreSQLContainer(POSTGIS_IMAGE)
          .withDatabaseName("helitrack")
          .withUsername("helitrack_owner")
          .withPassword("testcontainers-ephemeral-only");

  @DynamicPropertySource
  static void registerDataSourceProperties(DynamicPropertyRegistry registry) {
    registry.add(
        "spring.datasource.url",
        () -> POSTGRES.getJdbcUrl() + "&currentSchema=helitrack,public");
    registry.add("spring.datasource.username", POSTGRES::getUsername);
    registry.add("spring.datasource.password", POSTGRES::getPassword);
    registry.add("spring.flyway.user", POSTGRES::getUsername);
    registry.add("spring.flyway.password", POSTGRES::getPassword);
    registry.add("spring.flyway.create-schemas", () -> "true");
  }

  /** Otherwise it would find the overdue flight, and record phases of its own. */
  @MockitoBean private OffshoreAlertingTimer timer;

  @Autowired private OffshoreFlightLog flights;
  @Autowired private SearchLog searches;
  @Autowired private ShiftLog shiftLog;
  @Autowired private ShiftLogService service;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private TransactionTemplate transactions;

  @Test
  @Order(1)
  @DisplayName("3.5.6: the report is rebuilt from the log alone, byte for byte")
  void rebuild() throws IOException {
    OffshoreFlight missing = missingFlight();
    OffshoreFlight finished = file("SIMFIN", 200, 4);
    finished = add(finished.depart(OFF, "op-7", OFF));
    finished = add(finished.arrive(OFF.plusSeconds(3_600), "op-7", OFF.plusSeconds(3_601)));
    service.note(missing.id(), "Called Deck-Ærø: no answer. ✈ \n next line", "op-7");
    service.note(null, "Radio 2 is out of order", "op-7");

    assertThat(texts())
        .contains(
            "Plan filed: EKEB → Ærø, departure 23:00Z, endurance unknown, 12 on board",
            "Plan changed: endurance 200 min, was unknown; 14 on board, was 12",
            "Took off from EKEB at 23:00Z, ETA Ærø 2026-12-02 00:04Z",
            "Called, but no answer. First attempt at 23:12Z",
            "ALERT (ALERFA) since 23:18Z: the call expected at 23:15Z is missing."
                + " Last seen at 55.6000° N 6.5000° E at 23:11Z",
            "UNCERTAINTY (INCERFA) since 23:18Z: the call expected at 23:15Z is missing."
                + " Last seen at 55.6000° N 6.5000° E at 23:11Z",
            "ALERT acknowledged",
            "Operations normal at 23:20Z, ETA Ærø 2026-12-02 00:10Z. ALERT is over",
            "DISTRESS (DETRESFA) since 23:45Z: the call expected at 23:35Z is missing."
                + " Noticed 5 min later. Last seen at 55.6000° N 6.5000° E at 23:11Z",
            "Search: life raft, wind from 270° 20 kt, current unknown,"
                + " 55.7000° N 6.0000° E at 23:25Z, error 2.0 NM",
            "Arrived at Ærø at 00:00Z",
            "Note: Called Deck-Ærø: no answer. ✈ next line",
            "Note: Radio 2 is out of order");

    assertThat(texts().stream().map(text -> text.split(" ")[0]).toList())
        .containsSubsequence("UNCERTAINTY", "ALERT", "ALERT", "DISTRESS");

    Handover handover = service.handOver(0, "op-7", "op-8", "Boat is on its way");
    byte[] report = HandoverPdf.write(service.report(1));
    assertThat(text(report))
        .contains("Shift handover 1")
        .contains("TRAINING ONLY")
        .contains("Label RESTRICTED")
        .contains("Some of these flights are SIMULATED")
        .contains("Handed over by: op-7")
        .contains("Taken over by: op-8")
        .contains("Remarks: Boat is on its way")
        .contains("Open flights: 1")
        .contains(
            "[!] MISSING, DISTRESS since 2026-12-01 23:45:00Z: SIMMISS [SIMULATED] ACTIVE,"
                + " 14 on board, EKEB → Ærø")
        .contains("Last seen at 55.6100° N 6.4000° E at 2026-12-01 23:21Z")
        .contains("Note: Called Deck-Ærø: no answer. [U+2708] next line")
        .contains("page 1 of");

    // The shift goes on: the aircraft is found, and the seen position is overwritten.
    Instant found = OFF.plusSeconds(4_000);
    searches.saveSeen(missing.id(), new SeenPosition(Wgs84Position.of(50, 1), found, "458801", null));
    missing = add(missing.arrive(found, "op-8", found));
    service.note(missing.id(), "All well", "op-8");

    // Nothing of the first service is left but the database.
    ShiftLogService restarted =
        new ShiftLogService(
            new JdbcShiftLog(new JdbcTemplate(jdbcTemplate.getDataSource())),
            new JdbcOffshoreFlightLog(jdbcTemplate),
            Clock.systemUTC());
    assertThat(restarted.report(1).handover()).isEqualTo(handover);
    assertThat(HandoverPdf.write(restarted.report(1))).isEqualTo(report);

    assertThat(texts())
        .containsExactly(
            "Arrived at Ærø at 00:06Z. DISTRESS is over", "Note: All well");
    service.handOver(1, "op-8", "op-9", "");
    assertThat(text(HandoverPdf.write(service.report(2))))
        .contains("Remarks: none")
        .contains("Open flights: 0", "Nothing to take over")
        .contains("Log: 2 entries")
        .doesNotContain("Radio 2");
    assertThat(HandoverPdf.write(restarted.report(1))).isEqualTo(report);
  }

  @Test
  @Order(2)
  @DisplayName("Every entry is in exactly one report, also if it is written during the handover")
  void nothingIsLeftOut() {
    int last = service.running().handovers().getFirst().number();
    List<String> written = new ArrayList<>();
    List<CompletableFuture<Void>> writers = new ArrayList<>();
    for (int writer = 0; writer < 4; writer++) {
      List<String> mine = new ArrayList<>();
      for (int i = 0; i < 50; i++) {
        mine.add("entry " + writer + "-" + i);
      }
      written.addAll(mine);
      writers.add(
          CompletableFuture.runAsync(
              () -> mine.forEach(text -> service.note(null, text, "op-7"))));
    }
    List<String> reported = new ArrayList<>();
    int number = last;
    boolean done = false;
    while (!done) {
      done = writers.stream().allMatch(CompletableFuture::isDone);
      service.handOver(number++, "op-7", "op-8", "");
      // Read at once: what comes later must not belong to it.
      service.report(number).report().events().forEach(event -> reported.add(event.text()));
    }
    writers.forEach(CompletableFuture::join);
    assertThat(number).isGreaterThan(last + 1);
    assertThat(reported)
        .containsExactlyInAnyOrderElementsOf(written.stream().map(text -> "Note: " + text).toList());
  }

  @Test
  @Order(3)
  @DisplayName("A handover waits for an entry that is being written")
  void waitsForWriter() throws Exception {
    int last = service.running().handovers().getFirst().number();
    CompletableFuture<Handover> handover = new CompletableFuture<>();
    transactions.executeWithoutResult(
        status -> {
          service.note(null, "slow entry", "op-7");
          handover.completeAsync(() -> service.handOver(last, "op-7", "op-8", ""));
          assertThat(handover.copy().completeOnTimeout(null, 300, TimeUnit.MILLISECONDS).join())
              .isNull();
        });
    int number = handover.get(5, TimeUnit.SECONDS).number();
    assertThat(service.report(number).report().events())
        .extracting(Event::text)
        .containsExactly("Note: slow entry");
  }

  @Test
  @Order(4)
  @DisplayName("Of two operators, only the first one hands over, and a wrong input changes nothing")
  void refused() {
    int last = service.running().handovers().getFirst().number();
    service.handOver(last, "op-7", "op-8", "");
    assertThatThrownBy(() -> service.handOver(last, "op-9", "op-8", ""))
        .isInstanceOf(OffshoreFlightException.class)
        .hasMessageContaining("Somebody else has handed over");
    assertThatThrownBy(() -> service.handOver(last + 1, "op-7", " OP-7 ", ""))
        .hasMessageContaining("Somebody else has to take over");
    assertThatThrownBy(() -> service.handOver(last + 1, "op-7", "op-8", "x".repeat(2_001)))
        .hasMessageContaining("longer than 2000");
    assertThatThrownBy(() -> service.note(null, " \n ", "op-7")).hasMessageContaining("missing");
    assertThatThrownBy(() -> service.note(UUID.randomUUID(), "x", "op-7"))
        .hasMessageContaining("no such flight");
    assertThatThrownBy(() -> service.report(9_999)).hasMessageContaining("no handover 9999");
    assertThat(service.running().handovers().getFirst().number()).isEqualTo(last + 1);
    assertThat(texts()).isEmpty();
  }

  @Test
  @Order(5)
  @DisplayName("A long log has many pages, and no word is lost or outside the paper")
  void longReport() throws IOException {
    int last = service.running().handovers().getFirst().number();
    String word = "q".repeat(300);
    for (int i = 0; i < 120; i++) {
      service.note(null, "number" + i + " " + (i % 10 == 0 ? word : "a few words ".repeat(20)), "op");
    }
    service.handOver(last, "M".repeat(64), "op-8", "remark ".repeat(280));
    byte[] report = HandoverPdf.write(service.report(last + 1));
    try (PDDocument document = Loader.loadPDF(report)) {
      assertThat(document.getNumberOfPages()).isGreaterThan(5);
      PDFTextStripper stripper =
          new PDFTextStripper() {
            @Override
            protected void processTextPosition(TextPosition text) {
              super.processTextPosition(text);
              assertThat(text.getXDirAdj() + text.getWidthDirAdj()).isLessThan(595 - 40);
              assertThat(text.getYDirAdj()).isBetween(40f, 842f - 30);
            }
          };
      String text = stripper.getText(document);
      for (int i = 0; i < 120; i++) {
        assertThat(text).containsOnlyOnce("number" + i + (i % 10 == 0 ? "\n" : " "));
      }
      assertThat(text.chars().filter(c -> c == 'q').count()).isEqualTo(12 * 300);
      assertThat(text.split("words", -1)).hasSize(108 * 20 + 1);
      assertThat(text).contains("page 1 of " + document.getNumberOfPages());
    }
  }

  /** Overdue, heard again, and then missing for good. */
  private OffshoreFlight missingFlight() {
    OffshoreFlight flight = file("SIMMISS", null, 12);
    flight = add(flight.revise(plan("SIMMISS", 200, 14), "op-7", OFF));
    flight = add(flight.depart(OFF, "op-7", OFF));
    searches.saveSeen(
        flight.id(), new SeenPosition(Wgs84Position.of(55.6, 6.5), at(11), "458801", 130.0));
    flight = add(flight.report(new FlightReport(Kind.NO_CONTACT, at(12), null, null), "op-7", at(12)));
    phase(flight, AlertingPhase.ALERT, 18, 15, 18);
    phase(flight, AlertingPhase.UNCERTAINTY, 18, 15, 18);
    flights.recordAcknowledged(
        new PhaseAcknowledged(flight.id(), AlertingPhase.ALERT, at(18), "op-7", at(19)));
    flight =
        add(
            flight.report(
                new FlightReport(Kind.OPERATIONS_NORMAL, at(20), null, at(70)), "op-7", at(20)));
    phase(flight, AlertingPhase.DISTRESS, 45, 35, 50);
    searches.saveSeen(
        flight.id(), new SeenPosition(Wgs84Position.of(55.61, 6.4), at(21), "458801", 130.0));
    searches.append(
        flight.id(),
        new SearchConditions(
            1,
            SearchObject.LIFE_RAFT,
            new SearchConditions.Wind(270, 20),
            null,
            new SearchConditions.Position(Wgs84Position.of(55.7, 6), at(25), 2),
            "op-7",
            at(51)));
    return flight;
  }

  private void phase(OffshoreFlight flight, AlertingPhase phase, int since, int expected, int noticed) {
    flights.recordPhase(
        new PhaseStart(
            flight.id(),
            flight.version(),
            new AlertingRules.Start(phase, AlertingRules.Cause.MISSED_CALL, at(since)),
            at(expected),
            at(noticed)));
  }

  private static Instant at(int minute) {
    return OFF.plusSeconds(minute * 60L);
  }

  private OffshoreFlight file(String callsign, Integer endurance, int people) {
    return add(
        OffshoreFlight.file(plan(callsign, endurance, people), "op-7", OFF.minusSeconds(600)));
  }

  private OffshoreFlight add(OffshoreFlight version) {
    assertThat(flights.append(version)).isTrue();
    return version;
  }

  private List<String> texts() {
    return service.running().report().events().stream().map(Event::text).toList();
  }

  private static String text(byte[] pdf) throws IOException {
    try (PDDocument document = Loader.loadPDF(pdf)) {
      // A long line goes on in the next one.
      return new PDFTextStripper().getText(document).replaceAll("\\s+", " ");
    }
  }

  private static FlightPlan plan(String callsign, Integer endurance, Integer people) {
    return new FlightPlan(
        Callsign.of(callsign),
        DataProvenance.SIMULATED,
        OFF,
        new Place(Place.Kind.AERODROME, "EKEB", Wgs84Position.of(55.5259, 8.5534)),
        List.of(
            new RouteStop(
                new Place(Place.Kind.HELIDECK, "Ærø", Wgs84Position.of(55.7, 4.8)), 64)),
        endurance,
        people,
        130);
  }
}
