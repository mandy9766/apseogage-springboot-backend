# 배포 토폴로지 v53 반영과 Kafka Topic 확장

작성일: 2026-09-07
Jira: S15P21A308-NN (Sprint N) — 이슈 미발급, 발급 후 갱신

근거 Requirement:
- FR-JOB-001 — **동기화·Import** 와 장기 Simulation·Optimization·ACTIVE 재평가는 비동기 Job 으로 식별. 인수: 각 장기 요청에 `jobId` 와 `requestId` 존재 (Highest)
- FR-JOB-002 — Job 상태를 `QUEUED`/`RUNNING`/`SUCCEEDED`/`FAILED`/`CANCELLED` 로 구분. 인수: API·DB·화면이 같은 상태값 사용 (Highest)
- FR-JOB-003 — 접수 시 계산 완료를 기다리지 않고 즉시 Job 식별자 반환 (Highest)
- FR-JOB-006 — 동일 idempotency key 요청은 중복 실행하지 않음. 인수: 기존 Job 또는 결과를 반환 (Highest)
- FR-JOB-009 — Initial Sync 는 단계를 구분해 진행 상태 제공 (Highest)
- NFR-009 — Public Endpoint 를 Edge/API Server 로 제한 (Highest)
- NFR-010 — 금융·Simulation·AI·Notification 은 Private (Highest)
- NFR-014 — 10,000행 이하 Import 는 30초 이내 목표 (Highest)
- NFR-015 — 일부 외부 소스 실패가 전체 조회 실패로 이어지지 않음 (Highest)
- NFR-017 — **Kafka Producer 와 Consumer 책임을 분리.** 인수: Topic 별 생산·소비 주체 문서화 (Highest)
- NFR-018 — Kafka 메시지는 Consumer Service 를 거쳐 DB 에 반영. 인수: Kafka 와 DB 직접 연결 없음 (Highest)
- NFR-024 — Sync·Import·Simulation·AI 영향 요약·결과 설명의 성공·실패 추적. 인수: requestId 로 로그 연결 (Highest)
- NFR-025 — 수집·Simulation·Optimization·AI 설명 **모듈을 분리.** 인수: 인터페이스·계약 테스트 존재 (Highest)
- NFR-026 — 핵심 계산·제약·카드 입력 검증·AI 설명 근거에 자동 테스트. 인수: CI 통과 (Highest)
- NFR-028 — 개발·시연 환경의 설정과 시크릿 분리 (Highest)
- NFR-029 — PostgreSQL 과 업로드 파일의 백업·복구 절차 제공 (Highest)
- BR-019 — 같은 원본 이벤트와 데이터 버전은 한 번만 계산·알림 처리한다
- BR-022 — Redis 데이터 소실이 영속 업무 데이터 소실로 이어지면 안 된다

관련 API:
- 없음 — `docs/api-spec/**` 은 다른 팀원이 아키텍처 v53 기준으로 재작성 중이다. 이 Spec 은 HTTP 계약을 변경하지 않는다. 다만 Health 집계 대상이 4개에서 6개로 늘어나는 사실은 명세 작성자에게 전달해야 한다(후속 조치 참조).

관련 Event:
- `SIMULATION_JOB_REQUESTED` (기존, Producer 변경)
- `FINANCIAL_TWIN_UPDATED` (기존, Producer 소유 배포 단위 명시)
- `ANOMALY_DETECTED` (기존, Producer 소유 배포 단위 명시)
- `SCENARIO_RISK_CHANGED` (기존)
- `FINANCIAL_SYNC_REQUESTED` (**신규**)
- `AI_EXPLANATION_REQUESTED` (**신규**)

이전 Spec:
- `docs/specs/2026-09-07-auth-service-split.md` — 이 Spec 은 그 다음에 실행한다. Auth 분리와 `subprojects` 해체가 선행 조건이다.

요구사항과 차이:
- **OQ-004 재판정 필요.** 현재 `RESOLVED` 결정은 "Kafka Topic 은 4개다" 이며 1차 판정 철회 후 재확정된 항목이다. 이 Spec 은 6개로 늘린다. 사용자 승인(2026-09-07)을 받았고 `FINANCIAL_SYNC_REQUESTED` 는 FR-JOB-001 의 "동기화" 항목에 직접 대응한다.
- **`AI_EXPLANATION_REQUESTED` 는 상위 요구사항 근거가 없다.** FR-JOB-001 의 비동기 Job 열거 대상은 "동기화·Import 와 장기 Simulation·Optimization·ACTIVE 시나리오 재평가" 이며 AI 설명은 포함되지 않는다. 아키텍처 v53 이 정의한 것이며 사용자가 아키텍처 우선 원칙(2026-09-07)을 지시했으므로 토픽은 생성한다. **단 Consumer 구현은 제외 범위다** — 저장 경로가 미정이고 AI Service 에 Kafka 라이브러리가 없다.
- **`SIMULATION_JOB_REQUESTED` Producer 가 v53 문서 안에서 모순된다.** Gateway 박스 텍스트는 Gateway 발행, 다이어그램 화살표는 Simulation A 발행으로 적혀 있다. 이 Spec 은 **Simulation A** 를 택한다(핵심 설계 참조). 이는 OQ-004 가 전제한 "Edge 의 Redis idempotency 매핑" 을 폐기한다.
- **Simulation 2대 수평 확장을 요구하는 NFR 은 없다.** 성능 요구는 NFR-012/013/014 세 개뿐이고 NFR-013 의 검증 기준은 "시연 환경 측정" 이다. v53 자체도 범위를 "확장 가능한 구조 및 병렬 처리 검증" 으로 한정한다. 따라서 **구조만 만들고 상시 기동하지 않는다.**
- **Lag/CPU 기반 자동 Scale-out 판단 체계는 NFR-030(Medium)** 의 고급 모니터링 영역이다. Highest 완료 전에 착수하지 않으므로 제외 범위다.

