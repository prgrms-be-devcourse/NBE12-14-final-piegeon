# 10,000 change room summary: JFR profile

## Capture conditions

- Target: local Docker MySQL 8.0.46, `chakchak_perf_test`, benchmark room `id=3` with exactly 10,000 unread changes. Viewer `bench-vu-01`; no `/seen` calls.
- App and k6 ran locally on the M1 Pro Mac. DB ran in the local `chakchak-mysql` Docker container at `localhost:3306`.
- App port: 8081 because the earlier baseline launch found 8080 occupied. That historical process identity/PID was not captured. At the time of this profiling run, `lsof` found no listener on either 8080 or 8081 before startup. No other process was terminated.
- JFR setting: `profile`. Fixed heap: `-Xms2g -Xmx2g`. The captured app process actually ran Java 25.0.2 (the shell's default `java`), even though the JFR reader later used Temurin 21.0.13. This makes the JFR timing diagnostic; the updated repeat script explicitly launches Temurin JDK 21.
- SQL detail logging and rate limits were disabled. Room cleanup and agenda deadline schedulers were disabled.

## Single request

One authenticated GET returned HTTP 200, `totalChanges=10000`, and client wall time **468.8 ms**. The separate recording contains only 21 `jdk.ExecutionSample` events over about one second, too few samples to infer method proportions. It shows the worker processing MySQL TLS/socket input and JDBC/Hibernate work, but cannot give a reliable time breakdown for this one request.

## 30 VU interval

One two-minute k6 interval, no think time, 30 VU:

- 9,740 summary requests, **78.90 req/s**.
- Summary p95 **647.96 ms**, average 368.89 ms, min 101.16 ms, max 1,881.36 ms.
- 19,480/19,480 checks passed (HTTP 200 and `totalChanges=10000`).
- JFR contained 31,481 `jdk.ExecutionSample` events and 34,178 MySQL `jdk.SocketRead` events.

Among all execution samples, 2,302 stacks included `RoomSummaryService.summarize` (7.31%); 289 included `ActivePlaceFilter.filterActivePlaces` (0.92%). Subtracting nested provider samples leaves about 2,013 samples (6.40%) with `summarize` but not that provider frame. These are sampled runnable stack incidences, **not wall-clock milliseconds**; JFR samples also include setup/login and other request/worker activity. The profiler shows `RoomSummaryService.summarize` and the active-place provider as CPU work, while the majority of execution samples are in Hibernate/MySQL/JDK frames. The method `validRegistrations.contains(change)` appears in sampled stacks; this is a hotspot signal, not proof of exclusive wall-time cost.

MySQL socket reads totaled about **114.6 seconds summed across concurrent requests** (median 1.9 ms, p95 10.1 ms per read). The events do not identify which repository query produced a read; their durations overlap across requests and include connection-validation traffic. They therefore cannot be assigned wholly to the changelog query or `ActivePlaceFilter`.

## Requested segment attribution

| Segment | What JFR establishes | Wall-time split |
|---|---|---|
| ① Changelog query, row transfer and entity hydration | The JFR stacks show Hibernate/JDBC work, but repository query execution and ORM hydration are interleaved with other SQL and driver reads. No distinct row-hydration duration event was enabled. | **Not separately measurable** from this JFR run. |
| ② `ActivePlaceFilterProvider` invocation | The implementation stack (`ActivePlaceFilter.filterActivePlaces`) occurs in 289 execution samples; nested MySQL socket reads have no provider call frame in the event stack. | **Not separately measurable**; 289 is a CPU sample count, not elapsed time. |
| ③ `summarize` excluding provider | 2,302 samples include `summarize`; 289 of these include the provider method, leaving approximately 2,013 sample hits without it. | **Not separately measurable**; 2,013 is sampled CPU incidence, not elapsed time. |
| ④ Remaining SQL, serialization and Hikari acquisition wait | MySQL socket read events and Hikari/JDBC stacks are visible, but several SQL statements, driver TLS reads, result conversion and connection validation overlap. Serialization has no isolated duration event in this capture. | **Not separately measurable** as one or more clean wall-time components. |

JFR is a sampling profiler, not request-span instrumentation. It can locate hot stacks, but it does not provide the precise phase boundaries requested here. No temporary application instrumentation was added. To get per-request wall-time splits, a dedicated temporary instrumentation change would be needed and would require prior owner confirmation; it was not introduced.

## Artifacts

- `single-10000.jfr`
- `load-10000-30vu.jfr`
- `load-10000-30vu.json`
- `startup.jfr` (startup-only capture, not used for attribution)
