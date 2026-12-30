#!/usr/bin/env bash
# HeliTrack 3D Denmark - Kafka Topic Bootstrap & Smoke Test (Sub-Task 1.1.3)
# One-shot initialization script that creates the first surveillance topic with explicit
# partition count and retention, then round-trips a record keyed by a Danish ICAO24
# aircraft address and verifies it lands on the exact partition predicted by Kafka's
# Murmur2 partitioner.

set -euo pipefail

BOOTSTRAP_SERVER="${KAFKA_BOOTSTRAP_SERVER:-kafka:29092}"
TOPIC_NAME="${HELITRACK_RAW_TOPIC:-surveillance.raw}"
TOPIC_PARTITIONS="${HELITRACK_RAW_PARTITIONS:-6}"
TOPIC_REPLICATION_FACTOR="${HELITRACK_RAW_REPLICATION_FACTOR:-1}"
# 48 hours in milliseconds (48 * 3600 * 1000): minimum tracking retention under EU SPA.HOFO guidance.
TOPIC_RETENTION_MS="${HELITRACK_RAW_RETENTION_MS:-172800000}"

# Test aircraft address inside Denmark's ICAO 24-bit block (458000-45FFFF).
SMOKE_ICAO24="${HELITRACK_SMOKE_ICAO24:-4581A2}"

