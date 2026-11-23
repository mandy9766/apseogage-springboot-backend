# 앞서가게 프로젝트 초기 세팅 상세 실행 가이드

> [!IMPORTANT]
> ### 일부 절이 아키텍처 v53 으로 대체됐다 (2026-09-07)
>
> **이 문서는 초기 세팅 시점의 실행 기록이다.** 아래 절을 그대로 따라 하면 지금 구조와 어긋난다.
>
> | 이 문서의 절 | 무엇이 달라졌나 | 최신 기준 |
> |---|---|---|
> | `:511-512`, `:524-526` gateway-api DataSource 설정 | **Gateway 는 DataSource·JPA·Flyway 를 갖지 않는다.** `core` 는 auth-service 소유 | `backend/auth-service/src/main/resources/application.yml` |
> | `:562-564` `EDGE_DB_*` | **폐지.** `AUTH_DB_*` | `.env.example` |
> | `:1297` `edge_app` | **폐지.** `auth_app` | `infra/postgres/init/03-roles.sh` |
> | `:145-147` 디렉터리 트리 | `backend/auth-service/` 추가 | `settings.gradle` |
> | 8GB / t3.large 사양 · 이미지 태그 목록 | **16GB / 컨테이너 11개(확장 시 12개) / 이미지 7개** | `docs/environment/EC2-배포-런북.md` §1-1 |
> | Nginx → gateway-api 프록시 | `edge-api` → **`gateway-api`** 로 개명 완료 | `infra/nginx/nginx.conf` |
> | `scenario-service` · `SCENARIO_DB_*` · `scenario_app` | **`simulation-service` · `SIMULATION_DB_*` · `simulation_app`** | `settings.gradle` · `.env.example` · `03-roles.sh` |
> | Financial·Simulation 각 1 컨테이너 | **프로파일로 2개씩** (`api`/`batch`, `api,worker`/`worker`) | `docs/environment/Flyway-사용가이드.md` |
> | Kafka Topic 4개 | **6개** (작업 큐 3 / 도메인 이벤트 3) | `docs/event-contract.md` §2 |
>
> 근거 Spec: `docs/specs/2026-09-07-auth-service-split.md` ·
> `docs/specs/2026-09-07-deploy-topology-v53.md`.
> **EC2 배포 절차는 이 문서가 아니라 `docs/environment/EC2-배포-런북.md` 를 따른다** —
> 기존 서버에 auth-service 를 도입하는 1회성 절차는 그 문서 §3-4 에 있다.

> 이 문서는 `APSEOGAGE_PROJECT_SETUP_CHECKLIST.md`를 실제로 순서대로 수행하기 위한 상세 지침서다.
>
> 목표: **빈 Repository → 팀원이 즉시 개발 가능한 로컬 환경 → 검증된 CI/CD → 복구 가능한 운영 기반**
>
> 핵심: 최신 기술을 많이 넣는 것이 아니라, **6주 동안 흔들리지 않는 안정적인 개발·배포 기반**을 만든다.

---

# 0. 전체 진행 방식

전체 Phase는 다음과 같다.

```text
Phase 1  Project Baseline / Skeleton
Phase 2  Local Docker Infrastructure
Phase 3  DB / Flyway / Kafka / Outbox
Phase 4  External Adapter / S3 / Auth
Phase 5  EC2 / Nginx / HTTPS / Prod Compose
Phase 6  Jenkins / Registry / CI
Phase 7  CD / Health / Rollback
Phase 8  Logging / Monitoring / Backup / Team Guide
```

각 Phase는 반드시 다음 절차를 따른다.

```text
Claude PLAN
    ↓
Claude 또는 Codex DEVELOP
    ↓
실제 Build / Test / Smoke Test
    ↓
Claude REVIEW
    ↓
Commit / MR
    ↓
다음 Phase
```

**한 Phase가 검증되지 않았으면 다음 Phase로 넘어가지 않는다.**

---

# 1. 고정 기술 기준

## 기준 문서

| 문서 | 역할 |
|---|---|
| `docs/requirements/` (v1.5) | 개발 구현과 작업별 Spec에서 사용하는 `FR-*` / `NFR-*` / `BR-*` 정본 |
| `docs/요구사항 정의서.md` (v1.5) | 서비스 범위·사용자 흐름·화면·데이터·상세 구현 업무를 함께 보는 통합 문서 |
| `docs/api-spec/` (v1.5) | API 공통 계약과 23개 카테고리별 상세 계약. 등록 121건 중 활성 110건은 `REVIEW`, 11건은 `DEPRECATED`이며 합의된 `READY`만 구현 |
| `docs/아키텍쳐.html` (v41) | 서비스 경계 · Kafka Topic · 네트워크 구조를 설명하는 배경 자료 |
| `docs/기획서.md` | 서비스 방향과 사용자 흐름을 설명하는 참고 자료 |

> 중복된 요구사항 내용이 충돌하면 `docs/requirements/`를 우선한다. `REVIEW`는 합의 중인 초안이므로 구현·연동의 최종 계약이 아니다. API 구현 전 대상 계약이 담당자 합의를 마친 `READY`인지 확인하고, `DEPRECATED` API를 신규 호출하지 않는다.
>
> v1.5 연결 흐름은 POS가 `POS-05 → POS-06 → POS-08`(취소 `POS-07`), 계좌가 `DS-07 → DS-08 → DS-02`다. `POS-01~04`는 이전 링크 코드·Webhook 방식이므로 신규 구현하지 않는다.

## 착수 전 확인

- 아래 버전 태그가 실제로 존재하는지 확인한다 (`docker manifest inspect`, Maven Central, Gradle 릴리스 노트)
- Spring Boot 4.0.8이 요구하는 **최소 Gradle 버전**이 8.14.4 이하인지 확인한다
- EC2 사양이 **8GB 이상**인지 확인한다 (`5-1` 참조)

프로젝트 시작 기준선:

```text
Java            Eclipse Temurin 21 LTS
Spring Boot     4.0.8
Gradle          8.14.4 Wrapper
Gradle DSL      Groovy
API Docs        springdoc-openapi 3.0.3 (dev/local 전용)
PostgreSQL      17.11 / UTF8 / C.UTF-8
Redis           7.4.11
Kafka           4.1.2 / KRaft Single Broker
Python          3.12
Node            24 LTS
Frontend        React + TypeScript / Vite / npm
Docker          Docker Engine
Compose         Docker Compose v2
Object Storage  AWS S3 (운영) / MinIO (로컬)
Reverse Proxy   Nginx
Cloud           AWS EC2 + S3
CI/CD           Jenkins LTS
Registry        GitLab Container Registry
Timezone        Asia/Seoul (전 구간)
```

## 버전 운영 규칙

### Spring
Spring Boot BOM을 기준으로 Dependency 버전을 관리한다.

특별한 이유가 없다면 다음을 직접 Override하지 않는다.

- Spring Framework
- Hibernate
- Jackson
- Spring Kafka
- JUnit
- Testcontainers

### Docker
`latest` 태그를 사용하지 않는다.

```yaml
# 금지
image: postgres:latest

# 사용
image: postgres:17.11
```

### Gradle
팀원 PC의 Global Gradle을 기준으로 하지 않는다.

Windows:

```powershell
.\gradlew.bat test
```

Linux/macOS:

```bash
./gradlew test
```

---


# Phase 1. 프로젝트 기준선 / Skeleton

## 목적

팀원 누구나 같은 Java/Spring/Python 환경에서 프로젝트를 시작할 수 있게 한다.

**비즈니스 기능은 아직 구현하지 않는다.**

## 1-1. Repository 구조

```text
apseogage/
│
├─ backend/
│  ├─ gateway-api/
│  ├─ financial-service/
│  ├─ simulation-service/
│  └─ notification-service/
│
├─ ai/
│  └─ ai-service/
│
├─ frontend/
│  ├─ src/
│  │  ├─ api/        # OpenAPI 생성 타입 + fetch 래퍼
│  │  ├─ pages/      # SCR-01 ~ SCR-16 라우트 단위
│  │  ├─ features/   # 시나리오 편집기 · 대시보드 등 도메인 단위
│  │  ├─ components/ # 공통 UI (상태 뱃지 · 금액 표시 · 마스킹)
│  │  ├─ hooks/
│  │  └─ stores/     # Zustand
│  ├─ .nvmrc
│  ├─ package.json
│  ├─ tsconfig.json
│  └─ vite.config.ts
│
├─ infra/
│  ├─ nginx/
│  └─ seed/          # 로컬 개발용 시드 (골든 데이터셋과 별도)
├─ docs/
│
├─ build.gradle
├─ settings.gradle
├─ gradlew
├─ gradlew.bat
├─ .gitignore
└─ .env.example
```

Backend는 **Monorepo + Gradle Multi-project**로 구성한다.

각 서비스는 독립 Spring Boot Application이다.

---

## 1-2. Module 구성

### Edge API

초기 Dependency:

```text
Spring Web
Validation
Spring Security
OAuth2 Client
OAuth2 Resource Server
Spring Data JPA
PostgreSQL Driver
Flyway
Spring Data Redis
Spring Kafka
Actuator
springdoc-openapi-starter-webmvc-ui:3.0.3   ← Spring Boot 4.0.x 대응 버전
Lombok
Spring Boot Test
```

역할:

```text
Client 진입점
인증/인가 (자체 이메일·비밀번호 / Kakao / Toss)
PortOne 계정 통합
Ownership
Simulation Job Produce
OpenAPI 스키마 제공 (/v3/api-docs)
```

Edge가 **유일한 외부 진입점**이므로 OpenAPI도 Edge에서만 산출한다.
내부 서비스는 문서화 대상이 아니다.

---

### Financial Service

```text
Spring Web
Validation
Spring Data JPA
PostgreSQL Driver
Flyway
Spring Kafka
Spring Data Redis
Spring Batch
Actuator
Lombok
Spring Boot Test
```

역할:

```text
금융 데이터
POS/Import
Ledger
Twin
Outbox
Batch
S3
```

AWS SDK는 실제 S3 작업 Phase에서 추가해도 된다.

