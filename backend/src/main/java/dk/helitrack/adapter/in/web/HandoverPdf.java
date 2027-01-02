package dk.helitrack.adapter.in.web;

import dk.helitrack.application.offshore.ShiftLogService.HandoverReport;
import dk.helitrack.application.offshore.ShiftReport;
import dk.helitrack.application.offshore.ShiftReport.Event;
import dk.helitrack.application.offshore.ShiftReport.OpenFlight;
import dk.helitrack.domain.offshore.Handover;
import dk.helitrack.domain.release.ReleaseLabel;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.GregorianCalendar;
import java.util.List;
import java.util.Locale;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.PDPageContentStream.AppendMode;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;

/**
 * The shift handover report on A4 (Sub-Task 3.5.6). It writes down what the report says, and adds
 * nothing of its own, such as the time of printing. So the same report gives the same file.
 *
 * <p>Its label is always RESTRICTED (Sub-Task 3.6.3). It has last positions and notes in free text,
 * and nobody can prove that these are open.
 */
final class HandoverPdf implements AutoCloseable {

  private static final DateTimeFormatter DATE_TIME =
      DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss'Z'", Locale.ROOT).withZone(ZoneOffset.UTC);

  /** Part of PDFBox. Embedded in the file, so it looks the same everywhere. */
  private static final String FONT = "/org/apache/pdfbox/resources/ttf/LiberationSans-Regular.ttf";

  private static final ReleaseLabel LABEL = ReleaseLabel.RESTRICTED;

  private static final float MARGIN = 42;
  private static final float BOTTOM = 56;
  private static final float WIDTH = PDRectangle.A4.getWidth() - 2 * MARGIN;
  private static final float TEXT = 9;
  private static final float LINE = 12;

  /** Left edges of the columns of the log, from the margin. */
  private static final float[] COLUMNS = {0, 92, 166, 432};

  private static final String[] HEADS = {"Time (UTC)", "Flight", "What", "By"};
  private static final float GAP = 8;

  private final PDDocument document = new PDDocument();
  private final PDType0Font font;
  private PDPageContentStream page;
  private float y;

  private HandoverPdf(Handover handover) throws IOException {
    // Otherwise PDFBox makes one from the time.
    document.setDocumentId((long) handover.number());
    try (InputStream file = PDDocument.class.getResourceAsStream(FONT)) {
      font = PDType0Font.load(document, file, true);
    }
    PDDocumentInformation information = new PDDocumentInformation();
    information.setTitle(title(handover));
    information.setCreator("HeliTrack 3D Denmark");
    information.setCreationDate(
        GregorianCalendar.from(handover.until().atZone(ZoneOffset.UTC)));
    document.setDocumentInformation(information);
    newPage();
  }

  static byte[] write(HandoverReport report) {
    try (HandoverPdf pdf = new HandoverPdf(report.handover())) {
      pdf.summary(report.handover(), report.report());
      pdf.openFlights(report.report().open(), report.handover().until());
      pdf.log(report.report().events());
      pdf.page.close();
      pdf.footers(title(report.handover()) + ", label " + LABEL);
      ByteArrayOutputStream bytes = new ByteArrayOutputStream();
      pdf.document.save(bytes);
      return bytes.toByteArray();
    } catch (IOException ex) {
      throw new UncheckedIOException("Cannot write to memory", ex);
    }
  }

  @Override
  public void close() throws IOException {
    document.close();
  }

  private static String title(Handover handover) {
    return "Shift handover " + handover.number();
  }

  private void summary(Handover handover, ShiftReport report) throws IOException {
    write(title(handover), 18, MARGIN);
    y -= 20;
    paragraph("Offshore flight following. TRAINING ONLY, it is not for a real operation.", 0);
    paragraph("Label " + LABEL + ", invented for training. Only for those who may see it.", 0);
    if (report.hasSimulated()) {
      paragraph("[!] Some of these flights are SIMULATED. Each one is marked.", 0);
    }
    y -= 6;
    paragraph("Handed over by: " + handover.handedOverBy(), 0);
    paragraph("Taken over by: " + handover.takenOverBy(), 0);
    paragraph("Time of the handover: " + DATE_TIME.format(handover.until()), 0);
    paragraph("The log begins after: " + DATE_TIME.format(handover.from()), 0);
    paragraph(
        "Remarks: " + (handover.remarks().isEmpty() ? "none" : handover.remarks()), 0);
  }

  private void openFlights(List<OpenFlight> open, Instant now) throws IOException {
    heading("Open flights: " + open.size());
    if (open.isEmpty()) {
      paragraph("Nothing to take over.", 0);
    }
    for (OpenFlight each : open) {
      // The first lines of a flight stay together.
      room(3 * LINE);
      paragraph(
          (each.phase() == null
                  ? ""
                  : "[!] MISSING, "
                      + each.phase().phase()
                      + " since "
                      + DATE_TIME.format(each.phase().since())
                      + ": ")
              + each.flight().plan().callsign().value()
              + " ["
              + each.flight().plan().provenance()
              + "] "
              + each.flight().status()
              + ", "
              + each.onBoard()
              + ", "
              + each.route(),
          0);
      for (String fact : each.facts(now)) {
        paragraph(fact, 14);
      }
      y -= 5;
    }
  }

