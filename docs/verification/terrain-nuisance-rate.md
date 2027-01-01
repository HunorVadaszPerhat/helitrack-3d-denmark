# Nuisance Rate of the Terrain Warnings — Sub-Task 3.4.5

**Question:** how many alerts per flight hour needed no action, and what does a change of the limits cost in dangerous flights?  
**Rule:** every change of a limit adds a row here. `TerrainNuisanceRateTest` fails in the pipeline until that has been done. How to do it: [Terrain Warnings Runbook](../runbooks/terrain-warnings.md#change-a-limit).

<!-- history -->
| Limits | Change | Real flights: alerts | Per flight hour | Dangerous flights: less than 20 s | Less than 10 s | Simulated flights: alerts |
|---|---|---:|---:|---:|---:|---:|
| `1ceb5f` | Limits of Sub-Tasks 3.4.3 and 3.4.4 | 253 in 130 h | **1.95** | 644 of 4,735 (13.6%) | 173 of 4,735 (3.7%) | 12 in 19.2 h |
| `ed9677` | A descent is expected to last 25 s, not 30 s. In the hover, sink rate counts from 1,500 ft/min, not 1,000 | 209 in 130 h | **1.61** | 654 of 4,735 (13.8%) | 175 of 4,735 (3.7%) | 12 in 19.2 h |
<!-- end -->

- **Limits:** a fingerprint of the list at the end of this page.
- **Real flights:** 589 recorded helicopter flights over Denmark, on the first day of ten months of 2026. Nobody crashed, so every alert counts as a nuisance. Cautions and warnings count separately. Only the 130 hours in which the system could watch count.
- **Dangerous flights:** parts of the same flights, changed so that they end in the ground: flown too low, or sinking at 1,000 or 2,000 ft/min without stopping. The columns count those with less than 20 s or 10 s between the first alert and the impact, or with no alert at all. Without them, the best limits would be the ones that never alert.
- **Simulated flights:** the five built-in scenarios over invented hills. Their routes contain landings at 1,200 to 1,400 ft/min, which cause the alerts. The pipeline repeats this part every time.

## Was it tuned to these days only?

The limits were chosen on five of the days. The other five were kept apart:

| Days | Alerts per flight hour: before | after | Less than 20 s: before | after | Less than 10 s: before | after |
|---|---:|---:|---:|---:|---:|---:|
| Used for the choice | 1.77 | 1.37 | 284 of 2,139 | 289 of 2,139 | 72 of 2,139 | 72 of 2,139 |
| Kept apart | 2.09 | 1.81 | 360 of 2,596 | 365 of 2,596 | 101 of 2,596 | 103 of 2,596 |

The gain on the days kept apart is smaller, 13% instead of 23%. **Expect the smaller one.** These days were looked at twice: an earlier choice with shorter limits was also measured on them. It was rejected because of its late alerts, see [ADR-0019](../adr/0019-nuisance-tuning.md).

## What the remaining 209 alerts are

| What the aircraft did in the next two minutes | Alerts |
|---|---:|
| It landed | 126 |
| It flew on | 44 |
| The recording ended, often because it was too low for the receivers | 39 |

## What this does not show

- **The rate is still high.** The British authority asks for [at most one alert in 100 flights](https://www.caa.co.uk/cap1519) from a system in the cockpit. Here it is about one alert for every three flights, with cautions and warnings counted separately.
- The terrain is a coarse world model (30 m), not the Danish height model that the warnings need. Wind turbines are left out.
- Hardly any flight over the North Sea was recorded, so the [offshore limits](../adr/0018-offshore-warnings.md) are not judged.
- The dangerous flights are changed real flights, not accidents. All are faster than 70 kt, so they do not judge the limits for the hover.
- Ten days, always the first of a month, and only helicopters that were in the air at a full or half hour.
- The fingerprint covers the limits. A change of the rule itself is noticed only if it changes the simulated part.

## Sources

Traffic: samples of [ADS-B Exchange](https://www.adsbexchange.com/products/historical-data/), free of charge for testing and evaluation. Weather: [DMI, free data](https://www.dmi.dk/frie-data), CC BY 4.0. Ground: GEDTM30 by OpenGeoHub, CC BY 4.0. Sea: Copernicus DEM GLO-30 (ESA). The recordings show what real people did. They are not in this repository, and only totals are published.

## The limits

<!-- limits -->
| Limit | Value |
|---|---|
| CRUISE ahead | 40 s / 20 s |
| CRUISE clearanceMetres | 30 |
| CRUISE leastSinkMps | 1.5 |
| LANDING ahead | 20 s / 10 s |
| LANDING clearanceMetres | 10 |
| LANDING leastSinkMps | 5 |
| HOVER ahead | 0 s / 0 s |
| HOVER clearanceMetres | 0 |
| HOVER leastSinkMps | 7.5 |
| TerrainRule MAX_AGE | PT20S |
| TerrainRule HOVER_BELOW_MPS | 20.578 |
| TerrainRule CRUISE_FROM_MPS | 41.156 |
| TerrainRule NEAR_AERODROME_METRES | 5000 |
| TerrainRule LEVEL_GROUND_METRES | 15 |
| TerrainRule FAST_SINK_MPS | 5 |
| TerrainRule FAST_SINK_IN_HOVER_MPS | 7.5 |
| TerrainRule SINK_LIMITS | 20 s / 10 s |
| TerrainRule SINK_SECONDS | 25 |
| OffshoreRule SINK_CAUTION | ((600, 0), (1000, 750), (10000, 1000)) |
| OffshoreRule SINK_WARNING | ((700, 0), (1200, 500), (10000, 600)) |
| OffshoreRule TOO_LOW | ((80, 0), (120, 160)) |
| OffshoreRule LOW_AIRSPEED_KNOTS | 45 |
| OffshoreRule LOW_AIRSPEED_BEFORE_FINAL_KNOTS | 50 |
| OffshoreRule AIRSPEED_CAUTION_SECONDS | 60 |
| OffshoreRule AIRSPEED_WARNING_SECONDS | 20 |
| OffshoreRule FINAL_METRES | 926 |
| OffshoreRule APPROACH_METRES | 18520 |
| OffshoreRule SINK_BEFORE_FINAL_FPM | 250 |
| OffshoreRule SINK_ELSEWHERE_FPM | 500 |
| OffshoreRule CLIMB_FPM | 300 |
| PathAhead MIN_SECONDS | 30 |
| PathAhead MAX_SECONDS | 60 |
| PathAhead SECTION_SECONDS | 5 |
| PathAhead ACCELERATION | 0.3 |
| PathAhead SIGMAS_95 | 2.448 |
| PathAhead TURN_STEP | 0.262 |
| PathAhead MAX_TURN_STEPS | 24 |
| TerrainWarningService CONFIRM_WITHIN | PT3S |
| TerrainWarningService OVER_AFTER | PT10S |
| TerrainWarningService LONGEST_ROUND | PT5S |
| TerrainWarningService EXTRA_SEARCH_METRES | 5000 |
<!-- end -->
