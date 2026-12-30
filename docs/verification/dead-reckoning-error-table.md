# Dead Reckoning Error Table — Sub-Task 2.7.1

**Reference scenario:** Offshore helicopter departing Esbjerg (`55.5259° N, 8.5534° E`, `457.2 m` / `1,500 ft MSL`), ground speed `120 kt` (`61.733 m/s`), initial track `270°`, no wind.  
**Truth model:** 100 Hz midpoint (RK2) ellipsoidal integration on WGS-84 (`DeadReckoningPredictor.integrateEllipsoidalTruth`).  
**Predictors:** Constant Velocity (`CV`, Vincenty geodesic) vs Constant Turn Rate (`CTR`, circular-arc chord on WGS-84).

## Straight flight (`120 kt`, `0°/s` turn rate)

| Horizon | Constant Velocity (CV) Error | Constant Turn Rate (CTR) Error |
|---:|---:|---:|
| **5 s** | `0.000 m` | `0.000 m` |
| **10 s** | `0.001 m` | `0.001 m` |
| **30 s** | `0.002 m` | `0.002 m` |

## Rate-one turning flight (`120 kt`, `3°/s` turn rate)

| Horizon | Heading Change | Roadmap Reference (CV) | Measured CV Error | Measured CTR Error |
|---:|---:|---:|---:|---:|
| **5 s** | `15°` | `40 m` | `40.33 m` | `0.000 m` |
| **10 s** | `30°` | `160 m` | `160.39 m` | `0.001 m` |
| **30 s** | `90°` | `1,358 m` | `1,357.57 m` | `0.001 m` |

> Verified automatically by [`DeadReckoningPredictorTest.java`](../../backend/src/test/java/dk/helitrack/domain/prediction/DeadReckoningPredictorTest.java) on every build.
