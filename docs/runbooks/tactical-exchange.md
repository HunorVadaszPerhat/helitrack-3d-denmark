# Tactical Exchange Runbook

How to share tracks with TAK clients such as WinTAK or ATAK, and see what they report (Sub-Task 3.3.5). The rules and their limits are in [ADR-0014](../adr/0014-tactical-exchange.md).

> **Training project — not for navigation.** Share simulated tracks only, unless you are allowed to pass on the live data.

## Switch it on
By default the exchange is off and releases nothing. This releases all simulated tracks with the identity NEUTRAL, except one aircraft:

```bash
cd backend
HELITRACK_TACTICAL_ENABLED=true \
HELITRACK_TACTICAL_RELEASE_IDENTITIES=NEUTRAL \
HELITRACK_TACTICAL_WITHHELD_ADDRESSES=458801 \
  java -jar target/helitrack-backend-0.1.0-SNAPSHOT.jar
```

| Setting | Values |
|---|---|
| `HELITRACK_TACTICAL_RELEASE_IDENTITIES` | `FRIEND`, `NEUTRAL`, `UNKNOWN`, `SUSPECT`, separated by commas. Empty releases nothing. |
| `HELITRACK_TACTICAL_WITHHELD_ADDRESSES` | ICAO addresses that never leave. May be sensitive: never commit a real list. Restricted aircraft never leave anyway ([Labels Runbook](labels.md)). |
| `HELITRACK_TACTICAL_PROVENANCE` | `SIMULATED` or `LIVE`, never both. |
| `HELITRACK_TACTICAL_PORT` | 8087 |

## Connect a client
The server listens on this computer only.

- **WinTAK on the same computer:** add a server connection to `127.0.0.1`, port `8087`, protocol TCP, without sign-in.
- **ATAK on an Android device connected by USB:** run `adb reverse tcp:8087 tcp:8087`, then add the same connection on the device.
- **No client at hand:** look at the raw messages with `nc 127.0.0.1 8087`.

## Check what leaves
The page **Feed Status** shows the rule, the tracks that are released now, the connected clients and the received contacts. The same as JSON:

```bash
TOKEN=$(infra/scripts/get-token.sh)   # From the root of the repository, see sign-in.md
curl -s -H "Authorization: Bearer $TOKEN" http://127.0.0.1:8080/api/v1/tactical
```

The log tells when each track was released to which client, and when it was withdrawn:

```bash
grep "Tactical client" backend.log
```

To stop sharing one aircraft at once, give it an identity that is not released ([Track Identity Runbook](track-identity.md)).

## Problems
| What you see | What it means |
|---|---|
| The backend does not start | A setting is wrong, or port 8087 is in use, for example by another TAK server. The log says which. |
| The client is connected but shows nothing | No track passes the rule. Look at **Feed Status**. Identities are only set while the database answers. |
| `event ignored` in the log | The client sent something malformed. Logged once per connection. |
| `too many clients` | Eight are connected already. |