---

### Simulation Service

```text
Spring Web
Validation
Spring Data JPA
PostgreSQL Driver
Flyway
Spring Kafka
Actuator
Lombok
Spring Boot Test
```

내부 REST는 안정성 우선으로 Spring MVC + RestClient를 기본으로 한다.

처음부터 WebFlux 전체 전환은 하지 않는다.

---

### Notification Service

```text
Spring Web
Validation
Spring Data JPA
PostgreSQL Driver
Flyway
Spring Kafka
Spring Data Redis
Actuator
Lombok
Spring Boot Test
```

MVP는 In-app Alert 중심이고 FCM은 필수 아님.

---

## 1-3. Package Rule

예:

```text
com.ssafy.apseogage.gateway
com.ssafy.apseogage.financial
com.ssafy.apseogage.simulation
com.ssafy.apseogage.notification
```

### 서비스 내부 — 기능으로 먼저 나누고, 기능 안에서 역할로 나눈다

```text
{서비스}/
├── {기능}/
│   ├── domain/           업무 규칙 · Entity
│   ├── application/      유스케이스 흐름 · 트랜잭션 경계
│   ├── infrastructure/   Repository · 외부 Adapter
│   └── presentation/     Controller
└── common/               이 서비스 안에서만 공유
```

**역할(`domain`/`application`/…)을 최상위에 두지 않는다.**
ERD 기준 Financial 에만 테이블이 15개쯤 몰리는데, 역할을 최상위로 두면
`domain/` 하나에 엔티티 15개가 평평하게 쌓인다. 거래·Twin·정산 대사가 한 폴더에 섞이고,
기능 하나를 고칠 때 네 폴더를 오가게 된다.

예 (Financial):

```text
com.ssafy.apseogage.financial/
├── transaction/      거래 수집·정규화
├── pattern/          반복 거래 탐지
├── settlement/       POS ↔ 정산 ↔ 입금 대사
├── twin/             Financial Twin 생성·버전
├── anomaly/          Deterministic Anomaly
├── importfile/       CSV·Excel Import + S3
├── batch/            Initial / Incremental / Reconciliation
├── outbox/           Transactional Outbox
└── common/
```

### 서비스마다 스타일이 다르다

| 서비스 | 성격 | 스타일 |
|---|---|---|
| Edge | 인증·인가·라우팅. 로직이 얕다 | 얇은 레이어드 |
| Financial | 수집·정규화·대사. CRUD + 배치 | 기능별 레이어드 |
| **Scenario** | **순수 계산. 결정론 필수** | **`engine/domain/` 만 순수 도메인** |
| AI | 직접 입력 카드 영향 요약 + Engine 결과 설명 + 근거 기반 질의응답 | 얇은 레이어드 (FastAPI) |
| Notification | Consumer + CRUD | 얇은 레이어드 |

하나의 패턴을 다섯 서비스에 강제하지 않는다. `CashFlowEvent` 같은 데이터에는
지켜야 할 불변식이 거의 없어서 Aggregate 경계를 그어봐야 인터페이스만 늘어난다.

### Scenario `engine/domain/` — 여기만 규칙이 다르다

`NFR-001`(동일 입력 → 원 단위까지 동일 결과)과 `FR-BT-003`(골든 데이터셋이 수작업 정답과 일치)을
만족하려면 계산 코어가 시계·DB·프레임워크에 의존하면 안 된다.

```text
simulation/engine/
├── domain/            ← Spring · JPA · 시계 의존 0 (구현 완료 — 레퍼런스 A)
│   ├── Money.java                원 단위 정수 VO. divide 없음
│   ├── PlanningPeriod.java       30일 일단위 + 12개월 월단위. baseDate 를 인자로 받는다
│   ├── CashflowEntry.java        엔진 입력 현금흐름 한 건
│   ├── TwinSnapshot.java         주입받는 Twin. 엔진이 조회하지 않는다
│   ├── CashflowTimeline.java     구간별 시작/수입/지출/종료
│   ├── CashGap.java              BR-005
│   ├── ReserveBreach.java        BR-006 — CashGap 과 다른 타입
│   ├── SafetyMargin.java         BR-007
│   ├── SimulationOutcome.java    결과 한 벌. engineVersion·twinVersion 포함
│   └── SimulationEngine.java     순수 계산
├── application/       트랜잭션 · 조회 · 저장
└── infrastructure/    JPA · Internal REST
```

**새 도메인 로직을 쓸 때 이 폴더를 먼저 본다.** 규칙이 가장 엄격한 곳이라 예시로 삼기 좋다.

이 패키지의 규칙:

- `@Entity` · `@Service` · `@Component` · `@Autowired` 를 붙이지 않는다
- Repository 를 호출하지 않는다. **Twin Snapshot 을 인자로 받는다**
- `LocalDate.now()` · `Instant.now()` 를 호출하지 않는다. **기준일을 인자로 받는다**
- `Money` 에 **`divide` 를 만들지 않는다** (FR-NORM-003).
  나누는 순간 나머지를 어떻게 처리할지 정해야 하는데 그 규칙이 도메인마다 다르다
  (분할 납부는 마지막 회차에 몰고, 배분은 큰 쪽부터 준다).
  여기서 하나로 고정하면 부르는 쪽이 자기 규칙을 표현할 수 없다
- `CashGap`(BR-005) 과 `ReserveBreach`(BR-006) 를 **다른 타입**으로 둔다.
  둘을 `long` 으로 다니게 하면 화면에서 같은 "부족"으로 뭉뚱그려진다 (FR-RES-014)

```java
SimulationOutcome run(TwinSnapshot snapshot, PlanningPeriod period,
                      List<CashflowEntry> scenarioEntries)
```

기준일은 `PlanningPeriod` 안에 있고, `engineVersion` 은 엔진이 자기 값을 결과에 찍는다.
이렇게 두면 골든 데이터셋 테스트가 컨테이너 없이 돈다 — 실제로 엔진 테스트 27개가 DB 없이 돈다.

### 이 규칙은 문서가 아니라 테스트가 지킨다

위 규칙을 지키자고 적어두면 안 지켜진다. `ArchitectureRulesTest` 가 `./gradlew test` 에서 막는다.

| 규칙 | 어디에 |
|---|---|
| `engine.domain` 이 `org.springframework` 를 의존하면 실패 | Scenario |
| `engine.domain` 이 `jakarta.persistence` 를 의존하면 실패 | Scenario |
| `engine.domain` 이 `*Repository` 를 의존하면 실패 | Scenario |
| `engine.domain` 이 인자 없는 `now()` 를 호출하면 실패 | Scenario |
| `engine.domain` 이 `Double`·`Float` 를 쓰면 실패 (예외 없음) | Scenario |
| `engine.domain` 이 `BigDecimal` 을 쓰면 실패 (비율 전용 값 객체만 예외) | Scenario |
| AI Tool 조회 경로가 `SimulationEngine` 을 부르면 실패 | Scenario |
| 서비스 최상위에 `domain`·`application` 패키지가 있으면 실패 | 4개 서비스 |
| 다른 서비스 패키지를 import 하면 실패 | 4개 서비스 |

규칙을 바꿔야 하면 그 파일을 고치는 것이 정상 경로다. 다만 **왜** 바꾸는지 커밋 메시지에 남긴다 —
규칙을 지우는 것은 설계 결정이지 정리 작업이 아니다.

#### 규칙은 여기서 멈춘다 — 새로 추가하지 않는다 (2026-09-11 팀 결정)

**위 표가 마지막이다. ArchUnit 규칙을 새로 추가하지 않는다.**

ArchUnit 으로 계속 막을 가치가 있는 것은 **`다른 서비스 패키지를 import 하면 실패`** 하나다.
서비스를 나눈 이유가 배포와 스키마 분리인데 컴파일 의존성이 생기면 그 경계가 다시 붙고,
남의 서비스 DB 에 코드로 붙는 길이 열린다. 데이터가 필요하면 Internal REST · Kafka Event ·
Snapshot Contract 를 쓴다 (CLAUDE.md §6).

- **이미 있는 규칙은 그대로 둔다.** 이 결정은 앞으로 추가할 규칙에 대한 것이지 기존 규칙을
  걷어내라는 뜻이 아니다
- 순수성 · 패키지 구조 · 타입 사용처럼 "지키면 좋은 것" 을 새 ArchUnit 규칙으로 굳히지 않는다
- 굳히고 싶은 규칙이 생기면 Spec 과 코드 리뷰에서 다룬다

**이유.** 정당한 구현을 규칙이 막으면 예외를 뚫게 되고, 예외가 늘면 규칙 자체가 무력해진다.
BE-024 에서 `BR-046` 의 비율 계산에 `BigDecimal` 이 필요해 `engine.domain` 실수 타입 금지 규칙에
클래스 단위 예외를 뚫었는데, 그 바람에 정작 위험한 `Double`·`Float` 금지까지 같은 클래스에서
함께 열렸다 (`docs/specs/2026-09-11-dashboard-goal-metrics.md` 리뷰). 규칙이 하나뿐이면
뚫을 예외도 없다.

> ArchUnit 주의: `that()` 에 걸리는 클래스가 0개면 기본적으로 **실패**한다.
> "그런 패키지가 아예 없어야 한다" 류 금지 규칙에는 `.allowEmptyShould(true)` 가 필요하다.

### 쓰는 패턴 · 쓰지 않는 패턴

| 쓴다 | 어디에 | 근거 |
|---|---|---|
| Value Object | `engine/domain/Money` | 원 단위 정수를 타입으로 강제. `divide` 를 열지 않는다 (FR-NORM-003) |
| Port & Adapter | 외부 연동 전부 | Mock 과 실제가 같은 정규화 결과 (FR-DATA-015) |
| Strategy | Optimization 탐색 | 나중에 Solver 교체 (FR-OPT-012) |
| Transactional Outbox | Financial → Kafka | DB 커밋과 발행 사이 유실 방지 |

