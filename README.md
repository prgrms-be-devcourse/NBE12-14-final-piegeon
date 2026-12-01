# ✈️ 착착 (ChakChak)

> 함께 계획하고, 의견을 모아 완성하는 여행

**서비스 바로 가기: [https://chakchak.world](https://chakchak.world/)**

## 프로젝트 소개

착착은 여러 사람이 함께 여행을 계획하고, 의견을 조율하며 일정을 완성할 수 있는 그룹 여행 계획 서비스입니다.

합의가 필요한 그룹은 **조율 방**에서 설문·만장일치 투표·장소 동의·최종 확정을 거쳐 결정할 수 있고, 절차 없이 빠르게 계획을 세우고 싶은 그룹이나 1인 여행자는 **자유 방**에서 메모 보드와 즉시 확정 장소로 바로 일정을 짤 수 있습니다.

## 주요 기능

### 여행방 (조율 방 · 자유 방) 및 설문
- 여행방 생성·초대 코드 참여·방 나가기 (조율 방 / 자유 방 선택)
- **조율 방**: 설문으로 예산·숙소·이동 강도·선호 활동을 수집하고, 의견이 갈린 항목을 안건으로 자동 생성
- **자유 방**: 설문·투표 없이 바로 계획 단계(`PLANNING`)로 시작하며, **메모 보드**(카테고리·메모)로 준비물·예약 사항 정리

### 안건 및 투표
- 설문 기반 안건 + 멤버가 직접 여는 **자유(커스텀) 안건**
- 만장일치 투표, 예산 선지 직접 추가, 회차 재오픈, D-Day 자동 최종 집계
- 안건별 코멘트 작성 및 결정된 안건 다시 보기

### 장소 후보 및 여행 일정
- Google Places API 기반 장소 검색·후보 등록·사진 프록시
- **조율 방**: "가고 싶어요 / 별로예요" 반응 기반 칸반 보드(`한 명만 원해요 → 몇 명이 좋아해요 → 다 같이 가고 싶어요 → 확정`)
- **자유 방**: 장소 등록 즉시 확정, 일정에 포함되지 않은 장소 삭제 지원
- **일차별 일정 타임라인**: 드래그앤드롭 순서 변경, 다른 날로 이동, 두 날 일정 통째로 맞바꾸기, 전체 보기, 낙관적 락 기반 동시 수정 충돌 감지

### 실시간 동기화 (SSE) 및 방 활동 내역
- SSE(Server-Sent Events)로 멤버 입·퇴장, 설문·안건·투표·코멘트·장소·일정·메모 보드 변경 실시간 반영
- 토픽별 부분 재조회, 0.5초 신호 병합, 진행 중 동일 요청 공유로 동시 접속 재조회 부하 최적화
- 커서 기반 방 활동 타임라인 조회, 연속 활동 묶음 표시, 비접속 요약 제공

## 기술 스택

### Backend
- Java 21, Spring Boot 4.1, Gradle (Kotlin DSL)
- Spring MVC, Spring Data JPA, Spring Security (세션 로그인), Spring Session JDBC, Spring Validation
- MySQL 8.4 (AWS RDS), Flyway, HikariCP
- Google Places API, Bucket4j + Caffeine (Rate Limit)
- Springdoc OpenAPI (Swagger UI)
- Test: JUnit 5, Mockito, Testcontainers (MySQL)
- Code Quality: Spotless (Google Java Format AOSP)

### Frontend
- Next.js 15 (App Router), React 19, TypeScript
- Next.js Rewrite Proxy (`/api/**` 동일 출처 세션 쿠키 및 SSE 전달)

### Infra & Monitoring
- **배포**: AWS EC2 (`t4g.small`, ARM64), Docker Compose, Caddy 2 (HTTPS 자동 발급), Vercel
- **CI/CD & IaC**: GitHub Actions (AWS OIDC), Terraform, AWS S3, AWS SSM (Run Command, Parameter Store), AWS Secrets Manager
- **모니터링**: Spring Boot Actuator, Micrometer, Prometheus, Grafana Alloy, Grafana Cloud (Prometheus / Loki)

## 배포 환경

| 구분 | 환경 |
| --- | --- |
| 프론트엔드 | Vercel (Next.js) |
| 백엔드 | AWS EC2 `t4g.small` (Docker Compose: Caddy + Spring Boot + Grafana Alloy) |
| 데이터베이스 | AWS RDS MySQL 8.4 `db.t4g.micro` (Private Subnet) |
| 모니터링 | Grafana Cloud (Prometheus + Loki) |

## 시스템 아키텍처

```mermaid
flowchart TB
    User["브라우저 (사용자)"]

    subgraph Vercel["Vercel"]
        Next["Next.js 15 Frontend (chakchak.world /api Proxy)"]
    end

    subgraph AWS["AWS VPC (10.9.0.0/16)"]
        subgraph Pub["Public Subnet · EC2 t4g.small (ARM64 · SSH 22 차단)"]
            Caddy["Caddy 2.10 (80/443 HTTPS · SSE flush_interval -1)"]
            Backend["Spring Boot Backend (:8080 API/SSE · :9090 Actuator)"]
            Alloy["Grafana Alloy (60s 지표·로그 수집 · 256MB)"]
        end
        subgraph Priv["Private Subnet"]
            RDS[("AWS RDS MySQL 8.4 (db.t4g.micro :3306 · Flyway · Session JDBC)")]
        end
    end

    subgraph Ext["외부 서비스"]
        Google["Google Places API (검색 · 상세 · 사진)"]
        Grafana["Grafana Cloud (Prometheus · Loki · 알림)"]
    end

    subgraph CICD["배포 파이프라인 (main 머지)"]
        GHA["GitHub Actions (./gradlew build · arm64 이미지 · AWS OIDC)"]
        S3["AWS S3 (releases/SHA/)"]
        SSM["AWS SSM Run Command (+ Parameter Store · Secrets Manager)"]
    end

    User -- "HTTPS" --> Next
    Next -- "HTTPS (/api/** · SSE)" --> Caddy
    Caddy -- "HTTP :8080" --> Backend
    Backend -- "JDBC :3306" --> RDS
    Backend -- "HTTPS (3s timeout)" --> Google

    Alloy -- "scrape :9090 & /logs" --> Backend
    Alloy -- "HTTPS Remote Write" --> Grafana

    GHA -- "이미지·설정 업로드" --> S3
    GHA -- "deploy.sh 실행" --> SSM
    SSM -- "이미지 load · compose up · 롤백" --> Pub
```

## ERD

![ERD](https://github.com/user-attachments/assets/d6b5b7b3-a651-45c3-a78a-5cb47c64d099)

<details>
<summary>최신 스키마 변경 내역 (V20 ~ V24 반영)</summary>

- **V20**: `agenda_item.total_voter` 타입 `INT → BIGINT` 변경
- **V21**: 커스텀 안건 지원을 위해 `agenda_item` 유니크 제약을 `(plan_room_id, subject, title, round)`로 변경
- **V22**: `plan_room.room_type` (`VARCHAR(20) NOT NULL DEFAULT 'COORDINATED'`) 컬럼 추가 (`COORDINATED` / `FREE`)
- **V23**: `memo_category` 테이블 추가 (`plan_room_id`, `name`, `sort_order`, `plan_room_member_id`)
- **V24**: `memo_item` 테이블 추가 (`memo_category_id`, `content`, `sort_order`, `plan_room_member_id`)

</details>

## 실행 방법

### 준비물

- JDK 21
- Docker (로컬 DB와 테스트용 MySQL 컨테이너에 사용)
- Node.js 22+ (프론트엔드)

### 1. 데이터베이스

```bash
cd backend
docker compose up -d
```

`backend/compose.yaml`의 MySQL 8.4가 `localhost:3306`에서 실행됩니다. 스키마는 서버가 시작될 때 Flyway가 만듭니다.

### 2. 백엔드

```bash
cd backend
./gradlew bootRun --args='--spring.profiles.active=local'
```

서버는 `http://localhost:8080`에서 실행됩니다. 장소 기능까지 사용하려면 실행 전에 `GOOGLE_PLACES_API_KEY` 환경변수에 Google Places API 키를 넣습니다. 키가 없어도 서버는 실행되며, Google을 부르는 기능(장소 검색, 후보 등록, 장소 사진)만 실패합니다. `local` 프로필에서는 가입과 로그인을 반복해서 시험할 수 있도록 호출 제한이 꺼져 있습니다.

### 3. 프론트엔드

```bash
cd frontend
npm install
npm run dev
```

`http://localhost:3000`에서 열립니다. 브라우저의 `/api/...` 요청은 Next 서버가 백엔드로 전달합니다. 백엔드 주소를 바꾸려면 `frontend/.env.example`을 참고해 `BACKEND_URL`을 설정합니다.

### 4. 빌드와 테스트

```bash
# 백엔드
cd backend
./gradlew build          # 전체 테스트 (로컬에서는 컴파일 전에 포맷 자동 적용)
./gradlew spotlessApply  # 코드 포맷 맞추기

# 프론트엔드
cd frontend
npm run build            # 프로덕션 빌드
npm run typecheck        # TypeScript 타입 검사
```

백엔드 테스트는 Testcontainers로 MySQL 컨테이너를 실행하므로 Docker가 켜져 있어야 합니다. CI에서는 포맷을 고치지 않고 검사만 하므로, 포맷이 맞지 않은 코드는 CI에서 실패합니다.

## API Documentation

- Swagger UI: 백엔드를 실행한 뒤 `http://localhost:8080/swagger-ui/index.html`에서 확인할 수 있습니다.

## 프로젝트 구조

```text
.
├── backend/              # Spring Boot API 서버
│   └── src/main/java/world/chakchak/
│       ├── domain/       # agenda, auth, changelog, comment, memo, place, room, schedule, survey, user
│       ├── global/       # config, entity, error, ratelimit, response, security
│       └── infra/google/ # Google Places API 클라이언트
├── frontend/             # Next.js 15 프론트엔드
├── deploy/               # 운영 Docker Compose, Caddyfile, Grafana Alloy 설정, deploy.sh
├── infra/terraform/      # AWS VPC, EC2, RDS, IAM, S3, SSM Terraform 구성
├── docs/                 # ADR, API 명세, 에이전트 규칙 문서
└── GLOSSARY.md           # 도메인 용어집
```

### 패키지별 문서

패키지 이름을 누르면 그 패키지가 맡는 일, API, 주요 클래스, 알아 둘 규칙을 볼 수 있습니다.

| 패키지 | 맡는 일 |
| --- | --- |
| [auth](backend/src/main/java/world/chakchak/domain/auth/README.md) | 회원가입, 로그인, 로그아웃 (세션) |
| [user](backend/src/main/java/world/chakchak/domain/user/README.md) | 사용자 계정 |
| [room](backend/src/main/java/world/chakchak/domain/room/README.md) | 여행방 생성·참여·나가기, 방 종류(조율·자유), 방 진행 단계, 방 단위 잠금 |
| [survey](backend/src/main/java/world/chakchak/domain/survey/README.md) | 여행 설문과 설문 마감 |
| [agenda](backend/src/main/java/world/chakchak/domain/agenda/README.md) | 안건과 만장일치 투표, 최종 확정, 기한 스케줄러 |
| [memo](backend/src/main/java/world/chakchak/domain/memo/README.md) | 자유 방 메모 보드 (메모 카테고리·메모 CRUD) |
| [place](backend/src/main/java/world/chakchak/domain/place/README.md) | 장소 검색, 후보 칸반 보드, 반응과 확정 |
| [schedule](backend/src/main/java/world/chakchak/domain/schedule/README.md) | 일차별 일정 보드 |
| [comment](backend/src/main/java/world/chakchak/domain/comment/README.md) | 안건·장소 코멘트 |
| [changelog](backend/src/main/java/world/chakchak/domain/changelog/README.md) | 방 활동 기록과 SSE 실시간 전파 |
| [global](backend/src/main/java/world/chakchak/global/README.md) | 보안, 응답 형식, 에러 처리, 호출 제한, 시각 |
| [infra](backend/src/main/java/world/chakchak/infra/README.md) | Google Places API 호출 |
| [frontend](frontend/README.md) | Next.js 프론트엔드 구조와 실행 방법 |
| [terraform](infra/terraform/README.md) | AWS 인프라, 배포 파이프라인, Grafana Cloud 모니터링 |

## Backend Team

| <img src="https://avatars.githubusercontent.com/u/301536347?v=4.png" width="100"> | <img src="https://avatars.githubusercontent.com/u/199624538?v=4.png" width="100"> | <img src="https://avatars.githubusercontent.com/u/75709713?v=4.png" width="100"> |
| :---: | :---: | :---: |
| 신시원 | 이동준 | 최세현 |
| [![GitHub](https://img.shields.io/badge/GitHub-swshindev--beep-181717?logo=github)](https://github.com/swshindev-beep) | [![GitHub](https://img.shields.io/badge/GitHub-TASKKILLNAME-181717?logo=github)](https://github.com/TASKKILLNAME) | [![GitHub](https://img.shields.io/badge/GitHub-woneychl-181717?logo=github)](https://github.com/woneychl) |
