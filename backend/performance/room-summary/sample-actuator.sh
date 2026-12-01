#!/usr/bin/env bash
set -euo pipefail

BASE_URL="${1:-http://localhost:8081}"
SIZE="${2:?size required}"
ROUND="${3:?round required}"
OUTPUT="${4:?output required}"
INTERVAL="${5:-10}"

while true; do
  timestamp="$(date '+%Y-%m-%dT%H:%M:%S%z')"
  if ! curl --max-time 8 --fail --silent --show-error "$BASE_URL/actuator/prometheus" |
    awk -v ts="$timestamp" -v size="$SIZE" -v round="$ROUND" '
      /^(jvm_memory_used_bytes|jvm_memory_max_bytes)\{area="heap"/ ||
      /^jvm_gc_pause_seconds_(count|sum)\{/ ||
      /^hikaricp_connections_(active|idle|max|min|pending|timeout_total)\{/ {
        print ts "\t" size "\t" round "\t" $0
      }
    ' >> "$OUTPUT"; then
    echo "$timestamp\t$SIZE\t$ROUND\tactuator_scrape_failed" >> "$OUTPUT"
  fi
  sleep "$INTERVAL"
done
