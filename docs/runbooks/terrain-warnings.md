# Terrain Warnings Runbook

How to switch the terrain warnings on, read them, and try them out (Sub-Task 3.4.3). The rules and their limits are in [ADR-0017](../adr/0017-terrain-warnings.md).

> **Training project. The alerts are advisory and not for navigation** (`HT-TWS-03`).

## Switch it on
Build the terrain grid first ([Elevation Data Runbook](elevation-data.md)). Then, from `backend/`:

```bash
HELITRACK_TERRAIN_DIRECTORY=../data/terrain java -jar target/helitrack-backend-0.1.0-SNAPSHOT.jar
```

Without the setting, the backend runs and checks wind turbines only. With it, the backend stops at the start if the directory is missing, has no terrain, or a file is damaged.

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
- **Acknowledge** means "I have seen it". It needs your operator ID and does not end the danger.
- **Clear** appears when the danger seems to be over, or when there is no current data. Confirm with the crew first. If the danger is still there, the alert comes back with a new number.

Aircraft that are not watched are listed with the reason:

| Reason | Meaning |
|---|---|
| ground height unknown below or ahead | The grid does not cover the area. Open sea without data counts too. |
| last position or height too old | Nothing for more than 20 s. Usual with OpenSky, which is asked every 30 s. |
| no height above sea level | No current regional pressure for the pressure altitude, and no satellite height. |
| climb or sink rate not reported | The aircraft does not send it. |

## Try it
The scenario `high-ground-descent` flies towards Ejer Bavnehøj (171 m). It needs a terrain grid that covers the hill.

```bash
HELITRACK_TERRAIN_DIRECTORY=../data/terrain HELITRACK_SIMULATOR_SCENARIOS=high-ground-descent \
  java -jar target/helitrack-backend-0.1.0-SNAPSHOT.jar
```

```bash
curl -s http://localhost:8080/api/v1/terrain-warnings
```

Simulated flights know nothing about the real ground. With real terrain, the other scenarios may raise alerts where their invented route is too low.

## Questions
| Question | Answer |
|---|---|
| When did a warning start and end? | Search the backend log for `TERRAIN`, `SINK_RATE` or `OBSTACLE`, or for the alert number. |
| "Terrain warnings are not available" | The backend does not answer, or has made no new round for 5 s. Nothing is watched. |
| "Wind turbines not available" | The list could not be read from the database. The backend keeps trying. |
| `There are no terrain files in …` or `Damaged …` at the start | Check the directory, or build the grid again. |
| An aircraft is low and there is no warning | See the limits in the ADR: a landing, a hover, or an obstacle that is not in the data. |
