# ADR 0019 — Nuisance Tuning: No Change of a Limit Without a New Published Rate

- **Status:** Accepted
- **Date:** 2027-01-01
- **Sub-task:** 3.4.5 — Nuisance tuning (`HT-TWS-01`)

## Context
An alert that needs no action teaches the operator to ignore the next one. Until now nobody knew how often that happens: the limits of [ADR-0017](0017-terrain-warnings.md) were tried on simulated flights only.

A low rate alone proves nothing. Limits that never alert have the best rate of all. Every limit is a trade between false alerts and late ones, so both have to be measured together.

## Decision
**Measure with real flights, in both directions.** 589 recorded flights give the alerts per flight hour. Parts of the same flights, changed so that they end in the ground, give the seconds between alert and impact. One command does both in about 40 s.

**A limit may change only if dangerous flights are not warned noticeably later.** Two changes passed:

| Limit | Before | Now | Why it is safe |
|---|---|---|---|
| A descent is expected to last | 30 s | 25 s | Still longer than every warning limit, so the caution comes first (`HT-TWS-01`). |
| Sink rate in the hover counts from | 1,000 ft/min | 1,500 ft/min | Reported rates lag at touchdown: aircraft that stood already got a warning. Our judgement, not measured, see below. |

Result: **1.95 → 1.61 alerts per flight hour.** Of 4,735 dangerous flights, 175 instead of 173 get less than 10 s.

**The pipeline enforces the publication.** `TerrainNuisanceRateTest` reads all limits from the code and compares them with the [published table](../verification/terrain-nuisance-rate.md). Any difference fails the build. The recordings may not be in the repository, so the developer measures and the pipeline checks that it was done.

**The running system counts too.** The metrics `helitrack.terrain.hours.watched` and `helitrack.terrain.alerts` give the same rate for live traffic.

## Rejected Options
- **Shorter limits for sink rate, landing and cruise (15 s / 8 s and 40 s / 15 s):** 1.01 instead of 1.37 per hour on the days used for the choice. But of the flights that sink at 1,000 ft/min, 205 instead of 79 of about 770 get less than 20 s, which is the time we need to reach the crew.
- **Ignore ground that rises by less than 25 m or 35 m, instead of 15 m:** removes a quarter to a third of the alerts, but three to five times as many low flights hit a hill with less than 10 s.
- **Learn the usual landing sites:** about a quarter fewer alerts on the same days, but more misses, and a list that somebody has to maintain.
- **Commit the recordings:** they show what real people did.
- **Measure in the pipeline with downloaded recordings:** every build would depend on two outside services.

## Consequences
- The rate is still far above the one alert in 100 flights that [CAP 1519](https://www.caa.co.uk/cap1519) asks for. About 60% of the alerts come shortly before a landing. Limits alone will not solve that.
- **An aircraft below 40 kt that sinks at 1,000 to 1,500 ft/min over land is no longer warned.** The dangerous flights of the measurement are all faster than 70 kt, so they say nothing about this.
- Whoever changes a limit needs the recordings and the coarse terrain: about 10 minutes of downloads, once.
- ADS-B Exchange may stop the free samples. Traces of an own readsb receiver have the same format and can replace them.
- The pipeline cannot check that the published numbers were really measured. A reviewer has to trust or repeat them.
- The offshore limits are guarded by the same test, but not judged: hardly any offshore flight was recorded.

## Traceability
- Feature 3.4, Sub-task 3.4.5
- `HT-TWS-01` (Test): `TerrainNuisanceRateTest`, `TerrainWarningServiceTest`, `TerrainWarningTimerTest`
- Operation: [Terrain Warnings Runbook](../runbooks/terrain-warnings.md)
