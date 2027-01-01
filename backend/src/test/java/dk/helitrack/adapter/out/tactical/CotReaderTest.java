package dk.helitrack.adapter.out.tactical;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dk.helitrack.application.tactical.ExternalContact;
import dk.helitrack.application.tactical.ExternalContact.Affiliation;
import dk.helitrack.domain.model.DataProvenance;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CotReaderTest {

  private static final Instant NOW = Instant.parse("2027-01-01T10:00:00Z");

  /** As a TAK client reports its own position, with a clock that is an hour slow. */
  static final String EVENT =
      """
      <?xml version="1.0" encoding="UTF-8"?>
      <event version="2.0" uid="ANDROID-1" type="a-f-G-U-C" how="m-g" \
      time="2027-01-01T09:00:00.000Z" start="2027-01-01T09:00:00.000Z" \
      stale="2027-01-01T09:01:30.000Z">\
      <point lat="55.07" lon="14.75" hae="42.0" ce="5.0" le="9999999.0"/>\
      <detail><contact callsign="RØNNE 1" endpoint="*:-1:stcp"/><uid Droid="RØNNE 1"/></detail>\
      </event>""";

  @Test
  void readsAPositionReport() {
    ExternalContact contact = contact(EVENT);
    assertThat(contact.uid()).isEqualTo("ANDROID-1");
    assertThat(contact.callsign()).isEqualTo("RØNNE 1");
    assertThat(contact.claimedAffiliation()).isEqualTo(Affiliation.FRIEND);
    assertThat(contact.provenance()).isEqualTo(DataProvenance.SIMULATED);
    assertThat(contact.position().latitudeDegrees()).isEqualTo(55.07);
    assertThat(contact.receivedAt()).isEqualTo(NOW);
    assertThat(contact.expiresAt()).as("90 s, whatever the clock says").isEqualTo(NOW.plusSeconds(90));
  }

  @Test
  void aContactIsNeverShownForLongerThanFiveMinutes() {
    assertThat(contact(EVENT.replace("09:01:30", "23:00:00")).expiresAt())
        .isEqualTo(NOW.plus(CotReader.MAX_SHOWN_FOR));
  }

  @Test
  void recognisesPingsAndLeavesOutWhatItCannotUse() {
    assertThat(read(EVENT.replace("a-f-G-U-C", "t-x-c-t")))
        .isInstanceOf(CotReader.Message.Ping.class);
    assertThat(read(EVENT.replace("a-f-G-U-C", "b-t-f"))).as("chat").isEqualTo(other());
    assertThat(read(EVENT.replace("55.07", "0.0").replace("14.75", "0.0")))
        .as("no position yet")
        .isEqualTo(other());
    assertThat(read(EVENT.replace("ANDROID-1", "helitrack-LIVE-458801")))
        .as("our own track, or someone who pretends")
        .isEqualTo(other());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "<event></event>",
        "<other type='a-f-G'></other>",
        "<event type='a-f-G' uid='x'><point lat='91' lon='1'/></event>",
        "<event type='a-f-G' uid='x'><point lat='NaN' lon='1'/></event>",
        "<event type='a-f-G' uid='x'><point lat='1' lon='1'/></event>",
        "<event type='a-f-G' uid='x' time='now' stale='later'><point lat='1' lon='1'/></event>",
        "<event type='a-f-G' uid='x'><detail></event>",
        "<!DOCTYPE event [<!ENTITY a SYSTEM 'file:///etc/passwd'>]><event type='a-f-G' uid='&a;'>"
            + "<point lat='1' lon='1'/></event>",
        "<!DOCTYPE event [<!ENTITY a 'aaaa'><!ENTITY b '&a;&a;'>]>"
            + "<event type='a-f-G' uid='x'>&b;</event>"
      })
  @DisplayName("Malformed and hostile events are refused, and never anything worse")
  void malformedEventsAreRefused(String event) {
    assertThatThrownBy(() -> read(event)).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void overlongNamesAreRefused() {
    assertThatThrownBy(() -> read(EVENT.replace("ANDROID-1", "x".repeat(129))))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void splitsTheStreamIntoEvents() throws IOException {
    InputStream in = stream(EVENT + EVENT + "\n" + EVENT + "<event cut off");
    for (int i = 0; i < 3; i++) {
      assertThat(CotReader.nextEvent(in)).isEqualTo(EVENT);
    }
    assertThat(CotReader.nextEvent(in)).isNull();
  }

  @Test
  void givesUpOnEndlessEventsAndOnOtherProtocols() {
    assertThatThrownBy(
            () -> CotReader.nextEvent(stream("<event>" + " ".repeat(CotReader.MAX_EVENT_BYTES))))
        .isInstanceOf(IOException.class);
    assertThatThrownBy(() -> CotReader.nextEvent(stream("POST / HTTP/1.1\r\n\r\n" + EVENT)))
        .isInstanceOf(IOException.class);
  }

  private static CotReader.Message other() {
    return new CotReader.Message.Other();
  }

  private static ExternalContact contact(String event) {
    return ((CotReader.Message.Contact) read(event)).contact();
  }

  private static CotReader.Message read(String event) {
    return CotReader.read(event, DataProvenance.SIMULATED, NOW);
  }

  private static InputStream stream(String text) {
    return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
  }
}
