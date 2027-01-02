#!/usr/bin/env bash
# Runs the Sub-Task 1.7.5 Playwright end-to-end test against the real Spring Boot simulator
# backend and the Vite/React + CesiumJS 3D globe frontend on localhost (127.0.0.1).
#
# Preconditions: PostgreSQL + PostGIS and Keycloak running (docker compose up -d --wait) and backend
# JAR built. The tests create the users e2e and e2e-sign-in, or give them new passwords.

set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
BACKEND_PID=""
FRONTEND_PID=""

cleanup() {
  if [[ -n "${FRONTEND_PID}" ]] && kill -0 "${FRONTEND_PID}" 2>/dev/null; then
    kill "${FRONTEND_PID}" 2>/dev/null || true
  fi
  if [[ -n "${BACKEND_PID}" ]] && kill -0 "${BACKEND_PID}" 2>/dev/null; then
    kill "${BACKEND_PID}" 2>/dev/null || true
  fi
}
trap cleanup EXIT

JAR_PATH="$(ls "${REPO_ROOT}"/backend/target/helitrack-backend-*.jar 2>/dev/null | grep -v '\.original$' | head -n 1)"
if [[ -z "${JAR_PATH}" ]]; then
  echo "Backend JAR not found; run '(cd backend && ./mvnw -B -DskipTests package)' first." >&2
  exit 1
fi

echo "Starting HeliTrack backend (simulator mode, 10x speed)..."
(
  cd "${REPO_ROOT}/backend"
  HELITRACK_TRAFFIC_SOURCE=simulator \
  HELITRACK_SIM_FEEDER_ENABLED=true \
  HELITRACK_SIM_SPEED_MULTIPLIER=10.0 \
  HELITRACK_SECRETS_DIR="${REPO_ROOT}/infra/secrets" \
  java -jar "${JAR_PATH}" > /tmp/helitrack-e2e-backend.log 2>&1
) &
BACKEND_PID=$!

echo "Starting HeliTrack frontend dev server (127.0.0.1:5173)..."
(
  cd "${REPO_ROOT}/frontend"
  npm run dev > /tmp/helitrack-e2e-frontend.log 2>&1
) &
FRONTEND_PID=$!

echo "Waiting for backend /actuator/health/liveness and frontend..."
for _ in $(seq 1 60); do
  if curl -fsS http://127.0.0.1:8080/actuator/health/liveness >/dev/null 2>&1 \
     && curl -fsS http://127.0.0.1:5173/ >/dev/null 2>&1; then
    break
  fi
  sleep 0.5
done

if ! curl -fsS http://127.0.0.1:8080/actuator/health/liveness >/dev/null 2>&1; then
  echo "Backend failed to start. Log tail:" >&2
  tail -n 40 /tmp/helitrack-e2e-backend.log >&2
  exit 1
fi

echo "Running Playwright E2E suite..."
(cd "${REPO_ROOT}/frontend" && npm run test:e2e)
