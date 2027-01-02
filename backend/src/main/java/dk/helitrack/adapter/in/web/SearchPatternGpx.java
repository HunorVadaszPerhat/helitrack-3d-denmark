package dk.helitrack.adapter.in.web;

import dk.helitrack.application.offshore.OffshoreSearchService.PlannedPattern;
import dk.helitrack.domain.model.Wgs84Position;
import dk.helitrack.domain.offshore.FlightPlan;
import dk.helitrack.domain.offshore.SearchPattern;
import dk.helitrack.domain.offshore.SearchPattern.Leg;
import java.io.StringWriter;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import javax.xml.stream.XMLOutputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;

/**
 * A search pattern as a route in GPX 1.1, the format that navigation units and planning programs
 * read. The order of the elements is fixed by http://www.topografix.com/GPX/1/1/gpx.xsd.
 */
final class SearchPatternGpx {

  private static final XMLOutputFactory XML = XMLOutputFactory.newDefaultFactory();
  private static final String NAMESPACE = "http://www.topografix.com/GPX/1/1";

  private SearchPatternGpx() {}

  static String write(PlannedPattern planned, Instant now) {
    FlightPlan plan = planned.area().flight().flight().plan();
    SearchPattern pattern = planned.pattern();
    String name =
        plan.callsign().value() + " " + text(pattern.kind()) + " [" + plan.provenance() + "]";
    String description =
        String.format(
            Locale.ROOT,
            "TRAINING ONLY. Label %s. For %s, track spacing %.2f NM, %.0f kt. Courses are true",
            planned.area().label(),
            planned.circle().at().truncatedTo(ChronoUnit.MINUTES),
            pattern.trackSpacingNm(),
            planned.knots());
    StringWriter text = new StringWriter();
    try {
      XMLStreamWriter xml = XML.createXMLStreamWriter(text);
      xml.writeStartDocument("UTF-8", "1.0");
      xml.writeStartElement("gpx");
      xml.writeDefaultNamespace(NAMESPACE);
      xml.writeAttribute("version", "1.1");
      xml.writeAttribute("creator", "HeliTrack 3D Denmark");
      xml.writeStartElement("metadata");
      element(xml, "name", name);
      element(xml, "desc", description);
      element(xml, "time", now.truncatedTo(ChronoUnit.SECONDS).toString());
      xml.writeEndElement();
      xml.writeStartElement("rte");
      element(xml, "name", name);
      element(xml, "desc", description);
      point(xml, pattern.start(), "CSP", "Commence search point");
      List<Leg> legs = pattern.legs();
      for (int i = 0; i < legs.size(); i++) {
        Leg leg = legs.get(i);
        // The same number as the leg in the table that ends here.
        point(
            xml,
            leg.end(),
            String.format(Locale.ROOT, "%02d", i + 1),
            String.format(
                Locale.ROOT,
                "Leg %d: %03.0f true, %.2f NM",
                i + 1,
                leg.courseDegrees(),
                leg.lengthNm()));
      }
      xml.writeEndDocument(); // Closes the open elements.
      xml.close();
    } catch (XMLStreamException ex) {
      throw new IllegalStateException("Cannot write to memory", ex);
    }
    return text.toString();
  }

  static String text(SearchPattern.Kind kind) {
    return kind.name().toLowerCase(Locale.ROOT).replace('_', ' ');
  }

  private static void point(
      XMLStreamWriter xml, Wgs84Position position, String name, String description)
      throws XMLStreamException {
    xml.writeStartElement("rtept");
    xml.writeAttribute("lat", degrees(position.latitudeDegrees()));
    xml.writeAttribute("lon", degrees(position.longitudeDegrees()));
    element(xml, "name", name);
    element(xml, "desc", description);
    xml.writeEndElement();
  }

  private static void element(XMLStreamWriter xml, String name, String value)
      throws XMLStreamException {
    xml.writeStartElement(name);
    xml.writeCharacters(value);
    xml.writeEndElement();
  }

  /** To about a metre, as in the table. */
  private static String degrees(double value) {
    return String.format(Locale.ROOT, "%.5f", value);
  }
}
