# Offshore Flights Runbook

File the plan of an offshore flight, record its take-off and arrival (Sub-Task 3.5.1), and follow it on the way (Sub-Task 3.5.2). Why it works this way: [ADR-0020](../adr/0020-offshore-flight-record.md) and [ADR-0021](../adr/0021-offshore-progress-monitoring.md).

> **Training only. This list alerts nobody yet.** Overdue calls are shown, but nothing sounds. If a real flight is overdue, follow the real procedures.

## Use
Open **Offshore** and enter the operator. All times are UTC, for example `2027-01-02 14:30`.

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

## Settings
| Variable | Default | Meaning |
|---|---|---|
| `HELITRACK_OFFSHORE_LONG_LEG` | `PT20M` | With more time between points, operations-normal calls are due |
| `HELITRACK_OFFSHORE_OPERATIONS_NORMAL_AFTER` | `PT15M` | Time from the last report to such a call |
| `HELITRACK_OFFSHORE_FINAL_RESERVE` | `PT30M` | Fuel left after the return |
| `HELITRACK_OFFSHORE_ESTIMATE_TOLERANCE` | `PT2M` | Difference that needs a new estimate |

The first two come from AIP Denmark ENR 1.1, 8.3.1. Compare them with each new amendment.

`HELITRACK_HELIDECKS="Name latitude longitude; …"` fills the list of helidecks. The terrain warnings use the same setting, see [their runbook](terrain-warnings.md). Take positions from the current Danish AIP. Its list may not be copied into this repository.

## If a step is refused
| Code | Meaning | Do |
|---|---|---|
| `HT_INVALID_FLIGHT_PLAN` | The input is wrong. The text says what. | Often latitude and longitude are swapped, or minutes are missing a digit. "The estimate has passed": report the missed point first, or ask for a new estimate. |
| `HT_FLIGHT_STEP_REFUSED` | Something is missing, or the step does not fit, for example another flight with this callsign is active. | Enter what is missing, or the arrival of the other flight. |
| `HT_FLIGHT_CHANGED` | A colleague was faster. | Close the form, select the flight again and look at the change. |
| `HT_FLIGHT_NOT_FOUND` | There is no such flight. | Reload the page. |
| `HT_FLIGHT_LOG_UNAVAILABLE` | The database does not answer. Nothing was changed. | Keep the flight on paper, and check the database: [local start-up](local-startup.md). |

## Read the record
Every version is kept. The backend also logs each one: `Offshore flight SIMSHU1 [SIMULATED] is ACTIVE, version 3, by op-7`.

```bash
docker compose exec postgres psql -U postgres -d helitrack -c \
  "SELECT callsign, version, status, report, last_report_at, people_on_board, changed_by, changed_at
   FROM helitrack.offshore_flight ORDER BY flight_id, version;"
```

## Check the rule
```bash
cd backend && ./mvnw test -Dtest='Offshore*Test,FlightMonitorTest,JdbcOffshoreFlightLogTest' -Djacoco.skip=true
```
