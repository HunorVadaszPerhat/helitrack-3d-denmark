# ADR 0024 — Search Patterns: Textbook Geometry, One Answer for the Screen and the File

- **Status:** Accepted
- **Date:** 2027-01-02
- **Sub-task:** 3.5.5 — Search patterns

## Context
The search area of [ADR-0023](0023-search-area.md) says where to look. A crew also needs to know how to fly over it, so that it sees every place once and none is left out.

The geometry of the patterns is in the IAMSAR Manual, which is not free. The [SAR guide of the US Coast Guard Auxiliary](https://wow.uscgaux.info/Uploads_wowII/070-11/SARGuide.pdf), 1 October 2006, pages 7 to 14, describes the same patterns with figures. S is the track spacing:

| Pattern | Legs | Turns | Starts |
|---|---|---|---|
| Expanding square | S, S, 2S, 2S, 3S, 3S, … | 90° right | At the centre |
| Parallel track | Side by side, S between them | 90°, two right, two left | S/2 inside the corner of the area |
| Sector search | Nine, each S long | 120° right. Legs 3, 6 and 9 end at the centre, and the next leg goes straight on | At the centre |

The first leg of the square and of the sector search goes in the direction of the drift. The guide uses north if there is none.

## Decision
**One circle, one time.** The operator chooses when the search starts: now, or in 10, 30 or 60 minutes. The pattern is laid over the circle of that time.

**The program fills the circle, the operator decides the track spacing.** The track spacing depends on what the crew can see, so there is no default.

- **Expanding square:** whole rounds of four legs, and one more, until the circle is covered.
- **Parallel track:** a square around the circle, as wide as a whole number of tracks. It has no long side, so the tracks go along the drift.
- **Sector search:** its size follows from the track spacing alone. If it does not reach the edge of the circle, the page says so.

**All points are measured from the centre** on the WGS-84 ellipsoid. So small errors do not add up from leg to leg.

**The server sends the table and the file in one answer.** The area moves every second. A file from a second question would be another pattern than the one on the screen.

**GPX 1.1, as a route (`rte`):** the points are still to be flown. A track (`trk`) is where somebody has been. Each point has the number of the leg that ends there. The name says LIVE or SIMULATED, and the description says training only.

**Time:** length divided by the speed. The time on scene is longer, because only 85 % of it is searching ([US National SAR Supplement](https://www.gocivilairpatrol.com/media/cms/The_US_National_SAR_Supplement_to_t_533282DA5A7A6.pdf), "search endurance"). The page suggests 90 kt, the speed for which its tables for helicopters need no correction (Table G-12).

## Worked example
Circle with a radius of 2.5 NM, no drift, S = 1 NM, expanding square. Miles to the north and to the east of the centre:

| Leg | Course | Length | Ends at |
|---|---|---|---|
| 1 | 000° | 1 | 1 N, 0 E |
| 2 | 090° | 1 | 1 N, 1 E |
| 3 | 180° | 2 | 1 S, 1 E |
| 4 | 270° | 2 | 1 S, 1 W |
| 5 | 000° | 3 | 2 N, 1 W |
| 6 | 090° | 3 | 2 N, 2 E |
| 7 | 180° | 4 | 2 S, 2 E |
| 8 | 270° | 4 | 2 S, 2 W |
| 9 | 000° | 5 | 3 N, 2 W |

The outer tracks are 2 NM from the centre, and the crew sees half a mile further. That is 2.5 NM. In total 25 NM, or 17 minutes at 90 kt.

## Rejected Options
- **Calculate the track spacing from visibility and wind:** the supplement has tables for it. But the crew knows its own height, view and tiredness. A number from the program would look more certain than it is.
- **Make the legs of a sector search as long as the radius:** it would always reach the edge. But far from the centre, the legs are as far apart as they are long. In the guide, each leg is one track spacing long.
- **Calculate the pattern in the browser:** the formulas for the ellipsoid exist on the server and are tested there.
- **Store each pattern:** it can be calculated again. What belongs in the record of the shift is decided in 3.5.6.
- **Move the pattern with the drift:** needs the speed of the crew at every moment. A marker buoy does it better, because it drifts too.

## Consequences
- Training aid. In a real search, the rescue centre gives the pattern.
- The pattern is for the circle only. An aircraft that flew on is not in it, see ADR-0023.
- The pattern stays where it is, and the search object drifts on. The page says how far.
- Just outside of a 90° turn, a place can be 0.7 S away from the track, not 0.5 S. This is so in every such pattern.
- Radius of turn, obstacles such as wind farms, airspace and other aircraft are not considered. Courses are true, not magnetic.
- One helicopter. To divide an area between several is not part of it.
- More than 200 legs are refused. Then the track spacing is too small for the area.
- The pattern is drawn on the page of the flight, not on the globe, and a colleague does not see it.

## Traceability
- Feature 3.5, Sub-task 3.5.5
- Done when "leg lengths and turns match the textbook geometry for a given track spacing": `SearchPatternTest`, also against the guide's table of times
- The circle of the chosen time, the direction of the drift, refusals: `OffshoreSearchServiceTest`
- The file has the same points as the table: `SearchPatternControllerTest`. Files of all three patterns were also checked by hand against the [GPX 1.1 schema](https://www.topografix.com/GPX/1/1/gpx.xsd)
- On the page, with the download: `SearchPatternPanel.test.tsx`, `offshore.spec.ts`
- Operation: [Offshore Flights Runbook](../runbooks/offshore-flights.md)
