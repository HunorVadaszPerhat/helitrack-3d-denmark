# ADR 0023 — Search Area: One Growing Circle, With Every Assumption Visible

- **Status:** Accepted
- **Date:** 2027-01-02
- **Sub-task:** 3.5.4 — Last known position and search area

## Context
When a flight is missing, the rescue coordinator first asks: where was it last, and where is it now? People in the water do not stay where they went in. The water moves them, and the wind pushes them through the water.

The method is the one of the IAMSAR Manual, Volume II. The manual is not free. These sources describe the same steps and were read for this record:

| Value | Used | Source |
|---|---|---|
| Error of the drift | 30 % of the drift | [US National SAR Supplement](https://www.gocivilairpatrol.com/media/cms/The_US_National_SAR_Supplement_to_t_533282DA5A7A6.pdf), glossary, "confidence factor", normally 0.3 |
| Total probable error | square root of the sum of the squares | same, glossary, "total probable error" |
| Water moved by the wind, at 55° N | 2.0 % of the wind, 46° to the right of it | same, Table G-1a, for a wind of 6 hours or more |
| First search | 1.1 × total probable error, about 50 % chance to find it | [The Theory of Search](https://navcen.uscg.gov/sites/default/files/pdf/Theory_of_Search.pdf), US Coast Guard, 3.3.6 and 3.3.7 |
| Leeway of an aviation life raft | 3.39 % of the wind, and up to 1.49 % to either side | Allen and Plourde 1999, as listed by [OpenDrift](https://raw.githubusercontent.com/OpenDrift/opendrift/master/opendrift/models/OBJECTPROP.DAT), `AVIATION-1` |
| Leeway of a person in the water | 0.96 %, and up to 0.54 % | same, `PIW-1`, unknown state |

**These values are our own assumptions.** No source was found for them:

| Value | Used | Why |
|---|---|---|
| Error of the last position, air picture | 1.5 NM | An engine failure at 2,000 ft ends about 1.3 NM further on, at a glide of 4:1 |
| Error of the last position, reported | 2.5 NM | The report is to the minute, and a minute is 2.3 NM at 140 kt |
| Error while the current is unknown | 1 kt | There is no source of current data in the project |
| Error of the searching aircraft | 0.1 NM | Satellite navigation |
| Speed of a helicopter that helps | 140 kt | |

## Decision
**Last known position:** the newest of three. A track of the same callsign, the last place that the crew reported, or a position that an operator has entered, for example from a distress beacon.

**It survives a restart.** The air picture is only in memory. So the newest position of each active flight is stored every second (`offshore_seen_position`), by the thread that already talks to the database. Another thread watches the air picture, so a database that hangs does not lose a position.

**Drift** = leeway (wind) + current (water), added as vectors. If nobody has entered the current, the water moved by the wind is used instead, and the error grows by 1 kt. An entered current contains that water already, so it is not added twice.

**Area:** a circle around the last position plus the drift.

```
total error = √( position error² + searching aircraft² + (drift error × hours)² )
radius      = 1.1 × total error + speed to the side of the wind × hours
```

Nobody knows whether a raft goes to the left or to the right of the wind. The manual draws a circle for each. We draw the one circle around both.

**What the circle does not know is written next to it.** An aircraft can fly on after its last position. The page states how far it could have come by the time of the missed call, and that the route must be searched too.

**Entries are kept:** wind, current, search object and position go to the append-only table `offshore_search`, with operator and time. An old screen cannot undo a newer entry.

**No wind, no circle.** Wind comes from the weather station, if it is less than an hour old. Invented weather counts only for simulated flights. Without wind the page asks for it.

**Helicopters in range** are those in the air picture that need 60 minutes or less at 140 kt. The missing one is left out by callsign and by address, and simulated and real ones never mix.

## Worked example
Last position 56° N 7° E at 10:00, from the air picture. Wind from 270° with 20 kt, current towards 000° with 0.5 kt, life raft.

1. Leeway 3.39 % of 20 kt = 0.678 kt to the east. Current 0.5 kt to the north.
2. Drift √(0.678² + 0.5²) = **0.842 kt** towards **054°**. Its error is 30 % = 0.253 kt.
3. To the side of the wind: 1.49 % of 20 kt = 0.298 kt.

| | 10 min | 30 min | 60 min |
|---|---|---|---|
| Drift | 0.14 NM | 0.42 NM | 0.84 NM |
| Drift error | 0.042 NM | 0.126 NM | 0.253 NM |
| Total error, √(1.5² + 0.1² + drift error²) | 1.504 NM | 1.509 NM | 1.524 NM |
| 1.1 × total error | 1.654 NM | 1.659 NM | 1.677 NM |
| To the side | 0.050 NM | 0.149 NM | 0.298 NM |
| **Radius** | **1.70 NM** | **1.81 NM** | **1.97 NM** |
| Centre | 56.0014° N 7.0034° E | 56.0042° N 7.0101° E | 56.0083° N 7.0201° E |

With an unknown current, the radius is 1.71, 1.90 and 2.31 NM. The screen rounds up to 0.1 NM.

## Rejected Options
- **Thousands of simulated drifting particles (OpenDrift, as in real rescue centres):** better, but needs forecasts of wind and current for the whole North Sea. It cannot be checked by hand.
- **A circle as large as the remaining fuel allows:** it holds the aircraft for certain, and after an hour it covers half the North Sea. Nobody can search that.
- **Guess where on the route the aircraft went down:** looks exact and is not. The coordinator can enter the position that they think is right.
- **A fixed current for the North Sea:** it turns with the tide every six hours. A wrong one moves the circle the wrong way. Unknown is stated as unknown.
- **Read the last position from `position_report`:** that table is filled from Kafka, and not with what this service shows.

## Consequences
- Training aid. A rescue centre uses its own tools.
- No published example with numbers was found. The worked example was calculated by hand from the formulas above, and apart from the program.
- The wind is the present one from a station on land, for the whole time of the drift. At sea it is often stronger. Enter the wind from a platform if there is one.
- The supplement gives its leeway formulas for wind up to 40 kt. In a storm, any such value is a guess.
- The values for a person are for an unknown state. In a survival suit, people drift up to twice as fast.
- The circle does not know the coast. If the last position is on land, it drifts over land.
- Nobody knows the fuel, the equipment or the crew of a helicopter in range. One on a base with its transponder off is not in the list.
- `offshore_seen_position` is overwritten on purpose. What is left after the flight is its last position.

## Traceability
- Feature 3.5, Sub-task 3.5.4, scenario S4 "Lost contact"
- Done when "the area matches a worked example at 10, 30 and 60 minutes": `SearchRulesTest`
- Appears with the alarm, survives a restart and a database outage, rule 6: `OffshoreSearchServiceTest`, `JdbcOffshoreFlightLogTest`
- On the page and the globe: `SearchAreaPanel.test.tsx`, `offshore.spec.ts`
- `HT-OFF-03`, no names in the new tables: `JdbcOffshoreFlightLogTest`
- Operation: [Offshore Flights Runbook](../runbooks/offshore-flights.md)
