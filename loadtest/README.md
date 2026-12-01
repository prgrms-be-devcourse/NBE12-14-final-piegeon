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
- k6는 설치하지 않아도 된다. 아래 명령은 `grafana/k6` 이미지로 돌린다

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
