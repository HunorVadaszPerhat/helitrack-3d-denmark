package dk.helitrack.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import dk.helitrack.application.offshore.OffshoreAlertingService.FlightInPhase;
import dk.helitrack.application.offshore.OffshoreFlightException;
import dk.helitrack.application.offshore.OffshoreSearchService;
import dk.helitrack.application.offshore.OffshoreSearchService.PlannedPattern;
import dk.helitrack.application.offshore.OffshoreSearchService.SearchArea;
import dk.helitrack.application.traffic.ApiErrorCode;
import dk.helitrack.domain.model.Callsign;
import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.model.Wgs84Position;
import dk.helitrack.domain.offshore.FlightPlan;
import dk.helitrack.domain.offshore.OffshoreFlight;
import dk.helitrack.domain.offshore.Place;
import dk.helitrack.domain.offshore.RouteStop;
import dk.helitrack.domain.offshore.SearchObject;
import dk.helitrack.domain.offshore.SearchPattern;
import dk.helitrack.domain.offshore.SearchPattern.Kind;
import dk.helitrack.domain.offshore.SearchRules.Circle;
import dk.helitrack.domain.release.ReleaseLabel;
import java.io.StringReader;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

class SearchPatternControllerTest {

  private static final Instant NOW = Instant.parse("2027-01-02T10:20:00.123Z");
  private static final UUID ID = UUID.fromString("7d9c6a52-0000-4000-8000-000000000001");

  private final OffshoreSearchService service = mock(OffshoreSearchService.class);
  private final MockMvc mockMvc =
      MockMvcBuilders.standaloneSetup(
              new SearchPatternController(service, Clock.fixed(NOW, ZoneOffset.UTC)))
          .setControllerAdvice(new ApiProblemExceptionHandler())
          .build();

