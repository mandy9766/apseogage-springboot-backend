# 앞서가게 프로젝트 초기 세팅 체크리스트

> [!IMPORTANT]
> ### 일부 항목이 아키텍처 v53 으로 대체됐다 (2026-09-07)
>
> **이 문서의 체크 표시는 그 시점의 검증 기록이다.** 사실을 보존하기 위해 고쳐 쓰지 않는다.
> 아래 항목은 현재 구조와 다르므로 **최신 기준을 따로 확인한다.**
>
> | 이 문서의 서술 | 현재 (v53) | 최신 기준 |
> |---|---|---|
> | 서비스 5개, Auth = Edge 내부 모듈 | **6개.** Auth 는 별도 서비스, `core` 소유 | `CLAUDE.md` §5 · `.claude/harness/architecture-rules.md` §1 |
> | DB 계정 `edge_app` / `EDGE_DB_*` | **폐지.** `auth_app` / `AUTH_DB_*`. Gateway 는 DB 계정 없음 | `docs/schema-ownership.md` · `infra/postgres/init/03-roles.sh` |
> | 컨테이너 9개 / EC2 최소 8GB / 이미지 6개 | **11개(확장 시 12개) / 16GB / 7개** | `docs/environment/EC2-배포-런북.md` §1-1 |
> | `JWT_SECRET` (대칭키) | **RS256 비대칭키** `JWT_PRIVATE_KEY`/`JWT_PUBLIC_KEY` | `.env.example` 인증 절 |
> | `edge_app` 권한 격리 실검증 (§393·§398·§494) | 같은 검증을 `auth_app` 기준으로 재실행함 | Spec `docs/specs/2026-09-07-auth-service-split.md` 테스트 기준 |
> | `edge-api` / `scenario-service` | **`gateway-api` / `simulation-service`** 로 개명 | Spec `docs/specs/2026-09-07-deploy-topology-v53.md` 구현 범위 1 |
> | Kafka Topic 4개 (+DLT 4개) | **6개 (+DLT 6개).** 작업 큐 3 / 도메인 이벤트 3 | `docs/event-contract.md` §2 |
> | Financial·Simulation 각 1 컨테이너 | **프로파일로 2개씩.** `api`/`batch`, `api,worker`/`worker` | `docs/environment/Flyway-사용가이드.md` |
>
> 근거 Spec: `docs/specs/2026-09-07-auth-service-split.md` ·
> `docs/specs/2026-09-07-deploy-topology-v53.md`.
> 이 체크리스트 본문은 **Phase 1~7 을 실제로 수행한 기록**이므로 당시 표현을 남긴다.
> 지금 기준은 위 표와 근거 문서를 본다.

> 목표: **빈 Repository → 팀원이 바로 개발 가능한 로컬 환경 → EC2 자동 배포 → 기본 운영 안정성 확보**
>
> 공통 규칙: **PLAN → DEVELOP → 실제 검증 → REVIEW → Commit/MR → 다음 단계**
>
> 한 단계가 완전히 검증되기 전에는 다음 단계로 넘어가지 않는다.

> 기능 범위와 요구사항 ID는 v1.5 `docs/requirements/`를 정본으로 사용한다. API는 `docs/api-spec/`에서 상태를 확인한다. `REVIEW`는 합의 중인 초안이므로 구현·연동의 최종 계약으로 사용하지 않고, 담당자 합의를 마친 `READY`만 구현한다. `DEPRECATED` 계약은 신규 구현하지 않는다.



# 0. 착수 전 확인

## 버전 검증 — 완료 (2026-08-27)

- [x] **Spring Boot 4.0.8** 실존 (Maven Central 4.0.0~4.0.8)
- [x] **Gradle 8.14.4** 실존 (8.14.1~8.14.5) — Spring Boot 4.x 요건 **Gradle 8.14+ / Java 17+** 충족
- [x] Docker 이미지 태그 전부 실존
      `postgres:17.11` · `redis:7.4.11` · `apache/kafka:4.1.2` · `node:24-alpine` · `nginx:1.27-alpine` · `minio/minio`
- [x] **springdoc-openapi 3.0.3** 확정 — 근거는 아래 표

| springdoc | 대응 Spring Boot |
|---|---|
| 2.x | Spring Boot **3.x** — 쓰면 안 됨 |
| 3.0.3 | **4.0.5** ← 4.0.x 계열 최신, **이걸 사용** |
| 3.1.0 | 4.1.0 — 4.0.8과 어긋남 |

> springdoc 3.x는 `spring-boot-tomcat`·`spring-boot-health` 등 Spring Boot 4의 분리된 모듈을
> 참조하므로 마이너 버전을 맞춰야 한다.

## 로컬 개발 환경 — 완료 (2026-08-27, 작업 PC 1대 기준)

- [x] **Java: Temurin 21.0.12.1 LTS** 설치 (`winget install EclipseAdoptium.Temurin.21.JDK`)
      경로 `C:\Program Files\Eclipse Adoptium\jdk-21.0.12.101-hotspot`
- [x] **`JAVA_HOME` 설정** — 설치 전에는 미설정 상태였다. Gradle·IntelliJ가 이걸 본다
- [x] PATH 우선순위 확인 — JDK 21이 17보다 앞. `java`/`javac` 모두 21로 해석됨
- [x] **Node 24.18.1 / npm 11.16.0** — 이미 설치되어 있어 추가 작업 없음
- [ ] **팀원 각자의 PC에도 동일 적용** ← 위는 작업 PC 1대 결과다

> 기존 JDK 17은 제거하지 않았다. 다른 프로젝트에서 필요할 수 있고, PATH 우선순위가 21이라 충돌하지 않는다.
> **설치 후 터미널과 IntelliJ를 재시작해야** 새 `JAVA_HOME`이 반영된다.

## 남은 확인

- [ ] EC2 인스턴스 사양 확보: **최소 8GB RAM** (JVM 5개 = Edge·Financial·Scenario·Notification·Kafka)
- [ ] 아키텍처 기준 문서 확인: `docs/아키텍쳐.html` (v41)
- [ ] Jenkins 에이전트 Java 21 · Node 24 — **Phase 7(CD)에서 처리** (현재 Jenkins 미구축)
      ※ CI 는 GitLab CI 가 컨테이너 이미지로 처리한다 (`eclipse-temurin:21-jdk`, `node:24-alpine`)

## 확정된 결정 (변경하려면 팀 합의 필요)

- [x] **Java: Temurin 21 LTS** — Virtual Threads 사용 목적. Spring Boot 4 최소 요건은 17이지만 21로 간다
- [x] **Node: 24 LTS** — 22는 2025-10 유지보수 전환, 24가 Active LTS (지원 2028-04까지)
- [x] 프론트엔드: **React + TypeScript / Vite / npm**
- [x] API 문서: **springdoc-openapi 3.0.3**, dev·local만 노출하고 운영은 차단
- [x] API 경로: **상대경로 `/api/v1`** — Nginx가 같은 오리진에서 서빙하므로 CORS 불필요
- [x] Job 상태 조회: **Polling** (TanStack Query `refetchInterval`)
- [x] JWT 저장: **httpOnly Cookie** + `SameSite=Lax` + `Secure`
- [x] 스타일링: **Tailwind + Radix Primitives**
- [x] DB: **UTF8 / `C.UTF-8`** — initdb 시점 고정, 나중에 못 바꿈
- [x] 타임존: **`Asia/Seoul`** (컬럼 `TIMESTAMPTZ` / PostgreSQL / JVM / 컨테이너 4곳 일치)
- [x] 로컬 실행: **인프라만 Docker, 앱은 IDE** (`SPRING_PROFILES_ACTIVE=local`)
- [x] **패키지 구조: 기능 우선 + 기능 안에서 역할** — 역할을 최상위에 두지 않는다 (가이드 §1-3)
- [x] **Scenario `engine/domain/` 만 순수 도메인** — Spring·JPA·시계 의존 0 (NFR-001, FR-BT-003)
- [x] **서비스 간 공유 모듈 금지** — `common-domain`·`common-entity` 만들지 않는다. `common/`은 서비스 내부만
- [x] Spring Batch 메타 테이블 위치 — **`batch` 전용 스키마** (소유 `financial_app`)
      ※ `financial` 에 섞으면 도메인 테이블과 프레임워크 테이블이 한 Flyway 이력에 들어간다
      ※ ERD 초안(`docs/ERD.sql`)은 **43개 테이블**이다. 파일 앞 BOM 때문에 `^CREATE TABLE` 로 세면 42개로 나온다

---

# 1. 프로젝트 기준선 / Skeleton

