# Offshore Flights Runbook

File the plan of an offshore flight, record its take-off and arrival (Sub-Task 3.5.1), follow it on the way (Sub-Task 3.5.2), react when it is missing (Sub-Task 3.5.3), see where and how to search (Sub-Tasks 3.5.4 and 3.5.5), and hand over to the next shift (Sub-Task 3.5.6). Why it works this way: [ADR-0020](../adr/0020-offshore-flight-record.md), [ADR-0021](../adr/0021-offshore-progress-monitoring.md), [ADR-0022](../adr/0022-offshore-alerting-phases.md), [ADR-0023](../adr/0023-search-area.md), [ADR-0024](../adr/0024-search-patterns.md) and [ADR-0025](../adr/0025-log-and-handover.md).

> **Training only. It does not call a rescue service.** If a real flight is missing, follow the real procedures.

## Use
Open **Offshore**. Your user name is recorded with every step. All times are UTC, for example `2027-01-02 14:30`.

1. **New plan:** callsign, LIVE or SIMULATED, planned departure and the route. Choose a known place, or type name and position. For each stop, enter the minutes after the first take-off. The last stop is the destination.
2. **Endurance and number on board** may stay empty at first. Count the crew too. **Never enter names**, also not as the name of a place (`HT-OFF-03`). With the cruise airspeed, the page also shows the point of no return.
3. **Record take-off** works once both are known. The flight is ACTIVE, and all ETAs follow the real take-off.
4. Enter every call as a **report**, see below.
5. **Change plan** works during the flight as well: another route, or people who got off at a helideck. For a new ETA, record a report with the new estimate. After refuelling, enter the new total, counted from the first take-off: 64 minutes flown plus 150 minutes of fuel is 214.
6. **Arrived at …** closes the flight. It stays in the list for 24 hours, and in the database for good.

`[!] Needs fuel on the way` means that the endurance ends before a later landing.

## Follow a flight
**Next call** counts down to the call that is due next, by the clock of the server. After that it shows `[!] OVERDUE`.

| Situation | Expected |
|---|---|
| 20 minutes or less between two points | The next point, at its ETA |
| More than 20 minutes | "Operations normal" 15 minutes after the last report, or the next point if it comes first |
| Radar service | Only the next landing |
| On a helideck | The take-off, at the latest at the ETA of the next place |

Choose what the crew said, and enter the time **when it happened**. If they gave a new estimate, enter it too. All later ETAs move with it. Radar service counts only if an air traffic controller has told the crew "radar contact". A track on our screen is not radar service.

**Air picture** compares the crew's estimate with the track of the same callsign. At more than 2 minutes difference, ask the crew for a new estimate.

**Point of no return:** until then, the aircraft can return to the place of its last take-off and land with 30 minutes of fuel. Training aid only: the crew calculates its own.

## When a flight is missing
Every page shows **Offshore alerting**. `[ON]` means that the flights are watched. A missing flight appears there, with a sound that repeats until somebody acknowledges it. Each phase has to be acknowledged again.

| Phase | En route, after the missed call | After a missed arrival message |
|---|---|---|
| UNCERTAINTY (INCERFA) | 3 min, or at once after an unanswered call | 5 min |
| ALERT (ALERFA) | 3 min | 5 min |
| DISTRESS (DETRESFA) | 10 min, or when the fuel ends | 10 min, or when the fuel ends |

1. Click once on the page after opening it, or the browser blocks the sound.
2. Call the aircraft. Nobody answers: record **Called, but no answer**.
3. Ask others: the helideck, the radio operator, air traffic control.
4. Somebody has seen or heard it, and there is no doubt: record **Safe without doubt**, with a new estimate. This ends the phase.
5. Otherwise the next phase starts by itself. The line has the number on board and the missing call.

**Acknowledging stops the sound, not the phase.** While an aircraft is missing, a later ETA or more fuel in the plan is refused, because it would put off the alarm. Record a report first.

| Message | Do |
|---|---|
| `[ERROR] Nobody watches the offshore flights` | The backend does not answer, or has stopped judging. Follow the flights on paper, and look at its log. |
| `[ERROR] The record of the flights does not answer` | Alarms still start, but reports cannot be entered. Check the database: [local start-up](local-startup.md). |

## Where to search
With the alarm, the flight shows a **Search area**, and **3D Globe** draws it. **Show** moves the camera there.

| On the globe | Meaning |
|---|---|
| White dot | The last known position |
| Filled circle, solid edge | The first search area now |
| Dashed circles | The same in 10, 30 and 60 minutes, for a helicopter that is still on its way |

1. Read the **last position** and how old it is. **It may have flown on** means that the aircraft could be far outside the circles. Search the planned route too.
2. Open **Enter wind, current or a better position**:
   - **Wind:** the one of a platform is better than the one of the weather station on land. Enter where it comes **from**.
   - **Current:** all the movement of the water together, from a tidal atlas or a forecast. Enter where it goes **towards**. Without it the area is larger.
   - **Position:** from a distress beacon, a ship or a helideck. It counts only if it is newer than the last known one. The error is how far it may be wrong.
   - **Looking for:** the wind pushes a raft more than three times as fast as a person.
