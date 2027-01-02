# Documentation

Architecture decision records (ADRs), operational runbooks, traceability matrices, and assurance evidence templates for **HeliTrack 3D Denmark**.

## Index

- [Architecture Decision Records (ADRs)](adr/README.md) — Technology and architectural choices with rejected options (`HT-PLT-03`).
- [Fusion Error Table](verification/fusion-error-table.md) — Fused position against each single sensor, per flight phase (`HT-RAP-02`).
- [Look-Ahead Coverage Table](verification/look-ahead-coverage.md) — How often aircraft stay inside the terrain look-ahead volume.
- [Nuisance Rate](verification/terrain-nuisance-rate.md) — Terrain alerts per flight hour that needed no action, after every change of a limit.
- [Access Matrix](verification/access-matrix.md) — Every endpoint asked with every role (`HT-SEC-01`).
- [Local Infrastructure Start-Up Runbook](runbooks/local-startup.md) — Clean-clone setup, health verification, and troubleshooting (`HT-PLT-01`).
- [Sign-in Runbook](runbooks/sign-in.md) — Create users, sign in with a second factor, get a token for the terminal (`HT-SEC-01`).
- [Roles Runbook](runbooks/roles.md) — The six roles, how to give them, and how to change what they may do (`HT-SEC-01`).
- [Labels Runbook](runbooks/labels.md) — Decide which aircraft and areas are restricted, and check that an observer does not see them (`HT-SEC-01`).
- [Audit Runbook](runbooks/audit.md) — See who has viewed, changed or exported restricted data, and check that nobody has changed the records (`HT-SEC-02`, `HT-SEC-03`).
- [Emergency Access Runbook](runbooks/emergency-access.md) — Work in the next higher role for a short time, and review it afterwards (`HT-SEC-01`, `HT-SEC-02`).
- [Own 1090 MHz Receiver Runbook](runbooks/own-receiver.md) — Optional: show aircraft heard by your own antenna (`HT-SUR-03`).
- [Track Identity Runbook](runbooks/track-identity.md) — Set friend, neutral, unknown or suspect, and read the record of changes.
- [Interference Runbook](runbooks/interference.md) — Read and test the marks for suspected jamming and spoofing.
- [Tactical Exchange Runbook](runbooks/tactical-exchange.md) — Share released tracks with TAK clients (`HT-RAP-03`).
- [Elevation Data Runbook](runbooks/elevation-data.md) — Build and check the 10 m terrain grid (`HT-TWS-02`).
- [Terrain Warnings Runbook](runbooks/terrain-warnings.md) — Switch on, read and try the terrain warnings (`HT-TWS-01`, `HT-TWS-03`).
- [Offshore Flights Runbook](runbooks/offshore-flights.md) — File a flight plan with endurance and number on board, record take-off and arrival (`HT-OFF-03`), see which call is due next (`HT-OFF-01`), what to do in an alerting phase (`HT-OFF-02`), where to search, in which pattern, and how to hand over to the next shift.