## 버전 고정
- [x] Java: Eclipse Temurin **21.0.12.1 LTS** — 설치 + `JAVA_HOME` 설정 완료
- [x] Gradle: **8.14.4 Wrapper** — `gradle-wrapper.properties` 고정, `./gradlew --version` 검증
- [x] Python: **3.12.10** + **uv 0.12.6** 설치, `.python-version` 커밋
- [x] Node: **24.18.1** / npm 11.16.0, `.nvmrc` 커밋
- [x] `.gitattributes` — `gradlew` LF 고정 (CRLF로 변환되면 Linux·CI에서 실행 불가)
- [x] Spring Boot: **4.0.8** — 루트 `build.gradle` 플러그인 버전으로 고정
      ※ Initializr는 `bootVersion=4.0.8` 형식만 받는다. `4.0.8.RELEASE`는 BOM 해석 실패
      ※ Spring Boot 4는 starter 이름이 바뀌었다 — `spring-boot-starter-web` → **`spring-boot-starter-webmvc`**
- [x] Gradle DSL: **Groovy** — `settings.gradle` · `build.gradle`
- [x] PostgreSQL: **17.11** / **UTF8** / **C.UTF-8** — 컨테이너에서 실측 확인
- [x] Redis: **7.4.11** — `INFO server` 확인
- [x] Kafka: **4.1.2** / KRaft Single Broker — `kafka-topics.sh --version` 확인
- [x] Frontend: React 19 + TypeScript **5.9** / Vite 8 / npm
      ※ TS 6은 `openapi-typescript`(peer `^5.x`)와 충돌해 5.9로 고정했다
- [x] Docker Compose: **v5.3.0** (v2 계열 플러그인) — Docker Engine 29.6.1
- [x] Docker `latest` 태그 금지 — Compose·Dockerfile 전수 검사, `latest` 0건
- [x] Timezone: `Asia/Seoul` — 컨테이너 10개 전수 · PostgreSQL · JVM · Jackson 확인
      ※ 컬럼 `TIMESTAMPTZ` 적용 완료 — 3-B 에서 130개 전량 변환 확인

## Monorepo
- [x] `backend/gateway-api`
- [x] `backend/financial-service`
- [x] `backend/simulation-service`
- [x] `backend/notification-service`
- [x] `ai/ai-service`
- [x] `frontend/`
- [x] `infra/` — `infra/nginx` · `infra/seed`
- [x] `docs/`

> 빈 디렉터리는 git이 추적하지 않으므로 각 디렉터리에 `.gitkeep`을 두었다.

## Gradle / App
- [x] Root `settings.gradle` — `projectDir` 매핑으로 중간 `:backend` 프로젝트 생성 회피
- [x] Root `build.gradle` — `subprojects` 공통 설정, Boot 플러그인 `apply false`
- [x] `gradlew`
- [x] `gradlew.bat`
- [x] `gradle/wrapper/gradle-wrapper.jar` **커밋됨** (`.gitignore`의 `*.jar`에 걸리지 않는지 확인)
- [x] 4개 Spring Boot App 실행 가능 — 8080·8081·8082·8083 `/actuator/health` 200
- [x] FastAPI App 실행 가능 — 8000 `/health` 200

## Frontend Skeleton (React + TypeScript)
- [x] Node 24 LTS 고정 (`.nvmrc` + `package.json` `engines`)
- [x] Vite + React + TypeScript 초기화
- [x] `tsconfig.app.json` `"strict": true` — Vite 템플릿에 없어서 추가함
- [x] Lint + Prettier — Vite 9 템플릿이 **oxlint** 를 기본 제공하므로 ESLint 대신 oxlint 사용
- [x] React Router 뼈대 — `SCR-01`~`SCR-16` 라우트 stub
- [x] TanStack Query Provider
- [x] Zustand store 뼈대 — 초안 최대 6개 제한 (FR-SCN-015)
- [x] Tailwind v4 (`@tailwindcss/vite`) + Radix 설정
- [x] **API 호출은 상대경로 `/api/v1`** — Base URL을 번들에 박지 않는다
- [x] Vite dev proxy (`/api` → `localhost:8080`)
- [x] 공통 컴포넌트 — 전부 Vitest 로 검증 (21 tests passed)
  - [x] 상태 뱃지 — **색 + 아이콘 + 텍스트 3종 필수** (NFR-023, FR-TWIN-011)
  - [x] 금액 표시 — 원 단위 정수 + `Intl.NumberFormat('ko-KR')`, 프론트 연산 금지
  - [x] 계좌번호 마스킹 (NFR-006)
  - [x] Cash Gap / 최소 유지 잔액 위반 **구분 표기** (FR-RES-014)
- [x] `npm run build` → `frontend/dist` 산출
- [x] 타입 검사 통과 — ⚠️ **`tsc --noEmit` 은 프로젝트 참조 구조에서 실제 검사를 하지 않는다. `tsc -b` 를 써야 한다**

## API 계약 / Swagger
- [x] Edge에 `springdoc-openapi-starter-webmvc-ui:3.0.3` 추가 (2.x는 Spring Boot 3용이라 사용 금지)
- [x] `/v3/api-docs` 응답 확인 — OpenAPI 3.1.0, `/swagger-ui.html` 200
- [x] **운영 차단**: `application-prod.yml`에 `springdoc.api-docs.enabled=false` + `swagger-ui.enabled=false`
- [x] Nginx에서 `/swagger-ui`·`/v3/api-docs` 이중 차단 — 404 확인 (Phase 2 에서 선반영)
- [x] `openapi-typescript`로 `frontend/src/api/schema.d.ts` 생성 — `npm run api:types`
- [x] URL 버저닝 `/api/v1` 적용 — `ApiPaths.V1`
- [x] 에러 응답 표준 `{ code, message, requestId, fieldErrors[] }` 공통 스키마 등록
- [x] Pagination 규약 `?page=&size=` + `totalElements`·`hasNext`
- [x] 금액은 JSON `number`(원 단위 정수), 시각은 ISO-8601 + offset — 응답에 `+09:00` 확인

## 설정
- [x] `.gitignore`
- [x] `.env.example` — 59개 항목, 아래 전부 포함
  - [x] 서비스별 DB URL·계정 4벌 (`EDGE_DB_*` / `FINANCIAL_DB_*` / `SIMULATION_DB_*` / `NOTIFICATION_DB_*`)
  - [x] `POSTGRES_DB` / `POSTGRES_USER` / `POSTGRES_PASSWORD` (컨테이너 부트스트랩용)
  - [x] `REDIS_HOST` / `REDIS_PORT` / `REDIS_PASSWORD`
  - [x] `KAFKA_BOOTSTRAP_SERVERS`
  - [x] `JWT_SECRET`
  - [x] `KAKAO_CLIENT_ID` / `KAKAO_CLIENT_SECRET`
  - [x] `TOSS_CLIENT_ID` / `TOSS_CLIENT_SECRET`
  - [x] `PORTONE_API_SECRET` / `PORTONE_STORE_ID` / `PORTONE_CHANNEL_KEY`
  - [x] `CI_HASH_SECRET` (CI Keyed Hash용)
  - [x] `AWS_REGION` / `S3_BUCKET_NAME` / `AWS_ACCESS_KEY_ID` / `AWS_SECRET_ACCESS_KEY` (로컬·운영 모두 MinIO. IAM Role 아님 — `docs/specs/2026-09-21-prod-object-storage-minio.md`)
  - [x] `LLM_API_KEY` / `LLM_MODEL`
  - [x] `SPRING_PROFILES_ACTIVE`
  - [x] 서비스별 PORT
  - [x] `VITE_DEV_API_PROXY_TARGET` (로컬 dev proxy 전용 — 운영은 상대경로라 불필요)
- [x] `.env.example` 복사만으로 인프라 기동 확인 (Compose 기본값이 빈 값을 대체)
      ※ 앱의 실제 DB 연결 검증은 Phase 3 (JPA 의존성 추가 후)
- [x] `application.yml` (공통)
- [x] `application-local.yml` — **IDE 실행용, 호스트는 `localhost`**
- [x] `application-docker.yml` — **컨테이너 실행용, 호스트는 서비스명**
- [x] `application-test.yml` (Testcontainers)
- [x] `application-prod.yml` (EC2) — Actuator `health,info` 만 노출
- [x] 환경변수 파일은 `.env` 한 벌만 — 두 벌 만들지 않고 Spring profile로 가른다
- [x] Secret Git 저장 금지

## 리소스 제한 (Phase 2 에서 수행)
- [x] Compose에 서비스별 `mem_limit` 지정 — 실측 후 조정
- [x] JVM 서비스에 `-XX:MaxRAMPercentage=70` 지정
- [x] Kafka `KAFKA_HEAP_OPTS="-Xmx512m -Xms512m"` 명시

## Health
- [x] Edge — `/actuator/health` + `/api/v1/health` (집계는 Phase 2)
- [x] Financial
- [x] Scenario
- [x] Notification
- [x] AI — `/health`

## 검증
- [x] `./gradlew clean test` **BUILD SUCCESSFUL** 또는 `.\gradlew.bat clean test`
- [x] Python test 성공 — `uv run pytest` 2 passed
- [x] REVIEW 완료 — 2026-08-28. HIGH 1건(운영 private-network `internal: true` 가 외부 API 호출 차단) 발견·수정, MEDIUM 4건 기록

---

# 2. 로컬 Docker 인프라

