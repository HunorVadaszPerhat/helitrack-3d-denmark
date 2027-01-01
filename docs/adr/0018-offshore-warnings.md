# ADR 0018 — Offshore Warnings: Published Limits, and an Estimated Airspeed

- **Status:** Accepted
- **Date:** 2027-01-01
- **Sub-task:** 3.4.4 — Offshore mode (`HT-TWS-01`)

## Context
Over the sea no ground rises ahead, so the far look of [ADR-0017](0017-terrain-warnings.md) finds nothing. Helicopters still fly into the water, above all on the approach to a platform in poor visibility. The usual story: the crew slows down too early and does not notice it. Below about 50 kt a helicopter needs more power the slower it flies. Without that power it sinks, faster and faster, from a height that leaves only seconds.

The UK Civil Aviation Authority has published limits for this case in [CAP 1519](https://www.caa.co.uk/cap1519) (version 1.3, 2018), derived from recorded offshore flights. They aim at no more than one alert in 100 flights.

## Decision
**Where.** A box in the North Sea west of Jutland counts as open sea at height 0. No land lies in it, and all Danish platforms do. Nothing is assumed elsewhere. This works without a terrain grid.

**What.** Three questions there replace the sink rate rule for land:

| Kind | Caution | Warning | Source |
|---|---|---|---|
| Sink rate | below 750 ft at 1,000 ft/min, less at lower rates, none under 600 ft/min | below 500 ft at 1,200 ft/min, none under 700 ft/min | CAP 1519, Table 1 |
| Low height | below 160 ft at 120 kt, less at lower speeds, none under 80 kt | none | CAP 1519, Table 3 |
| Airspeed | slow **and** sinking, 60 s left or less | the same, 20 s left or less | Our own |

CAP 1519 compares the airspeed with the **torque** of the engines. No surveillance system sees torque, so we look at the sink rate instead:

| Distance to a known helideck | Slow means | Sinking means |
|---|---|---|
| 0.5 to 10 NM: should not be slow yet | below 50 kt | 250 ft/min or more |
| Everywhere else: may be landing or hoisting | below 45 kt | 500 ft/min or more |

**Airspeed** is not reported to us either. It is estimated from the speed over the ground and the wind at the nearest weather station. Without current wind it is not judged, and the aircraft is listed as watched only in part.

**Height** comes from the satellites first. The next weather station may be 200 km away, and a pressure error of 4 hPa is already 110 ft.

**Invented weather stays with simulated aircraft.** Without internet, the backend invents its weather. It is no longer used for real aircraft, and real weather is not used for simulated ones (Design Rule 6).

**Helidecks** are a setting, empty by default. The official list is in the Danish AIP, whose reuse needs written permission.

## Verification
From `OffshoreWarningTest`, with wind up to 40 kt and a weather station that is wrong by up to 8 kt and 15 degrees:

- 1,000 normal approaches (60–80 kt, 3–6 degrees) are silent. While setting the limits, 8,000 more were silent too.
- 3,000 low-energy approaches, here with a known helideck. They are not the flights the limits were tuned with:

| Airspeed lost | Height | Flights | Shortest time to impact | Shortest time from alert to impact | Median |
|---|---|---|---|---|---|
| Before the final 0.5 NM | 200–300 ft | 12 | 16 s | 10 s | 15 s |
| | 300–400 ft | 119 | 17 s | 11 s | 15 s |
| | 400–500 ft | 243 | 19 s | 12 s | 18 s |
| | 500 ft and more | 2,133 | 22 s | 16 s | 27 s |
| In the final 0.5 NM | 100–200 ft | 81 | 11 s | **5 s** | 8 s |
| | 200–300 ft | 239 | 13 s | **7 s** | 10 s |
| | 300–400 ft | 155 | 16 s | **9 s** | 13 s |
| | 400–500 ft | 18 | 19 s | 11 s | 16 s |

"Time to impact" counts from the moment the airspeed falls below 45 kt.

**Before the final 0.5 NM the goal of 10 s is met in all 2,507 flights.** Within it, 150 of 493 flights got less: a normal landing looks the same there until the sink begins.

These flights report every second. The time depends on that, as a single measurement with other reception shows (known helideck, before the final 0.5 NM):

| Reception | Less than 10 s | Shortest | Median |
|---|---|---|---|
| Every second | 0 of 2,507 | 10 s | see above |
| Every second, with the simulator's bursts of 8 s without reports | 8 of 2,525 | 5 s | 25 s |
| Every 5 s | 35 of 2,528 | 4 s | 22 s |
| Every 10 s | 136 of 2,540 | 1 s | 20 s |

If the helideck is not in the list, 1 of the 2,507 flights got less than 10 s (9 s).

A warning comes without a caution before it only if 20 s or less are left (`HT-TWS-01`).

## Rejected Options
- **Treat every unknown height as sea:** a missing terrain block would become water.
- **Use the speed over the ground as airspeed:** every normal approach against a strong wind would raise an alert.
- **Ship a list of helidecks:** see above. Coordinates from memory would be worse than none.
- **More sensitive limits on the final approach:** they would gain a few seconds, and alert in normal landings.
- **Envelopes 3 and 4A of CAP 1519** (after take-off, landing gear): we see neither the take-off mode nor the gear.

## Consequences
- The goal of 10 s holds only with a report about every second, so with our own receiver near the platform. OpenSky is asked every 30 s, which is too slow for these warnings.
- The accidents above are our own model of how airspeed is lost. Recorded accident data was not used.
- The limits of CAP 1519 assume instruments on board: a radio altimeter and a smooth vertical speed. Our data is coarser and later, so its aim of one alert in 100 flights does not carry over. Sub-task 3.4.5 measures ours.
- Tide and waves are not known. The sea can be several metres higher than 0.
- A platform itself is no obstacle, as CAP 1519 recommends. Hitting the structure is not foreseen.
- The Kattegat, the Skagerrak and the Baltic are not covered. Aircraft there are listed as not watched.
- Coastal receivers do not hear low aircraft far out. Without a receiver offshore, an aircraft near Tyra is not seen at all. The default OpenSky area ends at 7.8° E, too.
- The simulated flights to Tyra and Horns Rev used to descend at the limit of the helicopter. They now descend at 500 ft/min, as a crew would.

## Traceability
- Feature 3.4, Sub-task 3.4.4
- `HT-TWS-01` (Test): `OffshoreWarningTest`, `TerrainWarningScenarioTest`
- Operation: [Terrain Warnings Runbook](../runbooks/terrain-warnings.md)
- Limits contain information from CAP 1519, © Civil Aviation Authority.
