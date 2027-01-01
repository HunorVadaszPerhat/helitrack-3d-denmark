# Simulator

Deterministic Danish helicopter traffic simulator for HeliTrack 3D Denmark (Feature 1.4).

Generates repeatable offshore, onshore, hoist, and attitude telemetry scenarios (always tagged `SIMULATED` and using strictly invented `SIM*` callsigns) for automated verification and public demonstrations.

## Built-In Danish Scenarios (`HT-SIM-03`)

All five canonical scenario files live in `simulator/scenarios/` and are packaged onto the backend classpath at `simulator/scenarios/*.json`:

| Scenario ID | Environment | Helicopters (Invented Callsigns) | Description |
|---|---|---|---|
| `roskilde-circuits` | Onshore | `SIMR44A` (R44) | Continuous left-hand training circuits at EKRK Roskilde with helipad approach hovers |
| `air-ambulance-call` | Onshore | `SIMMED1` (H145) | HEMS dispatch from Billund (EKBI) across Little Belt to Fyn rural scene hover and Odense transit |
| `esbjerg-tyra-shuttle` | Offshore | `SIMSHU1`, `SIMSHU2` (AW139) | Morning shuttle departing Esbjerg (EKEB) 3 min apart westbound toward Tyra East (128 NM offshore, Scenario S1) |
| `horns-rev-hoist` | Offshore | `SIMWND1` (H145) | Offshore technician hoist from Esbjerg to Horns Rev wind farm turbines in 22 kt crosswind (Scenario S2) |
| `rescue-launch` | Offshore | `SIMSAR1` (AW101) | Search-and-rescue launch from Aalborg (EKYT) over the Skagerrak with low-level search pattern and winch hover |

Three more scenarios run only when they are asked for with `HELITRACK_SIMULATOR_SCENARIOS`:

| Scenario ID | Description |
|---|---|
| `bornholm-interference` | Jamming and spoofing near Bornholm, see the [Interference Runbook](../docs/runbooks/interference.md) |
| `platform-approaches` | A normal approach to an invented platform, and one that loses its airspeed, see the [Terrain Warnings Runbook](../docs/runbooks/terrain-warnings.md) |
| `high-ground-descent` | `SIMTWS1` descends towards Ejer Bavnehøj (171 m), see the [Terrain Warnings Runbook](../docs/runbooks/terrain-warnings.md) |

A waypoint may limit the descent on the way to it with `"descentFeetPerMinute"`. Without it, the aircraft descends as fast as its type can.

## Sensor model and the simulated feed (Sub-Task 1.4.3)

`SimulatedOpenSkyStateClient` runs the scenarios above, degrades them through `SensorModel`
(Gaussian position/altitude/speed/track noise clipped at 4 sigma, reporting delay, random and burst
dropouts, radio-horizon coverage from a receiver network) and answers with the same
`OpenSkyPollResult` as the live client. Reports carry `SIMULATED` provenance and source
`helitrack-simulator`.

Switch the whole backend between sources with one value:

```
HELITRACK_TRAFFIC_SOURCE=simulator   # default
HELITRACK_TRAFFIC_SOURCE=opensky     # live feed, needs OpenSky credentials
```

Sensor tuning lives under `helitrack.simulator.sensor.*` (see `backend/src/main/resources/application.yaml`).
The scheduler polls the configured bounding box (Denmark by default), so offshore flights only appear
when `HELITRACK_BBOX_*` is widened to cover the North Sea and a platform receiver is configured.

## Repeatable time and chance (Sub-Task 1.4.4, HT-SIM-01)

- `SeededRandomFactory` creates deterministic `L64X128MixRandom` generators from `helitrack.simulator.sensor.seed` (`HELITRACK_SIM_SEED`).
- `SimulationClock` is an injectable UTC clock supporting `1.0` to `60.0` speed acceleration (`HELITRACK_SIM_SPEED_MULTIPLIER`) and an optional fixed start instant (`HELITRACK_SIM_START_TIME`).
- Running the same scenarios with the same seed and start time produces byte-identical serialized output, whether stepped at 1× or 60× speed.

## Attitude and rotor data (Sub-Task 1.4.5, HT-SIM-02)

- ADS-B carries neither pitch nor rotor speed. `HelicopterAttitudeSynthesizer` derives pitch, coordinated-turn roll, yaw, and main/tail rotor speed (% nominal) from simulated kinematics and unconditionally stamps `provenance=SIMULATED`.
- `backend/src/main/resources/schemas/attitude-sample.schema.json` (Draft 2020-12) and `AttitudeSampleSchemaValidator` refuse any attitude sample without a valid `provenance` field (`SIMULATED`, `DERIVED`, or `RECORDED`).


