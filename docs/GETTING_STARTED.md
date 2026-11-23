# 개발 환경 세팅 가이드

> clone 후 15분 안에 로컬을 띄우고, 어디에 코드를 쓰는지까지 맞추기 위한 문서다.
> 서비스가 무엇을 왜 이렇게 만들었는지는 [README](../README.md)를 본다.

---

## 시작하기 (clone 후 15분)

### 0. 사전 준비

| 도구 | 버전 | 확인 |
|---|---|---|
| JDK | **Temurin 21** | `java -version` |
| Node | **24 LTS** | `node -v` |
| Python | **3.12** + `uv` | `python --version` · `uv --version` |
| Docker Desktop | 최신 | `docker info` |

> **Windows 사용자 주의 — 경로를 짧게 잡는다.**
> 이 저장소의 가장 긴 파일 경로가 129자다. 깊은 폴더(`문서\SSAFY\2학기\...`)에 clone 하면
> Windows MAX_PATH(260자)에 걸려 **일부 파일이 조용히 체크아웃되지 않는다.**
> `C:\dev\` 같은 짧은 경로에 두거나, 아래를 한 번 실행한다.
> ```bash
> git config --global core.longpaths true
> ```
> 이미 clone 했다면 `git status` 가 깨끗한지 확인한다. 삭제로 표시된 파일이 있으면 다시 clone 한다.

### 1. 환경변수

```bash
cp .env.example .env
```

**복사만 하면 안 된다.** 값이 비어 있는 항목을 채워야 컨테이너가 뜬다.
지금 단계에서 반드시 필요한 것은 아래 5개다. 로컬용이라 뻔한 값이어도 된다.

```bash
POSTGRES_PASSWORD=localdev
AUTH_DB_PASSWORD=localdev_auth
FINANCIAL_DB_PASSWORD=localdev_financial
SIMULATION_DB_PASSWORD=localdev_simulation
NOTIFICATION_DB_PASSWORD=localdev_notification
```

> DB 계정은 **스키마를 소유한 서비스** 4개만 갖는다. `gateway-api`(Gateway)는 DB 커넥션이
> 없어서 계정도 없다. `core` 는 `auth-service` 가 소유한다.

> **이미 `.env` 가 있는 사람은 v53 개명을 반영해야 뜬다.**
> `EDGE_DB_*` → `AUTH_DB_*`, `SCENARIO_DB_*` → `SIMULATION_DB_*`, `SCENARIO_PORT` →
> `SIMULATION_PORT`, 값 `scenario_app` → `simulation_app`, 그리고 `FINANCIAL_BATCH_PORT=8085` 추가.
> DB 역할 이름이 바뀌었으니 **`docker compose -f docker-compose.local.yml down -v` 로
> 볼륨을 지운 뒤** 다시 띄운다. 역할은 빈 볼륨에서 최초 기동할 때만 만들어진다.

나머지(`JWT_*_BASE64`·`LLM_API_KEY` 등)는 **비워둬도 로컬은 뜬다.**
Phase 4(로그인 구현)에서 채운다 — 생성 명령은 `.env.example` 의 인증 절에 있다.
운영(`docker-compose.prod.yml`)에서는 필수다.

> `.env` 는 커밋되지 않는다. `.env.example` 만 공유한다.
> 값이 비어 있으면 `docker compose` 가 컨테이너를 띄우기 **전에** 거부한다 —
> 빈 값으로 넘어가면 나중에 `password authentication failed` 라는 엉뚱한 에러로 나타나기 때문이다.

### 2. 한 번에 띄우기

아래 3·4·5 단계(인프라 → 토픽 → 앱)를 한 명령으로 묶어 뒀다.

```powershell
.\scripts\dev.ps1          # Windows
```
```bash
bash scripts/dev.sh        # Mac / Linux
```

인프라를 띄우고, healthy 를 기다리고, Kafka 토픽을 만들고, 백엔드 5개 · AI · 프론트를
백그라운드로 실행한 뒤 헬스까지 확인한다. 로그는 `logs/` 에 서비스별로 쌓인다.

| | |
|---|---|
| `dev.ps1 up -InfraOnly` | 인프라만. 앱은 IDE 에서 띄울 때 |
| `dev.ps1 up -Services gateway-api,web` | 담당 서비스만 (JVM 5개는 무겁다) |
| `dev.ps1 status` | 컨테이너 · 포트 점유 확인 |
| `dev.ps1 down` | 앱 종료 + 컨테이너 중지 (데이터 유지) |
| `dev.ps1 down -Clean` | 볼륨까지 삭제. 다음 `up` 이 스키마·토픽을 다시 만든다 |

Mac/Linux 는 `--infra-only` · `--services gateway-api,web` · `--clean` 으로 같다.

**아래 3~5 단계는 이 스크립트가 무엇을 하는지에 대한 설명이다.** 스크립트가 실패하면
어느 단계에서 막혔는지 아래를 보고 손으로 확인한다.

### 3. 인프라 기동

```bash
docker compose -f docker-compose.local.yml up -d
```

PostgreSQL · Redis · Kafka · MinIO 4개가 뜬다 (~1.4GB). 앱은 뜨지 않는다.

```bash
docker compose -f docker-compose.local.yml ps    # 4개 모두 healthy 확인
```

### 4. Kafka 토픽 생성

**자동으로 만들어지지 않는다.** `auto.create.topics.enable=false` 이기 때문이다 —
오타 난 토픽이 조용히 생기면 Producer 는 성공하고 Consumer 는 영원히 기다린다.

```bash
docker exec -i apseogage-kafka bash < infra/kafka/create-topics.sh
```

Windows PowerShell 은 파이프에 BOM 을 붙여 shebang 이 깨진다. 이렇게 한다.

```powershell
docker cp infra\kafka\create-topics.sh apseogage-kafka:/tmp/create-topics.sh
docker exec apseogage-kafka bash /tmp/create-topics.sh
```

멱등하다. 여러 번 돌려도 된다. 토픽 **6개 + DLT 6개 = 12개** 가 생긴다.
6개 중 3개는 작업 큐(`*_REQUESTED`)고 3개는 도메인 이벤트다 —
구분과 계약은 `docs/event-contract.md` 를 본다.

### 5. 앱 실행

**인프라만 Docker, 앱은 IDE 에서 띄운다.** 코드 고칠 때마다 이미지를 다시 빌드하지 않기 위해서다.

```bash
# 환경변수를 셸에 올리고 실행
set -a && . ./.env && set +a
export SPRING_PROFILES_ACTIVE=local
./gradlew :gateway-api:bootRun
```

IDE(IntelliJ / VSCode)에서 실행할 때는 두 가지를 설정한다.

- VM options 또는 환경변수: `SPRING_PROFILES_ACTIVE=local`
- `.env` 파일을 환경변수로 로드 (VSCode `launch.json` 의 `envFile`, IntelliJ 의 EnvFile 플러그인)

첫 실행 시 **Flyway 가 자기 스키마에 테이블을 만든다.** 로그에 `Successfully applied` 가 보이면 된다.

| 서비스 | 포트 | 스키마 | API 문서 |
|---|---|---|---|
| gateway-api (Gateway) | 8080 | **없음** (DB 커넥션 없음) | `/swagger-ui.html` — `/api/**` |
| auth-service | 8084 | `core` | `/swagger-ui.html` — `/internal/**` |
| financial-service | 8081 | `financial` | `/swagger-ui.html` — `/internal/**` |
| simulation-service | 8082 | `simulation` | `/swagger-ui.html` — `/internal/**` |
| notification-service | 8083 | `notification` | `/swagger-ui.html` — `/internal/**` |
| ai-service | 8000 | (DB 없음) | `/docs` (FastAPI) |

배포 단위는 6개가 아니라 **11개 컨테이너**다. `financial-service` 와 `simulation-service` 는
**같은 모듈을 프로파일로 나눠** 두 컨테이너로 뜬다.

| 배포 단위 | 프로파일 | 포트 | Flyway | 하는 일 |
|---|---|---|---|---|
| financial-service | `api` | 8081 | **ON** | Internal REST 응답. Outbox 발행 안 함 |
| financial-batch | `batch` | 8085 | OFF | 수집·정산·이상탐지 배치. **Outbox 발행은 여기만** |
| simulation-service (A) | `api,worker` | 8082 | **ON** | API + Job 워커 |
| simulation-b (B) | `worker` | (미개방) | OFF | 워커만. `--profile scale` 로만 뜬다 |

Flyway 와 Outbox 스케줄러를 한쪽만 켜는 이유는 같다 — **양쪽에서 돌면 충돌한다.**
Flyway 는 같은 마이그레이션을 동시에 잡고, Outbox 는 같은 행을 두 번 발행한다.
로컬에서 `financial-batch` 와 `simulation-b` 는 IDE 로 띄우지 않는다.
필요하면 compose 로 띄운다 (`docker compose -f docker-compose.local.yml --profile scale up -d simulation-b`).

**gateway-api 는 `/api/**` 만, 나머지는 `/internal/**` 만 명세에 담는다.**
`/api/**` 는 프론트와의 계약이고 `frontend/src/api/schema.d.ts` 가 그 명세에서 생성되므로
내부 경로가 섞이면 안 된다. 나머지는 외부 진입점이 아니라 가진 API 가 `/internal/**` 뿐이다.
운영 프로파일에서는 전부 꺼진다 (`application-prod.yml`).

> **`gateway-api` 는 스키마를 소유하지 않는다.** `core` 는 `auth-service` 소유이고,
> Ownership 판정은 JWT 로컬 검증 + Redis 권한 캐시로 한다
> (Spec `docs/specs/2026-09-07-auth-service-split.md`).

> **Jenkins 를 ssh 터널(`-L 8080:...`)로 열어두고 개발한다면 8080 이 겹친다.**
> `.env` 에서 `EDGE_PORT` 를 비어 있는 포트(예: `8090`)로 바꾸고
> `VITE_DEV_API_PROXY_TARGET` 도 같은 포트로 함께 바꾼다. `.env` 는 커밋되지 않으므로 나만 바뀐다.
> `docker-compose.local.yml` 의 호스트 포트도 이 값을 따르고, 컨테이너 내부 포트와
> Nginx 의 `gateway-api:8080` 은 그대로다.
> 다만 `npm run api:types` 는 `localhost:8080` 이 박혀 있어 포트를 바꿨다면 직접 지정해야 한다.

### 6. 확인

```bash
./gradlew test                          # 백엔드 172개
cd frontend && npm ci && npm test -- --run   # 21개
cd ai/ai-service && uv sync && uv run pytest # 2개
```

전부 통과하면 개발을 시작할 수 있다.

---

## 어디에 코드를 쓰는가

**기능 우선 구조**다. `{서비스}/{기능}/{domain,application,infrastructure,presentation}`

```
backend/financial-service/src/main/java/com/ssafy/apseogage/financial/
├── transaction/          ← 기능 폴더. 여기 안에서 4레이어로 나눈다
│   ├── domain/
│   ├── application/
│   ├── infrastructure/
│   ├── presentation/
│   └── README.md         ← 담당 요구사항 ID · 업무 규칙 · 담당 테이블
├── twin/
├── outbox/               ← 레퍼런스 B. 4레이어 예시
└── common/               ← 이 서비스 안에서만 공유
```

**`domain/` · `application/` 을 서비스 최상위에 두지 않는다.**
레이어 우선 구조는 기능 하나를 고칠 때 4개 폴더를 오가게 만들고, 여러 명이 같은 폴더에서 충돌한다.

각 기능 폴더의 `README.md` 를 먼저 읽는다. 담당 요구사항 ID 와 업무 규칙, **담당 테이블**이 적혀 있다.

### 두 개의 레퍼런스

새로 쓸 때 이 둘을 본다.

| | 위치 | 무엇의 예시인가 |
|---|---|---|
| **A** | `simulation/engine/domain/` | 순수 도메인. Spring·JPA·시계 의존 0. 컨테이너 없이 테스트가 돈다 |
| **B** | `financial/outbox/` | 4레이어 CRUD + Transactional Outbox |

---

## 반드시 지켜야 하는 것

이 규칙들은 문서가 아니라 **`./gradlew test` 가 막는다** (`ArchitectureRulesTest`).

| 규칙 | 왜 |
|---|---|
| 다른 서비스 패키지를 import 하지 않는다 | 서비스를 나눈 이유(독립 배포)가 컴파일 의존성으로 다시 붙는다 |
| 서비스 최상위에 `domain`·`application` 패키지 금지 | 위 참조 |
| `engine.domain` 에 Spring·JPA·Repository 금지 | 컨테이너 없이 테스트할 수 없게 되고 결정론이 깨진다 |
| `engine.domain` 에서 `LocalDate.now()` 금지 | 같은 입력인데 어제와 오늘 결과가 달라진다 (NFR-001) |
| `engine.domain` 에 `Double`·`BigDecimal` 금지 | 금액은 원 단위 정수다 (FR-NORM-003) |

테스트로 잡히지 않지만 리뷰에서 보는 것:

- **다른 서비스의 스키마를 직접 조회하지 않는다.** Internal REST · Kafka Event · Snapshot Contract 를 쓴다
- **AI 는 금액·날짜를 계산하지 않는다.** 사용자가 입력한 카드 효과를 요약하고 Engine 결과와 근거 기반 질의에 답한다
- **모든 금액은 원 단위 정수다**
- **Secret 을 커밋하지 않는다.** `.env.example` 만 추적한다

---

## DB 스키마 (Flyway)

**Schema 의 소유자는 Flyway 하나다.** Hibernate 는 `ddl-auto: none` 이라 손대지 않는다.

- 서비스마다 자기 스키마만 마이그레이션한다
- 히스토리 테이블이 서비스별로 분리돼 있다 (`flyway_schema_history_core` 등) — 같은 DB 를 쓰므로 공유하면 버전 번호가 충돌한다
- **적용된 마이그레이션 파일을 수정하지 않는다.** checksum 이 안 맞으면 기동에 실패한다

지금은 아직 초기라 스키마를 고쳐도 된다. 고쳤으면 **팀 전체에 알리고** 각자 아래를 실행한다.

```powershell
.\scripts\dev.ps1 down -Clean    # Mac/Linux: bash scripts/dev.sh down --clean
.\scripts\dev.ps1 up
```

`-Clean` 은 볼륨을 지우므로 Kafka 토픽도 같이 사라진다. 이어지는 `up` 이 다시 만든다.

운영에 배포한 뒤부터는 `V4`, `V5` 로 쌓는다.

---

## 자주 막히는 곳

| 증상 | 원인 |
|---|---|
| `required variable ..._DB_PASSWORD is missing` | `.env` 에 값을 안 채웠다 |
| `password authentication failed` | `.env` 값과 DB 계정이 다르다. `down -v` 후 재기동 |
| `Migration checksum mismatch` | 적용된 마이그레이션 파일을 고쳤다. `down -v` 하거나 새 버전으로 만든다 |
| `\r: command not found` (컨테이너 안) | `.sh` 가 CRLF 로 체크아웃됐다. `.gitattributes` 가 막지만, 이미 받았다면 다시 clone |
| Consumer 가 아무것도 못 받음 | 토픽을 안 만들었다. `create-topics.sh` 실행 |
| `down` 만 했는데 토픽이 매번 새로 생김 (`+`) | Kafka 가 볼륨이 아닌 곳에 쓰고 있다. compose 의 `KAFKA_LOG_DIRS` 를 확인 |
| `이미 사용 중인 포트가 있습니다` | 앱이 이미 떠 있으면 `dev.ps1 down`. 다른 프로그램(ssh 터널 등)이면 `dev.ps1 status` 로 확인 |
| 테스트에서 Docker 를 못 찾음 | Docker Desktop 이 꺼져 있거나, `~/.testcontainers.properties` 에 옛 설정이 남아 있다 |
| `git status` 에 파일이 삭제로 표시됨 | 경로가 너무 길다. 짧은 경로에 다시 clone |