3. **Record conditions** replaces the last entry. An empty field is unknown again. Every entry is kept.
4. **Helicopters in range** are sorted by distance. The minutes are for 140 kt. Ask each one for its fuel and equipment.

`[!] Unknown. Enter it, or no area can be calculated` means that no weather station has sent a wind within the last hour.

By design, the first search finds them in about half of the cases. If it does not, search again with a larger area.

With `HELITRACK_SIM_SPEED_MULTIPLIER` above 1, simulated aircraft are ahead of the clock, and so is their last position. Use 1 to practise a search.

## How to search
Under the search area, choose a **search pattern** for the helicopter.

| Pattern | Use it when |
|---|---|
| Expanding square | The area is small, and the position is known within close limits |
| Parallel track | The area is large, and the position is only approximate |
| Sector search | The area is small, and the position is known well |

1. **Start of the search:** when the helicopter will be there. Look at its minutes under **Helicopters in range**.
2. **Track spacing:** ask the crew. It is how wide a strip they can search in one pass. For a helicopter at 500 ft with 10 NM visibility, the US National SAR Supplement, Table G-6, has 2.7 NM for a raft for six, and only 0.1 NM for a person in the water, or four times as much with a life jacket. Wind, waves and tired eyes make it smaller (G.5 and G.6).
3. **Search speed:** over the ground.
4. **Calculate pattern.** Compare the minutes with the fuel. The larger number includes turns and a closer look at something.
5. **Download GPX** and send the file to the crew. Most navigation programs read it as a route. `CSP` is the start, and point `03` is the end of leg 3. Courses are true, not magnetic.

| Message | Do |
|---|---|
| `[!] It reaches … NM from the centre` | The sector search is too small for the area. Take a larger track spacing if the crew can see that far, or another pattern |
| `[!] The last position or the conditions have changed` | Calculate again, and tell the crew that the old file is not valid |
| `This track spacing needs … legs` | No helicopter can fly that. Take a larger one |
| `There is no search area` | The flight is not missing any more, or the wind is unknown |

The program does not know wind turbines, airspace or the other helicopters in the area. The crew checks the pattern before it flies.

## Hand over to the next shift
**Log and handover** is below the list of flights. It shows everything since the last handover: plans, calls, phases, acknowledgements, search entries and notes.

1. **Write a note** for what the program cannot know, for example a phone call, or which crew has got which search pattern. **Never enter names of people on board** (`HT-OFF-03`). A note cannot be changed or deleted. To correct one, write another.
2. Enter who takes over, and the remarks. Then **Hand over**.
3. Open the report under **Reports**, and read it together. Missing flights come first. The report is for the time of the handover; the page shows the present.

The report is made from the log with each download. It always says the same, also after a restart. There is no file to back up, only the database.

If a flight has "No position from the air picture in the log", look at the globe: the log may not have got it yet.

To get a report without the page:

```bash
TOKEN=$(infra/scripts/get-token.sh)   # From the root of the repository, as operator. See sign-in.md
curl -o handover.pdf -H "Authorization: Bearer $TOKEN" http://127.0.0.1:8080/api/v1/offshore-log/handovers/1/report.pdf
```

## Metrics

```bash
TOKEN=$(infra/scripts/get-token.sh)   # From the root of the repository, as administrator. See sign-in.md
curl -s -H "Authorization: Bearer $TOKEN" http://127.0.0.1:8080/actuator/metrics/helitrack.offshore.flights.active
curl -s -H "Authorization: Bearer $TOKEN" 'http://127.0.0.1:8080/actuator/metrics/helitrack.offshore.flights.phase?tag=phase:DISTRESS'
```