API 변경 여부:
- 없음

Event Contract 변경 여부:
- **있음** — Topic 4개에서 6개로. `SIMULATION_JOB_REQUESTED` 의 Producer 가 Edge 에서 Simulation 으로. `financial` 도메인 이벤트의 Producer 를 `batch` 프로파일로 한정.

## 목표

아키텍처 v53 이 정의한 배포 토폴로지를 저장소에 반영한다. 모듈·패키지 이름을 v53 명칭으로 정렬하고, Financial 과 Simulation 을 프로파일로 2배포 단위화하고, Kafka Topic 을 6개로 확장하고, 늘어난 컨테이너 수를 배포·Health·CI 가 견딜 수 있게 만든다.

기능 구현이 아니라 **뼈대 정렬** 이 목표다. 이 Spec 이 끝나면 11개 컨테이너가 기동하고 `--profile scale` 로 12개가 되며, 정상 배포가 자동 롤백되지 않고, 토픽 12개(원본 6 + DLT 6)가 존재한다.

## 구현 범위

1. **모듈·패키지 개명**
   - `edge-api` → `gateway-api`, `scenario-service` → `simulation-service`
   - 패키지 `com.ssafy.apseogage.edge` → `...gateway` (실측 67곳/38파일), `...scenario` → `...simulation` (75곳/43파일)
   - `settings.gradle`, `Dockerfile` 2개(`:10` bootJar task, `:19` jar 경로), `application.yml` 의 `spring.application.name` 과 `hikari.pool-name`
   - **rename-only 커밋으로 분리한다.** 다른 변경과 섞으면 revert 가 불가능해진다.

2. **ArchUnit 금지 목록 재작성**
   `ArchitectureRulesTest` 4개 파일의 cross-service 금지 패키지가 문자열이다. 개명하면 금지 대상이 존재하지 않아 **테스트는 통과하고 검사만 사라진다.** 5개 모듈이 서로를 금지하도록 20개 문자열을 갱신한다. `scenario-service` 의 엔진 규칙 5개는 `ROOT` 상수 하나만 고치면 따라온다.

3. **Financial 을 프로파일 2개로 분리**
   - `financial-service` 모듈 하나를 유지하고 `FINANCIAL_PROFILE=api|batch` 로 컨테이너 2개를 띄운다
   - **Flyway 는 `api` 프로파일만 활성.** `batch` 는 `flyway.enabled=false`
   - **Outbox 스케줄러는 `batch` 프로파일만 활성.** 양쪽에서 돌면 같은 행을 이중 발행한다
   - **도메인 이벤트(`FINANCIAL_TWIN_UPDATED`·`ANOMALY_DETECTED`) 발행은 `batch` 만**
   - `financial_app` DB 계정을 두 컨테이너가 공용한다

4. **Simulation 을 프로파일 2개로 분리**
   - `SIMULATION_PROFILE=api,worker`(Server A) / `worker`(Server B)
   - Server B 는 **API OFF** — Controller 미등록, host port 미개방, Nginx 미등록
   - **Flyway 는 A 만 활성**
   - 같은 이미지·같은 Consumer Group 으로 파티션 분산
   - Consumer Group 을 `scenario-twin-live` → `simulation-twin-live` 로 개명 (offset 초기화되지만 데이터 없어 무해)

5. **Kafka Topic 4 → 6**
   - `Topics.java` 4개 파일에 `FINANCIAL_SYNC_REQUESTED`·`AI_EXPLANATION_REQUESTED` 추가 (파일 4개가 byte-identical 이므로 동시에 고친다)
   - 각 파일의 `아키텍처 v41` 주석을 `v53` 으로
   - **"TRANSACTION_CLASSIFICATION_CORRECTED 는 만들지 않는다 / 토픽을 늘리면 순서를 맞출 수 없다" 논거를 정정한다.** 그대로 두면 토픽 2개 추가와 자기모순이다. 신규 2개는 **작업 큐** 이고 기존 4개 중 3개는 **도메인 이벤트** 라는 구분을 명시한다
   - `infra/kafka/create-topics.sh` 에 2개 추가 (DLT 자동 생성 포함 총 12개)
   - `docs/event-contract.md` §2 표를 4행에서 6행으로, Producer 열 갱신

