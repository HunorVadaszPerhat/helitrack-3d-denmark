# ADR 0017 — Terrain Warnings: Rising Ground Far Ahead, Sink Rate Close By

- **Status:** Accepted
- **Date:** 2027-01-01
- **Sub-task:** 3.4.3 — Caution and warning (`HT-TWS-01`, `HT-TWS-03`)

## Context
A helicopter that flies into the ground under control usually does so because nobody noticed. We know the ground ([ADR-0015](0015-elevation-grid.md)) and where the aircraft may soon be ([ADR-0016](0016-look-ahead-volume.md)). What is missing is the decision when to speak.

Two things make it hard:

- **Nearly every flight ends on the ground, on purpose.** A warning at every landing would be ignored within a day.
- **We sit on the ground.** A warning in the cockpit reaches the pilot at once. Ours has to go through the data delay, a controller and a radio call, and then the crew has to react. We assume 20 seconds for all of that.

## Decision
`TerrainRule` asks separate questions, and reduces each to the **seconds that are left**:

| Kind | Question | Why |
|---|---|---|
| Terrain | Does the ground ahead **rise** into the path? | Never intended, so it is asked far ahead. "Rising" means more than 15 m above the ground below the aircraft, or above the nearby aerodrome. |
| Sink rate | Does it sink too fast for its height above the ground below? | Every landing meets level ground, so this looks only a short time ahead. |
| Obstacle | Does a wind turbine ahead stand in the path? | As terrain. An approved hoist exception is left out. |

The limits depend on the phase of flight:

| Phase | When | Terrain and obstacle: caution / warning | Clearance | Sink rate counts from |
|---|---|---|---|---|
| Cruise | 80 kt or more, and more than 5 km from an aerodrome | 40 s / 20 s | 30 m | 300 ft/min |
| Landing | Everything between | 20 s / 10 s | 10 m | 1,000 ft/min |
| Hover | Below 40 kt | none | none | 1,500 ft/min |

Sink rate has the limits 20 s and 10 s in every phase. The clearance is never more than half the present height above ground, so that low flying as such is silent. A descent is expected to level off after 25 s.

`TerrainWarningService` applies the rule to every airborne aircraft once a second:

- **Two reports must agree**, or the danger must last 3 s, before anything is raised.
- **The caution comes first** (`HT-TWS-01`). A warning without one is raised only if less time than the warning limit was left at once. The warning is an alert of its own and closes the caution, so both times stay on record.
- **It ends by itself** after 10 quiet seconds, but only if the aircraft states a good integrity of its position. Otherwise an operator has to confirm.
- **Missing data never ends a warning.** An aircraft that disappears below radar cover may have crashed.
- **No height is guessed.** The height is the pressure altitude corrected with the regional QNH, else the satellite height. Without either, the aircraft is listed as not watched, with the reason.

The interface shows a bar on every page. It says that the warnings are advisory and not for navigation (`HT-TWS-03`), whether they work, and how many aircraft are watched.

All limits are our own choice. Sub-task 3.4.5 measured them with real flights and changed two of them, see [ADR-0019](0019-nuisance-tuning.md). The tables here show the present ones.

## Rejected Options
- **Limits from a certified cockpit system:** made for a pilot who reacts at once. Here they would come too late. We could also not read any such document, so we claim no likeness.
- **One question, "does the path meet the ground?":** tried first. It raised a caution in every normal descent.
- **Silence near aerodromes:** simple, but many accidents happen there. Rising ground still counts.
- **Warn on terrain below 40 kt:** helicopters land on hills and hover next to obstacles on purpose.
- **Use uncorrected pressure altitude when no QNH is known:** at 990 hPa the aircraft is about 190 m lower than it says.
- **Run without terrain when the files are missing or damaged:** whoever set the directory would believe they were protected. The backend does not start instead.

## Consequences
- A slow descent into level ground looks like a landing and stays silent below 80 kt or near an aerodrome, unless it is faster than 1,000 ft/min, or 1,500 ft/min below 40 kt.
- Only offshore wind turbines are known as obstacles. The terrain has no buildings, trees, masts or onshore turbines.
- We know the ground speed, not the airspeed. Over the open North Sea other rules apply, see [ADR-0018](0018-offshore-warnings.md).
- Until Sub-task 3.4.4, the height of real aircraft was corrected with invented pressure if no real weather source was set. Such aircraft now need a satellite height.
- The vertical rate now travels with every report, but is not stored in the database, so stored flights cannot be replayed through the warnings.
- The regional pressure used to be read only once, at the start. After an hour no height could be corrected any more. It is now refreshed every 10 minutes.
- OpenSky is asked every 30 s and states no integrity. Its aircraft are not watched for part of the time, and an operator has to close their warnings.
- There is no sound yet.
- How often false alerts come: see the [nuisance rate](../verification/terrain-nuisance-rate.md).

## Traceability
- Feature 3.4, Sub-task 3.4.3
- `HT-TWS-01` (Test): `TerrainWarningServiceTest`, `TerrainWarningScenarioTest`
- `HT-TWS-03` (Inspection): `TerrainWarnings.test.tsx`, `terrain-warnings.spec.ts`
- Operation: [Terrain Warnings Runbook](../runbooks/terrain-warnings.md)