## Dockerfile
- [x] Edge
- [x] Financial
- [x] Scenario
- [x] Notification
- [x] AI
- [x] **Frontend** — 멀티스테이지 (node build → nginx), 운영 이미지에 Node 미포함

## Compose
- [x] Nginx (프론트 정적 서빙 + `/api` 프록시)
- [x] PostgreSQL 17.11 (`POSTGRES_INITDB_ARGS="--encoding=UTF8 --locale=C.UTF-8"`)
- [x] Redis 7.4.11
- [x] Kafka 4.1.2 — KRaft 이중 리스너 (컨테이너 kafka:9092 / 호스트 localhost:9092)
- [x] **MinIO** (로컬 전용 — 운영 Compose에는 제외)
- [x] Edge
- [x] Financial
- [x] Scenario
- [x] Notification
- [x] AI

## Network / Volume
- [x] `public-network` — **Nginx + Edge** (Nginx만 인터넷 노출)
- [x] `private-network` — Edge · Financial · Scenario · Notification · AI · PostgreSQL · Redis · Kafka · MinIO
- [x] Edge는 두 네트워크에 모두 속함
- [x] `docker-compose.prod.yml`에는 Nginx 80/443 외 Host Port 없음
- [x] PostgreSQL Volume
- [x] MinIO Volume — Kafka 볼륨도 함께
- [x] 데이터 초기화 방법 문서화 — `infra/postgres/init/README.md`

## 로컬 개발 실행 방식
- [x] **인프라(PostgreSQL·Redis·Kafka·MinIO)에는 Compose profile을 달지 않음** → `docker compose up -d`로 기본 기동
- [x] 앱 서비스는 `profiles: ["all"]`
- [x] Nginx는 `profiles: ["nginx"]`
- [x] `docker-compose.local.yml`에 Host Port 매핑
  - [x] PostgreSQL 5432 / Redis 6379 / Kafka 9092 / MinIO 9000·9001
  - [x] Edge 8080 / Financial 8081 / Scenario 8082 / Notification 8083 / AI 8000
- [x] IDE Run Configuration에 `SPRING_PROFILES_ACTIVE=local`
- [x] IDE에서 서비스 1개 기동 → 컨테이너 인프라에 연결되는지 확인
- [x] 프론트는 `npm run dev` (5173) + Vite proxy → `localhost:8080`
- [ ] 팀원이 이 절차만 보고 로컬 실행에 성공하는지 확인

## 리소스 / 로그
- [x] 서비스별 `mem_limit` — 실측 후 조정 (Spring 640m→512m, MinIO 256m→384m)
- [x] JVM `-XX:MaxRAMPercentage=70`
- [x] Kafka `KAFKA_HEAP_OPTS="-Xmx512m -Xms512m"`
- [x] 모든 서비스에 로그 로테이션 `max-size: 10m` / `max-file: 3`
      ※ 기본값은 무한 증가라 EBS가 꽉 찬다
- [x] 모든 컨테이너 `TZ=Asia/Seoul`

## Healthcheck
- [x] PostgreSQL (`pg_isready`)
- [x] Redis (`redis-cli ping`)
- [x] Kafka (Produce/Consume Smoke)
- [x] MinIO
- [x] Spring Services (`/actuator/health`)
- [x] AI (`/health`)
- [x] **JVM 서비스에 `start_period: 60s`** — 없으면 기동 중 unhealthy 판정으로 재시작 루프

## 검증
- [x] `docker compose config` — local · prod 양쪽 통과
- [x] `docker compose up -d`
- [x] `docker compose ps` — 10 컨테이너 전부 healthy
- [x] PostgreSQL 연결 + 인코딩·Collation 확인 — UTF8 / C.UTF-8 / Asia/Seoul (`SHOW server_encoding;` / `SHOW lc_collate;`)
- [x] Redis `PING` — PONG
- [x] Kafka Produce/Consume Smoke Test — `__consumer_offsets` 생성 확인
- [x] MinIO 버킷 생성 및 업로드 확인
- [x] 각 Service Health 200
- [x] **Nginx 경로 1회 검증** — `docker compose --profile all --profile nginx up -d`
  - [x] `http://localhost` 접속 성공
  - [x] 라우트 이동 후 **새로고침 시 404 아님** (`try_files` — 없으면 `FR-JOB-004`·`E2E-09`가 깨진다)
  - [x] `/api/v1/...` 프록시 동작
  - [x] `/internal/` · `/swagger-ui` · `/actuator/` 차단 확인 (전부 404)
- [x] `docker stats`로 메모리 실측 → `mem_limit` 재조정
- [x] REVIEW 완료 — 2026-08-28. HIGH 1건(운영 private-network `internal: true` 가 외부 API 호출 차단) 발견·수정, MEDIUM 4건 기록

---

# 3. PostgreSQL / Flyway / Kafka / Outbox

> **진행 순서** — Phase 3 는 중간에 한 번 끊긴다.
> 스키마 배분(3-A)이 끝나야 각 기능 폴더가 담당할 테이블이 정해지고,
> 그래야 README 를 추측 없이 쓸 수 있다.
>
> ```
> 3-A  ERD 스키마 배분           43개 테이블 → core / financial / simulation / notification
> 3-B  DDL 변환                  TIMESTAMPTZ + PostgreSQL 문법 + 스키마 내부 FK
> 3-C  스키마·계정 생성 스크립트   infra/postgres/init/
> ───  패키지 골격 · README · ArchUnit · engine/domain 레퍼런스  ───
> 3-D  Kafka 토픽 + Event Envelope     완료
> 3-E  Outbox + Consumer 멱등성        완료 — 레퍼런스 B(financial/outbox/) 4레이어 완성
> ```

## 3-A. ERD 스키마 배분

- [x] 43개 테이블을 4개 스키마에 배분하고 `docs/schema-ownership.md` 로 기록 — core 6 · financial 21 · simulation 13 · notification 4
      ※ ERD 파일 앞에 **BOM** 이 있어 `^CREATE TABLE` 로 세면 42개로 나온다. 실제는 **43개**
- [x] 경계가 애매한 테이블 확정 — `AUDIT_LOG`→`core`(v53: Auth 소유), `AI_STRUCTURING_SESSION`→`simulation`(AI 는 DB 접근 금지)
- [x] 공유 테이블 분리 — `OUTBOX_EVENT`→financial·simulation, `PROCESSED_EVENT`→simulation·notification. `producer_service`·`consumer_service` 컬럼 제거
      ※ 하나의 테이블을 여러 서비스가 쓰면 Data Ownership 위반이다

> **ERD 담당 확인 필요:** `AI_STRUCTURING_SESSION`은 자연어 카드 생성 흐름의 기존 구조다. v1.5에서는 `AI-01~05`가 `DEPRECATED`이므로 이 테이블의 유지·제거·대체 여부는 ERD 담당 변경안에서 확정한다. 이 체크리스트에서는 DB 결정을 변경하지 않는다.

## 3-B. DDL 변환

- [x] `TIMESTAMP` → **`TIMESTAMPTZ`** 전량 변환 — 실행 후 `timestamptz` 130개 / `timestamp` **0개** 확인
- [x] MySQL 백틱 문법 → PostgreSQL DDL — `infra/erd/convert_erd.py` 로 변환
- [x] 테이블·컬럼명 소문자 snake_case 로 통일
- [x] **스키마 내부 FK 추가** — 원본 0건 → **45개**. 컬럼명·테이블명이 다른 경우는 별칭으로 해결
- [x] **스키마를 넘는 FK 는 만들지 않는다** — 실행 후 스키마 간 FK **0건** 확인. 생략된 33건은 리포트에 기록
- [x] 금액 컬럼 확인 — `bigint` 28 · `numeric` 1, **부동소수점 0건**
- [x] 중복 방지 UNIQUE — ERD 에 없어서 **8개 추가** (NFR-003, FR-JOB-006, FR-DATA-011, FR-ALERT-005)
      ※ `(event_id, processor, processor_version)` 동작 검증: 같은 버전 중복 거부 · V2 Replay 허용 (기획서 §49)

## 3-C. 스키마·계정 생성

- [x] `infra/postgres/init/02-schema.sql` — 논리 스키마 4종 + `batch`
      ※ `REVOKE ALL ON SCHEMA public FROM PUBLIC` 도 여기서 한다
- [x] `infra/postgres/init/03-roles.sh` — 서비스 계정 4종 + 권한
      ※ `.sql` 이 아니라 `.sh` 다. 비밀번호를 파일에 박지 않고 환경변수로 받기 위해서다
      ※ Flyway 는 계정을 만들지 못한다. 이 스크립트가 먼저 실행되어야 한다
- [x] `down -v` 후 재기동으로 초기화 스크립트 재현 확인
- [x] **앱 컨테이너에 DB 비밀번호 주입** — `environment:` 에 서비스별로 하나씩
      ※ `.env` 는 Compose 파일의 `${...}` 치환용이다. 컨테이너로 자동 전달되지 **않는다**
      ※ `env_file: .env` 로 통째로 넣지 않는다 — LLM 키·JWT Secret 까지 모든 컨테이너가 갖게 된다
      ※ `:?` 가드로 변수 누락 시 컨테이너가 뜨기 전에 거부시킨다.
        없으면 빈 문자열로 풀려 `password authentication failed` 라는 엉뚱한 에러로 죽는다