6. **Health 집계 확장과 선택 대상 개념 신설**
   - `HealthTargets` 의 고정 필드 4개를 `Map<String,String>` 으로 리팩터링해 대상 추가가 yml 수정만으로 되게 한다. 순서 보장은 별도 `List<String> order` 로 명시한다(기존 `keyOrderIsStable` 테스트 유지)
   - **선택 대상(optional) 개념 신설.** 현재 `HealthAggregator` 는 "하나라도 DOWN 이면 전체 DOWN" 이라, Simulation B 가 꺼진 정상 상태를 전체 DOWN 으로 판정해 정상 배포를 롤백시킨다
   - `RestHealthProbe` 가 순차 호출이라 대상 7개면 최악 21초다. `deploy.sh` 폴링 주기 10초를 넘으므로 병렬화하거나 주기를 올린다
   - `HealthAggregatorTest` 7개 중 4개가 컴파일·어서션 실패한다. 함께 고친다
   - `application-docker.yml`·`application-test.yml` 의 Health 대상 블록 갱신

7. **배포 스크립트** — `infra/deploy.sh`
   - `EXPECTED_CONTAINERS` 9 → **11**
   - `:86` 의 `-eq` → **`-ge`**. 정확히 일치를 보면 Simulation B 를 켰을 때(12개) 배포가 300초 대기 후 롤백된다
   - `:89`·`:159`·`:166` 의 컨테이너·이미지 이름을 `gateway-api` 로
   - **`:166` 에 롤백 가드 추가** — `PREVIOUS` 가 개명 이전 태그면 자동 롤백을 시도하지 않고 즉시 수동 개입을 요구한다. 현재는 구 이름으로 존재 확인을 해서 거짓 통과한 뒤 `up -d` 에서 `no such image` 로 실패한다
   - `:112-125` 의 "이 스크립트는 Kafka 토픽을 만들지 않는다" 안내에 **신규 토픽 2개를 배포 전에 생성해야 한다** 는 절차를 추가

8. **Nginx** — 7번과 **반드시 같은 커밋**
   `infra/nginx/nginx.conf:38` 과 `nginx-tls.conf:79` 의 `proxy_pass` 를 `gateway-api:8080` 으로. `docker-compose.prod.yml:74` 의 `depends_on` 도 함께. 미변경 시 `host not found in upstream` 으로 nginx 가 기동 실패하고 80/443 이 동반 사망한다. `/internal/`·`/actuator/`·swagger deny 블록은 v53 에서도 그대로 유효하다.

9. **이미지 빌드** — `infra/build-images.sh`
   `BUILDS` 6개 → **7개** (`gateway-api`, `auth-service`, `financial-service`, `simulation-service`, `ai-service`, `frontend`, + Auth). Simulation B 는 **같은 이미지** 를 쓰므로 빌드 항목이 아니다. `:3`·`:56`·`:80` 의 개수 문구와 `:92` 의 롤백 태그 grep 대상도 갱신.

10. **Compose** — 11 서비스 + `scale` 프로파일
    - `docker-compose.local.yml`(350줄) · `docker-compose.prod.yml`(279줄)
    - `financial-batch`(8085) 추가, `simulation-b` 를 `--profile scale` 로 추가
    - `edge-api` → `gateway-api`, `scenario-service` → `simulation-service` 개명
    - Gateway 만 `public-network` + `private-network`, 나머지는 private 전용 (NFR-009/010)
    - `mem_limit`: `financial-batch` 512m, `simulation-b` 512m → 상시 합계 약 5,440m / 확장 시 약 5,952m
    - `SCENARIO_DB_*` → `SIMULATION_DB_*`, `scenario_app` → `simulation_app`

11. **CI·프론트 계약**
    `.gitlab-ci.yml` 의 `backend/edge-api/build/openapi.json` 경로 4곳(`:135`·`:264`·`:275`·`:285`), `frontend/package.json:16` 의 openapi 경로. 미변경 시 `contract` job 이 실패해 **모든 MR 이 빨간불** 이 된다. `.gitlab-ci.yml` 의 변경 감지 glob(`:57-80`)은 경로 패턴이라 수정 불필요하다. `Jenkinsfile` 은 서비스명을 갖지 않으므로 수정 불필요하다.

12. **개발 스크립트** — `scripts/dev.ps1`(5곳) · `scripts/dev.sh`(4곳) 의 앱 목록과 `ValidateSet`, 로그 경로.