# Pure-Bash implementation of org.apache.kafka.common.utils.Utils.murmur2 + Utils.toPositive,
# matching Kafka's BuiltInPartitioner for UTF-8 string keys without requiring javac inside the JRE image.
kafka_murmur2_partition() {
  local key="$1"
  local num_partitions="$2"

  local -a bytes=()
  local hex
  for hex in $(printf '%s' "${key}" | od -An -tx1 -v); do
    bytes+=($((16#${hex})))
  done

  local length="${#bytes[@]}"
  local seed=$((0x9747b28c))
  local m=$((0x5bd1e995))
  local r=24
  local mask=$((0xffffffff))

  local h=$(( (seed ^ length) & mask ))
  local length4=$(( length / 4 ))
  local i i4 k

  for (( i = 0; i < length4; i++ )); do
    i4=$(( i * 4 ))
    k=$(( (bytes[i4] & 0xff)
        | ((bytes[i4 + 1] & 0xff) << 8)
        | ((bytes[i4 + 2] & 0xff) << 16)
        | ((bytes[i4 + 3] & 0xff) << 24) ))
    k=$(( (k * m) & mask ))
    k=$(( (k ^ (k >> r)) & mask ))
    k=$(( (k * m) & mask ))
    h=$(( (h * m) & mask ))
    h=$(( (h ^ k) & mask ))
  done

  local rem=$(( length % 4 ))
  local base=$(( length - rem ))
  if (( rem == 3 )); then
    h=$(( (h ^ ((bytes[base + 2] & 0xff) << 16)) & mask ))
  fi
  if (( rem >= 2 )); then
    h=$(( (h ^ ((bytes[base + 1] & 0xff) << 8)) & mask ))
  fi
  if (( rem >= 1 )); then
    h=$(( (h ^ (bytes[base] & 0xff)) & mask ))
    h=$(( (h * m) & mask ))
  fi

  h=$(( (h ^ (h >> 13)) & mask ))
  h=$(( (h * m) & mask ))
  h=$(( (h ^ (h >> 15)) & mask ))

  local positive=$(( h & 0x7fffffff ))
  echo $(( positive % num_partitions ))
}

create_and_verify_topic() {
  local name="$1"
  local partitions="$2"
  local retention_ms="$3"
  local cleanup_policy="$4"

  echo "Creating topic '${name}' (partitions=${partitions}, rf=${TOPIC_REPLICATION_FACTOR}, retention.ms=${retention_ms}, cleanup.policy=${cleanup_policy})..."
  /opt/kafka/bin/kafka-topics.sh \
    --bootstrap-server "${BOOTSTRAP_SERVER}" \
    --create \
    --if-not-exists \
    --topic "${name}" \
    --partitions "${partitions}" \
    --replication-factor "${TOPIC_REPLICATION_FACTOR}" \
    --config "retention.ms=${retention_ms}" \
    --config "cleanup.policy=${cleanup_policy}"

  local desc
  desc="$(/opt/kafka/bin/kafka-topics.sh --bootstrap-server "${BOOTSTRAP_SERVER}" --describe --topic "${name}")"
  echo "${desc}"

  if ! grep -q "PartitionCount: ${partitions}" <<< "${desc}"; then
    echo "ERROR: Expected PartitionCount ${partitions} for topic '${name}'." >&2
    exit 1
  fi
  if ! grep -q "retention.ms=${retention_ms}" <<< "${desc}"; then
    echo "ERROR: Expected retention.ms=${retention_ms} for topic '${name}'." >&2
    exit 1
  fi
}

# ADR-0005 core topics + dead-letter topic (all co-partitioned by uppercase ICAO24 key).
create_and_verify_topic "${TOPIC_NAME}" "${TOPIC_PARTITIONS}" "${TOPIC_RETENTION_MS}" "delete"
create_and_verify_topic "${HELITRACK_RAW_DLT_TOPIC:-surveillance.raw.dlt}" "${TOPIC_PARTITIONS}" "${HELITRACK_RAW_DLT_RETENTION_MS:-1209600000}" "delete"
create_and_verify_topic "${HELITRACK_TRACK_TOPIC:-track.state}" "${TOPIC_PARTITIONS}" "${HELITRACK_TRACK_RETENTION_MS:-86400000}" "compact,delete"
create_and_verify_topic "${HELITRACK_ALERT_TOPIC:-alert.event}" "${TOPIC_PARTITIONS}" "${HELITRACK_ALERT_RETENTION_MS:-2592000000}" "delete"

EXPECTED_PARTITION="$(kafka_murmur2_partition "${SMOKE_ICAO24}" "${TOPIC_PARTITIONS}")"
SMOKE_ID="bootstrap-$(date -u +%Y%m%dT%H%M%SZ)-$$"
SMOKE_PAYLOAD="{\"eventType\":\"BOOTSTRAP_SMOKE\",\"icao24\":\"${SMOKE_ICAO24}\",\"provenance\":\"SIMULATED\",\"smokeId\":\"${SMOKE_ID}\"}"

# Capture the current end offset of the expected partition before producing so the consumer
# reads only the newly produced smoke record, even across repeated stack restarts.
OFFSET_LINE="$(/opt/kafka/bin/kafka-get-offsets.sh \
  --bootstrap-server "${BOOTSTRAP_SERVER}" \
  --topic "${TOPIC_NAME}" \
  --partitions "${EXPECTED_PARTITION}" \
  --time -1)"
START_OFFSET="${OFFSET_LINE##*:}"

echo "Round-tripping smoke record for ICAO24 '${SMOKE_ICAO24}' (expected partition=${EXPECTED_PARTITION}, start offset=${START_OFFSET})..."
printf '%s:%s\n' "${SMOKE_ICAO24}" "${SMOKE_PAYLOAD}" | \
  /opt/kafka/bin/kafka-console-producer.sh \
    --bootstrap-server "${BOOTSTRAP_SERVER}" \
    --topic "${TOPIC_NAME}" \
    --reader-property parse.key=true \
    --reader-property key.separator=:

CONSUMED="$(/opt/kafka/bin/kafka-console-consumer.sh \
  --bootstrap-server "${BOOTSTRAP_SERVER}" \
  --topic "${TOPIC_NAME}" \
  --partition "${EXPECTED_PARTITION}" \
  --offset "${START_OFFSET}" \
  --max-messages 1 \
  --timeout-ms 10000 \
  --formatter-property print.partition=true \
  --formatter-property print.key=true \
  --formatter-property key.separator=:)"

echo "Consumed record: ${CONSUMED}"

EXPECTED_PREFIX="Partition:${EXPECTED_PARTITION}:${SMOKE_ICAO24}:"
if [[ "${CONSUMED}" != "${EXPECTED_PREFIX}"* ]] || [[ "${CONSUMED}" != *"${SMOKE_ID}"* ]]; then
  echo "ERROR: Round-trip verification failed for key '${SMOKE_ICAO24}' on partition ${EXPECTED_PARTITION}." >&2
  exit 1
fi

echo "PASS: Record keyed by '${SMOKE_ICAO24}' round-tripped through expected partition ${EXPECTED_PARTITION} of '${TOPIC_NAME}'."
