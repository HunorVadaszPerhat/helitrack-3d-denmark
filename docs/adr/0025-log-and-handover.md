# ADR 0025 — Log and Handover: The Report Is Made From the Log Each Time, Never Stored

- **Status:** Accepted
- **Date:** 2027-01-02
- **Sub-task:** 3.5.6 — Log and handover

## Context
At the end of a shift, the next operator has to know which flights are in the air, which one is missing, and what was already done. A handover from memory forgets something. The [FAA procedure for position relief](https://www.faa.gov/air_traffic/publications/atpubs/atc_html/appendix_a.html) names exactly this as the cause of major problems, and makes both people responsible for a complete briefing. [SKYbrary](https://skybrary.aero/articles/handover-takeover-process-operational-atc-positions) describes the same for air traffic control in general.

Done when: "The report can be rebuilt from the log alone."

Most of the log exists: each version of a flight, each phase and each search entry is in an append-only table since 3.5.1 to 3.5.4. Missing were acknowledgements, notes, the handover itself, and the last position at that time. The table of seen positions is overwritten every second.

## Decision
**There is one way to make a report: from the log.** No file is stored. Each download builds it again. So "can it be rebuilt?" is not a special case that is tested once a year; it is the normal case.

**A pure function makes the report** (`ShiftReport.of`). It gets the records and the start of the period. It has no clock, no settings and no access to memory. What depends on a setting, such as "next call due", is therefore not in the report. The page shows it live.

**Missing facts were added to the log** (migration V12):

| Fact | Table |
|---|---|
| Who has acknowledged a phase | `offshore_phase_acknowledged` |
| Notes | `offshore_note` |
| Number, period, both operators, remarks | `offshore_handover` |
| Last position of each active flight at the handover | `offshore_handover_position` |
| Last position when a phase was recorded | New columns in `offshore_phase` |

**An exact cut.** A handover covers what was recorded after the last one, up to itself. The time of recording by the database decides, not the time that somebody typed. The handover first locks the tables of the log for a moment. Without the lock, an entry that is just being written could get a time before the cut and appear after the report was read. Then the same report would say something else tomorrow. For the same reason, `recorded_at` is now the time of writing (`clock_timestamp()`), not the start of the transaction (`now()`).

**Two operators cannot hand over the same shift.** The page sends the number of the last handover that the operator saw. If there is a newer one, the step is refused.

**PDF with [Apache PDFBox](https://pdfbox.apache.org/) 3.0.8** (Apache License 2.0). Its font Liberation Sans is embedded, so Danish letters look the same on every computer. A character that the font does not have is written as its number, for example `[U+2708]`, and not left out. The file has no time of printing and a fixed identifier, so the same report gives the same bytes.

**A calculated search pattern is not logged.** This answers the question of [ADR-0024](0024-search-patterns.md). To calculate a pattern does not mean that somebody flies it. If a crew gets one, the operator writes a note.

## Rejected Options
- **Store the PDF:** simple, and it never changes. But then there are two truths, and nobody notices when the log alone would no longer be enough.
- **A separate table with one text for each event:** every step would have to write twice, and could say two different things. The text follows from two versions of the flight.
- **Events by the time the operator typed:** a take-off entered late would belong to a shift that has already been handed over, and be in no report.
- **Print the page from the browser:** it depends on the browser and its settings, and the page shows the present, not the time of the handover.
- **[iText](https://itextpdf.com/AGPL):** AGPL or a paid licence. **[OpenPDF](https://github.com/LibrePDF/OpenPDF):** LGPL or MPL, would also do. PDFBox can read a PDF too, so the tests can check what is really on the paper.
- **Write the PDF format by hand:** possible for plain text, but embedding a font is most of the work.

## Consequences
- The facts of an old report never change. Its wording or layout can, with a newer version of the software. Who needs the very same file for years has to keep the download.
- While a handover is recorded, other entries wait for a moment. If it cannot get the lock within 2 seconds, it is refused and nothing is changed.
- A phase that started while the database was down is written later. It can then be in the next report, with its real time.
- Phases from before this migration have no last position. The report says "No position from the air picture in the log", which does not mean that the aircraft was never seen.
- Nobody can check free text for names of passengers (`HT-OFF-03`). The page says it at each form. An entry cannot be deleted.
- Names of operators are as typed, until there is sign-in (Feature 3.6). The person who takes over does not confirm it here.
- The first report covers 24 hours. A report has every entry, the page only the newest 200.
- It is about offshore flights only, not about terrain warnings or other alerts.

## Traceability
- Feature 3.5, Sub-task 3.5.6, `HT-OFF-03`
- Done when "the report can be rebuilt from the log alone": `HandoverReportTest.rebuild`. Real database; afterwards the flight goes on, the seen position is overwritten, and new services without any memory give the same bytes
- No entry is lost or in two reports, also if four operators write during handovers: `HandoverReportTest.nothingIsLeftOut`, `waitsForWriter`
- Acknowledgements are recorded also after an outage: `OffshoreAlertingServiceTest`
- No column for a name of a passenger, and nothing can be edited: `JdbcOffshoreFlightLogTest`
- On the page, with the download: `ShiftLogPanel.test.tsx`, `offshore.spec.ts`
- Operation: [Offshore Flights Runbook](../runbooks/offshore-flights.md)