13. **하네스 기준선 정리**
    - `CLAUDE.md` — §1 우선순위에 `docs/requirements/**` 추가, 요구사항 버전 v1.1 → **v1.5**, 아키텍처 참조를 `아키텍쳐_v2.html`(v53) 로, §5 서비스 표 교체, §6 스키마 소유자·공유 조건, §14 상태값 유지
    - `.claude/harness/architecture-rules.md` — §1 서비스 경계 전면, §3 의 **자기모순 2건 삭제**("작업 큐에는 Kafka 를 쓰지 않는다" / "Simulation Job 접수 = Internal REST"), §4 Topic 6개, §5 Redis 경계(Gateway read-only·Auth writer), §8 컨테이너 11+1
    - `.claude/harness/open-questions.md` — **OQ-002·OQ-004 를 `SUPERSEDED`** 로 바꾸고 OQ-009·OQ-010 으로 재기록. OQ-007 컨테이너 수 재산정, EC2 16GB 반영
    - `.claude/harness/docs-map.md` — `아키텍쳐_v2.html` 등재(§2 유지보수 규칙이 이미 요구), `docs/requirements/**`·`docs/api-spec/**`·`docs/specs/**` 행 추가
    - `.claude/skills/{project-context,architecture-guard,security-auth,container-infra,kafka-event,codegraph}/SKILL.md`
    - `docs/harness/README.md:67` — tracked 파일이므로 **팀 전파 경로**

14. **문서** (순서대로)
    `README.md`(최신 원본이므로 먼저) → `로컬-개발환경-실행가이드.md`(가장 많음) → `EC2-배포-런북.md`(컨테이너 9→11/12, 8GB→**16GB**, 앱 4.3GB→5.4/5.8GB, 이미지 6→7, Simulation B 기동·종료 절차) → `CI-가이드.md` → `Flyway-사용가이드.md`(모듈 표) → `CHECKLIST`/`GUIDE` → `JIRA_GIT_CONVENTION.md:95`(scope 에 `auth` 신설, `edge`→`gateway`, `scenario`→`simulation`) → `schema-ownership.md`

## 제외 범위

- **Auth 서비스 분리와 `core` 이관.** `2026-09-07-auth-service-split.md` 에서 완료된 것을 전제로 한다.
- **`AI_EXPLANATION_REQUESTED` Consumer 구현.** 토픽만 만든다. AI Service 에 Kafka 라이브러리가 없고(`pyproject.toml` 에 0개), 완성된 설명의 **저장 경로가 v53 에 정의돼 있지 않다.** AI 는 스키마가 없어 직접 쓰면 CLAUDE.md §5·§6 위반이므로, Simulation Internal REST 콜백 설계가 별도로 필요하다.
- **`FINANCIAL_SYNC_REQUESTED` Producer/Consumer 구현.** 토픽과 계약만. `financial/batch/` 는 현재 `.java` 0개이고 Spring Batch 의존성도 `build.gradle` 에 없다.
- **Lag/CPU 기반 자동 Scale-out 판단 체계.** NFR-030(Medium)이 "고급 모니터링은 Highest 완료 후" 로 규정한다.
- **Simulation B 상시 기동.** 구조만 만들고 `--profile scale` 로 분리한다.
- **엔진·AI 기능 코드.** 탐색 알고리즘, SearchPolicy, Butterfly Recommendation, Risk Analysis 는 전부 범위 밖이다.
- **요구사항 명세와 API 명세 수정.** 다른 팀원이 v53 기준으로 작성 중이다.
- **`docs/기획서.md` 수정.** Tool Calling·AI CFO 관련 23곳이 있으나 AI 기능 정의가 확정된 뒤 별도로 다룬다.
- **`simulation.ai_structuring_session` 테이블 DROP.** 자연어 구조화용 테이블이며 새 요구사항 명세에서 빠질 가능성이 높으나, 명세 확정 전에는 판단할 수 없다(후속 조치 참조).
- v53 문서 자체의 불일치 정정 — B&B 서술, Gateway `② Auth 연동` 문구, `<title>` 의 `v54` 오타.
- **EC2 실배포 실행.** SSH 접근이 없어 스크립트·런북만 갱신하고 실행은 사용자가 한다.

## 핵심 설계

### `SIMULATION_JOB_REQUESTED` Producer 는 Simulation A 다

v53 문서 내부 모순을 이렇게 해소한다.

Gateway 가 DB 도 Redis 도 갖지 않는 구조에서는(선행 Spec 결과) Gateway 가 `jobId` 를 저장할 곳이 없다. OQ-004 는 "idempotency key → jobId 매핑을 Redis 에 둔다" 를 전제했는데, v53 의 Redis 용도 목록에 Gateway 가 없다.

반면 `simulation.simulation_job` 에는 **`idempotency_key` 와 UNIQUE 제약이 이미 존재** 한다. 따라서 Simulation A 가 Producer 이면:

