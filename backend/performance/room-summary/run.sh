#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
BACKEND_DIR="$(cd "$SCRIPT_DIR/../../.." && pwd)"
RESULTS_DIR="${OUT_DIR:-$SCRIPT_DIR/results}"
APP_PORT="${APP_PORT:-8081}"
BASE_URL="${BASE_URL:-http://localhost:$APP_PORT}"
DB_CONTAINER="${MYSQL_CONTAINER:-chakchak-mysql}"
DB_NAME="${MYSQL_DATABASE:-chakchak_perf_test}"
DB_USER="${MYSQL_USERNAME:-chakchak}"
DB_PASSWORD="${MYSQL_PASSWORD:-chakchak}"
JAVA_HOME="${JAVA_HOME:-$(/usr/libexec/java_home -v 21)}"
export JAVA_HOME
PATH="$JAVA_HOME/bin:$PATH"
export PATH
JAVA="$JAVA_HOME/bin/java"
JFR_BIN="$JAVA_HOME/bin/jfr"
APP_LOG="$RESULTS_DIR/app.log"
META_FILE="$RESULTS_DIR/run-environment.txt"

mkdir -p "$RESULTS_DIR"
if [[ -n "$(find "$RESULTS_DIR" -maxdepth 1 -type f -print -quit)" ]]; then
  echo "Refusing to overwrite root-level result files in $RESULTS_DIR. Choose a fresh OUT_DIR." >&2
  exit 1
fi

record_port_owner() {
  local port="$1"
  echo "port_${port}_listeners:"
  lsof -nP -iTCP:"$port" -sTCP:LISTEN 2>/dev/null || echo "(none)"
}

{
  date '+started_at: %Y-%m-%dT%H:%M:%S%z'
  echo "k6_location: $(command -v k6)"
  k6 version
  echo "app_location: local Java process launched by this run.sh on port $APP_PORT"
  echo "database_location: local Docker container $DB_CONTAINER, database $DB_NAME"
  docker inspect "$DB_CONTAINER" --format 'database_image: {{.Config.Image}}'
  docker inspect "$DB_CONTAINER" --format 'database_port_bindings: {{json .HostConfig.PortBindings}}'
  record_port_owner 8080
  record_port_owner "$APP_PORT"
  sw_vers
  sysctl -n machdep.cpu.brand_string hw.logicalcpu hw.physicalcpu hw.memsize
  "$JAVA" -version 2>&1
  "$JFR_BIN" --version
  echo "jvm_options: -Xms2g -Xmx2g"
  echo "pool: Hikari maximum pool size 10; minimum idle 10"
} > "$META_FILE" 2>&1

cd "$BACKEND_DIR"
GRADLE_USER_HOME="${GRADLE_USER_HOME:-/tmp/room-summary-gradle}" \
  /Users/apple/NBE12-14-final-piegeon/backend/gradlew -p /Users/apple/NBE12-14-final-piegeon/backend --no-daemon -x spotlessApply -x spotlessJavaApply bootJar
APP_JAR="$(find /Users/apple/NBE12-14-final-piegeon/backend/build/libs -maxdepth 1 -type f -name '*-SNAPSHOT.jar' ! -name '*-plain.jar' -print -quit)"
if [[ -z "$APP_JAR" ]]; then
  echo 'Could not find executable bootJar.' >&2
  exit 1
fi

app_pid=''
stop_app() {
  if [[ -n "$app_pid" ]] && kill -0 "$app_pid" 2>/dev/null; then
    kill "$app_pid"
    wait "$app_pid" || true
  fi
  app_pid=''
}
trap stop_app EXIT INT TERM