| 쓰지 않는다 | 이유 |
|---|---|
| CQRS | 읽기/쓰기 부하가 다르지 않다 |
| Event Sourcing | Twin 버전 관리로 이력 추적이 충분하다 |
| Saga | Outbox + Consumer 멱등성으로 충분하다 |
| Repository 재추상화 | Spring Data JPA 위에 한 겹 더는 낭비다 |

### 서비스 간 공유 모듈을 만들지 않는다

```text
common-domain     ✗
common-entity     ✗
common-service    ✗
```

"Money 를 네 서비스에서 다 쓰니까 공통 모듈로 빼자"는 유혹이 온다.
그 순간 서비스끼리 컴파일 의존이 생기고 Bounded Context 가 사라진다.
**중복을 감수하는 편이 낫다.** `common/` 은 각 서비스 안에서만 쓴다.

---

## 1-4. AI Skeleton

기본:

```text
Python 3.12
FastAPI
Pydantic v2
httpx
pytest
```

권장:

```text
pyproject.toml
uv.lock
```

Health:

```text
GET /health
```

---

## 1-5. Spring Profile

각 Spring Service:

```text
application.yml
application-local.yml
application-docker.yml
application-test.yml
application-prod.yml
```

역할:

```text
application.yml        → 공통
application-local.yml  → IDE에서 직접 실행 (호스트는 localhost)
application-docker.yml → 컨테이너로 실행 (호스트는 서비스명)
application-test.yml   → Testcontainers
application-prod.yml   → EC2 운영
```

### local과 docker를 나누는 이유

같은 코드라도 **어디서 뜨느냐에 따라 의존 서비스의 주소가 다르다.**

| 실행 위치 | DB 주소 | Profile |
|---|---|---|
| IntelliJ | `localhost:5432` | `local` |
| 컨테이너 | `postgres:5432` | `docker` |

컨테이너끼리는 Compose 네트워크에서 서비스명으로 서로를 찾지만, IDE는 그 이름을 모른다.
노트북 입장에서는 `localhost`다.

```yaml
# application-local.yml — IDE 실행
spring:
  datasource:
    url: jdbc:postgresql://localhost:5432/apseogage?currentSchema=core
    username: edge_app
    password: ${EDGE_DB_PASSWORD}
  data:
    redis:
      host: localhost
  kafka:
    bootstrap-servers: localhost:9092
```

```yaml
# application-docker.yml — 컨테이너 실행
spring:
  datasource:
    url: ${EDGE_DB_URL}          # postgres:5432
    username: ${EDGE_DB_USERNAME}
    password: ${EDGE_DB_PASSWORD}
  data:
    redis:
      host: ${REDIS_HOST}        # redis
  kafka:
    bootstrap-servers: ${KAFKA_BOOTSTRAP_SERVERS}   # kafka:9092
```

**환경변수 파일을 두 벌 만들지 않는다.** `.env`는 Compose용 한 벌만 두고 프로파일로 가른다.
두 벌을 관리하면 반드시 한쪽만 고쳐서 갈라진다.

IDE 실행 시에는 Run Configuration에 이것만 넣는다.

```text
SPRING_PROFILES_ACTIVE=local
```

비밀번호 같은 값은 IntelliJ의 EnvFile 플러그인으로 `.env`를 읽거나
Run Configuration의 환경변수에 직접 넣는다.

Secret을 yml에 직접 입력하지 않는다.

---

## 1-6. `.env.example`

**판정 기준**: 신규 팀원이 `.env.example`을 복사해 값만 채우면 Local이 떠야 한다.
`3-2`에서 서비스별 DB 계정을 4개 두므로 그 자격증명이 모두 여기 있어야 한다.

```env
# ── PostgreSQL 컨테이너 부트스트랩 ──────────────────
POSTGRES_DB=apseogage
POSTGRES_USER=
POSTGRES_PASSWORD=

# ── 서비스별 DB 계정 (3-2 참조) ────────────────────
EDGE_DB_URL=jdbc:postgresql://postgres:5432/apseogage?currentSchema=core
EDGE_DB_USERNAME=edge_app
EDGE_DB_PASSWORD=

FINANCIAL_DB_URL=jdbc:postgresql://postgres:5432/apseogage?currentSchema=financial
FINANCIAL_DB_USERNAME=financial_app
FINANCIAL_DB_PASSWORD=

SIMULATION_DB_URL=jdbc:postgresql://postgres:5432/apseogage?currentSchema=simulation
SIMULATION_DB_USERNAME=simulation_app
SIMULATION_DB_PASSWORD=

NOTIFICATION_DB_URL=jdbc:postgresql://postgres:5432/apseogage?currentSchema=notification
NOTIFICATION_DB_USERNAME=notification_app
NOTIFICATION_DB_PASSWORD=

# ── Redis / Kafka ─────────────────────────────────
REDIS_HOST=redis
REDIS_PORT=6379
REDIS_PASSWORD=

KAFKA_BOOTSTRAP_SERVERS=kafka:9092

# ── 인증 ──────────────────────────────────────────
JWT_SECRET=
JWT_ACCESS_TTL_SECONDS=1800
JWT_REFRESH_TTL_SECONDS=1209600

KAKAO_CLIENT_ID=
KAKAO_CLIENT_SECRET=
KAKAO_REDIRECT_URI=

TOSS_CLIENT_ID=
TOSS_CLIENT_SECRET=
TOSS_REDIRECT_URI=

PORTONE_API_SECRET=
PORTONE_STORE_ID=
PORTONE_CHANNEL_KEY=

# CI Keyed Hash용 — Raw CI를 저장하지 않기 위해 필요 (NFR-032)
CI_HASH_SECRET=

# ── Object Storage ────────────────────────────────
AWS_REGION=ap-northeast-2
S3_BUCKET_NAME=
# 로컬은 MinIO. 운영(EC2)은 비우고 IAM Role을 쓴다
S3_ENDPOINT=http://minio:9000
S3_PATH_STYLE_ACCESS=true
AWS_ACCESS_KEY_ID=
AWS_SECRET_ACCESS_KEY=

# ── AI ────────────────────────────────────────────
LLM_API_KEY=
LLM_MODEL=
LLM_MAX_TOKENS=2048
LLM_TIMEOUT_SECONDS=30
LLM_DAILY_CALL_LIMIT=500

# ── 외부 Adapter 전환 (real | mock) ───────────────
ADAPTER_FINANCIAL=mock
ADAPTER_POS=mock
ADAPTER_IDENTITY=mock
ADAPTER_LLM=mock

# ── 실행 프로파일 / 포트 / 타임존 ──────────────────
SPRING_PROFILES_ACTIVE=local
TZ=Asia/Seoul
EDGE_PORT=8080
FINANCIAL_PORT=8081
SIMULATION_PORT=8082
NOTIFICATION_PORT=8083
AI_PORT=8000

# ── Frontend ──────────────────────────────────────
# 운영은 Nginx가 프론트와 API를 같은 오리진에서 서빙하므로 상대경로 /api/v1 만 쓴다.
# 아래 값은 로컬 Vite dev server의 proxy 대상일 뿐이며 번들에 박히지 않는다.
VITE_DEV_API_PROXY_TARGET=http://localhost:8080
```

`.env.example`에는 **키 이름과 비밀이 아닌 기본값만** 둔다. 실제 Secret은 넣지 않는다.

`.gitignore`:

```gitignore
.env
.env.*
!.env.example
```

---

## 1-6-1. 컨테이너 리소스 제한

컨테이너 11개 중 **JVM이 7개**(Gateway · Auth · Financial · Financial Batch ·
Simulation · Notification · Kafka)다.
제한을 걸지 않으면 각 JVM이 호스트 RAM의 25%씩을 자기 heap 상한으로 잡아 물리 메모리를 초과한다.

```yaml
services:
  financial-service:
    mem_limit: 640m
    environment:
      JAVA_TOOL_OPTIONS: "-XX:MaxRAMPercentage=70 -XX:+UseSerialGC -Xss512k"
```

- JVM 10 이상은 cgroup 제한을 읽는다. `mem_limit`만 걸면 heap이 그것의 25%로 줄어 오히려 OOM이 난다
  → **`MaxRAMPercentage`를 함께 올린다**
- Kafka는 기본 heap이 1GB다. MVP에는 과하다 → `KAFKA_HEAP_OPTS: "-Xmx512m -Xms512m"`
- 컨테이너 하나뿐인 환경에서는 `SerialGC`가 G1보다 메모리를 덜 쓴다
- 값은 추정치다. Phase 2에서 서비스 2개를 띄운 뒤 `docker stats`로 실측해 재조정한다

---

## 1-6-2. Frontend Skeleton

`SCR-01`~`SCR-16` 16개 화면이 Must다. 프론트가 세팅 단계에서 빠지면 Phase 5·6에서
배포 대상과 CI 스텝이 통째로 없는 상태가 된다.

### 확정 스택

```text
Node            24 LTS (.nvmrc + package.json engines)
패키지 매니저    npm (Jenkins에서 npm ci)
빌드            Vite
언어            TypeScript (strict: true)
라우팅          React Router
서버 상태        TanStack Query
클라이언트 상태  Zustand
폼              React Hook Form + Zod
차트            Recharts
드래그          dnd-kit
스타일          Tailwind CSS + Radix Primitives
날짜            date-fns
테스트          Vitest + Testing Library
빌드 산출        frontend/dist
```

각 선택의 근거:

| 라이브러리 | 왜 |
|---|---|
| TanStack Query | `FR-JOB-003` Job 폴링(`refetchInterval`), `E2E-09` 새로고침 복원 |
| React Router | `jobId`를 URL에 두면 `FR-JOB-004` 복원이 라우팅으로 해결된다 |
| Zustand | `FR-SCN-015` 초안 6개 · `FR-SCN-016` 임시저장 |
| Recharts | `FR-RES-002/003` 기준미래 vs 시나리오 3개 비교, `FR-TWIN-006/007` 일·월 축 |
| dnd-kit | `FR-SCN-019` 타임라인 카드 이동 |
| Radix | `NFR-023` 접근성이 내장된 headless — 색상 외 구분을 지키기 쉽다 |

