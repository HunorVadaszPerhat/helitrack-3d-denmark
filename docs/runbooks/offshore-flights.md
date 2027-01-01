# Offshore Flights Runbook

File the plan of an offshore flight, record its take-off and arrival (Sub-Task 3.5.1). Why it works this way: [ADR-0020](../adr/0020-offshore-flight-record.md).

> **Training only. This list alerts nobody yet.** If a real flight is overdue, follow the real procedures.

## Use
Open **Offshore** and enter the operator. All times are UTC, for example `2027-01-02 14:30`.

1. **New plan:** callsign, LIVE or SIMULATED, planned departure and the route. Choose a known place, or type name and position. For each stop, enter the minutes after the first take-off. The last stop is the destination.
2. **Endurance and number on board** may stay empty at first. Count the crew too. **Never enter names**, also not as the name of a place (`HT-OFF-03`).
3. **Record take-off** works once both are known. The flight is ACTIVE, and all ETAs follow the real take-off.
4. **Change plan** works during the flight as well: a new ETA, or people who got off at a helideck. After refuelling, enter the new total, counted from the first take-off: 64 minutes flown plus 150 minutes of fuel is 214.
5. **Record arrival** closes the flight. It stays in the list for 24 hours, and in the database for good.

`[!] Needs fuel on the way` means that the endurance ends before a later landing.

## Settings
`HELITRACK_HELIDECKS="Name latitude longitude; …"` fills the list of helidecks. The terrain warnings use the same setting, see [their runbook](terrain-warnings.md). Take positions from the current Danish AIP. Its list may not be copied into this repository.

## If a step is refused
| Code | Meaning | Do |
|---|---|---|
| `HT_INVALID_FLIGHT_PLAN` | The input is wrong. The text says what. | Often latitude and longitude are swapped, or minutes are missing a digit. |
| `HT_FLIGHT_STEP_REFUSED` | Something is missing, or the step does not fit, for example another flight with this callsign is active. | Enter what is missing, or the arrival of the other flight. |
| `HT_FLIGHT_CHANGED` | A colleague was faster. | Close the form, select the flight again and look at the change. |
| `HT_FLIGHT_NOT_FOUND` | There is no such flight. | Reload the page. |
| `HT_FLIGHT_LOG_UNAVAILABLE` | The database does not answer. Nothing was changed. | Keep the flight on paper, and check the database: [local start-up](local-startup.md). |

## Read the record
Every version is kept. The backend also logs each one: `Offshore flight SIMSHU1 [SIMULATED] is ACTIVE, version 3, by op-7`.

```bash
docker compose exec postgres psql -U postgres -d helitrack -c \
  "SELECT callsign, version, status, endurance_minutes, people_on_board, departed_at, changed_by, changed_at
   FROM helitrack.offshore_flight ORDER BY flight_id, version;"
```

## Check the rule
```bash
cd backend && ./mvnw test -Dtest='OffshoreFlight*Test,JdbcOffshoreFlightLogTest' -Djacoco.skip=true
```
