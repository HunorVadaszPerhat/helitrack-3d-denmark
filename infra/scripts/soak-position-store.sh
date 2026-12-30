#!/usr/bin/env bash
# HeliTrack 3D Denmark - 10-minute 5,000 positions/s sustained partition soak test (Sub-Task 2.2.1).
# Usage:
#   ./infra/scripts/soak-position-store.sh [duration_seconds=600] [rate_per_sec=5000]
set -euo pipefail

DURATION_SECONDS="${1:-600}"
RATE_PER_SEC="${2:-5000}"
PG_CONTAINER="${HELITRACK_PG_CONTAINER:-helitrack-postgres}"
DB_USER="${HELITRACK_OWNER_ROLE:-helitrack_owner}"
DB_NAME="${HELITRACK_DB:-helitrack}"

echo "Starting ${DURATION_SECONDS}s soak at ${RATE_PER_SEC} pos/s against ${PG_CONTAINER}..."

docker exec -i "${PG_CONTAINER}" psql -U "${DB_USER}" -d "${DB_NAME}" -v ON_ERROR_STOP=1 <<'SQL'
SET search_path TO helitrack, public;
SELECT ensure_position_report_partition(DATE '2026-12-20');
INSERT INTO surveillance_source (source_id, provenance) VALUES ('soak-test', 'SIMULATED') ON CONFLICT DO NOTHING;
INSERT INTO aircraft (icao24, last_callsign) VALUES ('4589FF', 'SIMSOAK') ON CONFLICT DO NOTHING;
SQL

TOTAL_ROWS=0
START_EPOCH="$(date +%s)"
for (( sec = 0; sec < DURATION_SECONDS; sec++ )); do
  OFFSET_BASE=$(( sec * RATE_PER_SEC ))
  docker exec -i "${PG_CONTAINER}" psql -U "${DB_USER}" -d "${DB_NAME}" -q -v ON_ERROR_STOP=1 <<SQL
SET search_path TO helitrack, public;
INSERT INTO position_report (
  icao24, source_id, time_of_applicability, time_of_receipt, position, position_z_reference
)
SELECT
  '4589FF',
  'soak-test',
  TIMESTAMPTZ '2026-12-20T00:00:00Z' + ((${OFFSET_BASE} + g) * INTERVAL '100 microseconds'),
  TIMESTAMPTZ '2026-12-20T00:00:01Z' + ((${OFFSET_BASE} + g) * INTERVAL '100 microseconds'),
  ST_SetSRID(ST_MakePoint(8.55 + (g % 100) * 0.001, 55.52 + (g % 100) * 0.001, 450.0), 4326),
  'WGS84_ELLIPSOID'
FROM generate_series(1, ${RATE_PER_SEC}) AS g;
SQL
  TOTAL_ROWS=$(( TOTAL_ROWS + RATE_PER_SEC ))
done
END_EPOCH="$(date +%s)"
ELAPSED=$(( END_EPOCH - START_EPOCH ))
echo "Soak complete: ${TOTAL_ROWS} rows ingested in ${ELAPSED}s."

DROP_START_MS="$(date +%s%3N)"
docker exec -i "${PG_CONTAINER}" psql -U "${DB_USER}" -d "${DB_NAME}" -v ON_ERROR_STOP=1 <<'SQL'
SET search_path TO helitrack, public;
SELECT drop_expired_position_report_partitions(48, TIMESTAMPTZ '2026-12-30T12:00:00Z');
SQL
DROP_END_MS="$(date +%s%3N)"
echo "Expired daily partition dropped in $(( DROP_END_MS - DROP_START_MS )) ms."
