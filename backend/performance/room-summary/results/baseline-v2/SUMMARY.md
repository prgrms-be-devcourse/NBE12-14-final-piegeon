# Baseline-v2 aggregation

측정일: 2026-11-30 (KST). 원본 summary JSON, Prometheus before/after 및 delta, 주기 샘플 TSV는 이 폴더에 보존되어 있다.

## 조건과 환경

- Apple M1 Pro, 10 CPU cores, 16 GiB RAM, macOS 26.5.2.
- k6 2.3.0, app Java Temurin 21.0.13 / Spring Boot 4.1.2, local Docker MySQL 8.0. `chakchak_perf_test`만 대상.
- k6와 app은 Mac 로컬 실행, MySQL은 로컬 Docker `chakchak-mysql` 컨테이너. 컨테이너 포트는 host 3306에 공개됐다.
- JVM `-Xms2g -Xmx2g`, G1, Hikari maximum pool/minimum idle 10.
- App port 8081. 실행 기록 시작 시 8080 및 8081 모두 listener 없음. 앱은 각 크기마다 재기동했고 스크립트가 시작한 Java PID만 종료했다.
- 각 크기별 30초 warm-up 후 30 VU, no think time으로 두 분씩 3회. HTTP/GC 지표는 각 본 측정 전후 actuator snapshot 차이. Heap/Hikari는 10초 간격 샘플. Scheduler와 rate limit, Hibernate SQL 상세 로그는 off.
- Warm-up의 `totalChanges` 및 HTTP 검사는 네 크기 모두 실패 0. 본 측정 역시 총 12회 모두 검사가 통과했다.

## p95, 처리량, 실패율

처리량은 k6의 `summary_requests.rate` (requests/second)를 사용했다. 실패는 k6에서 관측된 HTTP 실패 및 fixture assertion 실패를 기준으로 한다.

| Changes | p95 ms (run1 / run2 / run3 → median) | req/s (run1 / run2 / run3 → median) | summary failures (run1 / run2 / run3 → median rate) |
|---:|---|---|---|
| 100 | 120.82 / 102.08 / 108.16 → **108.16** | 427.06 / 475.53 / 459.26 → **459.26** | 0 / 0 / 0 → **0%** |
| 1,000 | 195.72 / 243.94 / 228.05 → **228.05** | 267.26 / 234.01 / 250.19 → **250.19** | 0 / 0 / 0 → **0%** |
| 10,000 | 635.91 / 601.18 / 644.84 → **635.91** | 78.23 / 71.90 / 68.61 → **71.90** | 0 / 0 / 0 → **0%** |
| 50,000 | 5,212.96 / 4,531.54 / 4,336.63 → **4,531.54** | 9.33 / 10.67 / 11.19 → **10.67** | 0 / 0 / 0 → **0%** |

## GC and HTTP counter increases during measurement only

GC is `pause count / pause time sum` across the cause rows for each two-minute measurement. `jvm_gc_pause_seconds_max` is a gauge and is not included as a counter increase.

| Changes | GC count (run1 / run2 / run3 → median) | GC pause sum seconds (run1 / run2 / run3 → median) | HTTP 200 counter increase | HTTP 500 counter increase |
|---:|---|---|---|---|
| 100 | 29 / 32 / 30 → **30** | 0.639 / 0.232 / 0.281 → **0.281** | 51,278 / 57,094 / 55,142 | 0 / 0 / 0 |
| 1,000 | 100 / 87 / 94 → **94** | 0.746 / 0.716 / 0.626 → **0.716** | 32,103 / 28,112 / 30,054 | 0 / 0 / 0 |
| 10,000 | 275 / 253 / 242 → **253** | 3.131 / 2.917 / 2.863 → **2.917** | 9,417 / 8,659 / 8,264 | 0 / 0 / 0 |
| 50,000 | 471 / 523 / 543 → **523** | 41.808 / 39.925 / 40.012 → **40.012** | 1,150 / 1,304 / 1,364 | 0 / 0 / 0 |

50,000-change pause sums include G1 Evacuation and Humongous Allocation causes; Humongous Allocation alone was 4.732 / 4.863 / 4.734 seconds. Pause sums overlap across concurrent GC workers only as represented by the JVM counter; they are not request latency.

HTTP server counter deltas exceed k6 request counts by 30 requests in most rounds (24 and 21 in two 50,000 rounds). The Prometheus counter is server-observed requests in the snapshot interval, while k6 records client-observed completed requests. Requests still in flight at interval boundaries are a likely explanation; the raw artifacts do not prove which requests account for the difference.

## Heap and Hikari samples

Each sample file has 12 timestamps, about one per 10 seconds. Heap used is the sum of Eden, Old Gen and Survivor values at each sample. The table reports the median of each round's sampled heap medians and the maximum sampled heap across all three rounds for that size. JVM max heap is 2 GiB.

| Changes | Sampled heap median (MiB) | Sampled heap peak (MiB) | Hikari active peak | pending peak | idle minimum | timeout delta |
|---:|---:|---:|---:|---:|---:|---:|
| 100 | 561.5 | 1,209.6 | 10 | 20 | 0 | 0 |
| 1,000 | 808.4 | 1,269.6 | 10 | 20 | 0 | 0 |
| 10,000 | 568.7 | 1,282.4 | 10 | 20 | 0 | 0 |
| 50,000 | 1,232.2 | 1,644.0 | 10 | 20 | 0 | 0 |

Hikari values are sampled extrema, not continuous maxima.

## Comparison to baseline-v1 and profiling

Baseline-v1 was measured with the same host, app, JDK family and DB but did not fix `-Xms/-Xmx` (recorded as 256 MiB initial / 4 GiB max); baseline-v2 fixes both at 2 GiB. Treat this as a before/after environment comparison, not an isolated code change comparison. For comparable req/s below, both versions use the raw k6 `summary_requests.rate`; baseline-v1's earlier table in `REPORT.md` used count divided by 120 seconds, so its figures there differ slightly.

| Changes | v1 p95 median → v2 p95 median | p95 change | v1 k6 req/s median → v2 | req/s change |
|---:|---:|---:|---:|---:|
| 100 | 79.07 → 108.16 ms | +36.8% | 482.14 → 459.26 | -4.7% |
| 1,000 | 278.39 → 228.05 ms | -18.1% | 180.52 → 250.19 | +38.6% |
| 10,000 | 1,593.67 → 635.91 ms | -60.1% | 30.35 → 71.90 | +136.8% |
| 50,000 | 10,111.97 → 4,531.54 ms | -55.2% | 4.27 → 10.67 | +149.6% |

The 10,000-change JFR diagnostic is documented in `../profiling/REPORT.md`. Its single request was 468.8 ms; its 30 VU recording gave p95 647.96 ms and 78.90 req/s. That diagnostic JVM was Java 25.0.2 and had JFR sampling enabled, so it is not a controlled comparator to this Java 21 baseline-v2. JFR located `RoomSummaryService.summarize` and `ActivePlaceFilter.filterActivePlaces` stacks but could not split the four requested segments into wall-clock durations. No temporary app instrumentation or application/place code change was made.