### API 호출은 상대경로만 쓴다

운영에서 Nginx가 프론트 정적 파일과 Edge API를 **같은 오리진**에서 서빙한다.

```
https://api.<domain>/          → index.html
https://api.<domain>/api/v1/…  → Nginx가 gateway-api로 프록시
```

따라서:

- **CORS 설정이 전혀 필요 없다**
- API Base URL을 번들에 박지 않는다 → 환경별 이미지가 갈라지지 않는다
- 로컬만 Vite dev proxy로 연결한다

```ts
// vite.config.ts
server: {
  proxy: { '/api': { target: process.env.VITE_DEV_API_PROXY_TARGET, changeOrigin: true } }
}
```

### 인증

JWT는 **httpOnly Cookie**로 주고받는다 (`SameSite=Lax`, `Secure`).
`localStorage`에 토큰을 두지 않는다 — XSS 시 그대로 탈취된다.
같은 오리진이므로 CSRF는 `SameSite`로 방어된다.

### 반드시 만드는 공통 컴포넌트

| 컴포넌트 | 이유 |
|---|---|
| 상태 뱃지 | **색 + 아이콘 + 텍스트 3종 필수.** 색상만으로 구분 금지 (`NFR-023`, `FR-TWIN-011`) |
| 금액 표시 | 원 단위 정수 입력 → `Intl.NumberFormat('ko-KR')`. **나눗셈·부동소수점 연산 금지** (`FR-NORM-003`) |
| 계좌번호 마스킹 | `NFR-006` — 화면에 전체 노출 금지 |
| Cash Gap / 최소잔액 위반 구분 표기 | `FR-RES-014` — 둘을 같은 "부족"으로 표기하지 않는다 |

이 단계의 목표는 **빈 화면 하나가 뜨고, 프로덕션 빌드가 산출되는 것**이다.
화면 구현은 이후 Phase에서 진행한다.

관련 후속 단계:

- `1-8` API 계약 — OpenAPI → TypeScript 타입 생성
- `2-3` Dockerfile — 멀티스테이지 빌드
- `5-5` Nginx — 정적 서빙 + SPA 라우팅 + `/api` 프록시
- `6-3` CI — 타입체크 · 린트 · 테스트 · 빌드

---

## 1-8. API 계약 · Swagger

### 산출과 노출 범위

Edge API가 `springdoc-openapi`로 스키마를 산출한다.

```text
/v3/api-docs      OpenAPI JSON
/swagger-ui.html  Swagger UI
```

**운영에서는 둘 다 닫는다.** API 구조가 그대로 노출되기 때문이다.

```yaml
# application-prod.yml
springdoc:
  api-docs:
    enabled: false
  swagger-ui:
    enabled: false
```

Nginx에서도 이중으로 막는다 (`5-5` 참조). 설정 하나가 실수로 켜져도 외부에 닿지 않게 한다.

### 프론트 타입 생성

```text
Edge API (springdoc)
   ↓ /v3/api-docs
openapi.json
   ↓ npx openapi-typescript
frontend/src/api/schema.d.ts
```

이렇게 두면 **백엔드가 응답 필드를 바꿨을 때 프론트가 빌드 단계에서 깨진다.**
없으면 시연 중에 발견한다.

CI는 스키마를 다시 생성해 커밋된 것과 비교한다.

```bash
npx openapi-typescript openapi.json -o frontend/src/api/schema.d.ts
git diff --exit-code frontend/src/api/schema.d.ts
```

차이가 나면 파이프라인을 실패시킨다. 계약이 조용히 어긋나는 것을 막는 장치다.

---

## 1-9. 공통 API 규약

서비스마다 제각각이 되면 프론트가 감당하지 못한다. 아래는 Phase 1에서 고정한다.

### URL 버저닝

```text
/api/v1/...
```

클라이언트가 배포된 뒤에는 바꿀 수 없다. 처음부터 붙인다.

### 에러 응답

```json
{
  "code": "SCENARIO_NOT_FOUND",
  "message": "요청한 시나리오를 찾을 수 없습니다.",
  "requestId": "b1f2...",
  "fieldErrors": [
    { "field": "amount", "reason": "0보다 커야 합니다." }
  ]
}
```

- `message`는 **사용자에게 보여줄 문장**이다. 스택 트레이스·SQL·내부 경로를 넣지 않는다
- `requestId`를 항상 포함한다 (`NFR-024` — 로그 추적)
- OpenAPI에 공통 스키마로 등록해 프론트가 타입으로 받게 한다

### Pagination

```text
GET /api/v1/transactions?page=0&size=50
```

응답에 `totalElements`, `hasNext`를 포함한다. Spring `Pageable`을 그대로 쓴다.
MVP 데이터 규모(3~6개월 거래)에 cursor 방식은 과하다.

### 금액 표현

JSON `number`, **원 단위 정수**. 소수점을 쓰지 않는다.
JavaScript `number`는 2^53까지 정확하므로 원 단위 금액에는 문제가 없다.
프론트는 표시 포맷만 담당하고 **금액 연산을 하지 않는다** (`FR-NORM-003`, `NFR-001`).

### 시각 표현

ISO-8601 + offset. 서버·DB·컨테이너 모두 `Asia/Seoul`로 통일한다 (`3-1` 참조).

```text
2026-08-27T19:15:30+09:00
```

---

## 1-7. Health

Spring:

```text
/actuator/health
```

FastAPI:

```text
/health
```

이 단계의 목표는 **모든 서버가 빈 상태로 정상 부팅되는 것**이다.

---

## Phase 1 PLAN Prompt

```text
PLAN 모드로 Phase 1을 설계해.

앞서가게 Monorepo에
4개 Spring Boot Application과
1개 FastAPI Application Skeleton을 만든다.

기준:
- Java Temurin 21
- Spring Boot 4.0.8
- Gradle Wrapper 8.14.4 Groovy
- Python 3.12

비즈니스 기능은 구현하지 않는다.
공통 Domain Module도 만들지 않는다.

생성 파일, Module Dependency,
환경변수, Health Check,
실행/테스트 계획을 제시해.
```

## Phase 1 DEVELOP Prompt

```text
DEVELOP 모드로 승인된 Phase 1 Plan을 구현해.

파일 생성만 하고 끝내지 말고
실제 Build/Test를 수행해.

실패하면 다음 단계로 넘어가지 말고 수정해.
```

## Phase 1 검증

Windows:

```powershell
.\gradlew.bat clean test
```

AI:

```powershell
uv sync
uv run pytest
```

### 완료 기준

- 4개 Spring App Build 성공
- FastAPI 실행 가능
- Health 존재
- Secret 없음
- Claude REVIEW PASS

---

# Phase 2. Local Docker Infrastructure

## 목적

팀원이 공통 인프라를 명령 한 번으로 실행한다.

```powershell
docker compose -f docker-compose.local.yml up -d
```

## 2-1. 대상 Container

```text
Nginx            (프론트 정적 서빙 + /api 프록시)
PostgreSQL 17.11
Redis 7.4.11
Kafka 4.1.2 KRaft
MinIO            (로컬 전용 — 운영은 실제 S3)
Edge
Financial
Scenario
Notification
AI
```

**MinIO는 로컬 개발 전용이다.** 실제 S3 자격증명 없이 Import 기능을 개발·테스트하기 위해 둔다.
`S3_ENDPOINT`만 바꾸면 같은 코드가 운영에서 실제 S3를 바라본다 (`4-2` 참조).
운영 Compose(`docker-compose.prod.yml`)에는 MinIO를 포함하지 않는다.

---

## 2-2. Network

```text
public-network
  ├ Nginx        ← 인터넷에 노출되는 유일한 컨테이너
  └ Edge         ← Nginx로부터만 수신

private-network
  ├ Edge         ← 두 네트워크에 모두 속한다
  ├ Financial
  ├ Scenario
  ├ Notification
  ├ AI
  ├ PostgreSQL
  ├ Redis
  ├ Kafka
  └ MinIO        (로컬 전용)
```

Edge가 두 네트워크에 모두 속하는 이유는 Nginx에서 요청을 받고 내부 서비스를 호출해야 하기 때문이다.
운영에서 인터넷에 열리는 것은 **Nginx의 80/443뿐**이다 (`NFR-009`, `NFR-010`).

**Local 설정과 Production 설정을 분리**한다. 로컬에서는 IDE 실행을 위해 Host Port를 열지만,
`docker-compose.prod.yml`에는 그 매핑이 존재하지 않는다. 상세는 `2-6`.

---

## 2-3. Dockerfile

각 Application에 독립 Dockerfile을 둔다.

운영에서 Host의 Java/Python 버전에 의존하지 않게 한다.

프론트는 **멀티스테이지**로 빌드하고 결과만 Nginx에 담는다. Node를 운영 이미지에 남기지 않는다.

```dockerfile
# frontend/Dockerfile
FROM node:24-alpine AS build
WORKDIR /app
COPY package*.json ./
RUN npm ci
COPY . .
RUN npm run build

FROM nginx:1.27-alpine
COPY --from=build /app/dist /usr/share/nginx/html
COPY infra/nginx/nginx.conf /etc/nginx/conf.d/default.conf
```

베이스 이미지 태그를 고정한다. `latest` 금지 원칙은 프론트에도 동일하게 적용된다.

---

## 2-4. Healthcheck

PostgreSQL:

```text
pg_isready
```

Redis:

```text
redis-cli ping
```

Spring:

```text
/actuator/health
```

AI:

```text
/health
```

Kafka는 실제 Produce/Consume Smoke Test까지 수행한다.

### start_period — 재시작 루프 방지

JVM 서비스는 기동이 느리다. `start_period` 없이 healthcheck를 걸면
아직 뜨는 중인 컨테이너가 unhealthy로 판정돼 **무한 재시작 루프**에 빠진다.

```yaml
healthcheck:
  test: ["CMD", "curl", "-f", "http://localhost:8080/actuator/health"]
  interval: 15s
  timeout: 5s
  retries: 5
  start_period: 60s      # JVM 서비스는 반드시 지정
```

---

## 2-5. 로그 로테이션

