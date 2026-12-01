# Room summary performance baseline

This benchmark is for the isolated local `chakchak_perf_test` MySQL schema. Never point it at a shared, staging, or production database. The pre-existing `chakchak` schema is not used for fixture data.

## Fixture

`seed.sh` creates 31 benchmark accounts and `seed.sql` creates four rooms with 100, 1,000, 10,000, and 50,000 unread changes. Every room has 30 distinct viewer members and one separate writer. The viewers' `last_seen_at` is 30 days old and each change is one day old. Exactly 20% are `PLACE_REGISTERED` changes with real place candidate rows. The seed refuses a duplicate run and never deletes data. Do not call `/seen` during a run.

## Run the full matrix

Requires macOS, JDK 21, Docker with `chakchak-mysql`, k6, curl, lsof, Python 3, and the already seeded `chakchak_perf_test` schema.

```sh
cd backend
./performance/room-summary/run.sh
```

`run.sh` builds an executable JAR, starts the app once per size on port 8081, waits for Prometheus, prepares 30 independent sessions before measurement, runs a 30 second warm-up, then performs three separate two-minute measurements at 30 VU with no think time. The app process is restarted between sizes and only the Java PID started by the script is stopped. If port 8081 is occupied, the script stops without terminating that process. It records the current listener, if any, on port 8080 and 8081 in `results/run-environment.txt`; it does not stop either. An earlier run found port 8080 occupied but did not capture its owner, so the historical PID/process identity is unknown. Current port ownership is recorded afresh each run.

The app uses `-Xms2g -Xmx2g`, `local`, the dedicated datasource, disabled rate limiting, disabled agenda and room cleanup schedulers, and disabled Hibernate SQL logging. Hikari maximum pool size and minimum idle are both fixed at 10. The script records k6, app, DB, host/JDK, port owner, and JVM details.

Immediately before and after each two-minute measurement, the script saves Prometheus snapshots and computes GC pause and summary HTTP counter deltas. During each measurement it samples heap and Hikari metrics every 10 seconds into a TSV tagged with size and round. Session login happens before these snapshots, so GC and HTTP deltas describe the measured interval only. Actuator scrapes are emitted as periodic samples, not included in the summary URI HTTP delta.

Outputs include `results/warmup-<size>.json`, `results/summary-<size>-run<round>.json`, before/after `.prom` snapshots, `metrics-<size>-run<round>-delta.txt`, periodic `metrics-<size>-run<round>-samples.tsv`, app logs, and the environment record. `summarize.py` prints p95, throughput, and check failure rate for each round and median.

## 10,000 change JFR profile

The JFR profile already captured for baseline-v1 is in `results/profiling/`:

- `single-10000.jfr`: one authenticated GET request, 468.8 ms at the curl client, `totalChanges=10000`.
- `load-10000-30vu.jfr` and `.json`: 30 VU for two minutes, no think time, with JFR `profile` settings.
- `REPORT.md`: sampled stack findings and the limits on segment timing attribution.

The JFR capture was diagnostic and is not part of the future comparison run. JFR sampling can change latency and heap behavior. No application or place-domain source code was modified for profiling.

## Existing baseline-v1

All result files from the first baseline are preserved under `results/baseline-v1/`. Do not remove benchmark rows, users, or the test schema without the owner's confirmation.
