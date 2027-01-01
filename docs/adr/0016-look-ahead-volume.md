# ADR 0016 — Look-Ahead Volume: Every Likely Path, Searched from Coarse to Fine

- **Status:** Accepted
- **Date:** 2027-01-01
- **Sub-task:** 3.4.2 — Look-ahead volume

## Context
A terrain warning must come before the ground does, so the question is not how high the ground is *here*, but along the next 30 to 60 s. Nobody knows that path exactly. At 120 kt, a straight line is 1,358 m wrong after 30 s if the helicopter is turning.

Two mistakes are possible. A volume that is too narrow misses the hill. One that is too wide finds a hill for everybody, and crews stop listening.

The search has to take at most 250 ms for 1,000 aircraft.

## Decision
**Shape** (`PathAhead`), made from the fused estimate (ADR-0011), in sections of 5 s:

- **All ends of a turn.** An aircraft in a turn may stop turning at any moment. A section covers everything from straight on to the sharpest likely turn, including what lies between.
- **Doubt about the turn rate** widens the turn, weighted with the probability that the aircraft turns at all.
- **A margin** on all sides: the 95% position error, plus the 95% velocity error times the time, plus small movements the pilot has yet to make (0.3 m/s², as in the cruise model of the filter).
- **A turn that has not begun is not included.** The volume is made again from every new estimate.

**Search** (`TerrainGrid`). Next to the 10 m cells it keeps the highest cell of every square of 100 m and 1 km. It looks at the highest square first and leaves out all squares that cannot be higher than what it has found. The result is exactly that of looking at every cell.

**Unknown ground is part of the answer.** Each section says whether all of its ground is known. Unknown ground is never taken for low ground.

**Ground only.** The result is the highest ground for each section of time. Sub-task 3.4.3 compares it with the height of the aircraft at that time.

## Why the turn rate is weighted
Measured with `LookAheadCoverageTest` in flights with good ADS-B (12 m, every second). "Inside" is the share of steady turns in which the aircraft was inside the volume 30 s later. The area is that of straight flight, 60 s ahead.

| Doubt about the turn rate | Inside | Area |
| --- | ---: | ---: |
| ignored | 70% | 1.1 km² |
| counted while TURN is the likeliest phase | 96% | 1.5 km² |
| counted always | 100% | 4.7 km² |
| **weighted with the probability of a turn** | **99%** | **1.9 km²** |

## Rejected Options
- **A fixed corridor**, as wide for a hovering helicopter as for a fast one: too wide or too narrow for nearly everybody.
- **Letting the fusion filter predict 60 s ahead:** it expects the flight phase to change many times by then, so its error grows to kilometres.
- **Including every turn that could begin:** at 120 kt that is a strip more than 2 km wide after 30 s.
- **A spatial index such as an R-tree:** the grid is regular, so a square's place is known without one.
- **PostGIS:** a query for each aircraft and section, 12,000 each time.

## Consequences
- 1,000 tracks take about 100 ms on one thread, with a third of them turning and a tenth with a poor position.
- **A turn towards high ground is seen only when it begins**, or a few seconds later. See the [coverage table](../verification/look-ahead-coverage.md).
- An aircraft that speeds up strongly may be ahead of the volume after 60 s.
- In a turn the volume is large, about 20 km². 3.4.5 has to show whether that leads to false alarms.
- The terrain is held in memory: 2 MB for each block of 10 by 10 km, an estimated 1.2 GB for all of Denmark.
- The backend does not load the terrain yet. That comes with 3.4.3, which is the first to use the result.

## Traceability
- Done when: `LookAheadTest` (time), on every build.
- Correctness: `TerrainGridTest` (against a look at every cell), `PathAheadTest` (2,000 random turns), `GroundAreaTest` (against Java's geometry).
- Supports `HT-TWS-01`; uses the grid of `HT-TWS-02` (ADR-0015).
