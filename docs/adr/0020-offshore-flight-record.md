# ADR 0020 — Offshore Flight Record: Append-Only Versions, No Departure Without Endurance and Number on Board

- **Status:** Accepted
- **Date:** 2027-01-02
- **Sub-task:** 3.5.1 — Flight plan and people on board (`HT-OFF-03`)

## Context
If a helicopter goes missing over the North Sea, rescuers first ask two things: how many people are we looking for, and how long could it have stayed in the air? Both are known at the departure and hard to find out later. A flight plan has to state them ([SERA.4005](https://regulatorylibrary.caa.co.uk/923-2012/Content/Regs/01120_SERA4005_Contents_of_a_flight_plan.htm)), and a wrong value at the departure has to be reported ([SERA.4015](https://regulatorylibrary.caa.co.uk/923-2012/Content/Regs/01180_SERA4015_Changes_to_a_flight_plan.htm)).

The next sub-tasks watch the clock of every active flight, also after a restart (`HT-OFF-02`), and rebuild a report from the log alone (3.5.6).

## Decision
**A flight is a list of versions in PostgreSQL.** Filing, each change, take-off, arrival and cancellation add a version with operator and time. Nothing is edited, and nothing is kept in memory. The key `(flight_id, version)` also settles who was first if two operators act at once: the second one gets `409 HT_FLIGHT_CHANGED`.

**Endurance and number on board may be unknown in a plan, never in an active flight.** Three layers enforce it: the domain object cannot be built, the database has a `CHECK`, and the page disables the button and names what is missing.

**Only the arrival ends an active flight** (`HT-OFF-01`). It cannot be cancelled, and never leaves the list by itself.

**Times are minutes after the take-off.** A late departure then moves every ETA and the end of the fuel, without retyping.

**There is no field for names** (`HT-OFF-03`). Unknown fields in a request are dropped. A test lists all columns of the two tables, so a new one needs a decision.

**Input errors are refused early**, because they would turn into false alerts later: a leg faster than 250 kt, a place far outside the region, a take-off in the future, fuel that ends before the first landing.

## Rejected Options
- **One row per flight, updated in place:** simpler to read, but the report of 3.5.6 could not be rebuilt, and nobody would see a changed number.
- **A Kafka topic as the record:** ADR-0005 deletes or compacts topics, and a check such as "only one active flight per callsign" needs a transaction or a second store.
- **Ask for both values when filing:** the number on board is often known only at the gate. Operators would type a guess, which is worse than "unknown".
- **Warn instead of refuse:** a warning can be clicked away. Then the value is missing on the one day it is needed.
- **Passenger list:** not needed to search, and personal data. The helicopter operator has it.
- **Take the departure from the radar track:** coverage near the ground is poor offshore. A person confirms it. Tracks can support this in 3.5.2.

## Consequences
- The database must be up to record a step. If not, the operator gets `503` and nothing has changed.
- A wrong take-off time cannot be corrected after the departure. Record a report with a new estimate instead.
- The operator is typed, not proven, until sign-in exists (Feature 3.6).
- Nothing stops an operator from typing a name as the name of a place or as the operator. The runbook forbids it.
- "One active flight per callsign" is checked before the write, which is safe for a single backend only.
- Nobody is alerted yet: 3.5.3. Following the flight is [ADR-0021](0021-offshore-progress-monitoring.md).

## Traceability
- Feature 3.5, Sub-task 3.5.1
- `HT-OFF-03` (Inspection): columns in `V8__offshore_flight.sql`, guarded by `JdbcOffshoreFlightLogTest`; `OffshoreFlightControllerTest`
- Done when "a flight cannot go active without endurance and a number on board": `OffshoreFlightTest`, `JdbcOffshoreFlightLogTest`, `offshore.spec.ts`
- Operation: [Offshore Flights Runbook](../runbooks/offshore-flights.md)
