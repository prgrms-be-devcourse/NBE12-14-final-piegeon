# 로컬 부하 테스트

운영 서버(EC2 t4g)는 CPU를 오래 높게 쓰면 크레딧을 넘어 추가 요금이 나가고, 실사용자도 같이 느려진다. 그래서 운영과 같은 크기로 묶은 컨테이너를 로컬에 띄우고 [k6](https://k6.io)로 부하를 건다.

| 운영 | 여기 (`compose.yml`) |
| --- | --- |
| EC2 t4g.small (2 vCPU, 2GB) | backend: `cpus: 2`, 메모리 1.5GB. OS·Caddy·수집기 몫을 뺐다. JVM 옵션은 운영 Dockerfile 그대로 |
| RDS db.t4g.micro (2 vCPU, 1GB) | mysql 8.4: `cpus: 2`, 메모리 1GB |
| prod 프로필 | prod 프로필. 다만 http라서 쿠키 `secure`를 끄고, 한 PC에서 몰아 보내므로 호출 제한을 끈다 |

CPU 종류(운영은 ARM)와 네트워크가 다르므로 숫자는 **절대값이 아니라 비교용**으로 본다. 예: "이 쿼리를 고치니 p95가 얼마나 줄었나", "커넥션 풀과 CPU 중 무엇이 먼저 막히나".

## 준비

- Docker Desktop. 가상 머신(WSL2)이 backend + mysql 몫(4 vCPU, 2.5GB)보다 넉넉해야 두 컨테이너가 서로 자원을 뺏지 않는다. `docker info`의 CPUs, Total Memory로 확인한다
- k6는 설치하지 않아도 된다. 아래 명령은 `grafana/k6` 이미지로 돌린다. 다만 `edit-sse.js`는 SSE 확장을 넣은 k6가 따로 필요하다([아래](#일정-편집투표sse-시나리오-k6edit-ssejs))

## 실행

```bash
# 1. 백엔드 jar 만들기 (backend/build/libs/app.jar)
./loadtest/build-backend.sh

# 2. 서버 띄우기 (운영 Dockerfile로 이미지를 만든다)
docker compose -f loadtest/compose.yml up -d --build

# 3. 스모크: 방 2개, 2명, 짧게. 스크립트가 맞게 도는지만 본다
MSYS_NO_PATHCONV=1 docker run --rm --network chakchak-loadtest_default \
  -v "$(pwd)/loadtest/k6:/scripts:ro" -v "$(pwd)/loadtest/results:/results" grafana/k6 run \
  -e BASE_URL=http://backend:8080 -e RESULTS_DIR=/results -e ROOMS=2 -e VUS=2 -e HOLD=20s /scripts/browse.js

# 4. 본 테스트: 기본값은 방 10개(멤버 40명), 30명 유지 5분
MSYS_NO_PATHCONV=1 docker run --rm --network chakchak-loadtest_default \
  -v "$(pwd)/loadtest/k6:/scripts:ro" -v "$(pwd)/loadtest/results:/results" grafana/k6 run \
  -e BASE_URL=http://backend:8080 -e RESULTS_DIR=/results -e VUS=30 -e HOLD=5m /scripts/browse.js

# 5. 끝나면 지우기 (-v는 DB와 로그까지 지운다)
docker compose -f loadtest/compose.yml --profile monitoring down -v
```

- Git Bash에서는 `MSYS_NO_PATHCONV=1`이 있어야 `/scripts` 경로가 Windows 경로로 바뀌지 않는다. 명령은 저장소 최상위에서 실행한다
- k6를 직접 설치했다면 `k6 run -e BASE_URL=http://localhost:8080 loadtest/k6/browse.js`로도 된다
- 끝나면 결과 요약이 화면에 나오고 `loadtest/results/<한국 시각>-browse.txt`(API별 표)와 `.json`(k6 원본 값)으로 남는다. 이 폴더는 커밋하지 않는다
- 더 세게 걸 때는 `VUS`를 조금씩 올리며 p95가 급격히 나빠지는 지점을 찾는다. 한 번에 크게 올리지 않는다

## 시나리오 (`k6/browse.js`)

1. **setup**: 방 `ROOMS`개를 만든다. 방마다 `MEMBERS`명(기본 4)이 가입하고, 방장이 방을 만들고 나머지는 초대 코드로 들어온다. 모두 다른 설문을 내서 설문이 마감되고 예산·숙소·이동 강도 안건 3개가 투표 중이 된다. 실행마다 새 계정(`lt-<실행 번호>-…@loadtest.local`)을 만든다
2. **가상 사용자**: 멤버 한 명으로 처음 한 번 로그인하고, 방 목록 → 방 화면(방, 안건, 내 설문, 활동 기록 동시 요청) → 일정 → 장소 목록 → 활동 기록 읽음 표시(쓰기)를 반복한다. 사이사이 사람이 화면을 보는 시간만큼 쉰다
3. **통과 기준**: 실패 1% 미만, setup을 뺀 요청의 p95가 0.5초 미만 (`application.yml`의 SLO 기준선)

장소 검색·장소 등록은 Google Places를 불러 요금이 나가므로 부르지 않는다. 세션은 DB(`SPRING_SESSION`)에 있어서 요청마다 세션 조회 쿼리가 함께 나간다.

## 일정 편집·투표 테스트 데이터 (`prepare.py`)

서버를 띄운 뒤(위 실행 1·2) 저장소 최상위에서 돌린다. 파이썬 3만 있으면 된다.

```bash
python loadtest/prepare.py --rooms 1     # Smoke. 피크는 67, Stress는 225
python loadtest/prepare.py --reset-votes # 투표 몰림을 다시 돌리기 전에
```

- 방마다 멤버 4명, 확정 장소 7곳, 3일치 일정 21칸, 자유 안건 3개를 만들고 `k6/members.csv`, `k6/visitors.csv`를 저장한다. CSV는 커밋하지 않는다
- 장소만 SQL로 넣는다. 장소 등록 API는 Google Places를 불러 요금이 나간다
- 실행마다 새 계정과 방이 생기고 CSV를 덮어쓴다. 처음부터 다시 하려면 `down -v`로 DB를 지운다
- 자유 안건은 7일 뒤 마감된다. 오래된 데이터라면 `--reset-votes`를 돌리거나 다시 만든다

## 일정 편집·투표·SSE 시나리오 (`k6/edit-sse.js`)

여러 방에서 멤버 4명이 일정 화면을 띄워 둔 채 일정을 고칠 때, 쓰기 응답 시간과 **한 사람의 변경이 다른 멤버에게 SSE로 도착하기까지 걸리는 시간**(전파 지연)을 잰다. `prepare.py`가 만든 CSV로 돈다.

| 역할 | 하는 일 |
| --- | --- |
| 관람자 (방마다 2명) | 일정 화면을 열고 SSE 연결을 유지한다. 소식이 오면 전파 지연을 재고 화면 데이터를 다시 부른다 |
| 편집자 (방마다 2명) | 관람자처럼 화면을 열어 두고, 평균 3초에 한 번 일정 블록 시간을 바꾼다. 409(다른 멤버가 먼저 고침)는 실패로 세지 않는다 |
| 잠깐 들르는 사용자 (접속자의 10%) | 방과 일정을 한 번 보고 나간다. SSE는 열지 않는다 |
| 투표 몰림 (`VOTE_ROUNDS` > 0일 때) | 방 멤버 전원이 정해진 시각에 10초 안에 몰아서 자유 안건에 투표한다 |

### 1. SSE 확장을 넣은 k6 만들기 (처음 한 번)

`edit-sse.js`는 `k6/x/sse`를 쓰는데 기본 `grafana/k6` 이미지에는 이 확장이 없다. [xk6](https://github.com/grafana/xk6)로 [xk6-sse](https://github.com/phymbert/xk6-sse)를 넣어 빌드한다. 몇 분 걸리고, `loadtest/results/k6bin/k6`(리눅스 실행 파일)가 생긴다.

```bash
mkdir -p loadtest/results/k6bin
MSYS_NO_PATHCONV=1 docker run --rm -v "$(pwd)/loadtest/results/k6bin:/xk6" \
  grafana/xk6 build v2.0.0 --with github.com/phymbert/xk6-sse@v0.2.0
```

- 빌드 결과는 `grafana/k6` 컨테이너 안에서 돌리므로 이 PC에 Go나 k6가 없어도 된다
- `results/` 밖(예: Windows 임시 폴더)에 빌드하면 Docker가 실행 파일을 못 쓰거나 실행 권한 오류가 날 수 있다. 위 경로를 그대로 쓴다

### 2. 데이터 만들기

`PROFILE`의 최대 인원만큼 방이 있어야 한다. 방이 모자라면 같은 계정을 여러 VU가 나눠 써서 숫자가 틀어진다.

| `PROFILE` | 부하 모양 | `prepare.py --rooms` |
| --- | --- | --- |
| `smoke` | 5명, 2분. 스크립트가 도는지만 본다 | 1 |
| `average` | 100명, 10분 (평상시) | 22 |
| `peak` (기본값) | 300명, 10분 | 67 |
| `stress` | 150명부터 900명까지 150명씩, 단계마다 3분 | 202 이상 (11/30에는 225) |
| `spike` | 100명 → 10초 만에 450명, 2분 유지 → 100명 | 101 |
| `soak` | 100명, 2시간 (누수 확인) | 22 |

```bash
python loadtest/prepare.py --rooms 67
```

### 3. 실행

```bash
NAME=$(date -u -d '+9 hour' +%Y%m%d-%H%M)-edit-sse-peak   # 결과 파일 이름. 한국 시각으로 찍는다
MSYS_NO_PATHCONV=1 docker run --rm --network chakchak-loadtest_default \
  -v "$(pwd)/loadtest/k6:/scripts:ro" -v "$(pwd)/loadtest/results:/results" \
  -v "$(pwd)/loadtest/results/k6bin:/k6bin:ro" --entrypoint /k6bin/k6 grafana/k6 run \
  -e BASE_URL=http://backend:8080 -e PROFILE=peak -e VOTE_ROUNDS=3 \
  --summary-export /results/$NAME.json /scripts/edit-sse.js | tee loadtest/results/$NAME.txt
```

- `--entrypoint /k6bin/k6`로 이미지 속 k6 대신 1에서 만든 k6를 쓴다
- 이 스크립트는 결과 파일을 직접 쓰지 않는다. `--summary-export`(k6 원본 값)와 `tee`(화면 요약)로 남긴다
- 끝나면 통과 기준마다 ✓/✗가 나온다. 하나라도 넘으면 k6가 종료 코드 99로 끝난다

| 변수 | 기본값 | 뜻 |
| --- | --- | --- |
| `PROFILE` | `peak` | 위 표의 부하 모양 |
| `VOTE_ROUNDS` | `0` | 투표 몰림 횟수(0~3). `prepare.py`가 방마다 자유 안건 3개를 만들어 회마다 하나씩 쓴다 |
| `VOTE_FIRST_AT_S` | `300` | 첫 투표 몰림 시각(시작 후 초). 이후 3분 간격이다(기본 5·8·11분) |
| `REFETCH_MODE` | `optimized` | 소식을 받은 뒤 다시 부르는 방식. `legacy`는 #148 이전 프론트(소식마다 5건), `optimized`는 이후(바뀐 데이터만, 0.5초 묶기) |
| `BASE_URL` | `http://localhost:8080` | 컨테이너에서 돌릴 때는 `http://backend:8080` |

- 투표를 다시 몰아 보려면 먼저 `python loadtest/prepare.py --reset-votes`로 표를 지운다
- DB 커넥션 풀 크기를 비교할 때는 서버를 `DB_POOL_SIZE=10 docker compose -f loadtest/compose.yml up -d`처럼 다시 띄운다(기본 20, 운영과 같음)
- k6와 서버가 같은 PC에서 CPU를 나눠 쓰므로, 돌리는 동안 무거운 프로그램은 닫는다

### 통과 기준 (스크립트의 `thresholds`)

| 항목 | 기준 |
| --- | --- |
| 일정 조회 | p95 < 300ms |
| 쓰기(일정 수정) | p95 < 500ms, p99 < 1s |
| 투표, 소식 뒤 재조회 | p95 < 500ms |
| SSE 전파 지연(일정) | p95 < 1s |
| SSE 연결 | 성공률 > 99%, 연결 시간 p95 < 1s |
| 실패율 | < 1% |

Grafana Cloud로 함께 보내려면 [아래](#grafana-cloud로-보내기-선택)처럼 `--env-file loadtest/.env -e K6_PROMETHEUS_RW_TREND_STATS="avg,p(95),p(99),max"`와 `-o experimental-prometheus-rw --tag env=local --tag testid=$NAME`을 붙인다. 대시보드에서 이 `testid`로 실행을 고른다.

## 보는 곳

| 어디서 | 무엇을 |
| --- | --- |
| k6 결과 (`loadtest/results/`) | API별 avg·p95·p99·max, 실패율, 초당 요청 수 |
| `docker stats` | 컨테이너별 CPU·메모리. 제한(cpus 2) 대비 몇 %인지 |
| `http://127.0.0.1:9090/actuator/prometheus` | `process_cpu_usage`, JVM 힙, `hikaricp_connections_pending`(DB 커넥션 대기) |
| Grafana Cloud (아래) | 위 지표를 그래프로, `env="local"`로 구분 |

수집기의 서버 지표(CPU·메모리)는 이 PC가 아니라 Docker 가상 머신 전체 값이다. backend 하나의 사용량은 `process_cpu_usage`나 `docker stats`로 본다.

## Grafana Cloud로 보내기 (선택)

```bash
cp loadtest/.env.example loadtest/.env   # 값 채우기. 테스트용 쓰기 토큰을 새로 발급해서 쓴다
docker compose -f loadtest/compose.yml --profile monitoring up -d
```

운영과 같은 `deploy/config.alloy`를 쓰고 모든 데이터에 `env="local"`이 붙는다. 수집 간격은 운영이 60초, 여기는 20초다(`SCRAPE_INTERVAL`로 바꾼다). 간격이 짧을수록 Grafana Cloud 무료 한도를 빨리 쓰므로 테스트가 끝나면 `alloy`를 내린다.

k6 결과도 같은 곳으로 보내면 응답 시간과 서버 지표를 한 화면에서 볼 수 있다.

```bash
MSYS_NO_PATHCONV=1 docker run --rm --network chakchak-loadtest_default \
  --env-file loadtest/.env -e K6_PROMETHEUS_RW_TREND_STATS="avg,p(95),p(99),max" \
  -v "$(pwd)/loadtest/k6:/scripts:ro" -v "$(pwd)/loadtest/results:/results" grafana/k6 run -o experimental-prometheus-rw \
  --tag env=local -e BASE_URL=http://backend:8080 -e RESULTS_DIR=/results -e HOLD=4m /scripts/browse.js
```

### 대시보드

[`grafana/loadtest-dashboard.json`](grafana/loadtest-dashboard.json)을 Grafana Cloud에서 Dashboards → New → Import로 올리고, 데이터 소스로 `grafanacloud-…-prom`을 고른다. 위쪽은 k6 결과(`testid`로 실행을 고른다), 아래쪽은 backend 지표(`env`로 고른다)다. k6 결과에는 실행마다 `--tag testid=<이름>`을 붙인다.

k6는 `.env`의 `K6_PROMETHEUS_RW_*` 세 값(`.env.example` 참고)을 읽는다. 응답 시간은 `K6_PROMETHEUS_RW_TREND_STATS`에 적은 값만 `k6_http_req_duration_p95`처럼 따로 저장된다. k6 v2에서는 이 출력에 지원 중단 예고(v3에서 제거)가 뜨지만 지금은 동작한다.