- [x] **격리 실검증** — `financial_app` 이 `financial` 에 CREATE 성공 / `core` 에 `permission denied`
- [x] JPA + PostgreSQL 드라이버 추가 (Flyway 는 아직 넣지 않는다 — 새 ERD 확정 후 V1 배치)
- [x] 서비스별 `application-{local,docker}.yml` DataSource — 접속 정보만 프로파일에, 공통 설정은 `application.yml`
- [x] 4개 서비스 모두 각자 계정으로 실제 컨테이너 기동 확인 (`SPRING_PROFILES_ACTIVE=local`)
- [x] Connection Pool: 서비스당 `hikari.maximum-pool-size=8` (합계 32, `max_connections=100` 여유)
      ※ 테스트로 강제한다 — `DataSourceConfigTest` 가 8이 아니면 실패한다
- [x] Testcontainers 도입 — JPA 가 올라오면서 `@SpringBootTest` 에 실제 DB 가 필요해졌다
      ※ H2 로 대체하지 않는다. PostgreSQL 과 동작이 달라 검증이 무의미해진다
      ※ Testcontainers **2.x** 는 아티팩트명이 `testcontainers-junit-jupiter` 로 바뀌었다 (1.x 는 `junit-jupiter`)
      ※ 1.21.x 는 Docker Engine 29 와 API 협상에 실패한다 (`/info` 400). 2.0.5 이상을 쓴다

## 패키지 골격 · 레퍼런스 · ArchUnit (3-C 와 3-D 사이)

가이드 §1-3 을 실제 폴더로 만든다. 팀원이 각자 폴더에서 병렬 개발을 시작하는 시점이다.

- [x] 기능 폴더 24개 생성 (아래 `## 패키지 구조` 참조) — 기능당 4레이어, 총 96개 폴더
- [x] 폴더별 `README.md` — 담당 요구사항 ID · 핵심 업무 규칙 · **담당 테이블** · 소유 스키마 (24 + `common/` 4 = 28개)
      ※ 클래스명·메서드 시그니처는 적지 않는다. 코드가 바뀌면 README 가 거짓말이 된다
- [x] **레퍼런스 A** — `simulation/engine/domain/` 순수 도메인 완성본 + 테스트
      ※ `Money` · `PlanningPeriod` · `CashflowEntry` · `TwinSnapshot` · `CashflowTimeline`
        · `CashGap` · `ReserveBreach` · `SafetyMargin` · `SimulationOutcome` · `SimulationEngine`
      ※ 테스트 27개가 **컨테이너 없이** 돈다. 손으로 계산한 정답과 원 단위까지 맞춘다 (FR-SIM-004)
- [x] **ArchUnit 규칙 + 테스트** — 문서가 아니라 `./gradlew test` 가 막는다
  - [x] `engine.domain` 이 `org.springframework` · `jakarta.persistence` 를 import 하면 실패
  - [x] `engine.domain` 이 `LocalDate.now()` · `Instant.now()` 를 호출하면 실패
  - [x] `engine.domain` 이 `Repository` 를 의존하면 실패 — Twin Snapshot 을 인자로 받는다
  - [x] `engine.domain` 이 `Double`·`Float`·`BigDecimal` 을 쓰면 실패 (FR-NORM-003)
  - [x] 서비스 최상위에 `domain` · `application` 패키지가 있으면 실패 (4개 서비스 전부)
  - [x] 서비스 간 패키지를 import 하면 실패 (4개 서비스 전부)
  - [x] **역검증 완료** — 일부러 위반을 심어 6개 규칙이 실제로 잡는 것을 확인했다
        ※ ArchUnit 은 `that()` 에 걸리는 클래스가 0개면 기본 실패한다.
          "그런 패키지가 없어야 한다" 류 규칙에는 `.allowEmptyShould(true)` 가 필요하다
- [x] 레퍼런스 B(`financial/outbox/` 4레이어)는 **3-E 에서 완성** — `docs/event-contract.md` 참조

## 패키지 구조 (엔티티를 만들기 전에 확정한다)

체크리스트는 "무엇을 만들지"만 말하고 "어디에 둘지"를 말하지 않는다.
Phase 마다 즉흥적으로 정하면 Phase 5쯤에 구조가 갈리고 그때는 되돌리기 어렵다.
상세는 가이드 §1-3.

- [x] **기능 우선** — `{서비스}/{기능}/{domain,application,infrastructure,presentation}`
      ※ `domain/`·`application/` 을 서비스 최상위에 두지 않는다 — ArchUnit 이 막는다
- [x] Financial 기능 폴더 — `transaction` · `pattern` · `settlement` · `twin` · `anomaly` · `importfile` · `batch` · `outbox`
- [x] Scenario 기능 폴더 — `card` · `scenario` · `policy` · `engine` · `optimization` · `run` · `backtest` · `reevaluation`
- [x] Edge 기능 폴더 — `auth` · `business` · `ownership` · `job` · `health`
- [x] Notification 기능 폴더 — `alert` · `preference` · `consumer`
- [x] 각 서비스에 `common/` (그 서비스 안에서만 공유)
- [x] **서비스 간 공유 모듈 금지** — `common-domain`·`common-entity`·`common-service` 만들지 않는다 — ArchUnit 이 막는다

### Scenario `engine/domain/` 규칙 (NFR-001, FR-BT-003)
- [x] `@Entity` · `@Service` · `@Component` · `@Autowired` 를 붙이지 않는다
- [x] Repository 를 호출하지 않는다 — **Twin Snapshot 을 인자로 받는다**
- [x] `LocalDate.now()` 를 호출하지 않는다 — **기준일을 인자로 받는다**
- [x] `Money` VO — 원 단위 정수 강제, `divide` 를 만들지 않는다 (FR-NORM-003)
- [x] `CashGap`(BR-005) 과 `ReserveBreach`(BR-006) 를 **다른 타입**으로 분리 (FR-RES-014)
- [x] 골든 데이터셋 테스트가 **컨테이너 없이** 도는지 확인
      ※ 실검증: `DOCKER_HOST=tcp://127.0.0.1:1` 로 Docker 를 막고 `engine.domain` 테스트 27개 통과.
        엔진이 Twin 을 인자로 받고 기준일을 주입받기 때문이며, 그게 이 설계의 목적이다

## Schema
- [x] `core`
- [x] `financial`
- [x] `simulation`
- [x] `notification`
- [x] `batch` (Spring Batch 메타 전용, 소유 `financial_app`)
- [x] 인코딩 `UTF8` · Collation `C.UTF-8` (initdb 시점 고정 — 나중에 못 바꿈)
- [x] 컬럼은 `TIMESTAMPTZ` (`TIMESTAMP` 아님) — 3-B 에서 130개 전량 변환
- [x] PostgreSQL `timezone=Asia/Seoul` · JVM `-Duser.timezone=Asia/Seoul` · 컨테이너 `TZ` 일치
      ※ JVM 은 `gradle.properties` 가 아니라 `build.gradle` 의 Test·JavaExec 태스크에 걸어야 한다.
        `org.gradle.jvmargs` 는 Gradle 데몬용이라 포크되는 JVM 에 전달되지 않는다
      ※ 개발 PC 가 KST 라 그냥 통과할 수 있다. `America/New_York` 로 바꿔 실패하는지 확인했다
- [x] Spring Batch 메타 테이블 위치 — **`batch` 전용 스키마**로 확정
- [x] Connection Pool: 서비스당 `hikari.maximum-pool-size=8` (합계 32, `max_connections=100` 여유 확보)
      ※ `DataSourceConfigTest` 가 8이 아니면 실패한다 — 문서가 아니라 테스트가 지킨다

## DB Account / 권한
- [x] `edge_app` → `core`
- [x] `financial_app` → `financial` + `batch`
- [x] `simulation_app` → `simulation`
- [x] `notification_app` → `notification`
- [x] 타 서비스 Schema 직접 접근 제한
      ※ DB 레벨 실검증: `financial_app` 이 `core` 에 `permission denied`, `edge_app` 이 `financial` 에 `permission denied`
      ※ 앱 레벨: 4개 서비스가 각자 계정으로 기동 확인 (`SPRING_PROFILES_ACTIVE=local`)

## Flyway
- [x] Auth/core Migration — `V1__init_core.sql` (2026-09-09 ERD 기준 재생성)
- [x] Financial Migration — `V1__init_financial.sql` (2026-09-09 ERD 기준 재생성)
- [x] Simulation Migration — `V1__init_simulation.sql` (2026-09-09 ERD 기준 재생성)
- [x] Notification Migration — `V1__init_notification.sql` (2026-09-09 ERD 기준 재생성)
- [x] **서비스별 `spring.flyway.schemas` 지정** (자기 스키마만)
- [x] **서비스별 `spring.flyway.table` 분리** — 실제 4개 분리 확인
      ※ 4개 서비스가 같은 DB를 쓰므로 히스토리 테이블을 공유하면 버전 번호가 충돌한다
