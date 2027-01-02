# Track Identity Runbook

How to set the identity of an aircraft and read the record of changes (Sub-Task 3.3.3). The reasons behind it are in [ADR-0012](../adr/0012-track-identity-and-symbols.md).

## Own aircraft
Start the backend with the ICAO addresses that should be shown as FRIEND. These two belong to the simulator:

```bash
cd backend
HELITRACK_FRIENDLY_ADDRESSES=458801,458802 java -jar target/helitrack-backend-0.1.0-SNAPSHOT.jar
```

Which aircraft are yours may be sensitive, so never commit a real list. An invalid address stops the backend at startup.

## Change an identity by hand
1. Open <http://127.0.0.1:5173/traffic> and select the aircraft.
2. Under **Identity**, choose the new identity, and enter a reason. Your user name is recorded with it.
3. Select **Set identity**. It stays until someone changes it.
4. To hand over to the rules again, enter a reason and select **Let rules decide**. This is also how you clear a suspicion raised by squawk 7500.

## Read the record
**Recorded changes** in the same panel shows the track you selected. For older tracks, ask the database:

```bash
docker compose exec postgres psql -U postgres -d helitrack -c \
  "SELECT changed_at, icao24, provenance, previous_identity, identity, set_by, operator_id, reason
   FROM helitrack.identity_change WHERE icao24 = '458801' ORDER BY id"
```

## Problems
| What you see | What it means |
|---|---|
| "The change could not be recorded" | The database does not answer. The identity was not changed. Positions are still updated. |
| `Identity changes cannot be recorded` in the log | The same, for the rules. Logged once per outage; they try again every 10 s. |
| "Track … is now a different aircraft" | Your list was out of date. Refresh and select the aircraft again. |
| All tracks are UNKNOWN, "Not assessed yet" | The rules have not been able to record anything since the backend started. Check the database. |
