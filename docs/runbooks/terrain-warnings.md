# Terrain Warnings Runbook

How to switch the terrain warnings on, read them, and try them out (Sub-Tasks 3.4.3 to 3.4.5). The rules and their limits are in [ADR-0017](../adr/0017-terrain-warnings.md) for land and [ADR-0018](../adr/0018-offshore-warnings.md) for the North Sea.

> **Training project. The alerts are advisory and not for navigation** (`HT-TWS-03`).

## Switch it on
Build the terrain grid first ([Elevation Data Runbook](elevation-data.md)). Then, from `backend/`:

```bash
HELITRACK_TERRAIN_DIRECTORY=../data/terrain java -jar target/helitrack-backend-0.1.0-SNAPSHOT.jar
```

Without the setting, only the open North Sea and wind turbines are checked, and the bar says `[NORTH SEA ONLY]`. With it, the backend stops at the start if the directory is missing, has no terrain, or a file is damaged.

### Offshore
Two more settings matter for flights to platforms:

| Setting | Why |
|---|---|
| `HELITRACK_WEATHER_SOURCE=dmi` | Real wind for real aircraft. Without it, a loss of airspeed is not noticed. Simulated aircraft need the default `local`. |
| `HELITRACK_HELIDECKS="Name latitude longitude; …"` | Near these, a loss of airspeed is noticed earlier. Take the positions from the current Danish AIP. A mistake stops the backend at the start. |

## What you see
One bar on every page:

```text
Terrain warnings [ON] 11 of 12 airborne aircraft watched · Advisory only, not for navigation
▲  CAUTION SIMTWS1 [SIMULATED] · Ground of 492 ft ahead, 35 s left. ...
▲▲ WARNING SIMTWS1 [SIMULATED] · Ground of 492 ft ahead, 20 s left. ...
```

- **CAUTION:** look at the aircraft now, and prepare to call it.
- **WARNING:** call the crew now.
- The sentence says what was found when the alert was raised. `Now:` counts on.
- **Acknowledge** means "I have seen it". Your user name is recorded. It does not end the danger.
- **Clear** appears when the danger seems to be over, or when there is no current data. Confirm with the crew first. If the danger is still there, the alert comes back with a new number.

Aircraft that are not watched are listed with the reason:

| Reason | Meaning |
|---|---|
| ground height unknown below or ahead | The grid does not cover the area. Sea without data counts too, except for the open North Sea west of Jutland. |
| last position or height too old | Nothing for more than 20 s. Usual with OpenSky, which is asked every 30 s. |
| no height above sea level | No current regional pressure for the pressure altitude, and no satellite height. For real aircraft this needs `HELITRACK_WEATHER_SOURCE=dmi`. |
| climb or sink rate not reported | The aircraft does not send it. |
| wind unknown, so a loss of airspeed is not noticed | Only over the North Sea. The sink rate is still checked. Set the weather source, see above. |

## Try it
The scenario `high-ground-descent` flies towards Ejer Bavnehøj (171 m). It needs a terrain grid that covers the hill.

```bash
HELITRACK_TERRAIN_DIRECTORY=../data/terrain HELITRACK_SIMULATOR_SCENARIOS=high-ground-descent \
  java -jar target/helitrack-backend-0.1.0-SNAPSHOT.jar
```

```bash
TOKEN=$(infra/scripts/get-token.sh)   # From the root of the repository, see sign-in.md
curl -s -H "Authorization: Bearer $TOKEN" http://127.0.0.1:8080/api/v1/terrain-warnings
```

The scenario `platform-approaches` needs no terrain. Of two aircraft on the way to an invented platform, `SIMOFF1` lands normally and stays silent. `SIMOFF2` loses its airspeed and sinks faster and faster into the sea. The caution comes about six minutes after the start, the warning some ten seconds later. The simulator loses messages now and then, which can swallow the caution.

```bash
HELITRACK_HELIDECKS="SIM-DECK 56.00 7.70" HELITRACK_SIMULATOR_SCENARIOS=platform-approaches \
  java -jar target/helitrack-backend-0.1.0-SNAPSHOT.jar
```

Simulated flights know nothing about the real ground. With real terrain, the other scenarios may raise alerts where their invented route is too low.

## How often does it alert for nothing?
The [published table](../verification/terrain-nuisance-rate.md) has the rate for the present limits: **1.61 alerts per flight hour**, measured with real flights.

The running backend counts as well, from its start on:

```bash
TOKEN=$(infra/scripts/get-token.sh)   # From the root of the repository, as administrator. See sign-in.md
curl -s -H "Authorization: Bearer $TOKEN" 'http://127.0.0.1:8080/actuator/metrics/helitrack.terrain.alerts?tag=provenance:LIVE'
curl -s -H "Authorization: Bearer $TOKEN" 'http://127.0.0.1:8080/actuator/metrics/helitrack.terrain.hours.watched?tag=provenance:LIVE'
```

Divide the first by the second. Add `&tag=kind:SINK_RATE` or `&tag=level:WARNING` to see one kind or level. These are all alerts. Whether one needed action, only you can say. Wait for at least 20 flight hours before you compare: with few alerts, chance decides.

## Change a limit
The build fails after any change of a limit until the new rate is published. Use this:

**1. Get the data, once.** About 10 minutes, 2 GB. Git ignores `data/`. The recordings show what real people did: never commit or share them.

```bash
pip install rasterio==1.4.3 numpy crc32c
python3 infra/scripts/fetch-coarse-terrain.py data/coarse-terrain
python3 infra/scripts/fetch-recorded-traffic.py data/recordings \
  2026-03-01 2026-04-01 2026-05-01 2026-06-01 2026-07-01 \
  2026-08-01 2026-09-01 2026-10-01 2026-11-01 2026-12-01
```

**2. Change the limit, measure, and publish.** This adds a row to the table, in less than a minute:

```bash
cd backend
./mvnw test -Dtest='TerrainNuisanceRateTest#publish' -Djacoco.skip=true \
  -Dhelitrack.recordings=../data/recordings -Dhelitrack.terrain=../data/coarse-terrain
```

**3. Compare the new row with the one before.** Keep the change only if both "dangerous flights" columns stay about the same. Otherwise undo it: fewer alerts that come too late are no gain.

**4. Describe the change** in the new row, in place of `(describe the change)`, and run the whole test. Commit the code and the table together. Update [ADR-0017](../adr/0017-terrain-warnings.md) or [ADR-0018](../adr/0018-offshore-warnings.md).

Rows are comparable only with the same days and the same terrain. With other data, measure the limits before your change as well, and say so in both rows.

## Questions
| Question | Answer |
|---|---|
| When did a warning start and end? | Search the backend log for `TERRAIN`, `SINK_RATE`, `OBSTACLE`, `AIRSPEED` or `LOW_HEIGHT`, or for the alert number. |
| "Terrain warnings are not available" | The backend does not answer, or has made no new round for 5 s. Nothing is watched. |
| "Wind turbines not available" | The list could not be read from the database. The backend keeps trying. |
| `There are no terrain files in …` or `Damaged …` at the start | Check the directory, or build the grid again. |
| The build fails with "A limit or a rule of the terrain warnings has changed" | See [Change a limit](#change-a-limit). |
| An aircraft is low and there is no warning | See the limits in the ADR: a landing, a hover, or an obstacle that is not in the data. |