Docker `json-file` 드라이버는 **기본이 무한 증가**다. 그대로 두면 EBS가 꽉 차서
디스크 부족으로 전체 서비스가 멈춘다. 보통 운영 2~3주 뒤에 터진다.

```yaml
logging:
  driver: json-file
  options:
    max-size: "10m"
    max-file: "3"
```

모든 서비스에 적용한다. Compose의 YAML 앵커로 공통화하면 빠뜨리지 않는다.

---

## 2-6. 로컬 개발 실행 방식

**인프라는 Docker에, 개발 중인 서비스는 IDE에 둔다.**

```text
┌─ 개발자 PC ─────────────────────────────────┐
│                                              │
│  IntelliJ                                    │
│   └ Financial Service   ← 지금 고치는 서비스 │
│         │                                    │
│         │ localhost:5432 / 6379 / 9092       │
│         ↓                                    │
│  ┌─ Docker (켜두고 잊는다) ─────────┐       │
│  │  PostgreSQL  Redis               │       │
│  │  Kafka       MinIO               │       │
│  └──────────────────────────────────┘       │
└──────────────────────────────────────────────┘
```

앱을 컨테이너에 넣으면 코드를 한 줄 고칠 때마다 이미지를 다시 빌드해야 해서 개발이 되지 않는다.
메모리도 문제다 — 전부 띄우면 컨테이너만 3.6GB에 IDE·브라우저까지 7GB를 넘어 8GB PC에서는 아예 뜨지 않는다.

### Compose Profile

인프라에는 profile을 달지 않는다. 태그가 없는 서비스는 기본으로 켜진다.

```yaml
services:
  postgres:                    # 태그 없음 → 항상 켜짐
  redis:                       # 태그 없음 → 항상 켜짐
  kafka:                       # 태그 없음 → 항상 켜짐
  minio:                       # 태그 없음 → 항상 켜짐

  gateway-api:
    profiles: ["all"]          # --profile all 일 때만
  financial-service:
    profiles: ["all"]
  nginx:
    profiles: ["nginx"]        # --profile nginx 일 때만
```

```bash
docker compose up -d                        # 평소: 인프라만 (~1.4GB)
docker compose --profile all up -d          # 통합 확인
docker compose --profile nginx up -d        # Nginx 경로 검증
docker compose --profile all up -d financial-service   # 특정 서비스만 추가
```

IDE에서는 Run Configuration에 `SPRING_PROFILES_ACTIVE=local`을 넣고 실행한다 (`1-5` 참조).

### 로컬 Host Port

서비스를 섞어 쓰려면(IDE의 Edge가 컨테이너의 Financial을 호출하는 경우 등) 앱 포트도 열어야 한다.

| 컨테이너 | 로컬 Host Port |
|---|---|
| PostgreSQL | 5432 |
| Redis | 6379 |
| Kafka | 9092 |
| MinIO | 9000 (API) / 9001 (Console) |
| Edge | 8080 |
| Financial | 8081 |
| Scenario | 8082 |
| Notification | 8083 |
| AI | 8000 |
| Nginx (profile) | 80 |
| Vite dev server | 5173 |

**이 매핑은 `docker-compose.local.yml`에만 존재한다.**
`docker-compose.prod.yml`에는 Nginx의 80/443만 있다 (`NFR-009`, `NFR-010`).

### 프론트엔드

프론트는 Vite dev server로 개발한다. Nginx로 정적 서빙하면 매번 빌드해야 해서 HMR이 죽는다.

```bash
cd frontend && npm run dev      # 5173, /api → localhost:8080 프록시
```

다만 Nginx 설정(`try_files` · `/api` 프록시 · `/internal` 차단 · `/swagger-ui` 차단)은
**Phase 2에서 한 번은 검증한다.** 배포 직전에 처음 켜보면 늦다.
특히 `try_files`가 빠지면 새로고침이 404가 되어 `FR-JOB-004`·`E2E-09`가 깨진다.

```bash
docker compose --profile all --profile nginx up -d
# http://localhost 접속 → 라우트 이동 후 새로고침 → 404가 아니어야 한다
```

---

## Phase 2 PLAN Prompt

```text
PLAN 모드로 Phase 2 Local Docker Infrastructure를 설계해.

PostgreSQL 17.11,
Redis 7.4.11,
Kafka 4.1.2 KRaft,
4개 Spring Service,
1개 FastAPI Service를
docker-compose.local.yml로 실행 가능하게 해.

latest 금지.
Network, Volume, Healthcheck,
환경변수, Port 충돌,
서비스 시작 순서를 검토해.
```

## Phase 2 DEVELOP Prompt

```text
DEVELOP 모드로 Phase 2를 구현해.

반드시 실제로 다음을 실행해.

docker compose config
docker compose up -d
docker compose ps
PostgreSQL 연결 확인
Redis PING
Kafka Produce/Consume
각 Service Health

검증이 모두 성공하기 전 다음 단계로 넘어가지 마.
```

### 완료 기준

팀원 환경에서 동일한 Compose로 전체 기반 실행 가능.

---

# Phase 3. PostgreSQL / Flyway / Kafka / Outbox

## 목적

서비스 데이터 Ownership과 Event 안정성을 초기에 고정한다.

---

## 3-1. Logical Schema

```text
apseogage
├ core
├ financial
├ simulation
└ notification
```

Ownership:

```text
core         → Edge
financial    → Financial
simulation   → Scenario
notification → Notification
```

### 인코딩 · Collation — initdb 시점에 고정된다

```text
POSTGRES_INITDB_ARGS="--encoding=UTF8 --locale=C.UTF-8"
```

**나중에 바꾸려면 DB를 재생성하는 수밖에 없다.** 처음에 정확히 잡는다.

- **인코딩 `UTF8`** — 한글 저장. 협의 완료
- **Collation `C.UTF-8`** — 바이트 순 정렬
  - 한글 완성형(`가` U+AC00 ~ `힣` U+D7A3)은 **유니코드 코드포인트 자체가 가나다 순**이라
    `C.UTF-8`로도 한글은 올바르게 정렬된다
  - 어떤 이미지에서도 항상 사용 가능하다 (ICU/glibc 로케일은 이미지에 없으면 initdb가 실패한다)
  - **결정론적**이다. glibc 버전이 바뀌면 인덱스가 깨지는 문제를 피한다 (`NFR-001` 재현성과 같은 결)
  - 이 프로젝트의 핵심 계산은 날짜·금액 정렬이라 collation의 영향을 받지 않는다

거래처명 정렬이 어색하다고 판단되면 **DB 전체가 아니라 해당 쿼리에만** 적용한다.

```sql
ORDER BY merchant_name COLLATE "ko-KR-x-icu"
```

### 타임존 — 4곳을 일치시킨다

`FR-SIM-004`가 일 단위 잔액을 계산한다. 기준이 어긋나면 **Cash Gap 발생일이 하루 밀린다.**

| 위치 | 설정 |
|---|---|
| 컬럼 타입 | `TIMESTAMPTZ` (`TIMESTAMP` 아님) |
| PostgreSQL | `timezone=Asia/Seoul` |
| JVM | `-Duser.timezone=Asia/Seoul` |
| 컨테이너 | `TZ=Asia/Seoul` |

일 단위 경계는 **KST 자정**이다. API는 offset을 포함해 내려준다 (`1-9` 참조).

### Spring Batch 메타데이터 테이블 — ERD 확정 후 결정

Financial이 Spring Batch를 쓰므로 `BATCH_JOB_INSTANCE` 등 메타 테이블이 필요하다.
아직 정하지 않았다.

```text
후보 A  financial 스키마에 함께 둔다        — 소유권이 단순, 테이블이 섞인다
후보 B  batch 전용 스키마를 만든다          — 분리는 깔끔, 스키마가 하나 늘어난다
생성 방식  Flyway Migration  vs  spring.batch.jdbc.initialize-schema
```

**ERD가 나온 뒤에 결정한다.** 그 전까지 Batch Job을 구현하지 않는다.

---

## 3-2. DB Account

권장:

```text
edge_app
financial_app
simulation_app
notification_app
```

가능하면 각 Account가 자기 Schema만 R/W하도록 권한을 설정한다.

Scenario가 편의를 위해 Financial Schema를 직접 조회하는 형태는 금지한다.

---

## 3-3. Flyway

각 서비스가 자기 Schema Migration을 관리한다.

예:

```text
V1__init_schema.sql
V2__create_table.sql
V3__create_index.sql
```

**4개 서비스가 같은 DB를 쓰므로 히스토리 테이블과 스키마를 반드시 분리한다.**
분리하지 않으면 서비스 A의 `V1`과 서비스 B의 `V1`이 같은 `flyway_schema_history`를 보고 충돌한다.

```yaml
spring:
  flyway:
    schemas: financial
    default-schema: financial
    table: flyway_schema_history_financial
    locations: classpath:db/migration/financial
```

규칙:

- **이미 적용된 Migration 파일을 수정하지 않는다.** checksum 불일치로 기동이 실패한다.
  잘못된 것은 새 Migration으로 정정한다
- 금액 컬럼은 `BIGINT` 또는 `NUMERIC(19,0)`. `FLOAT`/`DOUBLE` 금지 (FR-NORM-003 — 원 단위 정수)
- 파괴적 변경(DROP COLUMN, 타입 축소, NOT NULL 추가)은 영향 범위·백필·롤백을 먼저 적는다
- DB Console에서 임의 ALTER 후 끝내는 방식 금지

---

## 3-4. Kafka Topic

```text
SIMULATION_JOB_REQUESTED
FINANCIAL_TWIN_UPDATED
ANOMALY_DETECTED
SCENARIO_RISK_CHANGED
```

책임:

```text
SIMULATION_JOB_REQUESTED
Edge → Scenario

FINANCIAL_TWIN_UPDATED
Financial → Scenario

ANOMALY_DETECTED
Financial → Notification

SCENARIO_RISK_CHANGED
Scenario → Notification
```

Kafka Key:

```text
businessId
```

### 토픽 생성 · 파티션