- FR-JOB-006 멱등성을 **DB 로** 보장한다. Redis 소실 위험이 사라져 BR-022 가 더 튼튼해진다
- `jobId` 발급과 `QUEUED` 레코드 생성이 **한 트랜잭션** 에 들어간다. OQ-004 가 요구한 "발행 직후~레코드 생성 전 구간을 `QUEUED` 로 응답하는 특례" 가 불필요해진다
- Transactional Outbox 를 적용할 수 있다. Gateway 는 Outbox 를 둘 스키마가 없다

흐름: `Client → Gateway → Simulation A REST(접수) → simulation_job INSERT(QUEUED) + Kafka 발행 → Simulation A/B Consumer`

Gateway 는 `202 Accepted` 와 `jobId` 를 그대로 중계한다. FR-JOB-003 의 "즉시 Job 식별자 반환" 이 유지된다.

### 같은 스키마를 두 배포 단위가 공유하는 조건 (§6 신설)

Financial API/Batch 와 Simulation A/B 가 모두 이 케이스다. "편의상 직접 조회" 로 남용되지 않도록 조건을 명문화한다.

> **4개 전부 충족해야 한다.**
> 1. **단일 소유 서비스명** 을 갖는다. 배포 단위가 2개일 뿐 서비스는 1개다
> 2. **Flyway 실행 주체가 하나** 로 고정돼 있다. 나머지는 비활성 + validate 만
> 3. **같은 코드베이스·같은 도메인 모델** 을 공유한다. 서로를 Internal REST 로 호출하지 않는다
> 4. **테이블 단위로 쓰기 책임이 분리** 돼 있다. 같은 테이블을 양쪽이 쓰면 조건부 UPDATE·UNIQUE·낙관적 락으로 보호한다
>
> **서로 다른 서비스명을 가진 두 배포 단위가 같은 스키마를 공유하면 위반이다.** 그건 서비스가 나뉜 게 아니라 스키마 경계가 깨진 것이다.

한 모듈 + 프로파일 방식은 조건 1·3 을 자동 충족한다. 조건 2 는 `api`/A 만 Flyway 활성. 조건 4 는 Sync Job 을 `api` 가 `QUEUED` 로 INSERT 하고 `batch` 가 `WHERE status='QUEUED'` 조건부 UPDATE 로 가져간다.

**도메인 이벤트 Producer 는 `batch` 하나로 고정한다.** `api` 가 `FINANCIAL_TWIN_UPDATED` 를 발행하면 같은 현실 변화가 두 경로로 전파되어 BR-019 가 깨진다. OQ-004 가 `TRANSACTION_CLASSIFICATION_CORRECTED` 를 거부한 것과 같은 논리다.

### Twin Snapshot 조회는 Financial API 가 서비스한다

`GET /internal/twins/{businessId}/versions/{twinVersion}` 은 **`api` 프로파일** 이 제공한다. Batch 는 Kafka consumer 로 장시간 작업 중이라 조회 레이턴시를 보장할 수 없고, Twin 조회는 Simulation Run 의 크리티컬 패스다. **엔드포인트 자체는 변경되지 않는다.**

`1 SimulationRun = 1 Financial Twin Snapshot` 은 **Run 단위 규칙** 이다. A 와 B 가 서로 다른 Run 을 처리해 각자 Twin 을 1회 조회하는 것은 위반이 아니다. 위반은 "한 Run 안에서 2회 조회" 뿐이다. 확장 시 오판을 막기 위해 이 문장을 규칙에 추가한다.

### Topic 6개 — 작업 큐와 도메인 이벤트를 구분한다

| Topic | 종류 | Producer | Consumer |
|---|---|---|---|
| `SIMULATION_JOB_REQUESTED` | 작업 큐 | **Simulation A** | Simulation A·B |
| `FINANCIAL_SYNC_REQUESTED` | 작업 큐 | Financial `api` | Financial `batch` |
| `AI_EXPLANATION_REQUESTED` | 작업 큐 | Simulation A | AI Service (구현 제외) |
| `FINANCIAL_TWIN_UPDATED` | 도메인 이벤트 | Financial **`batch`** | Simulation A·B |
| `ANOMALY_DETECTED` | 도메인 이벤트 | Financial **`batch`** | Notification |
| `SCENARIO_RISK_CHANGED` | 도메인 이벤트 | Simulation A | Notification |

기존 `Topics.java` 주석의 "토픽을 늘리면 Consumer 가 두 토픽 사이의 순서를 맞춰야 한다" 는 **도메인 이벤트에만 해당하는 논거** 다. 작업 큐는 서로 순서 관계가 없으므로 늘려도 같은 문제가 생기지 않는다. `TRANSACTION_CLASSIFICATION_CORRECTED` 를 거부한 판단은 그대로 유효하다 — 그것은 도메인 이벤트였다.

파티션 3 · Key `businessId` 를 유지하므로 사업장별 순서 보장은 인스턴스 수와 무관하게 성립한다. 파티션 3 이면 Simulation Consumer 의 유효 병렬도가 3 이라 2대 확장에 충분하다. **파티션은 줄일 수 없으므로 건드리지 않는다.**