- [x] `create-schemas: false` — 스키마는 `02-schema.sql` 이 만든다. Flyway 가 만들면 소유자·권한이 달라진다
- [x] 적용된 Migration 파일 수정 금지 — **실검증**: V1 에 한 줄 추가 후 기동 시
      `Migration checksum mismatch for migration version 1` 로 막히고, 원복하면 `up to date`
- [x] 금액 컬럼은 `BIGINT` — **실검증**: 금액성 컬럼 28개 전부 `BIGINT`, `double precision`/`real` **0개**
      ※ `numeric` 은 4개인데 전부 비율·오차지표(`prepayment_fee_rate`·`MAE`·`WAPE`)다. 금액이 아니다
- [ ] 운영 DB 직접 ALTER 금지 (Phase 7 배포 시 규약)

### ERD 가 정하지 않아 우리가 결정한 것

- [x] **PK 생성 방식** — ERD 는 PK 를 `BIGINT NOT NULL` 로만 정의했다. 값을 누가 만드는지가 없어
      INSERT 마다 `null value in column ... violates not-null` 로 죽는다.
      → `GENERATED BY DEFAULT AS IDENTITY` (42개 전부). `ALWAYS` 가 아닌 이유는 이관·픽스처에서
      ID 를 직접 넣어야 할 때가 있어서다
- [x] **`simulation_job` 의 외부 공개 ID** — `simulation_job_id` 는 BIGINT 인데
      FR-JOB-003 은 레코드 생성 **전에** Edge 가 jobId 를 반환하도록 요구한다.
      Edge 가 BIGINT 를 발급하려면 `simulation` 시퀀스를 당겨야 해서 Data Ownership 위반이다.
      → `public_job_id UUID UNIQUE` 추가 (V2). 내부 PK 는 그대로 두어 `simulation_run` FK 가 안 깨진다

## Kafka Topic
생성 스크립트: `infra/kafka/create-topics.sh` (멱등. 이미 있으면 건너뛴다)

- [x] `SIMULATION_JOB_REQUESTED` (Edge → Scenario)
- [x] `FINANCIAL_TWIN_UPDATED` (Financial → Scenario)
- [x] `ANOMALY_DETECTED` (Financial → Notification)
- [x] `SCENARIO_RISK_CHANGED` (Scenario → Notification)
- [x] `TRANSACTION_CLASSIFICATION_CORRECTED`는 **만들지 않음** → `FINANCIAL_TWIN_UPDATED`의 `changeReason` 필드로 표현
- [x] `auto.create.topics.enable=false` (오타 토픽 자동 생성 차단)
- [x] 파티션 **3** / 복제계수 **1** — 실검증: `PartitionCount: 3  ReplicationFactor: 1`
      ※ Key 가 `businessId` 라 파티션이 3개여도 같은 사업자의 순서는 보장된다.
        `KafkaRoundTripTest` 가 5건을 보내 파티션 1개·순서 유지를 확인한다
- [x] Consumer Group 명명 `{service}-{purpose}-{live|replay}` — `simulation-twin-live` · `notification-alert-live`
- [x] DLT 명명 `{topic}.DLT` — 8개 토픽(원본 4 + DLT 4). DLT 보관 30일(원본 7일)

## Event Contract
구현: 각 서비스 `common/event/EventEnvelope.java` (서비스 간 공유 모듈 금지 → 복사본)

- [x] Key = `businessId` — 실검증: 같은 Key 5건이 파티션 1개에 순서대로 들어온다
- [x] `eventId`
- [x] `eventType`
- [x] `schemaVersion` — **Envelope 스키마 버전** (Consumer version guard 기준)
- [x] `occurredAt` — 도메인 사건 시각. Outbox 에 쌓였다 늦게 나가도 변하지 않는다
- [x] `businessId`
- [x] `payload` — 도메인 버전(`twinVersion` 등)은 **payload 안에** 둔다
      ※ 합치면 Twin 이 바뀔 때마다 Consumer 가 "구조가 바뀐 줄" 알고 거부한다
- [x] Producer/Consumer 책임 문서화 → **`docs/event-contract.md`**
- [x] 와이어 포맷을 전송 계층이 소유한다 — Serializer 설정에 맡기면
      `application.yml` 한 줄에 숨어 바뀌었을 때 컴파일 시점에 알 수 없다

## Simulation Job 접수 경로
- [x] Edge가 Redis에 `idempotency key → jobId` 저장 (FR-JOB-006)
      ※ `SET NX` 다. "조회하고 없으면 저장" 은 동시 요청에서 둘 다 통과해 Job 이 두 개 생긴다
      ※ 키에 `businessId` 를 넣는다. 없으면 다른 사업자가 같은 키로 남의 Job 을 받는다 (NFR-007)
- [x] Edge가 `202 Accepted` + `jobId` 즉시 반환 (FR-JOB-003) — jobId 는 Edge 가 발급한 UUID
- [x] Edge는 `simulation` 스키마에 직접 쓰지 않음
- [x] Scenario가 CONSUME 후 `SimulationJob(QUEUED)` 생성
- [x] **레코드 생성 전 상태 조회에 404가 아니라 `QUEUED` 반환** (FR-JOB-004, E2E-09)
      ※ 대가: 존재하지 않는 jobId 도 QUEUED 로 보인다. 접수된 작업을 "없다" 고 하는 쪽이 더 나쁘고,
        jobId 는 Edge 가 발급한 UUID 라 사용자가 임의로 만들 값이 아니다
- [x] Redis 소실 대비 DB에 idempotency key UNIQUE 제약 —
      실검증: 새 eventId·새 jobId 로 같은 키가 다시 와도 Job 은 1개
- [x] Edge는 Outbox를 쓰지 않는다 — Job 접수 시 DB를 바꾸지 않아 묶을 트랜잭션이 없다

## Outbox / Consumer
**레퍼런스 B 완성** — `financial/outbox/` 4레이어

- [x] Transactional Outbox — `OutboxAppender` 는 `Propagation.MANDATORY`.
      트랜잭션 없이 부르면 **예외로 막는다**. 새 트랜잭션을 열어주면 도메인 변경과 분리돼
      Outbox 의 의미가 조용히 사라진다
- [x] Publisher — `OutboxPublisher` + `OutboxPublishScheduler`. 발행 순서는 `occurredAt` 순
- [x] 재시도 (상한 5 + 건별 격리, 무한 재시도 금지) — 상한 초과 시 `FAILED`.
      무한 재시도하면 깨진 이벤트 하나가 뒤의 정상 이벤트를 영원히 막는다
- [x] Consumer 재시도 — 지수 백오프(500ms ×2), 최대 4회
- [x] **멱등성 키 = `PRIMARY KEY(event_id, processor, processor_version)`**
      ※ 실검증: 같은 버전 중복 거부 / `processor_version` 이 오르면 Replay 허용 (기획서 §49)
      ※ 삽입은 `ON CONFLICT DO NOTHING`. JPA `save()` 는 ID 지정 엔티티를 `merge()` 로 처리해
        중복이 **조용한 UPDATE** 가 되고, PK 충돌 예외를 잡으면 트랜잭션이 rollback-only 가 된다
- [x] `processed_event` 에 `processing_mode` 포함 — `REPLAY` 는 알림을 만들지 않는다
- [x] Version Guard — 모르는 `schemaVersion` 은 재시도 없이 DLT
- [x] DLT (실패 원인·원본 topic·partition·offset 헤더 기록)
- [x] Replay 전략 — Live/Replay Consumer Group 분리 (`simulation-twin-live` / `-replay`)

## 검증
- [x] 빈 DB Migration 성공 — `down -v` 후 4개 서비스가 각자 계정으로 자기 스키마만 마이그레이션.
      히스토리 4개 분리 확인, 각 스키마 V1 이 `success=t`
      (재생성 전 DB 는 checksum 불일치로 기동 거부 → `down -v` 후 재기동)
- [x] Schema 권한 테스트 — `financial_app` 이 `core` 에 `permission denied`,
      `edge_app` 이 `financial` 에 `permission denied`
- [x] Kafka 왕복 테스트 — `KafkaRoundTripTest` (실제 브로커). 직렬화 + Key→파티션 배정
- [x] Outbox Commit → Publish — `OutboxTest.commitThenPublish`
      ※ 반대편도 본다: 롤백되면 이벤트가 사라진다 (`rollbackMeansNoEvent`)
- [x] Duplicate Event — `ConsumerIntegrationTest.duplicateEventHandledOnce` (실제 Kafka 경유)
- [x] Consumer 재시작 — `ConsumerIntegrationTest.survivesRestart`.
      멈춘 사이 들어온 2건을 재시작 후 이어받는다
- [x] Migration checksum 가드 — V1 수정 후 기동 실패, 원복 후 `up to date`
- [x] 부분 UNIQUE 인덱스 — 비대표 매장 여러 개는 통과, 대표 두 번째는 거부
- [ ] REVIEW 완료

