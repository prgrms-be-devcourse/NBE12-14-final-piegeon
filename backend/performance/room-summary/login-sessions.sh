#!/usr/bin/env bash
set -euo pipefail

BASE_URL="${1:-http://localhost:8081}"
OUTPUT_FILE="${2:?usage: login-sessions.sh BASE_URL OUTPUT_FILE}"
PASSWORD="${BENCH_PASSWORD:-RoomSummaryBench-Only-2026!}"
TEMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TEMP_DIR"' EXIT
: > "$OUTPUT_FILE"

for index in $(seq -w 1 30); do
  email="bench-vu-${index}@local.test"
  curl --fail --silent --show-error -D "$TEMP_DIR/headers" -o /dev/null \
    -H 'Content-Type: application/json' \
    --data "{\"email\":\"${email}\",\"password\":\"${PASSWORD}\"}" \
    "$BASE_URL/api/auth/login"
  session_id="$(awk 'tolower($1) == "set-cookie:" && $2 ~ /^SESSION=/ {sub(/^SESSION=/, "", $2); sub(/;.*/, "", $2); print $2}' "$TEMP_DIR/headers")"
  if [[ -z "$session_id" ]]; then
    echo "No SESSION cookie returned for $email." >&2
    exit 1
  fi
  printf '%s\n' "$session_id" >> "$OUTPUT_FILE"
done

if [[ "$(wc -l < "$OUTPUT_FILE" | tr -d ' ')" != 30 ]]; then
  echo 'Expected exactly 30 independent sessions.' >&2
  exit 1
fi
echo "Prepared 30 viewer sessions before the measured intervals."