```text
auto.create.topics.enable = false     # 오타 토픽이 조용히 생기는 것을 막는다
파티션                     3
복제계수                   1           # 단일 브로커
```

Key가 `businessId`이므로 파티션이 3개여도 **사업장 단위 순서는 보장된다.**
파티션 1개로도 동작하지만, 3개면 Consumer Lag과 병렬 처리를 시연할 수 있다.

### Consumer Group · DLT 명명

```text
Consumer Group   {service}-{purpose}-{live|replay}
                 예) simulation-twin-live · simulation-twin-replay
                     notification-anomaly-live

DLT              {topic}.DLT
                 예) FINANCIAL_TWIN_UPDATED.DLT
```

Live와 Replay를 분리해야 운영 Consumer의 Offset을 되돌리지 않고 과거 이벤트를 재처리할 수 있다.

`기획서 §54`에 있는 **`TRANSACTION_CLASSIFICATION_CORRECTED`는 만들지 않는다.**
소비자가 없고, 분류 수정은 Twin 새 버전 → `FINANCIAL_TWIN_UPDATED`로 이미 전파된다.
별도 Topic을 두면 같은 변화가 두 경로로 전파되어 `BR-019`가 깨진다.
→ `FINANCIAL_TWIN_UPDATED` payload의 `changeReason` 필드로 표현한다.

---

## 3-4-1. Simulation Job 접수 경로