**테스트 총계: 169개, 실패 0** (`./gradlew test --rerun-tasks --no-build-cache`, 2026-09-01 재측정)

| 서비스 | 테스트 |
|---|---|
| gateway-api | 69 |
| financial-service | 25 |
| simulation-service | 59 |
| notification-service | 16 |

> 이전 기록은 120개(gateway-api 20)였다. Phase 6 시점 재측정이 160개, Phase 7 후 169개다.
> 증가분 대부분은 이 문서가 기록된 뒤 `Develop` 에 머지된 커밋에서 왔다.
> Phase 6 이 `OpenApiSpecTest` 1개, Phase 7 이 `HealthAggregatorTest` 9개를 더했다.

---

# 4. 외부 Adapter / S3 / 인증

## Adapter
- [ ] Financial Provider
- [ ] POS Provider
- [ ] Identity Provider
- [ ] LLM Provider
- [ ] 각 Mock Adapter
- [ ] **전환 스위치** `ADAPTER_*=real|mock` 환경변수 (`@ConditionalOnProperty`) — 재빌드 없이 전환
- [ ] Mock과 실제 Adapter가 **같은 정규화 결과**를 내는지 테스트 (FR-DATA-015)
- [ ] LLM 상한: `LLM_MAX_TOKENS` / `LLM_TIMEOUT_SECONDS` / `LLM_DAILY_CALL_LIMIT`
- [ ] 상한 초과·AI 장애 시 직접 카드 편집·저장·Simulation과 Engine 결과 조회 경로 유지 (FR-AI-013)
- [ ] 카드 영향 요약·결과 설명·질의응답 Context에서 사업장 권한 확인과 민감정보 최소화·마스킹 적용 (FR-AI-019)
- [ ] `AI에게 물어보기` Tool을 조회·설명 전용으로 제한하고 상태 변경 API 호출 차단 (FR-AI-020)
- [ ] 자연어 카드 생성 `AI-01~05`와 한계 역산 `SIM-04~05`를 신규 구현·호출하지 않음

## S3
- [ ] Private Import Bucket 설계
- [ ] Block Public Access
- [ ] S3 Key 규칙
- [ ] `ImportFile` Metadata
- [ ] File Hash
- [ ] Duplicate Import 방지
- [ ] **로컬·운영 모두 MinIO** — `S3_ENDPOINT` + `S3_PATH_STYLE_ACCESS=true`
- [ ] ~~운영은 실제 S3 + IAM Role (Access Key 미사용)~~ — **실행 불가로 폐기.**
      배포 대상이 SSAFY 소유 인스턴스(역할 `AmazonLightsailInstanceRole`)라
      계정 콘솔 접근 수단이 없어 버킷 생성도 Role 부착도 할 수 없다.
      운영에도 MinIO 를 띄우되 Host Port 를 열지 않는다 (2026-09-21 결정 —
      `docs/specs/2026-09-21-prod-object-storage-minio.md`)

## 개발용 데이터
- [ ] `infra/seed/` 로컬 시드 데이터 (화면 확인용)
- [ ] 골든 데이터셋과 **별도 관리** (골든은 검증 기준이라 함부로 바꾸지 않는다)

## 인증 — 로그인 수단 3종 (FR-AUTH-001, MVP 성공 기준 #1)
- [ ] **서비스 자체 이메일·비밀번호 회원가입·로그인** ← 외부 의존 0, 가장 먼저
- [ ] 이메일 중복 검증 / 비밀번호 정책 검증 (FR-AUTH-002)
- [ ] 비밀번호 단방향 Hash (bcrypt/argon2), 원문 저장 금지
- [ ] Kakao OAuth
- [ ] Toss OAuth
- [ ] 세 방식 모두 **동일 형식의 서비스 Token 발급**
- [ ] PortOne Identity (본인인증 — 로그인 제공자가 아님, BR-024)
- [ ] `User` (Canonical Account)
- [ ] **`AuthIdentity(provider: LOCAL|TOSS|KAKAO, providerUserId)`**
      ※ `SocialAccount`라는 이름으로는 `LOCAL`을 담을 수 없다 (요구사항 §9)
- [ ] `UNIQUE(provider, providerUserId)`
- [ ] `IdentityVerification(ciHash)` — Raw CI 저장 금지 (NFR-032)
- [ ] Account Linking — **CI 일치 + 사용자 명시 동의 둘 다** 충족 시에만 (FR-AUTH-009, BR-026)
- [ ] PortOne 결과를 **서버에서 재조회**해 `VERIFIED` 확인 (FR-AUTH-007, Client 응답만 신뢰 금지)
- [ ] 마지막 로그인 수단 해제 차단 (FR-AUTH-011)

> **착수 순서 권장**: 자체 로그인(P0 전반) → Kakao(P0 후반) → Toss(P1) → PortOne 계정 연결(P1)
> OAuth 승인·PortOne 계약은 외부 리드타임이 있어 크리티컬 패스에 두지 않는다.
> 자체 로그인만으로 `E2E-01`~`E2E-10` 전부 시연 가능하다.

## Redis
- [ ] Edge Ownership/Auth Cache
- [ ] Financial Access Token Cache
- [ ] Notification Dedup/Cooldown
- [ ] Redis를 영속 SoT로 사용하지 않음

## Secret / 검증
- [ ] `.env.example` 정리
- [ ] Secret Source Code 저장 금지
- [ ] 실제 Credential 없어도 Mock으로 개발 가능
- [ ] S3 Adapter Test
- [ ] 자체 회원가입·로그인 Test (중복 이메일 차단 / 해시 저장 확인)
- [ ] Account Linking Test (CI 불일치 시 병합 안 됨)
- [ ] **타 `businessId` 접근 차단 Test** (NFR-007, IDOR)
- [ ] Redis TTL/MISS Test
- [ ] 로그에 Token·계좌번호·Raw CI가 없는지 실제 출력 확인
- [ ] REVIEW 완료

---

# 5. AWS EC2 / Nginx / HTTPS / 운영 Compose

## AWS
- [ ] EC2
- [ ] Ubuntu LTS
- [ ] EBS
- [ ] Elastic IP
- [ ] IAM Role
- [ ] S3 최소 권한

## Security Group
- [ ] 22 = 관리 IP만
- [ ] 80 = Public
- [ ] 443 = Public
- [ ] 5432 Public 차단
- [ ] 6379 Public 차단
- [ ] 9092 Public 차단
- [ ] 내부 Service Port Public 차단

## EC2 사양
- [ ] **최소 8GB RAM** — JVM 5개(Edge·Financial·Scenario·Notification·Kafka) + FastAPI + PostgreSQL + Redis + Nginx = 9 컨테이너
      ※ t3.medium(4GB)에서는 컨테이너가 `exit 137`(OOM Killer)로 죽는다
- [ ] Kafka **KRaft 모드** (Zookeeper 컨테이너 없음)
- [ ] 서비스별 `mem_limit` 지정 (기획서 §61-⑦)
- [ ] `docker stats`로 실측 후 제한값 재조정

## Domain / Prod Compose
- [ ] Domain/DNS
- [ ] OAuth Redirect URI
- [ ] `docker-compose.prod.yml`
- [ ] Exact Image Tag
- [ ] Nginx만 Public
- [ ] Internal Network
- [ ] Restart Policy
- [ ] Healthcheck
- [ ] PostgreSQL named volume (볼륨 없으면 컨테이너 재생성 시 데이터 전멸)

## Nginx / HTTPS
- [ ] Edge Reverse Proxy
- [ ] **Frontend 정적 파일 서빙 + SPA 라우팅** (`try_files $uri /index.html`)
- [ ] **`location /internal/ { deny all; }`** — Edge의 internal 엔드포인트 외부 차단
- [ ] **`/swagger-ui`·`/v3/api-docs` 차단** — `application-prod.yml`과 이중 방어
- [ ] `/actuator/` 외부 미노출
- [ ] `/api/` → `gateway-api` 프록시 + `X-Forwarded-*` 헤더
- [ ] `/assets/` 장기 캐시, `index.html`은 캐시하지 않음 (배포 후 옛 번들 참조 방지)
- [ ] Upload Size (`client_max_body_size` — Import 10,000행 기준, NFR-014)
- [ ] Timeout
- [ ] TLS Certificate
- [ ] **인증서 자동 갱신** — certbot `--webroot` + cron `certbot renew --deploy-hook "nginx -s reload"`
      ※ Let's Encrypt는 90일 만료. 갱신을 안 걸면 서비스가 조용히 멈춘다
- [ ] `certbot renew --dry-run` 리허설 성공
- [ ] ACME 챌린지 경로 `/.well-known/acme-challenge/` 개방
- [ ] HTTP → HTTPS Redirect
- [ ] `nginx -t` 통과

## 운영 보안
- [ ] **Actuator 노출 제한**: `management.endpoints.web.exposure.include=health,info`
      ※ 기본값이면 `/actuator/env`로 **DB 비밀번호·JWT Secret이 그대로 노출**된다
