#!/usr/bin/env bash
set -euo pipefail

BASE_URL="${BASE_URL:-http://localhost:8081}"
CONTAINER="${MYSQL_CONTAINER:-chakchak-mysql}"
DB_NAME="chakchak_perf_test"
PASSWORD="${BENCH_PASSWORD:-RoomSummaryBench-Only-2026!}"
SEED_DIR="$(cd "$(dirname "$0")" && pwd)"

versions="$(docker exec "$CONTAINER" mysql -uchakchak -pchakchak -N "$DB_NAME" -e \
  "SELECT COUNT(*) FROM flyway_schema_history WHERE success = 1")"
if [[ "$versions" != "21" ]]; then
  echo "The app has not migrated $DB_NAME yet. Start it against the isolated schema first." >&2
  exit 1
fi

existing="$(docker exec "$CONTAINER" mysql -uchakchak -pchakchak -N "$DB_NAME" -e \
  "SELECT COUNT(*) FROM users WHERE email LIKE 'bench-%@local.test'")"
if [[ "$existing" != "0" ]]; then
  echo "Benchmark users already exist ($existing); refusing to duplicate or delete data." >&2
  exit 1
fi

BASE_URL="$BASE_URL" BENCH_PASSWORD="$PASSWORD" "$SEED_DIR/signup.sh"
docker exec -i "$CONTAINER" mysql -uchakchak -pchakchak "$DB_NAME" < "$SEED_DIR/seed.sql"
echo "Seeded rooms for 100, 1,000, 10,000, and 50,000 unread changes."
