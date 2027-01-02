# ADR 0028 — Release Labels: Every Answer Is Calculated for Its Reader

- **Status:** Accepted
- **Date:** 2027-01-02
- **Sub-task:** 3.6.3 — Labels and release rules

## Context
The role says which kind of data somebody may see ([ADR-0027](0027-role-model.md)). It does not say which aircraft. In defence, and with police or ambulance flights, that is a separate question: a person needs a clearance for the label of the data.

Done when: "An observer never receives a restricted track, not even as part of a count."

The last part is the hard one. To leave a track out of a list is easy. But it also hides in "12 tracks", in a missing track number, in a warning that two aircraft cause together, in "helicopters in range: 1", and in the time when the source last had data.

## Decision
**Two labels, invented for training:** `OPEN` and `RESTRICTED`. The same scale says what a person may see. The new permission `SEE_RESTRICTED` gives the higher one. This is attribute-based access control ([NIST SP 800-162](https://csrc.nist.gov/pubs/sp/800/162/upd2/final)): a rule compares an attribute of the person with an attribute of the data.

| | Observer | Operator | Supervisor | Investigator | Administrator | Auditor |
|---|:-:|:-:|:-:|:-:|:-:|:-:|
| `SEE_RESTRICTED` | – | yes | yes | yes | – | yes |

**What has a label**

| Data | Where the label comes from |
|---|---|
| Aircraft | A list of ICAO addresses in the settings. It is looked up when somebody asks, so a new entry also protects all older positions |
| Airspace | The dataset. A volume without a label is refused, because a wrong guess cannot be taken back |
| Recorded event for a replay | Stored with the event. An evidence package has the highest label of its events |
| Search area | The label of the last position that it was calculated from |
| Flight log and handover report | Always `RESTRICTED`: they have last positions and free text, and nobody can prove that these are open |

**Calculated for the reader, not filtered afterwards.** Nobody can read the air picture without saying for whom: `TrackStore.findAll(clearance)`. Everything that follows from it, such as interference, terrain warnings, search areas and the live picture, exists once for each clearance, made only from what this clearance may see. The goal has a name, *noninterference* ([Goguen and Meseguer, 1982](https://www.cs.purdue.edu/homes/ninghui/readings/AccessControl/goguen_meseguer_82.pdf)): what one group does has no effect on what the other group sees.

**No gaps in the numbers.** Open aircraft have the track numbers 1 to 32,767, all others 32,768 to 65,535. The live picture counts its changes for each clearance. In one common series, every missing number would tell of somebody.

**The restricted live picture has its own WebSocket addresses,** with `restricted.` in front. A message to a topic goes to all its subscribers, so the server could not filter it for each of them.

**Records are not filtered.** A record with gaps that it does not mention is worse than none. So every role that sees records or handles traffic needs `SEE_RESTRICTED`, and a test holds the roles to that.

**Nothing restricted leaves through TAK,** whatever the release rule of [ADR-0014](0014-tactical-exchange.md) says.

**The label is tied to exported data.** It is in every line, and in the manifest under the signature. Who changes it breaks the signature. NATO uses the same two ideas: STANAG 4774 describes the label, STANAG 4778 how it is bound to the data, also [with a digital signature](https://www.isode.com/wp-content/uploads/2023/08/Isode-Approach-to-Data-Centric-Security-using-NATO-Confidentiality-Labels.pdf). We do not use their formats.

**The page says that there may be more,** to everybody without `SEE_RESTRICTED`. Always, with the same words, so that it never tells whether there is something right now.

**The test does not look for restricted aircraft in the answers.** It would only find them where somebody has thought of looking. Instead, `RestrictedTrackTest` asks the running server everything that an observer can ask, before and after restricted aircraft come, while the time stands still. The answers must be equal to the last byte. The operator must see a difference in eleven of them, otherwise the test would prove nothing. A new endpoint for observers makes it fail until somebody adds it.

This has found one place that nobody had thought of: an approved hoist at a wind turbine told everybody who asked for that aircraft by its address.

## Rejected Options
- **A filter in the controllers or in the page:** the count, the warning and the area are already wrong by then.
- **"3 more aircraft are hidden":** honest, and exactly what an observer must not learn.
- **Row-level security in PostgreSQL:** a good second wall for tables. But the air picture is in memory, and the database knows only one user. The airspace query has the label in its SQL.
- **A label that an operator sets on the page:** useful, but then old positions, the log of changes and who may lower a label need rules, too.
- **The five levels of real classification:** look like real markings. This project has no classified data and should not look as if it had.
- **The formats of STANAG 4774 and 4778:** nobody reads them here.

## Consequences
- **An observer and an operator can see two different search areas** for the same flight. The page of the operator shows the label.
- **An observer can miss a danger,** for example a near restricted aircraft. That is the price, and the reason for the notice. Who handles traffic sees everything.
- **Flight plans stay open.** An observer sees the callsign, the route and the number on board of a restricted helicopter if an operator files them. Only what the air picture knows about it is held back. The same goes for a position that an operator types in. The form says so.
- **After a restart,** the database has only the newest last position of a flight. If that was a restricted one, an observer no longer sees an older open one. This needs two aircraft with the same callsign.
- Taking an address off the list opens its past, too.
- Who knows an address can compare the answer with other sources, and how long an answer takes is not hidden.
- Interference areas and the estimate of arrival from the air picture are calculated for each reader, but do not show a label.
- An administrator sees no tracks, but the first bytes of rejected messages and totals in the metrics. These can include restricted aircraft. Whoever can read the database or Kafka can read everything.
- Contacts from TAK clients have no label. Everybody who sees the picture sees them.
- The replay and the export are not connected to a page yet. Their rule is in the services.
- Who has looked at restricted data is in the audit trail since Sub-Task 3.6.4 ([ADR-0029](0029-append-only-audit.md)).

## Traceability
- Feature 3.6, Sub-task 3.6.3, `HT-SEC-01`, `HT-RAP-03`, `HT-RPL-03`
- Done when "an observer never receives a restricted track, not even as part of a count": `RestrictedTrackTest`
- Roles and the WebSocket: `RoleTest`, `AccessMatrixTest`, [Access Matrix](../verification/access-matrix.md)
- Numbers: `SystemTrackNumberTest`. TAK: `ReleasePolicyTest`. Replay and export: `ReplayEngineIsolationTest`, `EvidenceExportVerificationTest`. Datasets: `AirspaceModelTest`. A real observer in a browser: `roles.spec.ts`
- Operation: [Labels Runbook](../runbooks/labels.md)
