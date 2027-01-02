# Interference Runbook

How to read the marks for suspected jamming and spoofing, and how to try them out (Sub-Task 3.3.4). The rules and their limits are in [ADR-0013](../adr/0013-interference-monitor.md).

## What you see
Striped areas on the globe, and one line for each above it:

```text
[!] SUSPECTED JAMMING [SIMULATED] · 55.00–55.25° N, 14.50–15.00° E · 2 aircraft lost position integrity · since 2027-01-01T08:02:11Z
```

- **JAMMING:** aircraft there no longer know where they are. Their positions may be missing or inaccurate.
- **SPOOFING:** aircraft there report positions that are wrong. Do not trust ADS-B positions in this area; prefer radar.

The counts include the eight cells around the marked one. A mark ends 5 minutes after the last sign.

## Try it
```bash
cd backend
HELITRACK_SIMULATOR_SCENARIOS=bornholm-interference java -jar target/helitrack-backend-0.1.0-SNAPSHOT.jar
```

The interference starts two minutes after the backend and lasts five. Then:

```bash
TOKEN=$(infra/scripts/get-token.sh)   # From the root of the repository, see sign-in.md
curl -s -H "Authorization: Bearer $TOKEN" http://127.0.0.1:8080/api/v1/interference
```

Without the setting, the simulator runs its five clean scenarios, and nothing should ever be marked.

## Questions
| Question | Answer |
|---|---|
| When did it start and end? | Search the backend log for `Suspected` and `No more signs of`. |
| "Interference monitor not available" | The backend does not answer, or has only just started. It does not mean that there is no interference. |
| Nothing is marked, but pilots report problems | Two affected aircraft near each other are needed, and OpenSky does not pass integrity on. Trust the pilots. |
| Something is marked on a quiet day | Note the time and place. The limits in the ADR were tried on simulated traffic only. |