2026-09-07 REVIEW 수정 기준이다. [Event Contract 5절](event-contract.md#5-simulation-job-접수-경로-확정-계약)과 API 담당자 합의 후 Backend에 적용한다. 현재 코드의 Redis 선점 후 즉시 202 경로는 아래 영속 접수 계약을 아직 충족하지 않는다.

~~~text
Client → Edge    : POST /simulations + Idempotency-Key
Edge             : 인증·사업장·대상 권한·요청 검증
Edge → Scenario  : Internal REST 접수 요청
Scenario         : business/operation/key + requestHash 확인
                   기존 접수 → 기존 jobId 반환
                   새 접수   → Job + Outbox 같은 트랜잭션 저장
Edge → Client    : 새 접수 202, 기존 접수 200 + canonical jobId
Scenario Outbox  : Kafka에 실행 요청 발행
Scenario Worker  : 접수된 Job 실행, 상태·결과 저장
Client           : 권한 확인된 Job Status REST 조회
~~~

Edge는 simulation 스키마를 직접 읽거나 쓰지 않는다. Redis는 영속 접수 결과의 캐시로 사용한다. Redis 유실에도 같은 범위·키는 같은 Job을 반환하며, 같은 키에 다른 요청 해시이면 409다. Worker가 아직 시작하지 않은 접수 Job은 QUEUED다. 영속 접수가 없는 임의 ID나 타 사업장 ID에는 404를 반환한다.

Kafka는 저장이 끝난 Job의 실행을 비동기로 분리한다. Outbox 발행 실패·중복 소비·재시도·Replay는 Event Contract에 따라 복구한다.

---

## 3-5. Event Envelope

```json
{
  "eventId": "uuid",
  "eventType": "FINANCIAL_TWIN_UPDATED",
  "businessId": 17,
  "schemaVersion": 1,
  "occurredAt": "2026-08-27T10:15:30Z",
  "payload": {
    "twinVersion": 18,
    "changeReason": "NEW_TRANSACTION"
  }
}
```

**`schemaVersion`과 도메인 버전을 하나의 `version` 필드로 합치지 않는다.**

- `schemaVersion` — Envelope 구조의 버전. Consumer의 version guard 기준
- `twinVersion` 등 도메인 버전 — `payload` 안에 둔다

둘을 합치면 "이 이벤트를 내가 해석할 수 있는가"(스키마 호환성)와
"어떤 Twin 버전에 대한 이야기인가"(도메인)를 구분할 수 없어 version guard가 불가능해진다.

---

## 3-6. Transactional Outbox

기본:

```text
BEGIN
 Financial 업무 데이터 변경
 Twin Snapshot/Version 처리
 OutboxEvent INSERT
COMMIT

       ↓

Outbox Publisher
       ↓
Kafka Publish
       ↓
Published 상태 처리
```

초기에는 Scheduler Polling으로 충분하다.

---

## 3-7. Consumer Idempotency

**`event_id` 단독 UNIQUE는 쓰지 않는다.** 기획서 §49가 명시한 이유 때문이다 —
그렇게 하면 V1에서 처리한 Event를 **알고리즘 V2로 Replay할 수 없다.**

```sql
processed_event (
  event_id,
  processor,          -- 예: 'anomaly', 'scenario-reeval'
  processor_version,  -- 예: 'v1', 'v2'
  processing_mode,    -- LIVE | REPLAY
  processed_at
)

UNIQUE (event_id, processor, processor_version)
```

- `EVT-777 / anomaly / v1` 과 `EVT-777 / anomaly / v2` → **서로 다른 유효 처리** (V2 Replay 허용)
- `EVT-777 / anomaly / v2` 두 번 → 두 번째 Skip

at-least-once를 전제로 설계한다. "정확히 한 번 온다"고 가정하지 않는다.

함께 고려:

```text
Retry (상한 + backoff, 무한 재시도 금지)
DLT (실패 원인 · 시도 횟수 · 원본 offset 기록)
Replay (Live / Replay Consumer Group 분리, 운영 Offset을 되돌리지 않음)
Version Guard (schemaVersion 기준)
Ordering (businessId Key로 사업장 단위 보장)
```

`processing_mode`가 `REPLAY`일 때는 **알림을 억제한다.** 과거 이벤트를 재처리하면서
사용자에게 알림이 폭주하면 안 된다.

---

## Phase 3 PLAN Prompt

```text
PLAN 모드로 Phase 3을 설계해.

PostgreSQL Schema Ownership,
서비스별 DB Account,
Flyway,
Kafka Topic Contract,
Transactional Outbox,
Consumer Idempotency,
Retry/DLT/Replay,
Version Guard를 포함해.

다른 서비스 Schema 직접 조회는 금지한다.
```

### 핵심 테스트

- 빈 DB Migration
- DB Permission
- Kafka Producer/Consumer
- Outbox Publish
- Duplicate Event
- Consumer Restart
- Retry/DLT

---

# Phase 4. External Adapter / S3 / Authentication

## 목적

외부 서비스가 아직 준비되지 않아도 내부 개발이 멈추지 않게 한다.

---

## 4-1. Adapter Boundary

예:

```text
FinancialProvider
├ SsaFyFinancialAdapter
└ MockFinancialAdapter

PosProvider
├ ExternalPosAdapter
└ CsvPosAdapter

IdentityProvider
├ PortOneIdentityAdapter
└ MockIdentityAdapter

LlmProvider
├ ExternalLlmAdapter
└ MockLlmAdapter
```

외부 DTO를 Domain 내부 전체로 퍼뜨리지 않는다.

### 전환 스위치

`FR-DATA-015`는 Mock과 실제 Adapter가 **같은 정규화 결과**를 내야 한다고 규정한다.
전환은 환경변수 하나로 한다. 코드 수정이나 재빌드 없이 바뀌어야 한다.

```env
ADAPTER_FINANCIAL=mock   # real | mock
ADAPTER_POS=mock
ADAPTER_IDENTITY=mock
ADAPTER_LLM=mock
```

```java
@ConditionalOnProperty(name = "adapter.financial", havingValue = "mock")
```

실제 Credential이 없어도 **전 기능을 개발·시연할 수 있어야 한다.**
같은 골든 입력에 대해 Mock과 실제 Adapter의 정규화 결과가 일치하는지 테스트로 확인한다.

### 개발용 시드 데이터

`infra/seed/`에 로컬 전용 시드를 둔다. 화면을 띄우려면 데이터가 필요하다.

**골든 데이터셋(`FR-BT-001`, 계산 검증용)과 별도로 관리한다.** 시드는 편의용이라
바뀌어도 되지만, 골든 데이터셋이 바뀌면 검증 기준이 무너진다.

---

## 4-2. S3 Import

Raw 원본:

```text
POS CSV
카드 정산 Excel
배달 정산 Excel
```

S3 Private Bucket에 저장.

DB에는 Metadata:

```text
ImportFile
- id
- businessId
- sourceType
- originalFileName
- s3Key
- fileHash
- status
- uploadedAt
```

실제 업무 데이터는 파싱/정규화 후 PostgreSQL.

---

## 4-3. 로그인 3종 · Account Linking

`FR-AUTH-001`은 로그인 수단 **3종**을 Must로 규정한다. `MVP 성공 기준 #1`도 동일하다.

```text
자체 이메일·비밀번호 ─┐
Kakao OAuth ─────────┼→ AuthIdentity(provider, providerUserId) → User
Toss OAuth ──────────┘

PortOne Identity Verification
             ↓
            CI
             ↓
      HMAC / Keyed Hash
             ↓
   IdentityVerification(ciHash)
             ↓
            User
```

**엔티티명은 `AuthIdentity`다.** `SocialAccount`로는 `provider = LOCAL`을 담을 수 없다 (요구사항 §9).

```text
provider : LOCAL | TOSS | KAKAO
UNIQUE(provider, providerUserId)
```

원칙:

- `User` = Canonical Account. 연결 후 어떤 방식으로 로그인해도 같은 내부 사용자 ID를 반환한다
- 세 방식 모두 **동일 형식의 서비스 Token**을 발급한다
- 비밀번호는 단방향 Hash(bcrypt/argon2). 원문 저장 금지 (`FR-AUTH-002`)
- **Raw CI를 저장하지 않는다.** Keyed Hash 비교값만 (`NFR-032`). 화면·로그·API 응답 노출 금지
- PortOne은 로그인 제공자가 아니라 **계정 연결용 본인인증 수단**이다 (`BR-024`). 매 로그인 강제 금지
- PortOne 결과는 **서버에서 재조회**해 `VERIFIED`를 확인한다. Client 응답만 신뢰하지 않는다 (`FR-AUTH-007`)
- 계정 연결은 **CI 일치 + 사용자 명시 동의를 모두** 충족할 때만 (`FR-AUTH-009`).
  이메일·이름·전화번호 일치만으로 자동 병합하지 않는다 (`BR-026`)
- 마지막 로그인 수단 해제는 차단한다 (`FR-AUTH-011`)

### 착수 순서

| 단계 | 범위 | 이유 |
|---|---|---|
| P0 전반 | 자체 이메일·비밀번호 + JWT + `businessId` Ownership | 외부 의존 0. 이것만으로 `E2E-01`~`E2E-10` 시연 가능 |
| P0 후반 | Kakao OAuth | 승인이 가장 빠름 |
| P1 | Toss OAuth | 같은 패턴 반복 |
| P1 | PortOne CI 계정 연결 (`E2E-11`) | 로그인 수단이 2개 이상 동작한 뒤에야 의미가 있다 |

OAuth 승인과 PortOne 계약은 외부 리드타임이 있다. 크리티컬 패스에 두면 6주 일정이 외부 일정에 묶인다.

---

## 4-4. Redis

허용:

```text
Edge         → Ownership/Auth Cache
Financial    → External Access Token Cache
Notification → Dedup/Cooldown
```

Redis 장애로 영속 업무 데이터가 없어지면 안 된다.

---

## Phase 4 완료 기준

실제 외부 API Credential이 없어도 Mock으로 전체 개발 가능.

---

# Phase 5. AWS EC2 / Nginx / HTTPS / Prod Compose

## 목적

실제 운영 배포 경계를 만든다.

---

## 5-1. EC2

### 사양 — 최소 8GB RAM

컨테이너 11개가 한 대에서 돈다 (확장 시 12개).

```text
Nginx / Gateway / Auth / Financial / Financial Batch / Simulation / Notification / AI
/ PostgreSQL / Redis / Kafka
( + Simulation Server B — `--profile scale` 로만 )
```

이 중 **JVM이 5개**다 — Edge · Financial · Scenario · Notification, 그리고 **Kafka**(Kafka도 JVM이다).
Spring Boot 하나가 JPA + Kafka client까지 물면 RSS가 400~600MB 아래로 잘 내려가지 않는다.

```text
Nginx        20MB
Redis        50MB
PostgreSQL  300MB
AI          250MB
Kafka       512MB~1GB   (JVM)
Spring × 4  400~600MB   (JVM, 각각)
────────────────────────
합계        약 3.5~4.4GB
```

**t3.medium(4GB)에서는 기동에 실패하거나 `exit 137`(OOM Killer)로 죽는다.**
swap이 걸리면 죽지는 않아도 응답이 수십 초로 늘어 `NFR-012`(P95 2초)가 깨진다.

- EC2는 **최소 8GB**(t3.large 이상)
- Kafka는 **KRaft 모드**로 운영해 Zookeeper 컨테이너를 제거한다
- `1-6-1`의 `mem_limit` + `MaxRAMPercentage`를 반드시 적용한다
- Phase 2에서 `docker stats`로 실측한 값으로 제한을 재조정한다

### Host 구성

Host에는 가능하면:

```text
Docker Engine
Docker Compose
Git
기본 운영 도구
```

정도만 설치.

Host에 PostgreSQL/Kafka/Java Runtime을 따로 관리하지 않는다.

---

## 5-2. Security Group

Public:

```text
80
443
```

관리:

```text
22 → 허용 IP만
```

Public 차단:

```text
5432 PostgreSQL
6379 Redis
9092 Kafka
내부 Service Ports
```

---

## 5-3. IAM

가능하면:

```text
EC2 IAM Role
   ↓
S3
```

형태.

AWS Access Key를 `.env.prod`에 장기 저장하는 방식은 피한다.

---

## 5-4. Production Compose

구조:

```text
Internet
  ↓
Nginx
  ↓
Edge
════════════════
Private Docker Network
 Financial
 Scenario
 AI
 Notification
 Kafka
 PostgreSQL
 Redis
```

---

## 5-5. Nginx

역할:

- HTTPS 종료
- Edge Reverse Proxy
- **Frontend 정적 파일 서빙 + SPA 라우팅**
- Upload Limit (`client_max_body_size` — Import 10,000행 기준, `NFR-014`)
- Timeout
- HTTP → HTTPS

```nginx
# 내부 전용 엔드포인트는 외부에 열지 않는다
location /internal/ {
    deny all;
    return 404;
}

# API 문서는 운영에서 닫는다 (application-prod.yml과 이중 차단)
location ~ ^/(swagger-ui|v3/api-docs) {
    deny all;
    return 404;
}

# 프론트와 같은 오리진 → CORS 설정이 필요 없다
location /api/ {
    proxy_pass http://gateway-api:8080;
    proxy_set_header Host              $host;
    proxy_set_header X-Real-IP         $remote_addr;
    proxy_set_header X-Forwarded-For   $proxy_add_x_forwarded_for;
    proxy_set_header X-Forwarded-Proto $scheme;
    proxy_read_timeout 60s;
}

# 해시가 붙은 정적 자산만 장기 캐시
location /assets/ {
    root /usr/share/nginx/html;
    expires 1y;
    add_header Cache-Control "public, immutable";
}

# SPA — 새로고침·딥링크가 404가 되지 않게
location / {
    root /usr/share/nginx/html;
    try_files $uri $uri/ /index.html;
}
```

`index.html`은 캐시하지 않는다. 캐시되면 배포 후에도 옛 번들을 계속 참조한다.

Nginx에서 내부 Service를 외부에 노출하지 않는다.
Edge가 `/internal/**`을 가진 경우 위 `deny` 없이는 그대로 통과되므로 반드시 명시한다.

설정 변경 후 `nginx -t`로 문법을 검증한다.

---

## 5-6. HTTPS

최종 API:

```text
https://api.<domain>
```

OAuth Redirect URI도 이 운영 Domain 기준으로 등록.

### 인증서 자동 갱신 — 빠뜨리면 90일 뒤 서비스가 멈춘다

Let's Encrypt 인증서는 **90일 만료**다. 발급만 하고 갱신을 걸지 않으면
프로젝트가 끝난 뒤 조용히 접속이 끊긴다.

```bash
# webroot 방식 — Nginx를 내리지 않고 갱신
certbot certonly --webroot -w /var/www/certbot -d api.<domain>

# cron: 주 2회 시도 (Let's Encrypt 권장), 갱신됐을 때만 reload
0 3 * * 1,4 certbot renew --quiet --deploy-hook "nginx -s reload"
```

Nginx에 ACME 챌린지 경로를 열어둔다.

```nginx
location /.well-known/acme-challenge/ { root /var/www/certbot; }
```

발급 직후 **만료일과 갱신 cron이 실제로 걸렸는지 확인**한다.
`certbot renew --dry-run`으로 리허설까지 마친다.

---

## Phase 5 핵심 검증

- EC2 Reboot 후 복구
- 5432/6379/9092 외부 접근 실패
- HTTPS 성공
- Edge Health 성공
- 내부 Service 직접 접근 실패

---

# Phase 6. Jenkins / Registry / CI

## 목적

개발자가 Push/MR할 때 자동으로 코드 품질을 검증한다.

---

## 6-1. Registry

GitLab Container Registry.

Tag:

```text
gateway-api:<commitSha>
financial-service:<commitSha>
simulation-service:<commitSha>
notification-service:<commitSha>
ai-service:<commitSha>
```

Rollback 가능성을 위해 SHA를 유지한다.

---

## 6-2. Jenkins

Credential로 관리:

```text
GitLab Token
Registry Credential
운영 Secret
배포 Credential
```

Jenkinsfile에 평문 Secret 금지.

---

## 6-3. CI Flow

```text
Checkout
 ↓
Compile
 ↓
Unit Test
 ↓
Integration Test
 ↓
계산 정확성 게이트   ← 이 프로젝트의 핵심
 ↓
AI Test
 ↓
Frontend Build
 ↓
Docker Build
 ↓
Compose Config Validation
 ↓
Registry Push
```

실패 시 즉시 중단.

### 계산 정확성 게이트

`NFR-001` · `NFR-002` · `NFR-003` · `NFR-005`가 모두 Must이고, 아키텍처 v41의 Scenario ④도
*"Golden Dataset · BacktestRun · 동일 입력 결과 재현성 검증"*을 명시한다.
이 게이트가 없으면 **계산이 조용히 틀어져도 배포된다.**

| 검증 | 기준 | 근거 |
|---|---|---|
| 결정론 | 동일 엔진 버전 + 동일 입력 2회 → **원 단위까지 동일** | `NFR-001`, `FR-SIM-002` |
| 골든 데이터셋 | 수작업 정답과 원 단위 일치 | `NFR-002`, `FR-BT-003` |
| 멱등성 | 동일 요청·파일·이벤트 2회 → 건수·합계 불변 | `NFR-003` |
| AI 교차검증 | AI 설명의 금액·날짜 == Engine 결과 | `NFR-005` |

골든 데이터셋은 **저장소에서 버전 관리한다**(`FR-BT-001`). `src/test/resources/**` 또는
`fixtures/**`에 두고, `.gitignore`의 업로드 파일 규칙에 걸리지 않는지 확인한다.

골든 결과가 틀리면 **테스트가 아니라 구현을 의심한다.**

### Frontend Build — 4스텝으로 나눈다

```bash
cd frontend
npm ci
npx tsc --noEmit     # ① 타입 검사
npx eslint .         # ② 린트
npx vitest run       # ③ 테스트
npm run build        # ④ 빌드
```

**① 타입 검사를 별도 스텝으로 두는 것이 핵심이다.**
`vite build`는 내부적으로 esbuild를 쓰기 때문에 **타입 에러를 무시하고 빌드에 성공한다.**
이 스텝이 없으면 TypeScript를 쓰는 의미가 절반 사라진다.

Jenkins에 npm 캐시를 걸어 `npm ci`가 매번 전체 설치를 하지 않게 한다.

산출물은 멀티스테이지 Dockerfile에서 Nginx 이미지로 복사된다 (`2-3` 참조).

### API 계약 드리프트 검사

```bash
npx openapi-typescript openapi.json -o frontend/src/api/schema.d.ts
git diff --exit-code frontend/src/api/schema.d.ts
```

백엔드가 응답 스키마를 바꿨는데 프론트 타입을 갱신하지 않으면 여기서 실패한다.
계약이 조용히 어긋나는 것을 막는 장치다 (`1-8` 참조).

---

## 6-4. Testcontainers

특히:

```text
PostgreSQL
Kafka
Redis
```

를 Integration Test에 활용한다.

---

## Phase 6 완료 기준

MR/Develop Push가 자동으로 Build/Test되고 실패하면 배포로 진행되지 않는다.

---

# Phase 7. CD / Health / Rollback

## 목적

"Container가 떴다"가 아니라 **정상 동작하는 버전이 배포됐다**까지 자동 판정한다.

---

## 7-1. CD Flow

```text
Merge
 ↓
Jenkins
 ↓
Test
 ↓
Image Build
 ↓
Registry Push
 ↓
EC2 Pull
 ↓
docker compose up -d
 ↓
Health Check
 ↓
Success
```

---

## 7-2. Health Aggregation

Edge가 주요 Service 상태를 종합할 수 있다.

예:

```json
{
  "status": "UP",
  "financial": "UP",
  "scenario": "UP",
  "ai": "UP",
  "notification": "UP"
}
```

---

## 7-3. Rollback

기록:

```text
CURRENT_VERSION=abc123
PREVIOUS_VERSION=def456
```

배포 Health 실패 시 이전 이미지로 복귀할 수 있게 한다.

---

## 7-4. 실패 배포 테스트

반드시 한 번:

```text
의도적 실패 버전
  ↓
Deploy
  ↓
Health Fail
  ↓
Rollback
  ↓
Health Recover
```

를 검증한다.

---

# Phase 8. Logging / Monitoring / Backup / Team Guide

## 목적

운영 중 문제가 생겼을 때 원인을 추적하고 복구할 수 있게 한다.

---

## 8-1. Logging Context

권장:

```text
timestamp
level
service
requestId
businessId
eventId
jobId
message
```

---

## 8-2. 민감정보 로그 금지

```text
JWT 전체
Access Token
Refresh Token
PortOne Raw CI
Password
AWS Secret
계좌번호 전체
민감 금융 Raw Data
LLM 전송 전 Raw Context
```

---

## 8-3. Batch / Job Tracking

예:

```text
InitialFinancialSyncJob
IncrementalFinancialSyncJob
FinancialReconciliationJob
ImportJob
```

최소 기록:

```text
jobId
businessId
status
startedAt
finishedAt
processedCount
failedCount
errorCode
```

---

## 8-4. Monitoring

MVP 기본:

```text
Health
Logs
CPU
Memory
Disk
Docker Container Status
Kafka Consumer Lag
Jenkins Deployment Status
```

Prometheus/Grafana는 필수로 강제하지 않는다.

### Actuator 노출 범위 — 기본값이면 시크릿이 새어나간다

Actuator를 그냥 켜면 `/actuator/env`에 **환경변수가 그대로 노출된다.**
DB 비밀번호·JWT Secret·API Key가 인증 없이 조회된다. `/heapdump`는 메모리 덤프를 내려준다.

```yaml
# application-prod.yml
management:
  endpoints:
    web:
      exposure:
        include: health,info      # 이 둘만
  endpoint:
    health:
      show-details: never
```

`env` · `heapdump` · `beans` · `configprops` · `mappings`를 열지 않는다.
Nginx에서도 `/actuator/`를 외부에 노출하지 않는다 (Edge Health는 내부에서만 집계한다).

### DB Connection Pool — 합계를 계산한다

스키마를 소유한 서비스는 4개지만 Financial·Simulation 은 배포 단위가 **2개씩**이라
같은 계정으로 풀도 2개가 뜬다 — 상시 **6개**, Server B 를 켜면 7개다.
HikariCP 기본값(10)을 그대로 두면 `6 × 10 = 60`, 확장 시 70 이 되어
PostgreSQL `max_connections=100`(기본값)에 위험하게 가까워진다.
그래서 `maximum-pool-size: 8` 로 낮춰 `6 × 8 = 48`(확장 시 56)로 잡았다.
연결 하나당 메모리도 쓰므로 8GB EC2에서는 부담이 된다.

```yaml
spring:
  datasource:
    hikari:
      maximum-pool-size: 8      # 4 × 8 = 32, 여유 확보
      minimum-idle: 2
```

Batch가 별도 DataSource를 쓰면 합계를 다시 계산한다.

### LLM 호출 상한

AI Service가 루프에 빠지면 비용이 그대로 청구된다.

```env
LLM_MAX_TOKENS=2048
LLM_TIMEOUT_SECONDS=30
LLM_DAILY_CALL_LIMIT=500
```

상한 초과 시 AI 보조 기능만 실패로 처리한다. **직접 카드 편집·저장·Simulation과 Engine 결과 조회 경로는 계속 제공**한다 (`FR-AI-013`).
카드 생성용 자연어 구조화와 해당 Schema 재시도 규칙은 v1.5에서 폐기됐다. Provider 재시도는 공통 비동기 Job 계약으로 제한하고, 다른 사업장 데이터나 민감정보가 재시도 요청·로그에 포함되지 않게 한다 (`FR-AI-019`).

---

## 8-5. PostgreSQL Backup

예:

```text
pg_dump
  ↓
gzip
  ↓
S3 Backup Prefix
```

중요:

**Backup 생성만 하지 말고 실제 Restore를 1회 수행한다.**

---

## 8-6. S3 Lifecycle

팀 정책에 따라 보관 기간 지정.

예:

```text
Import Raw File → 30일
DB Backup       → 30일
```

---

# 9. 팀 README 필수 내용

최소 목차:

```text
1. 프로젝트 소개
2. Architecture
3. 기술 버전
4. 필수 설치 도구
5. Repository 구조
6. Clone
7. Environment Variable
8. Local Infrastructure
9. Backend 실행
10. AI 실행
11. Test
12. Database / Flyway
13. Kafka Topic
14. Port
15. Branch Strategy
16. MR 규칙
17. CI/CD
18. Log 확인
19. 장애 확인
20. Rollback
```

신규 팀원이 README만 보고 Local 환경을 올릴 수 있어야 한다.

---

# 10. Branch / MR 진행 예

초기 Infra 작업은 Develop에서 직접 하지 않는다.

예:

```text
Develop
  ├ infra/project-setup-phase1
  ├ infra/project-setup-phase2
  ├ infra/project-setup-phase3
  └ ...
```

각 MR은 다음이 보여야 한다.

```text
Plan
Implementation
Test Result
Review Result
```

---

# 11. 팀 개발 병렬화 시점

모든 Phase가 끝날 때까지 다른 개발자가 기다릴 필요는 없다.

권장:

```text
Phase 0
↓
Phase 1
↓
Phase 2 완료
```

여기까지 끝나면 팀원들은 공통 Local 환경에서 Feature 개발을 시작한다.

그동안 Infra 담당은:

```text
Phase 3 → Phase 8
```

을 계속 진행한다.

단, DB/Event/Architecture Contract 변경은 팀과 공유한다.

---

# 12. 외부 계정이 필요한 시점

## Phase 0~3
대부분 로컬 작업만으로 가능.

## Phase 4
필요 가능:

```text
Kakao Developers
Toss
PortOne
AWS S3
```

실제 Credential이 없어도 Mock 우선 가능.

## Phase 5
필요:

```text
AWS EC2
IAM
Security Group
Elastic IP
Domain / DNS
```

## Phase 6~7
필요:

```text
GitLab Registry
Jenkins Credential
EC2 접근권한
```

외부 권한이 없는데 에이전트가 임의 Credential을 만들어 완료한 척하면 안 된다.

---

# 13. 최종 Definition of Done

프로젝트 초기 인프라 세팅 완료 기준:

```text
[Local]
git clone
→ env 준비
→ docker compose up
→ 서비스 실행
→ 테스트 성공

[CI]
MR/Push
→ Build
→ Test
→ Image Build

[CD]
Merge
→ Registry
→ EC2 Deploy
→ Health
→ 성공/실패 판정

[Recovery]
Rollback 가능

[Data]
Migration 재현 가능
Backup/Restore 가능

[Operations]
Health/Log/CPU/Memory/Disk 확인 가능

[Team]
README만 보고 신규 개발자 환경 구성 가능
```

---

# 14. 초기에는 하지 않을 것

안정성 중심이라 다음은 기본 구성에 넣지 않는다.

```text
Kubernetes
Eureka
Spring Cloud Config
Spring Cloud Gateway
WebFlux 전체 전환
R2DBC
Redis Cluster
Kafka Cluster
Schema Registry
Debezium
Prometheus/Grafana 강제
ELK 강제
대형 common-domain
불필요한 QueryDSL
```

실제 필요성이 확인될 때 추가한다.

---

# 15. 각 Phase 공통 에이전트 지시문

모든 Phase에서 다음 원칙을 붙여서 사용한다.

```text
이번 Phase만 수행해.
다음 Phase까지 선행 구현하지 마.

파일 생성으로 끝내지 말고 실제 실행/테스트를 수행해.

실패하면 원인을 해결하기 전 다음 단계로 넘어가지 마.

외부 계정, Secret, AWS 권한처럼
내가 직접 해야 하는 작업이 나오면
임의 값을 만들지 말고 정확히 필요한 작업을 보고해.

현재 요구사항과 직접 관련 없는 Refactor는 하지 마.

완료 후:
1. 변경 파일
2. 실행한 테스트
3. 테스트 결과
4. 남은 위험
5. 내가 해야 할 작업
을 보고해.
```

---

# 16. 한 줄 원칙

> **앞서가게 초기 세팅의 목적은 화려한 인프라가 아니라, 팀 전체가 같은 환경에서 개발하고, 테스트된 코드만 배포되며, 문제가 생겨도 추적하고 이전 버전으로 돌아갈 수 있는 기반을 만드는 것이다.**
