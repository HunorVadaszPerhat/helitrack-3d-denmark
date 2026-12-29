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