## Settings
| Variable | Default | Meaning |
|---|---|---|
| `HELITRACK_OFFSHORE_LONG_LEG` | `PT20M` | With more time between points, operations-normal calls are due |
| `HELITRACK_OFFSHORE_OPERATIONS_NORMAL_AFTER` | `PT15M` | Time from the last report to such a call |
| `HELITRACK_OFFSHORE_FINAL_RESERVE` | `PT30M` | Fuel left after the return |
| `HELITRACK_OFFSHORE_ESTIMATE_TOLERANCE` | `PT2M` | Difference that needs a new estimate |
| `HELITRACK_OFFSHORE_EN_ROUTE_UNCERTAINTY_AFTER` | `PT3M` | From a missed call to the phase |
| `HELITRACK_OFFSHORE_EN_ROUTE_ALERT_AFTER` | `PT3M` | |
| `HELITRACK_OFFSHORE_EN_ROUTE_DISTRESS_AFTER` | `PT10M` | |
| `HELITRACK_OFFSHORE_LANDING_UNCERTAINTY_AFTER` | `PT5M` | From the ETA to the phase, without an arrival message |
| `HELITRACK_OFFSHORE_LANDING_ALERT_AFTER` | `PT5M` | |
| `HELITRACK_OFFSHORE_LANDING_DISTRESS_AFTER` | `PT10M` | |
| `HELITRACK_SEARCH_RAFT_DOWNWIND`, `…_CROSSWIND` | `3.39`, `1.49` | Drift of a raft with the wind and to its side, in percent of the wind speed |
| `HELITRACK_SEARCH_PERSON_DOWNWIND`, `…_CROSSWIND` | `0.96`, `0.54` | The same for a person |
| `HELITRACK_SEARCH_WIND_CURRENT`, `…_DEGREES` | `2.0`, `46` | Water moved by the wind: percent of it, and degrees to the right |
| `HELITRACK_SEARCH_UNKNOWN_CURRENT_KT` | `1.0` | Error while the current is unknown |
| `HELITRACK_SEARCH_DRIFT_ERROR` | `30` | Error of the drift, in percent |
| `HELITRACK_SEARCH_SEARCHER_ERROR_NM` | `0.1` | Error of the searching aircraft |
| `HELITRACK_SEARCH_FIRST_FACTOR` | `1.1` | Size of the first search, in total probable errors |
| `HELITRACK_SEARCH_TRACKED_ERROR_NM` | `1.5` | Error of a last position from the air picture |
| `HELITRACK_SEARCH_REPORTED_ERROR_NM` | `2.5` | Error of one that the crew has reported |
| `HELITRACK_SEARCH_HELICOPTER_KT`, `…_RANGE` | `140`, `PT60M` | Speed of a helicopter that helps, and its longest flight |

The first two and the phases come from AIP Denmark ENR 1.1, 8.3.1 and 8.4. Compare them with each new amendment: the list of pages in GEN 0.4 has the date of page ENR 1.1 - 2. It was `25 JAN 24` in AIRAC AMDT 12/26. If the date is another one, read the page again.

`HELITRACK_HELIDECKS="Name latitude longitude; …"` fills the list of helidecks. The terrain warnings use the same setting, see [their runbook](terrain-warnings.md). Take positions from the current Danish AIP. Its list may not be copied into this repository.

## If a step is refused
| Code | Meaning | Do |
|---|---|---|
| `HT_INVALID_FLIGHT_PLAN` | The input is wrong. The text says what. | Often latitude and longitude are swapped, or minutes are missing a digit. "The estimate has passed": report the missed point first, or ask for a new estimate. |
| `HT_FLIGHT_STEP_REFUSED` | Something is missing, or the step does not fit, for example another flight with this callsign is active. | Enter what is missing, or the arrival of the other flight. |
| `HT_FLIGHT_CHANGED` | A colleague was faster. | Close the form, select the flight again and look at the change. |
| `HT_FLIGHT_NOT_FOUND` | There is no such flight. | Reload the page. |
| `HT_INVALID_LOG_ENTRY` | A note or handover is not complete, or too long. The text says what. | The same person cannot hand over and take over. |
| `HT_HANDOVER_CHANGED` | Somebody else has handed over while you were typing. | Look at the new handover. Press the button again only if your shift ends too. |
| `HT_HANDOVER_NOT_FOUND` | There is no such handover. | Reload the page. |
| `HT_FLIGHT_LOG_UNAVAILABLE` | The database does not answer. Nothing was changed. | Keep the flight on paper, and check the database: [local start-up](local-startup.md). |

## Read the record
Every version is kept. The backend also logs each one: `Offshore flight SIMSHU1 [SIMULATED] is ACTIVE, version 3, by op-7`.

```bash
docker compose exec postgres psql -U postgres -d helitrack -c \
  "SELECT callsign, version, status, report, last_report_at, people_on_board, changed_by, changed_at
   FROM helitrack.offshore_flight ORDER BY flight_id, version;"
```

The phases that have started, and when the service noticed them:

```bash
docker compose exec postgres psql -U postgres -d helitrack -c \
  "SELECT f.callsign, p.phase, p.cause, p.expected_at, p.started_at, p.noticed_at
   FROM helitrack.offshore_phase p JOIN helitrack.offshore_flight f USING (flight_id, version)
   ORDER BY p.started_at, p.phase;"
```

The last position of each flight, and what was entered for a search:

```bash
docker compose exec postgres psql -U postgres -d helitrack \
  -c "SELECT * FROM helitrack.offshore_seen_position ORDER BY seen_at;" \
  -c "SELECT * FROM helitrack.offshore_search ORDER BY flight_id, entry;"
```

## Check the rule
```bash
cd backend && ./mvnw test -Dtest='Offshore*Test,FlightMonitorTest,Search*Test,JdbcOffshoreFlightLogTest,HandoverReportTest,ShiftLogControllerTest' -Djacoco.skip=true
```