for spec in '100:1:100' '1000:2:1000' '10000:3:10000' '50000:4:50000'; do
  IFS=: read -r expected ordinal size <<< "$spec"
  room_id="$(docker exec "$DB_CONTAINER" mysql -u"$DB_USER" -p"$DB_PASSWORD" -N "$DB_NAME" \
    -e "SELECT id FROM plan_room WHERE invite_code = CONCAT('BCH', LPAD(${ordinal}, 5, '0'))")"
  if [[ -z "$room_id" ]]; then
    echo "No benchmark room for $size changes in $DB_NAME. Run seed.sh first." >&2
    exit 1
  fi

  if lsof -nP -iTCP:"$APP_PORT" -sTCP:LISTEN >/dev/null 2>&1; then
    echo "Port $APP_PORT is already in use. See $META_FILE; no process was stopped." >&2
    exit 1
  fi

  echo "Starting app for ${size} changes on port ${APP_PORT}." | tee -a "$META_FILE"
  SPRING_PROFILES_ACTIVE=local \
  SPRING_DATASOURCE_URL="jdbc:mysql://localhost:3306/$DB_NAME" \
  SPRING_DATASOURCE_USERNAME="$DB_USER" SPRING_DATASOURCE_PASSWORD="$DB_PASSWORD" \
  SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE=10 \
  SPRING_DATASOURCE_HIKARI_MINIMUM_IDLE=10 \
  SERVER_PORT="$APP_PORT" APP_RATE_LIMIT_ENABLED=false \
  APP_SCHEDULER_AGENDA_DEADLINE_CRON=- APP_SCHEDULER_ROOM_CLEANUP_CRON=- \
  LOGGING_LEVEL_ORG_HIBERNATE_SQL=OFF \
  "$JAVA" -Xms2g -Xmx2g -jar "$APP_JAR" >> "$APP_LOG" 2>&1 &
  app_pid=$!

  ready=0
  for attempt in $(seq 1 90); do
    if curl --max-time 2 -fsS "$BASE_URL/actuator/prometheus" >/dev/null; then
      ready=1
      break
    fi
    if ! kill -0 "$app_pid" 2>/dev/null; then
      tail -80 "$APP_LOG" >&2
      echo 'Benchmark app exited before becoming ready.' >&2
      exit 1
    fi
    sleep 1
  done
  if [[ "$ready" != 1 ]]; then
    tail -80 "$APP_LOG" >&2
    echo 'Benchmark app readiness timed out.' >&2
    exit 1
  fi

  session_file="$(mktemp)"
  "$SCRIPT_DIR/login-sessions.sh" "$BASE_URL" "$session_file"
  SESSION_IDS="$(paste -sd, "$session_file")"
  rm -f "$session_file"

  ROOM_ID="$room_id" EXPECTED_CHANGES="$expected" BASE_URL="$BASE_URL" SESSION_IDS="$SESSION_IDS" \
    MODE=warmup k6 run --summary-export "$RESULTS_DIR/warmup-${size}.json" "$SCRIPT_DIR/k6-summary.js"

  for round in 1 2 3; do
    before="$RESULTS_DIR/metrics-${size}-run${round}-before.prom"
    after="$RESULTS_DIR/metrics-${size}-run${round}-after.prom"
    delta="$RESULTS_DIR/metrics-${size}-run${round}-delta.txt"
    samples="$RESULTS_DIR/metrics-${size}-run${round}-samples.tsv"
    curl --fail --silent --show-error "$BASE_URL/actuator/prometheus" > "$before"

    "$SCRIPT_DIR/sample-actuator.sh" "$BASE_URL" "$size" "$round" "$samples" 10 &
    sampler_pid=$!
    ROOM_ID="$room_id" EXPECTED_CHANGES="$expected" BASE_URL="$BASE_URL" SESSION_IDS="$SESSION_IDS" \
      MODE=measurement k6 run --summary-export "$RESULTS_DIR/summary-${size}-run${round}.json" \
      "$SCRIPT_DIR/k6-summary.js"
    kill "$sampler_pid" 2>/dev/null || true
    wait "$sampler_pid" 2>/dev/null || true

    curl --fail --silent --show-error "$BASE_URL/actuator/prometheus" > "$after"
    python3 "$SCRIPT_DIR/metrics-delta.py" "$before" "$after" "$size" "$round" > "$delta"
  done

  stop_app
  echo "Stopped only the app process started by run.sh for size ${size}." | tee -a "$META_FILE"
done

echo "Benchmark complete. Results are in $RESULTS_DIR."