  @Test
  void pattern() throws Exception {
    plan(Kind.EXPANDING_SQUARE, 1.71);
    mockMvc
        .perform(get(url("EXPANDING_SQUARE")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.kind").value("EXPANDING_SQUARE"))
        .andExpect(jsonPath("$.at").value("2027-01-02T10:30:00.123Z"))
        .andExpect(jsonPath("$.radiusNm").value(1.8))
        .andExpect(jsonPath("$.reachNm").value(2.5))
        .andExpect(jsonPath("$.coversArea").value(true))
        .andExpect(jsonPath("$.start.latitude").value(56))
        .andExpect(jsonPath("$.legs.length()").value(9))
        .andExpect(jsonPath("$.legs[2].number").value(3))
        .andExpect(jsonPath("$.legs[2].courseDegrees").value(180))
        .andExpect(jsonPath("$.legs[2].turnDegrees").value(90))
        .andExpect(jsonPath("$.legs[2].lengthNm").value(2))
        .andExpect(jsonPath("$.lengthNm").value(25))
        .andExpect(jsonPath("$.flightMinutes").value(17))
        .andExpect(jsonPath("$.onSceneMinutes").value(20))
        .andExpect(jsonPath("$.fileName").value("SIMSHU1-expanding-square-SIMULATED.gpx"));
  }

  @Test
  @DisplayName("A sector search that does not reach the edge of the circle says so")
  void notCovered() throws Exception {
    plan(Kind.SECTOR, 1.71);
    mockMvc
        .perform(get(url("SECTOR")))
        .andExpect(jsonPath("$.reachNm").value(1))
        .andExpect(jsonPath("$.coversArea").value(false));
  }

  @ParameterizedTest
  @EnumSource(Kind.class)
  @DisplayName("3.5.5: the GPX file is a route with the same points as the table, in any language")
  void gpx(Kind kind) throws Exception {
    Locale before = Locale.getDefault();
    String json;
    try {
      Locale.setDefault(Locale.forLanguageTag("da-DK")); // decimal comma
      plan(kind, 1.71);
      json =
          mockMvc.perform(get(url(kind.name()))).andReturn().getResponse().getContentAsString();
    } finally {
      Locale.setDefault(before);
    }
    Document gpx = parse(JsonPath.read(json, "$.gpx"));
    Element root = gpx.getDocumentElement();
    assertThat(root.getNamespaceURI()).isEqualTo("http://www.topografix.com/GPX/1/1");
    assertThat(root.getAttribute("version")).isEqualTo("1.1");
    assertThat(root.getAttribute("creator")).isNotBlank();
    assertThat(children(root)).containsExactly("metadata", "rte");
    assertThat(children((Element) root.getFirstChild())).containsExactly("name", "desc", "time");
    assertThat(root.getTextContent()).contains("SIMSHU1", "[SIMULATED]", "TRAINING ONLY");

    NodeList points = root.getElementsByTagName("rtept");
    List<Double> written = new ArrayList<>();
    for (int i = 0; i < points.getLength(); i++) {
      Element point = (Element) points.item(i);
      assertThat(children(point)).containsExactly("name", "desc");
      written.add(Double.valueOf(point.getAttribute("lat")));
      written.add(Double.valueOf(point.getAttribute("lon")));
    }
    List<Double> shown = new ArrayList<>();
    shown.add(number(json, "$.start.latitude"));
    shown.add(number(json, "$.start.longitude"));
    for (int i = 0; i < JsonPath.<Integer>read(json, "$.legs.length()"); i++) {
      shown.add(number(json, "$.legs[" + i + "].end.latitude"));
      shown.add(number(json, "$.legs[" + i + "].end.longitude"));
    }
    assertThat(written).isEqualTo(shown);
  }

  @Test
  void refused() throws Exception {
    when(service.pattern(eq(ReleaseLabel.OPEN), eq(ID), any(), any(), anyDouble(), anyDouble()))
        .thenThrow(
            new OffshoreFlightException(
                ApiErrorCode.HT_FLIGHT_STEP_REFUSED, "There is no search area", null));
    mockMvc
        .perform(get(url("SECTOR")))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.detail").value(containsString("no search area")));
    mockMvc.perform(get(url("SPIRAL"))).andExpect(status().isBadRequest());
    mockMvc
        .perform(get("/api/v1/offshore-flights/" + ID + "/search-pattern"))
        .andExpect(status().isBadRequest());
  }

  private void plan(Kind kind, double radius) {
    Circle circle = new Circle(NOW.plusSeconds(600), Wgs84Position.of(56, 7), radius, 0.3);
    SearchArea area =
        new SearchArea(
            new FlightInPhase("a", false, flight(), null, null),
            ReleaseLabel.OPEN,
            null,
            null,
            SearchObject.LIFE_RAFT,
            null,
            null,
            null,
            List.of(circle),
            List.of());
    SearchPattern pattern = SearchPattern.of(kind, circle, 0, 1);
    when(service.pattern(ReleaseLabel.OPEN, ID, kind, Duration.ofMinutes(10), 1, 90))
        .thenReturn(
            new PlannedPattern(
                area,
                circle,
                pattern,
                90,
                Duration.ofSeconds(1_000),
                Duration.ofSeconds(1_176),
                0.277));
  }

  private static String url(String kind) {
    return "/api/v1/offshore-flights/"
        + ID
        + "/search-pattern?minutesAhead=10&trackSpacingNm=1&knots=90&kind="
        + kind;
  }

  private static double number(String json, String path) {
    return JsonPath.<Number>read(json, path).doubleValue();
  }

  private static Document parse(String xml) throws Exception {
    DocumentBuilderFactory factory = DocumentBuilderFactory.newDefaultNSInstance();
    return factory.newDocumentBuilder().parse(new InputSource(new StringReader(xml)));
  }

  private static List<String> children(Element element) {
    List<String> names = new ArrayList<>();
    for (Node each = element.getFirstChild(); each != null; each = each.getNextSibling()) {
      names.add(each.getLocalName());
    }
    return names;
  }

  private static OffshoreFlight flight() {
    return OffshoreFlight.file(
        new FlightPlan(
            Callsign.of("SIMSHU1"),
            DataProvenance.SIMULATED,
            NOW,
            new Place(Place.Kind.HELIDECK, "Deck-A", Wgs84Position.of(56, 6)),
            List.of(
                new RouteStop(
                    new Place(Place.Kind.AERODROME, "EKEB", Wgs84Position.of(55.5259, 8.5534)),
                    45)),
            200,
            12,
            130),
        "op-7",
        NOW);
  }
}
