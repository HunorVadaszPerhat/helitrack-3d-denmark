# ADR 0011 — Track Fusion: Plot-Level IMM Filter With Estimated Radar Bias

- **Status:** Accepted
- **Date:** 2027-01-01
- **Sub-task:** 3.3.2 — Fusion filter (`HT-RAP-02`, `HT-SUR-03`)

## Context
One helicopter is seen by ADS-B every second and by a radar every few seconds. It cruises, turns and hovers, and each sensor is wrong in its own way: ADS-B depends on satellites, a radar measures a direction that gets less exact with range and may be turned a little too far (bias). The operator needs one position per aircraft and an honest figure for its quality.

## Options Considered
1. **Best sensor wins:** show the report of the most accurate sensor. Simple, but it jumps when the sensor changes and wastes the other data.
2. **One Kalman filter:** has to be tuned either for calm straight flight or for quick turns.
3. **Track-to-track fusion:** every sensor has its own tracker, and the tracks are combined. Needed when a sensor sends finished tracks, but those share errors that are hard to account for.
4. **Interacting multiple model (IMM) filter on plots:** cruise, turn and hover models run side by side, weighted by how well each predicts the next plot.

## Decision
Option 4, as our own code without a matrix library (`FusionFilter`, five states), fed by all plots of a track.

- **Noise per sensor:** ADS-B uses the accuracy that the aircraft states (NACp). Without one we assume NACp 8 and mark the result `accuracyAssumed`. A radar gets separate values for range and azimuth.
- **Bias per radar:** learned by comparing its plots with the ADS-B position of the same aircraft (`RadarBiasEstimator`), then subtracted. ADS-B is the reference and gets no bias correction.
- **Honest quality:** what is still unknown about a bias does not average out, so it is added to the reported uncertainty in proportion to how much the radar contributes.
- **Late plots:** up to 10 s late, the filter goes back to the time of the plot and repeats what came after.

## Consequences
- Fused error is no worse than the best single sensor in cruise, turn and hover: see the [error table](../verification/fusion-error-table.md).
- The learned bias is only as good as its reference. If ADS-B is jammed or spoofed over a whole area from the start, the radar would be corrected wrongly. Single outliers are rejected; a monitor for interference follows in 3.3.4.
- Only the horizontal position and velocity are fused. Altitude is still shown as reported.
- Live radar needs a `SensorProfile` with its site and accuracy. No radar is connected yet, so today every source is treated as ADS-B.
