# ADR 0022 — Offshore Alerting Phases: Calculated From the Record, Started Without the Database

- **Status:** Accepted
- **Date:** 2027-01-02
- **Sub-task:** 3.5.3 — Alerting phases (`HT-OFF-02`)

## Context
When an aircraft misses a call, the response grows in three steps: uncertainty (INCERFA), alert (ALERFA) and distress (DETRESFA). Each step must start on time, also if the service was down in between.

[AIP Denmark ENR 1.1](https://aim.naviair.dk/media/files/jccsbdiscvz/EK_ENR_1_1_en.pdf), 8.4, has the times for offshore helicopters:

| Phase | En route, after the expected report | Helideck, after the ETA |
|---|---|---|
| Uncertainty | within the first 3 min, or from the first unsuccessful call | within the first 5 min |
| Alert | within 3 min | within 5 min |
| Distress | within 10 min, or when the fuel is considered exhausted | within 10 min |

None of them starts if there is no doubt that the aircraft is safe.

**Is this page current?** It is dated 25 JAN 2024. The list of valid pages in [AIRAC AMDT 12/26](https://aim.naviair.dk/media/files/a0kffuev0vg/EK_Amdt_A_2026_12_en.pdf), effective 26 NOV 2026, still names this date. A later amendment was not found on 2027-01-02.

## Decision
**A phase follows from the flight record and the clock.** Its start is the expected time of [ADR-0021](0021-offshore-progress-monitoring.md) plus a limit. There is no timer that could get lost. After a restart, the same calculation finds the same start, and also the phases that were missed meanwhile.

**"Within 3 minutes" means at 3 minutes at the latest.** Uncertainty and alert then start together, unless the operator has recorded an unanswered call. That starts the uncertainty phase at once.

**The six limits are settings** (`helitrack.offshore.en-route.*` and `.landing.*`). The service refuses to start if they are not in order.

**Fuel:** when the endurance ends and no landing is known, distress starts, even if no call is overdue.

**Two threads.** One reads the flights and writes the started phases, the other judges once per second from memory. A database that hangs cannot delay a phase. Nobody can enter a report at that time either, so the flights in memory are still right.

**Each start is stored once** in the append-only table `offshore_phase`, with the time it was noticed. If the service was down, the two times differ, and the record says so.

**Only a sign of life ends a phase:** a report, the arrival, or "safe without doubt" from somebody else. A changed plan does not. While an aircraft is missing, a later ETA or more fuel is refused.

**Each phase is an alert of its own** in the existing alert service: caution for uncertainty, critical for the other two. So a colleague who has acknowledged the alert phase hears the distress phase again. It is on every page and sounds until acknowledged.

## Rejected Options
- **Durable timers (a job table, Quartz, Temporal):** every report would have to move or delete jobs. A job that was forgotten alarms for nothing, one that was lost stays silent.
- **Store the present phase with the flight:** a second truth. It is wrong as soon as the service is down.
- **Uncertainty from the first overdue second:** calls are often a little late. An alarm that is usually false is soon ignored. The setting allows it: `PT0S`.
- **End a phase when the track appears again:** a track does not say whether the crew is well, and a callsign can be wrong. The operator decides, and the record says who.
- **Send mail or text messages:** needs outside services and sign-in (Feature 3.6).

## Consequences
- This does not call a rescue service. People do.
- It sounds only in an open page, and the browser needs one click on it first. The page says when the sound is blocked.
- A mayday is not entered here. The phases are about silence; who hears a mayday calls the rescue service at once.
- After a restart, alarms have to be acknowledged again. Since 3.5.6 the log keeps who has acknowledged, but the alarm starts anew on purpose: after a restart nobody can be sure that it was heard.
- During an outage of the database, a phase that started is written later. If the service also restarts before that, the phase is found again, but with the later time of notice.
- A missed take-off from a helideck uses the en-route limits, the stricter ones. The AIP has none for it.
- The AIP must be compared with every amendment. Nothing in the software notices a change.

## Traceability
- Feature 3.5, Sub-task 3.5.3
- Done when "a fake clock proves the 3 and 10 minute en-route limits and the 5 and 10 minute helideck limits": `OffshoreAlertingServiceTest`
- `HT-OFF-02`, each phase at its time, including after a restart: `OffshoreAlertingServiceTest`, `JdbcOffshoreFlightLogTest`
- Plan changes that would hide a missing aircraft: `OffshoreFlightServiceTest`
- On every page: `OffshoreAlarms.test.tsx`, `offshore.spec.ts`
- Operation: [Offshore Flights Runbook](../runbooks/offshore-flights.md)