  private void log(List<Event> events) throws IOException {
    heading("Log: " + events.size() + (events.size() == 1 ? " entry" : " entries"));
    if (events.isEmpty()) {
      return;
    }
    columnHeads();
    for (Event event : events) {
      List<List<String>> cells =
          List.of(
              List.of(DATE_TIME.format(event.at()).replace("Z", "")),
              event.callsign() == null
                  ? List.of("")
                  : List.of(event.callsign(), "[" + event.provenance() + "]"),
              wrap(event.text(), COLUMNS[3] - COLUMNS[2] - GAP),
              wrap(event.by(), WIDTH - COLUMNS[3]));
      int lines = cells.stream().mapToInt(List::size).max().orElseThrow();
      if (y - lines * LINE < BOTTOM) {
        newPage();
        columnHeads();
      }
      for (int column = 0; column < cells.size(); column++) {
        for (int i = 0; i < cells.get(column).size(); i++) {
          y -= i * LINE;
          write(cells.get(column).get(i), TEXT, MARGIN + COLUMNS[column]);
          y += i * LINE;
        }
      }
      y -= lines * LINE;
      rule(0.8f);
      y -= 3;
    }
  }

  private void columnHeads() throws IOException {
    for (int column = 0; column < HEADS.length; column++) {
      write(HEADS[column], TEXT, MARGIN + COLUMNS[column]);
    }
    y -= LINE;
    rule(0);
    y -= 3;
  }

  private void heading(String text) throws IOException {
    room(5 * LINE);
    y -= 14;
    write(text, 13, MARGIN);
    y -= 18;
  }

  private void paragraph(String text, float indent) throws IOException {
    for (String line : wrap(text, WIDTH - indent)) {
      room(LINE);
      write(line, TEXT, MARGIN + indent);
      y -= LINE;
    }
  }

  /** A line under what was written last. */
  private void rule(float grey) throws IOException {
    page.setStrokingColor(grey);
    page.setLineWidth(0.5f);
    page.moveTo(MARGIN, y + LINE - 3.5f);
    page.lineTo(MARGIN + WIDTH, y + LINE - 3.5f);
    page.stroke();
  }

  private void room(float height) throws IOException {
    if (y - height < BOTTOM) {
      newPage();
    }
  }

  private void newPage() throws IOException {
    if (page != null) {
      page.close();
    }
    PDPage next = new PDPage(PDRectangle.A4);
    document.addPage(next);
    page = new PDPageContentStream(document, next);
    y = PDRectangle.A4.getHeight() - MARGIN - LINE;
  }

  private void write(String text, float size, float x) throws IOException {
    page.beginText();
    page.setFont(font, size);
    page.newLineAtOffset(x, y);
    page.showText(printable(text));
    page.endText();
  }

  private void footers(String title) throws IOException {
    int pages = document.getNumberOfPages();
    for (int i = 0; i < pages; i++) {
      page =
          new PDPageContentStream(
              document, document.getPage(i), AppendMode.APPEND, true, true);
      y = BOTTOM - 24;
      write(title + ", page " + (i + 1) + " of " + pages + ". Made from the log alone", 8, MARGIN);
      page.close();
    }
  }

  private List<String> wrap(String text, float width) throws IOException {
    List<String> lines = new ArrayList<>();
    StringBuilder line = new StringBuilder();
    for (String word : printable(text).split(" ")) {
      String rest = word;
      if (!line.isEmpty() && width(line + " " + rest) > width) {
        lines.add(line.toString());
        line.setLength(0);
      }
      // A word that is longer than a line.
      while (width(rest) > width) {
        int end = rest.length();
        while (width(rest.substring(0, end)) > width) {
          end = rest.offsetByCodePoints(end, -1);
        }
        lines.add(rest.substring(0, end));
        rest = rest.substring(end);
      }
      line.append(line.isEmpty() ? "" : " ").append(rest);
    }
    lines.add(line.toString());
    return lines;
  }

  private float width(String text) throws IOException {
    return font.getStringWidth(text) / 1_000 * TEXT;
  }

  /** What the font does not have is written as its number, so that the reader can see it. */
  private String printable(String text) {
    StringBuilder printable = new StringBuilder();
    text.codePoints()
        .forEach(
            point -> {
              if (hasGlyph(point)) {
                printable.appendCodePoint(point);
              } else {
                printable.append(String.format(Locale.ROOT, "[U+%04X]", point));
              }
            });
    return printable.toString();
  }

  private boolean hasGlyph(int point) {
    try {
      font.encode(Character.toString(point));
      return true;
    } catch (IllegalArgumentException | IOException ex) {
      return false;
    }
  }
}