- [ ] `health.show-details=never` (prod)
- [ ] `env` · `heapdump` · `beans` · `configprops` 미노출 확인

## 검증
- [ ] EC2 재부팅 후 복구
- [ ] 5432/6379/9092 외부 접근 불가
- [ ] HTTPS 정상
- [ ] Edge Health 정상
- [ ] 내부 Service 직접 인터넷 접근 불가
- [ ] REVIEW 완료

---

# 6. Registry / CI / CD 준비

> **CI(검증)와 CD(배포)를 분리해서 진행한다.**
> CI 는 GitLab CI (`.gitlab-ci.yml`) 로 완료. 배포·Registry 는 Phase 7 에서 Jenkins 로 한다.
> 사용법은 `docs/environment/CI-가이드.md`.

## Registry — **쓰지 않는다** (OQ-008, 2026-08-31)
- [x] ~~GitLab Container Registry~~ — **SSAFY GitLab 에 없다.**
      `lab.ssafy.com/v2/` 는 `service="dependency_proxy"`(Docker Hub 캐시)라 push 불가.
      `registry.lab.ssafy.com` 부재, `:5050` 연결 거부 (2026-08-31, EC2·로컬 양쪽 확인)
      ※ 상세 결정 기록은 `.claude/harness/open-questions.md` OQ-008 — **`.claude/` 는 `.gitignore` 대상이라
        팀 저장소에 올라가지 않는다.** 이 절이 팀이 볼 수 있는 유일한 근거이므로 지우지 않는다
- [x] **EC2 직접 빌드 + Commit SHA 태깅으로 대체** — `infra/build-images.sh`
      빌드 머신 = 실행 머신이므로 Docker 로컬 이미지 저장소가 보관 역할을 한다
- [x] Service별 이미지명 — `apseogage/{gateway-api,financial-service,simulation-service,notification-service,ai-service,frontend}`
- [x] Commit SHA Tag — 실서버 검증 완료 (`3f362c4`). `bash infra/build-images.sh` 가 6개를 일괄 태깅
- [x] `latest` 단독 의존 금지 — `latest` 를 만들지 않는다
- [x] **Rollback 검증** — `3f362c4` → `local` 되돌림 후 9 컨테이너 healthy, HTTPS 200
- [ ] ⚠ 운영 주의: `docker system prune -a` 금지 (태그 있는 이미지도 삭제 → 롤백 대상 전멸).
      정리는 `docker builder prune` (실측 캐시 8.2GB, 회수 6.5GB)

## Jenkins — 배포 전용 (2026-09-01 완료)
- [x] Jenkins LTS — `infra/jenkins/Dockerfile` (`jenkins/jenkins:lts` + docker CLI + **buildx** + compose)
      ※ 순정 이미지에는 docker CLI 가 없어 배포가 불가능하다
      ※ buildx 를 빼면 legacy builder 로 떨어져 캐시를 못 읽는다 — 실측 25분 → **4분 45초**
- [x] Jenkins Volume — `/home/ubuntu/jenkins-data`, 상태는 `/home/ubuntu/.apseogage`
- [x] ~~에이전트에 Java 21 (Temurin)~~ — **불필요.** Gradle 은 각 서비스 Dockerfile 멀티스테이지
      (`eclipse-temurin:21-jdk-alpine`) 안에서 돈다. Jenkins 는 `docker build` 를 호출할 뿐이다
- [x] ~~에이전트에 Node 24 LTS~~ — **불필요.** 같은 이유 (`frontend/Dockerfile` 이 `node:24-alpine`)
- [x] GitLab Credential — Deploy Token(`read_repository`), ID `gitlab-deploy-token`
- [x] ~~Registry Credential~~ — **불필요.** Registry 를 쓰지 않는다 (OQ-008)
- [x] ~~운영 Secret Credential~~ — **불필요.** `.env` 가 EC2 에 `chmod 600` 으로 있다.
      Jenkins 에 또 넣으면 노출 지점만 늘어난다
- [x] Secret 로그 노출 차단 — 빌드 로그에 `Masking supported pattern matches of $GIT_P` 확인.
      `deploy.sh` 는 `.env` 값을 출력하지 않는다
- [x] **외부 비노출** — `127.0.0.1:8080` 바인딩. Security Group 에 8080 을 열지 않는다.
      접근은 SSH 터널. Jenkins 가 호스트 Docker 를 제어하므로 뚫리면 EC2 전체가 넘어간다

## CI — `.gitlab-ci.yml`
- [x] Checkout — GitLab CI 기본 동작
- [x] Compile — `./gradlew test` 가 컴파일을 포함한다
- [x] Unit Test — Docker 불필요 81개
- [x] Integration Test — Testcontainers 78개 (`docker:28-dind`)
- [x] AI Test — `uv sync --frozen` → `uv run pytest`
- [x] **Frontend — 4스텝으로 분리**
  - [x] `npm ci`
  - [x] `npm run typecheck` (`tsc -b`) ← **필수.** `vite build`는 타입 에러를 무시하고 성공한다
  - [x] `npm run lint` — eslint 가 아니라 **oxlint** 를 쓴다
  - [x] `npm test` (`vitest run`)
  - [x] `npm run build`
- [x] **API 계약 드리프트 검사** — `openapi-typescript` 재생성 후 `git diff --exit-code`
      ※ gateway-api 를 별도 기동하지 않는다. `OpenApiSpecTest` 가 MockMvc 로 `/v3/api-docs` 를 읽어
        `build/openapi.json` 으로 남기고, `contract` job 이 그 파일로 `schema.d.ts` 를 재생성해 비교한다.
        `springdoc.paths-to-match: /api/**` 가 있어야 한다 — 없으면 테스트 전용 Controller(`/test/**`)가
        명세에 섞이고, 로컬(URL 기반)과 CI(파일 기반) 결과가 갈린다
- [x] npm 캐시 설정 — GitLab `cache:` (`npm_config_cache`, `UV_CACHE_DIR`, `GRADLE_USER_HOME`)
      ※ Gradle 은 `.gradle/caches/modules-2` 만 캐시한다. `.gradle/caches` 통째로 캐시하면
        build-cache 까지 잡혀 테스트가 `FROM-CACHE` 로 **실행되지 않고** 통과 처리된다
- [ ] Docker Build — Phase 7 (CD)
- [x] Compose Config Validation — local / prod 양쪽. `.env.example` 최신 여부까지 검사한다
- [x] 실패 시 Pipeline 실패 처리 — 검증: 테스트를 일부러 깨뜨려 `gradle exit=1` 확인
      ※ 4개 job 은 병렬이라 하나가 실패해도 나머지는 끝까지 돈다. "어디까지 깨졌는지"를 한 번에 보기 위함이다.
        배포 단계가 생기는 Phase 7 에서는 test 스테이지 실패 시 배포 스테이지로 넘어가지 않는다

## CI — 계산 정확성 게이트 (이 프로젝트 필수)
- [x] **결정론 테스트** — 동일 엔진 버전 + 동일 입력 2회 실행 → 원 단위까지 동일 (NFR-001, FR-SIM-002)
      ※ `SimulationEngineTest` 17개가 CI 에서 매번 실행된다
- [ ] **골든 데이터셋 테스트** — 수작업 정답과 원 단위 일치 (NFR-002, FR-BT-003)
      ※ 데이터셋 미확정. 저장소에서 버전 관리한다 (FR-BT-001). `.gitignore`에 걸리지 않는지 확인
- [x] **멱등성 테스트** — 동일 요청·파일·이벤트 2회 → 건수·합계 불변 (NFR-003)
      ※ `IdempotencyTest` — Consumer 멱등성. 파일 Import 멱등성은 해당 기능 구현 시 추가
- [ ] **AI ↔ Engine 교차검증** — AI 설명의 금액·날짜가 Engine 결과와 일치 (NFR-005)
      ※ AI 설명 생성 경로 구현 후
- [ ] 위 항목 실패 시 배포 중단 — 배포 파이프라인이 생기는 Phase 7 에서

## Testcontainers
- [x] PostgreSQL
- [x] Kafka
- [x] Redis — `PostgresTestSupport` 가 `redis:7.4.11` 컨테이너를 띄운다.
      `SimulationJobAcceptanceTest` 가 `StringRedisTemplate` 로 idempotency(`SET NX`)를 검증한다

## 검증
- [x] ~~MR/Develop Push 시 CI~~ → **Develop 머지 시에만** (2026-09-01 변경).
      MR 파이프라인은 결과를 기다리지 않고 머지하는 팀 방식에서 Runner 만 낭비했다.
      모든 파이프라인이 `Develop` 하나의 ref 가 되면서 Auto-cancel 이 완전히 작동한다
- [x] **바뀐 영역만 검사** — `rules:changes`. 문서만 고치면 job 이 아예 안 생긴다
- [x] 실패 Test → Pipeline 실패 — GitLab 에서 확인 완료.
      `ai` job 이 이미지 태그 오류로 실패해 머지가 막혔고, 고친 뒤 통과했다
