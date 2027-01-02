# Access Matrix — Sub-Tasks 3.6.2, 3.6.3 and 3.6.5

**Question:** who gets an answer from which endpoint?  
**Measured, not written:** `AccessMatrixTest` starts the server, asks every endpoint with a token of every role, and fails if an answer is not as in this table. How to change it: [Roles Runbook](../runbooks/roles.md#change-who-may-do-what).

<!-- matrix -->
| | Address | Observer | Operator | Supervisor | Investigator | Administrator | Auditor |
|---|---|:-:|:-:|:-:|:-:|:-:|:-:|
| GET | `/actuator` | – | – | – | – | yes | – |
| GET | `/actuator/health` | – | – | – | – | yes | – |
| GET | `/actuator/health/**` | – | – | – | – | yes | – |
| GET | `/actuator/info` | – | – | – | – | yes | – |
| GET | `/actuator/metrics` | – | – | – | – | yes | – |
| GET | `/actuator/metrics/{requiredMetricName}` | – | – | – | – | yes | – |
| GET | `/api/v1/access` | yes | yes | yes | yes | yes | yes |
| GET | `/api/v1/airspace/activations` | – | yes | yes | yes | – | yes |
| POST | `/api/v1/airspace/activations/manual` | – | – | yes | – | – | – |
| POST | `/api/v1/airspace/activations/notam` | – | – | yes | – | – | – |
| DELETE | `/api/v1/airspace/activations/{id}` | – | – | yes | – | – | – |
| GET | `/api/v1/airspace/cycles` | yes | yes | yes | yes | – | – |
| GET | `/api/v1/airspace/volumes` | yes | yes | yes | yes | – | – |
| GET | `/api/v1/airspace/volumes/3d` | yes | yes | yes | yes | – | – |
| GET | `/api/v1/alerts` | – | yes | yes | yes | – | yes |
| POST | `/api/v1/alerts/{id}/acknowledge` | – | yes | yes | – | – | – |
| POST | `/api/v1/alerts/{id}/clear` | – | yes | yes | – | – | – |
| POST | `/api/v1/alerts/{id}/suppress` | – | yes | yes | – | – | – |
| GET | `/api/v1/audit` | – | – | – | – | – | yes |
| GET | `/api/v1/audit/check` | – | – | – | – | – | yes |
| GET | `/api/v1/diagnostics/dead-letters` | – | – | – | – | yes | – |
| GET | `/api/v1/diagnostics/pipeline-metrics` | – | – | – | – | yes | – |
| GET | `/api/v1/emergency-access` | – | yes | yes | yes | – | yes |
| POST | `/api/v1/emergency-access` | yes | yes | – | – | – | – |
| POST | `/api/v1/emergency-access/end` | yes | yes | – | – | – | – |
| GET | `/api/v1/emergency-access/queue` | – | – | – | – | – | yes |
| POST | `/api/v1/emergency-access/{number}/review` | – | – | – | – | – | yes |
| GET | `/api/v1/feeds/status` | yes | yes | yes | yes | yes | – |
| GET | `/api/v1/interference` | yes | yes | yes | yes | – | – |
| GET | `/api/v1/obstacles/turbines` | yes | yes | yes | yes | – | – |
| GET | `/api/v1/obstacles/turbines/clearance` | yes | yes | yes | yes | – | – |
| GET | `/api/v1/obstacles/turbines/clearance/aircraft` | yes | yes | yes | yes | – | – |
| GET | `/api/v1/obstacles/turbines/geometry` | yes | yes | yes | yes | – | – |
| GET | `/api/v1/obstacles/turbines/hoist-exceptions` | – | yes | yes | yes | – | yes |
| POST | `/api/v1/obstacles/turbines/hoist-exceptions` | – | – | yes | – | – | – |
| DELETE | `/api/v1/obstacles/turbines/hoist-exceptions/{id}` | – | – | yes | – | – | – |
| POST | `/api/v1/obstacles/turbines/import` | – | – | – | – | yes | – |
| GET | `/api/v1/offshore-flights` | yes | yes | yes | yes | – | – |
| POST | `/api/v1/offshore-flights` | – | yes | yes | – | – | – |
| GET | `/api/v1/offshore-flights/alerting` | yes | yes | yes | yes | – | – |
| GET | `/api/v1/offshore-flights/places` | yes | yes | yes | yes | – | – |
| GET | `/api/v1/offshore-flights/search-areas` | yes | yes | yes | yes | – | – |
| POST | `/api/v1/offshore-flights/{id}/arrive` | – | yes | yes | – | – | – |
| POST | `/api/v1/offshore-flights/{id}/cancel` | – | yes | yes | – | – | – |
| POST | `/api/v1/offshore-flights/{id}/depart` | – | yes | yes | – | – | – |
| POST | `/api/v1/offshore-flights/{id}/report` | – | yes | yes | – | – | – |
| POST | `/api/v1/offshore-flights/{id}/revise` | – | yes | yes | – | – | – |
| POST | `/api/v1/offshore-flights/{id}/search` | – | yes | yes | – | – | – |
| GET | `/api/v1/offshore-flights/{id}/search-pattern` | yes | yes | yes | yes | – | – |
| GET | `/api/v1/offshore-log` | – | yes | yes | yes | – | yes |
| POST | `/api/v1/offshore-log/handovers` | – | yes | yes | – | – | – |
| GET | `/api/v1/offshore-log/handovers/{number}/report.pdf` | – | yes | yes | yes | – | yes |
| POST | `/api/v1/offshore-log/notes` | – | yes | yes | – | – | – |
| GET | `/api/v1/tactical` | yes | yes | yes | yes | – | – |
| GET | `/api/v1/terrain-warnings` | yes | yes | yes | yes | – | – |
| GET | `/api/v1/tracks` | yes | yes | yes | yes | – | – |
| GET | `/api/v1/tracks/{icao24}/trail` | yes | yes | yes | yes | – | – |
| POST | `/api/v1/tracks/{systemTrackNumber}/identity` | – | yes | yes | – | – | – |
| GET | `/api/v1/tracks/{systemTrackNumber}/identity/history` | – | yes | yes | yes | – | yes |
| POST | `/api/v1/tracks/{systemTrackNumber}/identity/release` | – | yes | yes | – | – | – |
| GET | `/api/v1/weather/agl` | yes | yes | yes | yes | – | – |
| GET | `/api/v1/weather/altimetry/correct` | yes | yes | yes | yes | – | – |
| GET | `/api/v1/weather/geoid` | yes | yes | yes | yes | – | – |
| GET | `/api/v1/weather/regions` | yes | yes | yes | yes | – | – |
| GET | `/api/v1/weather/regions/{regionId}` | yes | yes | yes | yes | – | – |
| GET | `/error` | – | – | – | – | – | – |
| POST | `/error` | – | – | – | – | – | – |
| SUBSCRIBE | `/app/airspace.{region}/snapshot` | yes | yes | yes | yes | – | – |
| SUBSCRIBE | `/app/restricted.airspace.{region}/snapshot` | – | yes | yes | yes | – | – |
| SUBSCRIBE | `/app/airspace.{region}/resume.{lastSequence}` | yes | yes | yes | yes | – | – |
| SUBSCRIBE | `/app/restricted.airspace.{region}/resume.{lastSequence}` | – | yes | yes | yes | – | – |
| SUBSCRIBE | `/topic/airspace.{region}` | yes | yes | yes | yes | – | – |
| SUBSCRIBE | `/topic/restricted.airspace.{region}` | – | yes | yes | yes | – | – |
<!-- end -->

- **yes:** the endpoint itself answered. **–:** refused with 403 `HT_NOT_ALLOWED`, before the endpoint was asked.
- **Without a role, or with more than one:** refused everywhere, except `GET /api/v1/access`, which says that there is no role. The same test checks this.
- **Without a valid token:** refused everywhere with 401, see `NothingAnswersWithoutTokenTest`. Open for everybody are only `GET /actuator/health/liveness` and `/readiness`, which say up or down. In this table they belong to `/actuator/health/**`.
- **With emergency access,** an observer also has the column of the operator, and an operator that of the supervisor. Not for SUBSCRIBE. `EmergencyAccessTest` measures this at each endpoint, see [ADR-0030](../adr/0030-emergency-access.md).
- **SUBSCRIBE:** the destinations of the WebSocket, asked for every region.
- **yes** does not mean the same answer for everybody. What is restricted is only in the answers for operator, supervisor, investigator and auditor, see `RestrictedTrackTest` and [ADR-0028](../adr/0028-release-labels.md).
- `/error` is the page that the server itself uses after a mistake. Nobody can ask for it.
