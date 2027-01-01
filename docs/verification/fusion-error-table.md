# Fusion Error Table — Sub-Task 3.3.2

**Question:** is the fused position no worse than the best single sensor in each flight phase?  
**Traffic:** 12 invented helicopters, 20 runs of 10 minutes. Each repeats cruise at 126 kt, a 3°/s turn, braking, hover and speeding up. The first minute is not counted.  
**Opponents:** ADS-B alone and radar alone, each tracked by the *same* filter. Raw plots would be easier to beat.  
**Error:** root mean square of the horizontal distance to the truth, measured every second.

| Setting | Phase | ADS-B alone | Radar alone | **Fused** |
| --- | --- | ---: | ---: | ---: |
| Good ADS-B (12 m, 1 s), radar 55–110 km away | Cruise | `5.64 m` | `170.86 m` | **`5.57 m`** |
| | Turn | `6.06 m` | `169.98 m` | **`5.94 m`** |
| | Hover | `4.14 m` | `168.06 m` | **`4.11 m`** |
| Medium ADS-B (60 m, 4 s), radar 25–50 km away | Cruise | `30.01 m` | `101.51 m` | **`19.65 m`** |
| | Turn | `32.42 m` | `100.04 m` | **`21.55 m`** |
| | Hover | `27.69 m` | `93.82 m` | **`17.57 m`** |
| Poor ADS-B (150 m, 5 s), radar 15–30 km away | Cruise | `53.19 m` | `81.58 m` | **`20.19 m`** |
| | Turn | `58.50 m` | `82.77 m` | **`23.17 m`** |
| | Hover | `56.21 m` | `76.38 m` | **`18.47 m`** |
| Poor ADS-B, radar without any bias | Cruise | `53.19 m` | `38.32 m` | **`20.19 m`** |
| | Turn | `58.50 m` | `39.78 m` | **`23.18 m`** |
| | Hover | `56.21 m` | `21.66 m` | **`18.45 m`** |

Except in the last setting, the radar measures 60 m too far and 0.1° too far to the right, and nobody tells the filter. "Turn" includes braking and speeding up.

**Position quality (`HT-RAP-02`):** the true position was inside the reported 95% radius in 97% to 99% of cases, so the figure is slightly cautious.

## What this does not show

- With good ADS-B the radar adds almost nothing. Its value there is coverage when ADS-B fails.
- Noise in this test is random and ADS-B states its accuracy correctly. Real errors last for minutes, and a spoofed aircraft lies about them.
- All traffic is invented. The filter has not seen a real radar.

> Verified automatically by [`FusionAccuracyTest.java`](../../backend/src/test/java/dk/helitrack/domain/airpicture/FusionAccuracyTest.java) on every build.
