package dk.helitrack.adapter.out.tactical;

import dk.helitrack.application.tactical.ExternalContact;
import dk.helitrack.application.tactical.ExternalContact.Affiliation;
import dk.helitrack.domain.model.DataProvenance;
import dk.helitrack.domain.model.Wgs84Position;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

/**
 * Reads Cursor on Target events from a stream (Sub-Task 3.3.5). The sender is not trusted: sizes
 * are limited, document types and external entities are off, and every value is checked.
 */
final class CotReader {

  static final int MAX_EVENT_BYTES = 64 * 1024;

  /** However long the sender wants its contact to be shown. */
  static final Duration MAX_SHOWN_FOR = Duration.ofMinutes(5);

  private static final int MAX_TEXT_LENGTH = 128;
  private static final byte[] END = "</event>".getBytes(StandardCharsets.US_ASCII);

  private static final XMLInputFactory XML = XMLInputFactory.newDefaultFactory();

  static {
    XML.setProperty(XMLInputFactory.SUPPORT_DTD, false);
    XML.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
  }

  sealed interface Message {
    /** The client asks for a sign of life. */
    record Ping() implements Message {}

    record Contact(ExternalContact contact) implements Message {}

    /** Valid, but nothing that we use: chat, drawings, routes, or our own track coming back. */
    record Other() implements Message {}
  }

  private CotReader() {}

  /**
   * Returns the text of the next event, or null at the end of the stream. TAK clients send one
   * event after the other, with no separator.
   *
   * @throws IOException also if this cannot be a TAK client; then the connection is of no use
   */
  static String nextEvent(InputStream in) throws IOException {
    ByteArrayOutputStream event = new ByteArrayOutputStream();
    byte[] tail = new byte[END.length];
    int next;
    while ((next = in.read()) >= 0) {
      if (event.size() == 0) {
        if (Character.isWhitespace(next)) {
          continue;
        }
        // Also keeps out web pages, which can make a browser send an HTTP request to this port.
        if (next != '<') {
          throw new IOException("not Cursor on Target");
        }
      }
      event.write(next);
      if (event.size() > MAX_EVENT_BYTES) {
        throw new IOException("event larger than " + MAX_EVENT_BYTES + " bytes");
      }
      System.arraycopy(tail, 1, tail, 0, tail.length - 1);
      tail[tail.length - 1] = (byte) next;
      if (Arrays.equals(tail, END)) {
        return event.toString(StandardCharsets.UTF_8);
      }
    }
    return null;
  }

  /**
   * @throws IllegalArgumentException if the event is malformed or holds an impossible value
   */
  static Message read(String event, DataProvenance provenance, Instant now) {
    Map<String, String> values = attributes(event);
    String type = required(values, "event.type");
    if (type.equals("t-x-c-t")) {
      return new Message.Ping();
    }
    String uid = text(required(values, "event.uid"));
    if (!type.startsWith("a-")
        || uid.regionMatches(true, 0, CotEncoder.UID_PREFIX, 0, CotEncoder.UID_PREFIX.length())) {
      return new Message.Other();
    }
    double latitude = Double.parseDouble(required(values, "point.lat"));
    double longitude = Double.parseDouble(required(values, "point.lon"));
    if (latitude == 0 && longitude == 0) {
      return new Message.Other(); // A device that does not know its position yet.
    }
    String callsign = values.get("contact.callsign");
    return new Message.Contact(
        new ExternalContact(
            uid,
            callsign == null || callsign.isBlank() ? null : text(callsign),
            affiliation(type),
            provenance,
            Wgs84Position.of(latitude, longitude),
            now,
            now.plus(shownFor(values))));
  }

  /** Only the difference counts, because the clock of the sender may be wrong. */
  private static Duration shownFor(Map<String, String> values) {
    Duration wanted =
        Duration.between(
            instant(required(values, "event.time")), instant(required(values, "event.stale")));
    return wanted.compareTo(MAX_SHOWN_FOR) > 0 ? MAX_SHOWN_FOR : wanted;
  }

  private static Instant instant(String text) {
    try {
      return Instant.parse(text);
    } catch (DateTimeException ex) {
      throw new IllegalArgumentException("invalid time", ex);
    }
  }

  private static Affiliation affiliation(String type) {
    return switch (type.length() > 2 ? type.charAt(2) : 'u') {
      case 'f', 'a' -> Affiliation.FRIEND; // "a" is "assumed friend"
      case 'n' -> Affiliation.NEUTRAL;
      case 's' -> Affiliation.SUSPECT;
      case 'h' -> Affiliation.HOSTILE;
      default -> Affiliation.UNKNOWN;
    };
  }

  /** All attributes that we use, by element and name. Checks that the whole event is valid XML. */
  private static Map<String, String> attributes(String event) {
    Map<String, String> values = new HashMap<>();
    try {
      XMLStreamReader xml = XML.createXMLStreamReader(new StringReader(event));
      while (xml.hasNext()) {
        if (xml.next() == XMLStreamReader.START_ELEMENT) {
          String element = xml.getLocalName();
          if (values.isEmpty() && !element.equals("event")) {
            throw new IllegalArgumentException("not an event");
          }
          if (element.equals("event") || element.equals("point") || element.equals("contact")) {
            for (int i = 0; i < xml.getAttributeCount(); i++) {
              values.putIfAbsent(
                  element + "." + xml.getAttributeLocalName(i), xml.getAttributeValue(i));
            }
          }
        }
      }
    } catch (XMLStreamException ex) {
      throw new IllegalArgumentException("not valid XML", ex);
    }
    return values;
  }

  private static String required(Map<String, String> values, String name) {
    String value = values.get(name);
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException(name + " is missing");
    }
    return value;
  }

  private static String text(String value) {
    if (value.length() > MAX_TEXT_LENGTH) {
      throw new IllegalArgumentException("text is too long");
    }
    return value.strip();
  }
}
