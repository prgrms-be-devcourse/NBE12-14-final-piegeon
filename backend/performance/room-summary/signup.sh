#!/usr/bin/env bash
set -euo pipefail

BASE_URL="${BASE_URL:-http://localhost:8081}"
PASSWORD="${BENCH_PASSWORD:-RoomSummaryBench-Only-2026!}"

for index in $(seq -w 1 30); do
  email="bench-vu-${index}@local.test"
  curl --fail --silent --show-error -X POST "${BASE_URL}/api/auth/signup" \
    -H 'Content-Type: application/json' \
    --data "{\"email\":\"${email}\",\"name\":\"Bench VU ${index}\",\"password\":\"${PASSWORD}\"}" >/dev/null
done

curl --fail --silent --show-error -X POST "${BASE_URL}/api/auth/signup" \
  -H 'Content-Type: application/json' \
  --data "{\"email\":\"bench-writer@local.test\",\"name\":\"Bench writer\",\"password\":\"${PASSWORD}\"}" >/dev/null

echo "Created 31 benchmark users (or stopped on existing user); signup is intentionally one-time."
