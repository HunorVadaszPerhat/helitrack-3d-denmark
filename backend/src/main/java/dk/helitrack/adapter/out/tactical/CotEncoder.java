package dk.helitrack.adapter.out.tactical;

import dk.helitrack.application.tactical.ReleasedTrack;
import dk.helitrack.domain.airpicture.FusedEstimate;
import dk.helitrack.domain.classification.AircraftClass;
import dk.helitrack.domain.model.DataProvenance;
import java.io.StringWriter;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import javax.xml.stream.XMLOutputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;

/** Writes Cursor on Target events, version 2.0, as TAK clients read them (Sub-Task 3.3.5). */
final class CotEncoder {

  /** Starts the uid of everything that we send, so that we recognise it if it comes back. */
  static final String UID_PREFIX = "HeliTrack-";

  /** A client shows a position this long if no newer one arrives. Our own tracks go stale then. */
  private static final Duration SHOWN_FOR = Duration.ofSeconds(60);

  /** What Cursor on Target uses for "unknown". */
  private static final String UNKNOWN = "9999999.0";

  private static final double METRES_PER_FOOT = 0.3048;

  private static final XMLOutputFactory XML = XMLOutputFactory.newDefaultFactory();

  private CotEncoder() {}

  static String uid(ReleasedTrack track) {
    return UID_PREFIX + track.provenance() + "-" + track.icao24();
  }

  static String track(ReleasedTrack track, Instant now) {
    FusedEstimate estimate = track.estimate();
    boolean simulated = track.provenance() == DataProvenance.SIMULATED;
    String name = track.callsign() == null ? track.icao24() : track.callsign();
    return write(
        xml -> {
          // "m-f": made by a machine, from fused data.
          event(xml, uid(track), type(track), "m-f", now, estimate.time(), SHOWN_FOR);
          point(
              xml,
              number(estimate.latitudeDegrees(), 6),
              number(estimate.longitudeDegrees(), 6),
              track.geometricAltitudeFeet() == null
                  ? UNKNOWN
                  : number(track.geometricAltitudeFeet() * METRES_PER_FOOT, 1),
              // MITRE describes "ce" as 1 sigma, others as 95%. The larger one never flatters.
              number(estimate.uncertainty95Metres(), 1));
          xml.writeStartElement("detail");
          xml.writeEmptyElement("contact");
          xml.writeAttribute("callsign", simulated ? name + " [SIM]" : name);
          xml.writeEmptyElement("track");
          xml.writeAttribute("course", number(estimate.trueTrackDegrees(), 1));
          xml.writeAttribute("speed", number(estimate.groundSpeedMps(), 1));
          xml.writeStartElement("remarks");
          xml.writeCharacters(
              (simulated ? "SIMULATED. " : "")
                  + "HeliTrack track "
                  + track.systemTrackNumber()
                  + ". Training only, not for navigation.");
          xml.writeEndElement();
          xml.writeEndElement();
        });
  }

  /** Takes a track off the client's map at once, instead of after {@link #SHOWN_FOR}. */
  static String removal(String uid, Instant now) {
    return write(
        xml -> {
          event(xml, uid, "t-x-d-d", "m-g", now, now, SHOWN_FOR);
          point(xml, "0.0", "0.0", UNKNOWN, UNKNOWN);
          xml.writeStartElement("detail");
          xml.writeEmptyElement("link");
          xml.writeAttribute("uid", uid);
          xml.writeAttribute("relation", "p-p");
          xml.writeAttribute("type", "a-u-A");
          xml.writeEmptyElement("__forcedelete");
          xml.writeEndElement();
        });
  }

  /** Answer to a client that asks whether the connection still works. */
  static String pong(Instant now) {
    return write(
        xml -> {
          event(xml, "takPong", "t-x-c-t-r", "h-g-i-g-o", now, now, Duration.ofSeconds(20));
          point(xml, "0.0", "0.0", UNKNOWN, UNKNOWN);
        });
  }

  /** For example "a-n-A-C-H": a real object, neutral, in the air, civil, helicopter. */
  private static String type(ReleasedTrack track) {
    String affiliation =
        switch (track.identity()) {
          case FRIEND -> "f";
          case NEUTRAL -> "n";
          case UNKNOWN -> "u";
          case SUSPECT -> "s";
        };
    return "a-"
        + affiliation
        + (track.aircraftClass() == AircraftClass.HELICOPTER ? "-A-C-H" : "-A");
  }

  private static void event(
      XMLStreamWriter xml,
      String uid,
      String type,
      String how,
      Instant now,
      Instant start,
      Duration validFor)
      throws XMLStreamException {
    xml.writeStartElement("event");
    xml.writeAttribute("version", "2.0");
    xml.writeAttribute("uid", uid);
    xml.writeAttribute("type", type);
    xml.writeAttribute("how", how);
    xml.writeAttribute("time", time(now));
    xml.writeAttribute("start", time(start));
    xml.writeAttribute("stale", time(start.plus(validFor)));
  }

  private static void point(
      XMLStreamWriter xml, String latitude, String longitude, String height, String circularError)
      throws XMLStreamException {
    xml.writeEmptyElement("point");
    xml.writeAttribute("lat", latitude);
    xml.writeAttribute("lon", longitude);
    xml.writeAttribute("hae", height);
    xml.writeAttribute("ce", circularError);
    xml.writeAttribute("le", UNKNOWN);
  }

  private interface Body {
    void writeTo(XMLStreamWriter xml) throws XMLStreamException;
  }

  private static String write(Body body) {
    StringWriter text = new StringWriter();
    try {
      XMLStreamWriter xml = XML.createXMLStreamWriter(text);
      body.writeTo(xml);
      xml.writeEndDocument(); // Closes the event.
      xml.close();
    } catch (XMLStreamException ex) {
      throw new IllegalStateException("Cannot write to memory", ex);
    }
    return text.toString();
  }

  private static String time(Instant instant) {
    return Instant.ofEpochMilli(instant.toEpochMilli()).toString();
  }

  private static String number(double value, int decimals) {
    return String.format(Locale.ROOT, "%." + decimals + "f", value);
  }
}