### Simulation B 는 선택 대상이다

배포 판정과 Health 집계가 이 사실을 표현할 수 있어야 한다. 못 하면 두 곳에서 정상 상태를 장애로 오판한다.

| 위치 | 현재 | 변경 |
|---|---|---|
| `deploy.sh` | `healthy 개수 -eq 9` | `-ge 11`. B 를 켜면 12 여도 통과 |
| `HealthAggregator` | 하나라도 DOWN 이면 전체 DOWN | optional 대상은 집계에서 제외 |

B 의 API 를 켜거나 Nginx upstream 에 등록하면 Gateway 를 우회하는 외부 진입점이 생겨 NFR-009 위반이다. **API OFF 와 host port 미개방을 함께 지킨다.**

### 개명은 rename-only 커밋으로 분리한다

`deploy.sh` 의 자동 롤백은 새 compose 파일로 구 SHA 를 띄운다. 개명 이후 새 compose 는 `gateway-api` 이미지를 참조하는데 개명 이전 SHA 에는 그 태그가 없어 `no such image` 로 롤백이 실패한다. `:166` 의 존재 확인이 구 이름이라 거짓 통과까지 한다.

**배포 전 준비**
1. 보관 중인 모든 태그에 새 이름을 alias 로 붙인다 (`docker tag`). `auth-service`·`financial-batch` 는 구 이미지가 없으므로 2번이 필수다
2. 개명 직전 커밋의 `docker-compose.prod.yml` 을 EC2 에 사본으로 보관하고, 롤백 시 그 파일을 쓴다
3. `:166` 에 가드를 추가해 개명 이전 태그로는 자동 롤백을 시도하지 않게 한다
4. `docker system prune -a` 를 하지 않는다 (롤백 대상 전멸)

## API 영향

HTTP 계약 변경 없음. 경로 상수(`/api/v1`, `/internal`)는 서비스명과 무관하다.

다만 **다른 팀원이 작성 중인 API 명세에 전달해야 할 사실** 이 있다.

| 항목 | 전달 내용 |
|---|---|
| Health 집계(`sys.md`) | 담당 서비스가 `Edge API` → `Gateway`, 집계 대상이 4개 → 6개(+선택 1). 현재 명세는 요구사항을 `Architecture v34` 로 인용하고 있다 |
| Sync Job(`sync.md`) | `POST /businesses/{id}/sync-jobs` 가 `FINANCIAL_SYNC_REQUESTED` 의 유일한 Producer 엔드포인트가 된다. 관련 이벤트 필드에 신규 토픽 명시 필요 |
| Job(`job.md`) | 담당 서비스 `Edge API` → `Gateway`. Job 접수 경로가 Gateway → Simulation A REST 로 한 홉 늘어난다 |
| Dashboard(`dash.md`) | 담당이 `Financial/Scenario` 로 되어 있어 `api`/`batch` 중 어느 쪽인지 명시 필요 |

## DB 영향

| 항목 | 변경 |
|---|---|
| 스키마 | **없음.** 4개 유지. 논리 스키마명 `simulation` 은 이미 v53 과 일치 |
| 테이블 | **없음** |
| 신규 Migration | **없음** |
| DB 계정 | `scenario_app` → **`simulation_app`** 개명. `financial_app` 은 `api`/`batch` 공용 |
| Flyway 실행 주체 | `financial`: `api` 프로파일만. `simulation`: Server A 만. 양쪽 활성 시 동시 기동에서 마이그레이션 락 경합 |
| `search_path`·`timezone` | `simulation_app` 으로 갱신 (`03-roles.sh`) |
| `SYNC_JOB` 쓰기 분리 | `api` 가 INSERT(`QUEUED`), `batch` 가 조건부 UPDATE(`RUNNING`→`SUCCEEDED`) |
| `OUTBOX_EVENT` | 스케줄러를 `batch` 프로파일만 활성화해 이중 발행 방지 |

## Event 영향

**Topic 4 → 6.** 위 핵심 설계의 표가 계약이다. `docs/event-contract.md` §2·§3·§5 를 함께 갱신한다.

| 변경 | 내용 |
|---|---|
| 신규 | `FINANCIAL_SYNC_REQUESTED` (FR-JOB-001 근거), `AI_EXPLANATION_REQUESTED` (v53 근거, 요구사항 근거 없음) |
| Producer 변경 | `SIMULATION_JOB_REQUESTED`: Edge → **Simulation A** |
| Producer 명시 | `financial` 도메인 이벤트 2개: Financial → Financial **`batch`** |
| Consumer Group | `scenario-twin-live` → `simulation-twin-live` |
| DLT | 자동 생성이므로 원본 6 + DLT 6 = **12개** |
| 멱등성 | 기존 `IdempotencyGuard` 유지. 신규 토픽 Consumer 는 구현 제외 범위라 이번에 만들지 않는다 |

