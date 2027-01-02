# ADR 0021 — Offshore Progress Monitoring: The Next Expected Call Follows From the Record

- **Status:** Accepted
- **Date:** 2027-01-02
- **Sub-task:** 3.5.2 — Progress monitoring (`HT-OFF-01`, prepares `HT-OFF-02`)

## Context
Far out over the North Sea, silence is normal. So crew and operations room agree on when the next call is due, and only a missed call means something. [AIP Denmark ENR 1.1](https://aim.naviair.dk/media/files/jccsbdiscvz/EK_ENR_1_1_en.pdf), 8.3.1 (page of AIRAC AMDT 01/24, read on 2027-01-02) has the rules:

- A position report at every reporting point.
- With more than 20 minutes between two points, an "Operation Normal" report 15 minutes after the last report.
- Neither is required under radar service. Both start again when it ends.

A missed call starts the alerting phases of 3.5.3. So an expected time that is wrong either alarms for nothing or, worse, hides a missing helicopter.

## Decision
**Each report is a new version of the flight** in the record of [ADR-0020](0020-offshore-flight-record.md): position, landing, take-off, operations normal, and start or end of radar service.

**The next call is calculated, never stored and never scheduled.** It follows from the newest version and the clock alone. There is no timer that could get lost in a restart.

**An active flight always has a next call** (`HT-OFF-01`). Under radar service it is the next landing. On a helideck it is the take-off, at the latest when the flight should arrive at the next place.

**What would hide a missing helicopter is refused:** a report without a new estimate when the old one has passed, an estimate more than an hour later than before, a report older than the last one.

**ETA drift has two sources.** The crew's reports give the delay, which moves all later ETAs. The air picture checks it: distance to the next stop, divided by the speed towards it. If the two differ by more than 2 minutes, the limit for a new estimate in [SERA.8020(b)](https://eur-lex.europa.eu/eli/reg_impl/2023/1772/oj/eng), the page says so. The track never changes the estimate by itself.

**Point of no return:** the last moment to turn round, fly back to the place of the last take-off, and land with 30 minutes of fuel ([CAT.OP.MPA.191](https://regulatorylibrary.caa.co.uk/965-2012/Content/Regs/07120_CATOPMPA191_Fuel_Scheme_-_Fuel%20Planning.htm)).

`time = endurance without reserve × speed home / (speed out + speed home)`

Worked example: 120 min, 140 kt out, 100 kt home: 120 × 100 / 240 = 50 min, or 117 NM. The wind is the difference between cruise airspeed and planned ground speed. A headwind home counts in full, a tailwind home not at all.

**All four limits are settings** (`helitrack.offshore.*`), because the AIP changes.

## Rejected Options
- **A scheduled job for each call:** has to be moved with every report and restored after a restart. Two truths that can disagree.
- **Detect passed points from the track:** needs coverage that ends 60 NM from the coast, and a track does not tell whether the crew is well.
- **No calls needed while the track is visible:** the AIP exempts from calls only if the crew has been told that it has radar service. Our receivers are not that.
- **A table of reports of its own:** flight and reports could then change independently, and a report could refer to a stop that the plan no longer has.
- **Count on the tailwind home:** what looks like a headwind out may also be a slow aircraft or a late start. The point would be too far out.
- **Wind from weather stations:** there are hardly any offshore, and none at cruising level.

## Consequences
- A wrong report cannot be taken back. A point entered too early can be added again with "Change plan".
- Crosswind also slows an aircraft down, and the formula does not know it. At 40 kt of crosswind and 140 kt airspeed, the way home is about 4% slower than assumed.
- The point of no return is about the place of the last take-off only. After a landing offshore that is a helideck, not the coast. Alternates are not considered.
- It trusts the endurance that was typed in.
- Overdue calls are shown, but start nothing yet. Whoever does not look at the page is not told. That is 3.5.3.
- The AIP page must be checked again for 3.5.3, as the roadmap asks.

## Traceability
- Feature 3.5, Sub-task 3.5.2
- Done when "with more than 20 minutes between points, a call is expected 15 minutes after the last report": `FlightMonitorTest`, `offshore.spec.ts`
- `HT-OFF-01`: `FlightMonitorTest` (on deck, radar service, overdue)
- State after a restart: `JdbcOffshoreFlightLogTest`
- Operation: [Offshore Flights Runbook](../runbooks/offshore-flights.md)
