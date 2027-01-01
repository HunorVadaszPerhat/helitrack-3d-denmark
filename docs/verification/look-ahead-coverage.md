# Look-Ahead Coverage Table — Sub-Task 3.4.2

**Question:** how often does a helicopter fly over ground that the look-ahead volume covered?  
**Traffic:** 60 invented flights of 30 minutes at 80 to 120 kt: straight, turns of 1 to 3°/s for 20 to 140 s, and speed changes of 2 m/s². Every second the real fusion filter estimates the aircraft, and a volume for 60 s is made from that.  
**Inside:** the true position after the given time lies in any section of the volume.

| Reports | Pilot | 10 s | 20 s | 30 s | 45 s | 60 s |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| 12 m, every 1 s | flies straight | `100%` | `100%` | `100%` | `100%` | `100%` |
| | keeps turning | `99.9%` | `99.5%` | `99.2%` | `99.0%` | `98.7%` |
| | stops turning | `99.9%` | `99.8%` | `99.7%` | `99.5%` | `99.3%` |
| | changes speed | `99.9%` | `100%` | `100%` | `97.5%` | `80.2%` |
| | **begins a turn** | `80.0%` | `61.5%` | `52.8%` | `44.4%` | `40.1%` |
| 60 m, every 4 s | flies straight | `100%` | `100%` | `100%` | `100%` | `100%` |
| | keeps turning | `100%` | `100%` | `100%` | `100%` | `100%` |
| | stops turning | `100%` | `100%` | `100%` | `100%` | `99.9%` |
| | changes speed | `100%` | `100%` | `100%` | `100%` | `86.2%` |
| | **begins a turn** | `96.8%` | `80.2%` | `68.7%` | `58.6%` | `52.0%` |

"Begins a turn" contains turns that begin within the given time, and the first 10 s of a turn.

| Average size of the volume, 60 s ahead | straight | turning |
| --- | ---: | ---: |
| 12 m, every 1 s | `1.9 km²` | `20.6 km²` |
| 60 m, every 4 s | `7.6 km²` | `47.6 km²` |

Poor reports give *better* coverage, because the volume is larger. That is no advantage: it also contains more hills that the aircraft will never reach.

## What this does not show

- **Nobody can see a turn before it begins.** A helicopter that turns towards a hill gets less time. How much is for 3.4.3 to show, in its own scenarios.
- All traffic is invented. Real pilots fly less regularly.
- The position alone is tested here, not the height.

> Verified automatically by [`LookAheadCoverageTest.java`](../../backend/src/test/java/dk/helitrack/domain/airpicture/LookAheadCoverageTest.java) on every build: more than 95% in every row except "begins a turn", up to 45 s for speed changes, and a limit on the size in straight flight.