`docs/event-contract.md` 에 발견된 기존 오류도 함께 고친다 — `ANOMALY_DETECTED` 의 근거를 `FR-ALERT-008` 로 적었으나 그 ID 는 "사용자별 임계값·쿨다운 편집"(Medium)이다. 올바른 근거는 `FR-ALERT-003`(Highest) 또는 `FR-TWIN-015`/`FR-TWIN-021` 이다.

`@KafkaListener(topics = "...")` 는 컴파일 상수만 받으므로 문자열 리터럴이 남는다(`SimulationJobListener`, `AnomalyEventListener`). 신규 Consumer 를 만들 때 `Topics` 상수와 어긋나지 않도록 이 함정을 주석으로 남긴다.

## 예외 상황

| 상황 | 처리 |
|---|---|
| nginx 가 `host not found in upstream` 으로 기동 실패 | compose 개명과 nginx conf 가 같은 커밋이 아니었다. 80/443 이 함께 죽으므로 즉시 원복 |
| 정상 배포가 300초 대기 후 자동 롤백 | `EXPECTED_CONTAINERS` 또는 `-eq`/`-ge` 를 고치지 않았다 |
| 자동 롤백이 `no such image` 로 실패 | 개명 이전 태그로 롤백을 시도했다. 보관한 구 compose 사본으로 수동 복구 |
| Simulation B 를 껐는데 전체 DOWN | optional 대상 처리가 빠졌다 |
| Producer 성공, Consumer 영구 대기 | 신규 토픽을 만들지 않고 배포했다. `auto.create.topics.enable=false` 이고 `deploy.sh` 는 토픽을 만들지 않는다 |
| Outbox 이벤트가 두 번 발행됨 | `api`·`batch` 양쪽에서 스케줄러가 돌았다. BR-019 위반 |
| 두 컨테이너가 동시에 Flyway 실행 | 마이그레이션 락 경합. 한쪽을 비활성화한다 |
| Consumer Group 개명 후 전체 이벤트 재처리 | `auto-offset-reset: earliest` 의 정상 동작이다. 멱등 가드가 있어 안전하고, 데이터가 없어 부하도 없다 |
| 모든 MR 이 CI 에서 빨간불 | `contract` job 의 openapi.json 경로를 고치지 않았다 |
| ArchUnit 이 통과하는데 경계 위반이 들어옴 | 금지 목록 문자열을 개명하지 않았다. **조용한 실패** 이므로 grep 으로 확인해야 한다 |
| Health 판정이 불안정 | 순차 probe 21초가 폴링 10초를 넘었다. 병렬화 또는 주기 상향 |

## 테스트 기준

### 정상 흐름

```bash
# 빌드 — 모듈 5개 (gateway-api, auth-service, financial-service, simulation-service, notification-service)
./gradlew clean build

# 개명 잔존 문자열 0건
grep -rn "com.ssafy.apseogage.edge\|com.ssafy.apseogage.scenario" --include="*.java" backend/ \
  | grep -v "/build/" | grep -v "/bin/"
grep -rn "edge-api\|scenario-service" --include="*.yml" --include="*.conf" --include="*.sh" \
  --include="*.gradle" --include="*.json" . | grep -v node_modules
# 두 명령 모두 출력 없어야 한다

# ArchUnit 이 실제로 검사하는지 (조용한 실패 방지)
./gradlew :gateway-api:test --tests '*ArchitectureRulesTest*'
./gradlew :simulation-service:test --tests '*ArchitectureRulesTest*'
grep -rn "com.ssafy.apseogage.gateway\|com.ssafy.apseogage.simulation" \
  backend/*/src/test/java --include="ArchitectureRulesTest.java"
# 5개 모듈이 서로를 금지하는 20개 문자열이 보여야 한다

# 상시 11 컨테이너
docker compose -f docker-compose.local.yml --profile all down -v
docker compose -f docker-compose.local.yml --profile all up -d
docker compose -f docker-compose.local.yml ps --format '{{.Name}} {{.Status}}' | wc -l

# 토픽 12개 (원본 6 + DLT 6)
docker exec -i apseogage-kafka bash < infra/kafka/create-topics.sh
docker exec apseogage-kafka /opt/kafka/bin/kafka-topics.sh \
  --bootstrap-server localhost:9092 --list | wc -l

# Health — Simulation B 꺼진 상태에서 UP 이어야 한다
curl -s localhost:8080/internal/health

# Simulation B 를 켜도 UP 이고 12개
docker compose -f docker-compose.local.yml --profile scale up -d
docker compose -f docker-compose.local.yml ps --format '{{.Name}}' | wc -l
curl -s localhost:8080/internal/health

# Flyway 실행 주체가 하나인지
docker compose -f docker-compose.local.yml logs financial-batch | grep -ci flyway   # 0
docker compose -f docker-compose.local.yml logs simulation-b | grep -ci flyway      # 0

# Outbox 스케줄러가 batch 에서만 도는지
docker compose -f docker-compose.local.yml logs financial-api | grep -ci "OutboxPublishScheduler"   # 0

# 배포 스크립트 문법과 판정 조건
bash -n infra/deploy.sh
grep -n "EXPECTED_CONTAINERS\|-ge\|-eq" infra/deploy.sh

# 프론트 계약 드리프트
cd frontend && npm run gen:api && git diff --exit-code src/api/schema.d.ts
```

