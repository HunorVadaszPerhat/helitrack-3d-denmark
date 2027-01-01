# ADR 0013 — Interference Monitor: Several Aircraft Must Agree

- **Status:** Accepted
- **Date:** 2027-01-01
- **Sub-task:** 3.3.4 — Interference monitor (`HT-RAP-02`)

## Context
Satellite navigation over the Baltic is disturbed often. **Jamming** is noise: the receiver in the aircraft no longer knows where it is, and says so by lowering its integrity value (NIC). **Spoofing** is a false signal: the receiver is sure of a position that is wrong, and the aircraft seems to jump.

We have no radio sensor for this. All we have is what aircraft report, and single aircraft report nonsense for many ordinary reasons: a fault, a steep turn that hides satellites, a damaged message, a gap in coverage. An operator who sees false marks soon ignores the real ones.

## Decision
`InterferenceMonitor` looks for the same problem in several aircraft at the same place.

**Signs in one aircraft** (`NavigationWatch`):

| Sign | Meaning | Must last |
|---|---|---|
| Integrity drop | NIC below 6 or NACp below 7, after it was good | 10 s, 3 reports |
| Position jump | More than 1 NM further than the aircraft could fly since its last report | 5 s, 3 reports |

- A missing integrity value is not a drop, and neither is equipment that never had good integrity.
- A jump ends when the aircraft jumps back to where it can really be, or after 10 minutes.

**Marks on the map**, on a grid of 0.25° by 0.5° (about 28 by 32 km):

- A cell is marked when, in the cell and the eight around it, at least **two aircraft and 20% of all** show a sign within 60 s.
- Two or more jumps mean suspected spoofing, anything else suspected jamming.
- A jump is counted where the aircraft was before it, not at the false place.
- A mark ends 5 minutes after the last sign, because interference comes and goes.
- Live and simulated aircraft never support each other (Design Rule 6).

NIC 6 guarantees a position to within about 0.6 NM, and NACp 7 means that 95% of positions are within 0.1 NM. All limits here are our own choice, not taken from a regulation, and were tried on simulated traffic only.

## Rejected Options
- **Mark on a single aircraft:** faster, but every faulty transponder would be a jammer.
- **Use the jumps that the track correlator sees:** it compares with the fused position, which a radar may hold in place. The monitor should judge the satellite position by itself.
- **Hexagonal grid (H3):** a new dependency with no benefit at this size.
- **Distrust ADS-B inside a marked area:** a wrong mark would then damage the picture. The correlator already rejects a jump for as long as a radar contradicts it ([ADR-0011](0011-track-fusion-imm.md)).
- **Raise an operational alert:** the alert service has no source yet. A mark on the map is what this sub-task asks for.

## Consequences
- An empty map means "nothing seen", not "no interference". With fewer than two aircraft near each other, nothing can be marked.
- Two affected aircraft more than one cell apart are not connected.
- Aircraft that appear for the first time inside a jammed area never had good integrity for us, so they do not count.
- OpenSky does not pass NIC on. Without an own receiver, only jumps can be found.
- The type is a guess: after jamming, a receiver may jump as well when it finds its position again.
- Interference that moves positions slowly, without a jump, is not found.
- Marks live in memory and end with a restart; the log keeps their start and end.
- On the globe, the words of a mark can be hidden behind the data of an aircraft. Aircraft data goes first; the list above the globe always names every marked area.