- [ ] Image Build — Phase 7 (CD)
- [ ] Registry Push — Phase 7 (CD)
- [ ] REVIEW 완료

## 남은 팀 설정 (GitLab 웹에서)
- [x] Runner 확인 — **하나도 없었다.** Instance/Group/Project 전부 비어 있어
      팀 EC2 에 직접 등록했다 (`docker` executor · `privileged=true` · `concurrent=2`).
      CI-가이드 §Runner 관련 참조
- [x] **Auto-cancel redundant pipelines** 활성화
- [ ] 기본 브랜치를 `Develop` 로 변경 (현재 `docs/team-work-summary`)
- [ ] Protected Branch: `Develop` — Force push 금지, MR 필수
- [ ] ~~**Pipelines must succeed** 활성화~~ — **의도적으로 끈 상태로 둔다** (2026-09-01)
      ※ 빠른 반복을 위해 머지를 막지 않는다. MR 파이프라인도 돌리지 않는다.
        운영은 `infra/deploy.sh` 의 Health 판정 + 자동 롤백이 지킨다.
        **팀원이 늘거나 시연을 준비할 때 이 항목과 MR 파이프라인을 같이 되살린다.**

---

# 7. CD / Health / Rollback

> **완료 (2026-09-01).** 실서버 `j15a308.p.ssafy.io` 에서 전부 검증했다.
> 절차는 `docs/environment/EC2-배포-런북.md` §4·§7.

## CD
- [x] ~~Registry Pull~~ → **EC2 빌드**로 대체 (OQ-008). `infra/build-images.sh`
- [x] Commit SHA 버전 지정 — `.env` 의 `IMAGE_TAG`, 실측 `b38b418`
- [x] Compose Update — `docker compose -f docker-compose.prod.yml up -d`
- [x] Service Start — 컨테이너 9개 (당시. 현재 11개)
- [x] Health Check — 2단계 (아래 Health Aggregation)
- [x] 성공/실패 판정 — `infra/deploy.sh` 가 exit code 로 판정, Jenkins 가 그걸 본다

## Health Aggregation
- [x] Edge에서 주요 서비스 Health 확인 — `GET /internal/health`
      ```json
      {"status":"UP","financial":"UP","scenario":"UP","notification":"UP","ai":"UP"}
      ```
      ※ `/internal` 아래에 둔다. 공개 `/api/v1/health` 에 붙이면 내부 토폴로지가 노출된다.
        Nginx 가 `location /internal/` 을 `deny all` 로 막는다
      ※ 하나라도 DOWN 이면 전체 DOWN. 응답 없음·비 JSON 도 DOWN —
        "모르겠다"를 UP 으로 넘기면 깨진 배포가 통과한다
- [x] 배포 후 Gateway Health 검사 — `deploy.sh` 가 컨테이너 11개 이상 healthy **와** 집계 UP 을 둘 다 본다.
      컨테이너가 떴다고 서비스가 정상인 것은 아니기 때문이다

## Rollback
- [x] 이전 Commit SHA 기록 — `/home/ubuntu/.apseogage/{CURRENT,PREVIOUS,FAILED}_VERSION`
- [x] 이전 Image Tag 유지 — 태그가 다르면 덮어쓰지 않는다. 실측 `b38b418`·`3f362c4`·`local` 공존
- [x] Health 실패 시 Rollback — **자동**. 아래 검증 참조
- [x] 수동 Rollback 명령 문서화 — 런북 §4-3
      ※ `IMAGE_TAG=x docker compose up -d` 로 하지 않는다. `.env` 가 안 바뀌어 다음 기동에 되돌아간다

## 알림 / 검증
- [x] Jenkins 배포 성공/실패 기록 — 빌드 히스토리 30개 보관(`logRotator`),
      실패 시 `FAILED_VERSION`·`CURRENT_VERSION`·컨테이너 상태를 로그에 남긴다
- [x] **정상 배포 테스트** — `b38b418` 배포 → 9/9 healthy → 집계 UP → HTTPS 200
      빌드 4분 45초 (buildx)
- [x] **의도적 실패 배포 테스트** — gateway-api 의 DB 호스트를 존재하지 않는 값으로 바꿔
      `faulty-test` 태그로 배포 → Health 실패 감지
- [x] **Rollback 성공 확인** — `b38b418` 로 자동 복구, 9/9 healthy, 집계 UP,
      `CURRENT_VERSION` 은 `b38b418` 유지 (실패 버전을 기록하지 않는다)
      ※ 수동 롤백도 검증: `b38b418` → `3f362c4` 시 `/internal/health` 가 **404** —
        Phase 7 코드가 없는 옛 버전으로 실제로 돌아갔다는 증거
- [ ] REVIEW 완료

## 미검증 / 남은 것
- [ ] **EC2 재부팅 후 자동 복구** — `restart: unless-stopped` 가 걸려 있으나 재부팅을 안 해봤다
- [ ] **첫 배포에는 자동 롤백이 없다** — `CURRENT_VERSION` 기록이 없으면 되돌릴 대상을 모른다.
      새 서버 구축 시 첫 배포는 수동 확인이 필요하다
- [ ] Deploy Token 재발급 — Phase 7 진행 중 대화에 평문 노출됐다. revoke 후 재발급하고
      Jenkins Credential 을 Update 한다

---

# 8. 운영 안정화 / 로그 / 백업 / 팀 가이드

## Logging
- [ ] timestamp
- [ ] level
- [ ] service
- [ ] requestId
- [ ] eventId
- [ ] jobId
- [ ] 필요 시 businessId
- [ ] 민감정보 마스킹

## 절대 로그 금지
- [ ] JWT 전체
- [ ] Access/Refresh Token
- [ ] Raw CI
- [ ] Secret
- [ ] 계좌번호 전체
- [ ] 민감 금융 Raw Data

## Batch/Job
- [ ] jobId
- [ ] status
- [ ] startedAt
- [ ] finishedAt
- [ ] processedCount
- [ ] failedCount
- [ ] errorCode

## Monitoring
- [ ] Health
- [ ] CPU
- [ ] Memory
- [ ] Disk
- [ ] Docker 상태
- [ ] Kafka Consumer Lag 확인법
- [ ] Jenkins 상태

## Backup
- [ ] PostgreSQL Backup (`pg_dump` + cron 스케줄 명시)
- [ ] S3 저장
- [ ] 보관 기간
- [ ] Restore 1회 성공
- [ ] S3 Import Lifecycle

## 시연 준비
- [ ] 발표 시나리오용 데모 데이터셋 준비 (시드·골든과 별도)
- [ ] `E2E-01`~`E2E-11` 중 시연할 흐름 선정 및 리허설
- [ ] 외부 연동 실패 시 Mock 경로로 전환해 시연 가능한지 확인 (MVP 성공 기준 #15)

## README
- [ ] Clone
- [ ] 요구 버전
- [ ] `.env.example`
- [ ] Local 실행
- [ ] 서비스 실행
- [ ] Migration
- [ ] Kafka Topic
- [ ] Port
- [ ] Test
- [ ] Branch/MR
- [ ] 환경변수 추가
- [ ] 로그
- [ ] 배포
- [ ] 장애 확인
- [ ] Rollback

## 최종 검증
- [ ] 신규 팀원이 README만 보고 Local 실행
- [ ] CI 통과
- [ ] CD 성공
- [ ] Health 정상
- [ ] Backup/Restore 성공
- [ ] Architecture Review
- [ ] Security Review
- [ ] Infra Review

---

# 최종 Stack

```text
Project         앞서가게
Java            Eclipse Temurin 21 LTS
Spring Boot     4.0.8
Gradle          8.14.4 Wrapper / Groovy
API Docs        springdoc-openapi 3.0.3 (dev·local 전용)
PostgreSQL      17.11 / UTF8 / C.UTF-8
Redis           7.4.11
Kafka           4.1.2 / KRaft Single Broker
Python          3.12
AI              FastAPI / Pydantic v2 / pytest
Node            24 LTS
Frontend        React + TypeScript / Vite / npm
                React Router · TanStack Query · Zustand
                RHF + Zod · Recharts · dnd-kit · Tailwind + Radix
Infra           Docker Compose v2 (EC2 최소 8GB)
Object Storage  AWS S3 (운영) / MinIO (로컬)
Reverse Proxy   Nginx
Cloud           AWS EC2 + S3
CI (검증)       GitLab CI (.gitlab-ci.yml)
CD (배포)       Jenkins LTS + GitLab Container Registry
Testing         JUnit + Testcontainers / Vitest + Testing Library
Timezone        Asia/Seoul (전 구간)
```

# 공통 완료 판정

아래는 **완료가 아니다.**

- 파일만 만들고 실제 실행하지 않음
- 실패 Test를 무시
- Health 실패
- Secret을 임의 값으로 넣음
- 요구사항 밖 Refactor 포함
- Architecture Ownership 위반
- `latest`에 의존
- 외부 권한이 필요한데 완료한 척함
- REVIEW 없이 다음 Phase로 넘어감