### 실패 흐름

```bash
# Simulation B 의 API 가 외부에서 닿지 않아야 한다 (NFR-009)
curl -s -o /dev/null -w "%{http_code}\n" localhost:8086/api/v1/health   # 연결 실패
docker compose -f docker-compose.local.yml port simulation-b 8080       # 매핑 없음

# 내부 서비스가 public network 에 없어야 한다 (NFR-010)
docker inspect apseogage-auth-service --format '{{json .NetworkSettings.Networks}}' | grep -c public   # 0
docker inspect apseogage-financial-batch --format '{{json .NetworkSettings.Networks}}' | grep -c public # 0

# nginx 가 gateway-api 를 resolve 하는지
docker compose -f docker-compose.local.yml exec nginx nginx -t

# 컨테이너 10개(하나 정지) 에서 배포 판정이 실패해야 한다
docker compose -f docker-compose.local.yml stop notification-service
# deploy.sh 의 -ge 11 조건이 통과되지 않아야 한다
```

### 주요 Edge Case

| # | 케이스 | 기대 |
|---|---|---|
| 1 | 개명 후 ArchUnit 문자열 미갱신 | 위 grep 이 0건을 반환해 **탐지된다.** 테스트만으로는 잡히지 않음을 확인 |
| 2 | `--profile scale` 로 12개, Health 조회 | UP. `-eq` 라면 배포가 롤백됨을 대조 확인 |
| 3 | Simulation B 만 정지 | Health UP 유지 (optional 대상) |
| 4 | Notification 정지 | Health DOWN (필수 대상) |
| 5 | `create-topics.sh` 두 번 실행 | 멱등. 토픽 수 12 유지 |
| 6 | compose 개명 후 nginx conf 미갱신 | nginx 기동 실패. **같은 커밋이어야 하는 이유를 실증** |
| 7 | 개명 이전 태그로 롤백 시도 | 가드가 즉시 수동 개입을 요구한다. `no such image` 로 실패하지 않아야 한다 |
| 8 | Consumer Group 개명 후 재기동 | 전체 재처리가 일어나고 멱등 가드가 중복을 막는다 |

### 완료 판정

정상 흐름 명령이 전부 통과하고, 실패 흐름 4건이 의도대로 거부되며, Edge Case 1~7 을 재현해 기대 동작을 확인한다. `./gradlew clean build` 성공, GitLab CI 전 job green.

**작성할 수 없는 테스트와 사유**: EC2 실배포와 자동 롤백 실증은 SSH 접근이 없어 실행할 수 없다. `deploy.sh` 는 `bash -n` 문법 검사와 판정 조건 grep 까지만 검증하고, 실제 배포·롤백은 런북 절차 갱신 후 **사용자가 실행** 한다. Lag/CPU 기반 Scale-out 판단은 제외 범위이므로 테스트하지 않는다.

## 후속 조치 (이 Spec 범위 밖, 전달·별도 처리 필요)

1. **API 명세 작성자에게 전달** — 위 「API 영향」 표의 4건. 특히 `sys.md` 의 `Architecture v34` 인용과 Health 대상 개수
2. **`simulation.ai_structuring_session`** — 자연어 구조화용 테이블이 Flyway 에 이미 있다(`raw_utterance`, `NEEDS_CLARIFICATION` 등). 새 요구사항 명세에서 빠지면 DROP 마이그레이션이 필요하다. 명세 작성자에게 존재를 알려야 한다
3. **v53 문서 불일치 4건** — B&B 서술(사용자 결정은 완전탐색), Gateway `② Auth 연동` 문구(NFR-011 과 반대), `SIMULATION_JOB_REQUESTED` Producer 표기, `<title>` 의 `v54` 오타
4. **`docs/아키텍쳐.html`(v41) 처분** — 방치하면 정본 2개가 공존한다. 참고용 표기 또는 보관 파일명으로 분리
5. **`.claude/**` 가 git-tracked 가 아니다** — 하네스 규칙 변경이 팀에 전파되지 않는다. tracked 로 옮길지 결정 필요
6. **`AI_EXPLANATION_REQUESTED` 저장 경로 설계** — AI 가 Simulation Internal REST 로 콜백하고 그 지점에서 금액·날짜를 Engine 결과와 교차검증(NFR-005) 후 저장하는 계약
7. **`FR-AI-001`/`002`/`003` 인용 정리** — v1.5 정본에 존재하지 않는 ID 를 마이그레이션 주석·`ERD.sql`·`AI-경계-가이드.md`·`api-spec/endpoints/ai.md` 가 아직 인용한다
