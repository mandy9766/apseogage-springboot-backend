# BE-041 · ACTIVE 전용 자동 재평가 (`FINANCIAL_TWIN_UPDATED` Consumer)

작성일: 2026-09-14

Jira: S15P21A308-289 (Sprint 3)

근거 Requirement:
- FR-RES-021 — MVP에서 ACTIVE 계획만 자동 재평가하고 SAVED는 일괄·일일 자동 재평가하지 않는다. ACTIVE는 `TWIN_UPDATED`, SAVED는 `USER_OPENED`·`USER_REQUESTED`로 구분한다. 실행 중 Job은 시작 Twin으로 완료하고 이전 Twin의 대기 중 자동 재평가는 취소해 최신 Twin 대기 Job 하나로 수렴한다
- FR-ALERT-001 — 신규 실제 데이터 반영 후 ACTIVE 시나리오를 자동 재평가한다. 같은 데이터 버전으로 중복 재평가하지 않는다
- FR-ALERT-002 — 판정·Cash Gap·최소 유지 잔액·최저 잔액의 유의미한 변화에 인앱 알림을 생성한다 (**이 Spec은 이벤트 발행까지. 알림 생성은 BE-045**)
- NFR-003 — 외부 거래·파일 행·Job 요청이 중복 반영되지 않아야 한다 (동일 요청 2회 후 결과 불변)
- NFR-024 — Simulation의 성공·실패를 추적해야 한다. `requestId`로 로그를 연결한다
- BR-019 — 같은 원본 이벤트와 데이터 버전은 한 번만 계산·알림 처리한다
- BR-037 — Dashboard는 ACTIVE 계획이 있으면 해당 최종 결과를 표시한다
- BR-048 — 신규 확정 Twin 데이터는 ACTIVE 계획만 자동 재평가한다. SAVED는 저장 당시 결과를 보존한다

관련 API:
- 없음 (신규·변경 공개 엔드포인트 없음). 내부적으로 `SimulationJobIntake`(`simulation-job-contract.md` §INF-004 내부 접수)를 **호출자**로서 재사용한다

관련 Event:
- `FINANCIAL_TWIN_UPDATED` (소비)
- `SCENARIO_RISK_CHANGED` (발행, Outbox)

이전 Spec:
- 없음 (BE-041 최초 Spec)
- 참조: `docs/specs/2026-09-10-simulation-result-persistence.md` · `docs/specs/2026-09-14-scenario-lifecycle-be043.md` · `docs/specs/2026-09-14-be033-auto-placement-candidate-search.md`

요구사항과 차이:
- OQ-048 `RESOLVED` (2026-09-14) — 이 Spec은 그 결정을 그대로 따른다. 발행측 제외, `FR-ALERT` 매핑 `001`·`002`로 축소, payload 생산자 정의, `Idempotency-Key = eventId`
- OQ-047 `RESOLVED` (2026-09-14) — 변화량 2지표 어휘와 완료 Job 재사용. 완료 Job 재사용 구현은 **BE-039 소유**이며 이 Spec은 그것에 의존한다
- OQ-019 — 워커 `REEVALUATION` 실행 분기. **미해소이며 이 Spec의 선행 게이트다** (§선행 게이트)

API 변경 여부:
- 없음

Event Contract 변경 여부:
- 없음 — `SCENARIO_RISK_CHANGED` payload는 OQ-048 반영으로 `docs/event-contract.md`에 **이미 신설돼 있다**. 이 Spec은 그 계약을 구현만 한다

---

## 선행 게이트 (구현 착수 전 확인)

이 작업은 선행이 형식이 아니라 **실제 기술적 의존**이다. 착수 전에 아래를 확인한다.

| # | 선행 | 현재 상태 | 없으면 무엇이 깨지나 |
|---|---|---|---|
| G-1 | **BE-039** — 워커 `REEVALUATION` 실행 분기 | **미구현.** `reevaluation/` 4개 패키지가 `.gitkeep`뿐이고 `SimulationJobWorker.run()`이 `SIMULATION`·`OPTIMIZATION` 외 jobType을 `ENGINE_EXECUTION_FAILED`로 던진다 | 접수한 자동 재평가 Job이 **전부 FAILED로 쌓인다.** §구현 범위 B(발행)가 붙을 지점 자체가 없다 |
| G-2 | **BE-039** — 완료 Job 재사용 (`simulation_job_reevaluation_basis_uq` 조회, OQ-047 결정 ③) | **미구현.** `SimulationJobIntake.resolveExisting(...)`이 키·requestHash로만 찾아 완료 Job을 놓치고 `IllegalStateException`을 던진다 | 같은 Twin 버전이 **다른 `eventId`로** 재발행되면 무한 재시도 → DLT (§예외 상황 4) |
| G-3 | **Financial 발행측** (김민서, BE-020 계열) — `FINANCIAL_TWIN_UPDATED` 발행 | **미구현.** `financial/batch`·`twin`·`anomaly`가 `.java` 0개, `financial_twin_version`에 INSERT하는 코드 없음 | 운영에서 이벤트가 영원히 오지 않는다. **검증은 테스트에서 이벤트를 직접 발행해 수행한다** (OQ-048 결정 ①) — 임시 트리거 API·스케줄러를 만들지 않는다 (CLAUDE.md §8) |
| G-4 | BE-042 — Job 멱등·lease·스윕 | **완료.** 재사용만 한다 | — |
| G-5 | BE-043 — 시나리오 ACTIVE 전환 | **완료.** `ScenarioLifecycleService` 활성화·해제 존재 | — |

**G-1·G-2가 열리기 전에는 §구현 범위 B를 시작하지 않는다.** A만 먼저 머지하면 실패 Job이 쌓이므로, A도 G-1과 같은 MR에 묶거나 G-1 이후에 낸다.

## 목표

Twin이 갱신됐을 때 **사용자가 아무것도 하지 않아도** ACTIVE 계획 하나가 최신 데이터로 다시 계산되고, 결과가 나빠졌다는 사실이 Notification으로 전달되게 한다.

BE-039(SAVED·요청형, HTTP 진입)와 같은 재평가지만 **진입·대상·우선순위·취소 규칙이 다르다.**

| 축 | BE-039 | **BE-041 (이 Spec)** |
|---|---|---|
| 진입 | HTTP `RES-04` | **Kafka `FINANCIAL_TWIN_UPDATED`** |
| `triggerType` | `USER_OPENED` · `USER_REQUESTED` | **`TWIN_UPDATED`** |
| 대상 | SAVED | **ACTIVE 최대 1개** |
| Worker 우선순위 | 2순위 | **3순위 (최하)** — `SimulationJobRepository:111-114` CASE 식에 슬롯이 이미 있다 |
| 이전 Job 취소 | 없음 | **이전 Twin의 `QUEUED` 자동 재평가 → `CANCELLED`** |
| `Idempotency-Key` | Gateway가 받은 헤더 | **Kafka `eventId`** |

## 구현 범위

### A. 접수 경로 (`FINANCIAL_TWIN_UPDATED` → REEVALUATION Job)

1. **`FinancialTwinUpdatedListener`** — `reevaluation/presentation/`. `@KafkaListener(topics = Topics.FINANCIAL_TWIN_UPDATED)`. 봉투 파싱만 하고 업무 판단을 하지 않는다. 파싱 실패는 `KafkaConsumerErrorConfig.describe(record)`를 붙여 `IllegalArgumentException`으로 던져 즉시 DLT로 보낸다 — `SimulationJobListener`와 같은 모양이다.

2. **`TwinUpdatedReevaluation`** — `reevaluation/application/`. 방어 순서는 `docs/event-contract.md` §4 고정 순서를 따른다.
   1. **Version Guard** — `envelope.isSupportedBy(EventEnvelope.CURRENT_SCHEMA_VERSION)`. 초과면 `UnsupportedSchemaVersionException` → 재시도 없이 DLT
   2. **멱등** — `IdempotencyGuard.claim(envelope, PROCESSOR, PROCESSOR_VERSION, Mode.LIVE)`. `PROCESSOR = "twin-updated-reevaluation"`, `PROCESSOR_VERSION = "1.0.0"`. **`SimulationJobExecutor`와 다른 `processor` 값**이라 같은 `eventId`를 두 Consumer가 각자 처리할 수 있다 (`ProcessedEvent` javadoc이 이 경우를 명시한다)
   3. **ACTIVE 조회** — 해당 `businessId`의 ACTIVE 시나리오 최대 1개. **없으면 정상 종료** (예외를 던지지 않는다 — ACTIVE가 없는 것은 정상 상태다)
   4. **이전 Twin 대기 Job 취소** — 아래 5번
   5. **Job 접수** — 아래 3번

3. **`triggerType='TWIN_UPDATED'`로 REEVALUATION Job 접수.** `SimulationJobIntake.accept(...)`를 그대로 쓴다. `IntakeCommand`는
   - `businessId` = 봉투, `storeId`·`twinVersion` = payload
   - `scenarioId` = ACTIVE 시나리오 `public_id`, `scenarioVersion` = 그 시나리오의 **현재 버전 번호**
   - `jobType = REEVALUATION`
   - `idempotencyKey` = **`envelope.eventId()` 문자열** (OQ-048 결정 ④)
   - `requestId` = `evt:{eventId}` — Gateway를 거치지 않아 추적 ID가 없으므로 이벤트 ID로 대체한다 (NFR-024 로그 상관관계 유지)
   - `input` = BE-039가 REEVALUATION 입력으로 정한 구조를 그대로 쓴다

4. **`SimulationJob.queued(...)`의 `triggerType` 하드코딩 제거.** 현재 `"USER_REQUESTED"` 리터럴이다(`SimulationJob.java:241-242`, 주석이 이미 "재평가의 `USER_OPENED`/`TWIN_UPDATED`는 그 경로가 붙을 때 넣는다"고 예고했다). 파라미터로 올리고 **기존 호출부는 `USER_REQUESTED`를 그대로 넘긴다** — 값이 바뀌는 호출부는 없다.

5. **이전 Twin의 `QUEUED` 자동 재평가를 `CANCELLED`로 남긴다** (FR-RES-021). `SimulationJobRepository`에 조건부 UPDATE를 신설한다.
   - 대상: `businessId` 일치 · `jobType='REEVALUATION'` · `triggerType='TWIN_UPDATED'` · `status='QUEUED'` · `twinVersionNo < 새 twinVersion`
   - `RUNNING`은 건드리지 않는다 — 실행 중 Job은 시작 Twin으로 완료한다 (BR-020, FR-RES-021)
   - 기존 `cancelQueued(...)`와 같은 조건부 UPDATE 방식이라 워커 `claimForRun`과 DB에서 중재된다

6. **`application-worker.yml:31` 주석 교정** — "`SIMULATION_JOB_REQUESTED` · `FINANCIAL_TWIN_UPDATED` 를 소비한다"가 이제 사실이 된다. 리스너가 없던 동안 이 주석이 거짓이었다는 점을 OQ-048이 지적했고 "BE-041 구현 시 함께 교정"으로 지정했다.

### B. 발행 경로 (`SCENARIO_RISK_CHANGED`)

7. **`ScenarioRiskChange`** — `reevaluation/domain/`. 이전 결과와 새 결과에서 세 지표를 읽어 변화 여부와 payload를 만드는 **순수 도메인 객체**. 프레임워크 의존 없음.

   | payload 필드 | 출처 |
   |---|---|
   | `verdict.before/.after` | `simulation_result.risk_verdict` (V1:376) |
   | `minimumMonthEndBalance.before/.after/.delta` | `simulation_result.minimum_month_end_balance` (V8) |
   | `cashGap.before/.after` | `simulation_result.first_cash_gap_month` (V8, `DATE` → `YYYY-MM`) |
   | `cashGap.change` | `NONE` \| `APPEARED` \| `RESOLVED` \| `MOVED` — OQ-047이 정의한 값 그대로 |
   | `previousResultId` · `currentResultId` | `simulation_result.public_id` |
   | `scenarioId` · `scenarioVersion` · `twinVersion` · `storeId` | 재평가 Job의 고정값 |
   | `changeReason` | **`FINANCIAL_TWIN_UPDATED` payload에서 받은 값을 그대로 전달.** Simulation이 만들지 않는다 |
   | `dedupKey` | `SCENARIO_RISK:{scenarioId}:twin{twinVersion}` |

   - **세 지표 중 하나라도 바뀐 경우에만 발행한다.** 전부 같으면 아무것도 하지 않는다
   - **`severity`를 싣지 않는다.** 임계값은 `FR-ALERT-010`으로 Notification 소유이고 사용자가 바꿀 수 있다 (`FR-ALERT-008`)

8. **`ScenarioRiskChangePublisher`** — `reevaluation/application/`. 재평가 결과 저장 트랜잭션 **안에서** `OutboxAppender.append(...)`를 호출한다. `OutboxAppender`는 `Propagation.MANDATORY`라 트랜잭션 밖 호출은 예외로 막힌다. 도메인 코드가 `KafkaTemplate`을 직접 부르지 않는다 (`docs/event-contract.md` §3 Producer 책임).

9. **워커 hook.** BE-039가 만드는 REEVALUATION 결과 저장 트랜잭션에서, `triggerType='TWIN_UPDATED'`일 때만 8번을 호출한다. **호출 한 줄이며 워커의 계산 로직을 바꾸지 않는다.**

10. **`processing_mode=REPLAY`면 발행하지 않는다** (`docs/event-contract.md` §Replay). 재평가 계산 자체는 수행한다 — 억제 대상은 알림뿐이다.

## 제외 범위

| 항목 | 소유 | 근거 |
|---|---|---|
| **`FINANCIAL_TWIN_UPDATED` 발행측** (`financial/batch`·`twin`·`anomaly`, `financial_twin_version` INSERT) | Financial — 김민서, BE-020 계열 | OQ-048 결정 ① |
| **임시 트리거 API·스케줄러** | 만들지 않는다 | 나중에 지울 구조다 (CLAUDE.md §8). 검증은 테스트에서 이벤트를 직접 발행 |
| **워커 `REEVALUATION` 실행 분기 · `REEVALUATED` 결과 저장 · `LATEST_REEVALUATION` 평가 행 · 완료 Job 재사용** | BE-039 | OQ-047 · OQ-019 |
| **Alert 생성·저장·읽음·Dedup/Cooldown·임계값·Push** (`FR-ALERT-003`~`011`) | BE-045 — 박재명 | OQ-048 결정 ②. 현재 notification-service `EventProcessor.handle()`은 카운터 증가가 전부이고 Alert 저장이 "Phase 5"로 유보돼 있다 |
| **`FR-ALERT-007` 자동 재평가 동의 확인** | Notification | `autoReevaluationEnabled`는 Notification 스키마 소유라 Simulation 직접 조회는 CLAUDE.md §6 위반이고 `NOTI-I01`~`I03`이 미작성이다. **재평가는 돌되 알림 억제는 Notification이 자기 스키마에서 판정한다** |
| **이상 변화 탐지 `ANOMALY_DETECTED` · `FR-TWIN-015` · `FR-TWIN-021`** | Financial Deterministic Anomaly · FE-019 | OQ-048 |
| **`DASH-01` 노출과 `changes` 배열** | 박재명 | OQ-046 계승. 계산 도메인은 BE-024가 이미 만들었고 남은 것은 조립·노출이다 |
| **SAVED 전체 순회 Scheduler** | MVP 제외 | FR-RES-021 |
| **DB Migration** | 없음 | 필요한 컬럼·인덱스가 V1·V8·V9에 전부 있다 |

## 핵심 설계

**1. 멱등성은 세 겹이다** (NFR-003 — 동일 요청 2회 후 결과 불변).

| 겹 | 키 | 막는 것 |
|---|---|---|
| Consumer | `(event_id, "twin-updated-reevaluation", "1.0.0")` | **같은 `eventId` 재전달** (at-least-once) |
| Job 접수 | `Idempotency-Key = eventId` → `job_idempotency_key_uq` | 같은 이벤트가 서로 다른 경로로 접수되는 경우 |
| DB 최종 | `simulation_job_reevaluation_basis_uq (business_id, scenario_version_id, twin_version_no, engine_version) WHERE job_type='REEVALUATION'` (V9) | **다른 `eventId`인데 같은 Twin 버전** — 발행측이 재발행했을 때 |

세 번째 겹이 BR-019("같은 데이터 버전은 한 번만 계산")의 실제 집행자다. 애플리케이션 조회만으로는 동시 접수를 막지 못한다.

**2. Kafka poll thread에서 Engine을 돌리지 않는다.** Consumer는 접수까지만 하고 실행은 Worker Coordinator가 한다 (`simulation-job-contract.md` §INF-004). `SimulationJobExecutor`가 이미 이 구조다.

**3. 멱등 기록 commit과 다음 단계의 순서.** `SimulationJobExecutor`가 쓰는 순서를 그대로 따른다 — 멱등 기록을 **짧은 트랜잭션으로 commit한 뒤** 그 밖에서 다음 단계를 진행한다. 반대로 하면 이후 예외가 기록만 풀어 재전달이 같은 Job을 두 번 만들려 든다.

**4. 취소와 실행의 경합은 DB가 중재한다.** 취소는 `status='QUEUED'`를 조건에 넣은 조건부 UPDATE이고, 워커의 `claimForRun`도 `QUEUED → RUNNING` 조건부 UPDATE다. 둘 중 하나만 이긴다. 애플리케이션에서 "조회 후 판단"하지 않는다.

**5. 발행은 결과 저장과 같은 트랜잭션이다.** 저장은 됐는데 Outbox가 없는 창을 만들지 않는다 (`docs/event-contract.md` §3). `OutboxAppender`의 `Propagation.MANDATORY`가 이 규칙을 런타임 예외로 강제한다.

**6. `changeReason`을 Simulation이 만들지 않는다.** 왜 Twin이 바뀌었는지는 Financial이 안다. 받은 값을 그대로 넘기면 책임이 생기지 않고, 값 목록이 정해지면 자동으로 채워진다.

**7. 새로 만드는 것을 최소로 한다** (CLAUDE.md §8, `ponytail`). 재사용하는 것: `IdempotencyGuard`·`ProcessedEvent`·`OutboxAppender`·`SimulationJobIntake`·`KafkaConsumerErrorConfig`·`EventEnvelope`·`Topics`·Worker 우선순위 CASE 식. **신규 클래스는 4개**(Listener · Reevaluation · Publisher · ScenarioRiskChange)이고 신규 테이블·컬럼·인덱스·환경변수·Topic은 **0개**다.

## API 영향

없음. 신규·변경 공개 엔드포인트가 없다. `SimulationJobIntake`는 기존 내부 접수 경로를 호출자로서 재사용할 뿐 계약이 바뀌지 않는다.

다만 이 Spec의 산출물이 화면에 닿으려면 `DASH-01`·`SCN-01`이 최신 재평가 결과를 내려줘야 하며, 두 API는 **박재명 소유**다 (OQ-046·OQ-047 §남은 협의).

## DB 영향

**Migration 없음.** 이미 있는 것을 쓴다.

| 객체 | 위치 | 쓰임 |
|---|---|---|
| `scenario_one_active_uq ON scenario(business_id) WHERE status='ACTIVE'` | V1:475 | ACTIVE 1개를 **DB가 강제한다.** 애플리케이션에서 "여러 개면 어떻게 하나"를 고민하지 않는다 |
| `simulation_job_reevaluation_basis_uq` | V9 | 같은 Twin 버전 중복 접수 차단 |
| `simulation_job_reevaluation_basis_ck` | V9 | REEVALUATION에 `scenario_version_id`·`twin_version_no`·`engine_version` 필수 |
| `processed_event(event_id, processor, processor_version)` | V1 | Consumer 멱등성 |
| `simulation_result.risk_verdict` / `minimum_month_end_balance` / `first_cash_gap_month` | V1:376 / V8:12-13 / V8:10 | payload 세 지표 |
| `simulation_job.trigger_type VARCHAR(30)` | V1:313 | `TWIN_UPDATED` 저장. **CHECK 제약이 없어** 값 추가에 Migration이 필요 없다 |

신규 조회 메서드: `JdbcScenarioRepository`에 `businessId`의 ACTIVE 시나리오 1건 조회(공개 ID · `storeId` · 현재 버전 번호). 현재 `status='ACTIVE'`를 다루는 프로덕션 코드는 `JdbcScenarioLifecycleRepository`의 **쓰기 2곳뿐**이고 조회가 없다.

## Event 영향

**계약 변경 없음.** 두 Topic 모두 `docs/event-contract.md`에 정의돼 있고 `SCENARIO_RISK_CHANGED` payload는 OQ-048 반영으로 이미 신설됐다.

| Topic | 방향 | 이 Spec이 하는 일 |
|---|---|---|
| `FINANCIAL_TWIN_UPDATED` | 소비 | **Consumer 신설.** 현재 Simulation의 리스너는 `SIMULATION_JOB_REQUESTED` 하나뿐이다 |
| `SCENARIO_RISK_CHANGED` | 발행 | **Producer 신설 (Outbox).** Notification `AnomalyEventListener`가 이미 이 토픽을 구독 중이라 소비측은 붙어 있다 |

- Key = `businessId` (`EventEnvelope.kafkaKey()`가 이미 그렇다). 바꾸지 않는다
- `schemaVersion = 1`. Version Guard는 `EventEnvelope.CURRENT_SCHEMA_VERSION` 기준
- Retry/DLT는 `KafkaConsumerErrorConfig` 기존 배선을 그대로 쓴다. Outbox 재시도 상한 5는 `OutboxPublisher` 기존 값
- **Live / Replay Consumer Group 분리는 이번에 만들지 않는다.** 현재 Replay 운영 경로가 없고 `processing_mode`로 알림 억제가 가능하다. 실제 Replay가 필요해질 때 분리한다

## 예외 상황

1. **ACTIVE 시나리오가 없다** → 정상 종료. 멱등 기록은 남긴다(같은 이벤트를 다시 뒤지지 않는다). 예외를 던지면 정상 상태가 DLT로 간다.
2. **payload에 `storeId`·`twinVersion`이 없다** → `IllegalArgumentException` → 즉시 DLT. 재시도해도 같은 결과다.
3. **`schemaVersion`이 미지원** → `UnsupportedSchemaVersionException` → 재시도 없이 DLT.
4. **같은 Twin 버전이 다른 `eventId`로 재발행** → `simulation_job_reevaluation_basis_uq` 충돌. **G-2(BE-039 완료 Job 재사용)가 열려 있어야 기존 Job으로 수렴한다.** 열리지 않은 상태에서는 `IllegalStateException` → 재시도 → DLT다. 이 Spec은 G-2에 의존하며 자체적으로 별도 예외 경로를 만들지 않는다 — 같은 문제의 해법을 두 벌 만들지 않는다.
5. **접수 중 카드 입력 검증 실패**(`SimulationJobIntake.rejectIfInvalidCardInputs`) → `BusinessException`. 자동 경로에는 응답받을 사용자가 없으므로 **Job을 만들지 않고 경고 로그를 남기고 종료한다.** 재시도해도 같은 결과라 DLT로 보내지 않는다.
6. **이전 결과가 없다**(최초 재평가) → `SCENARIO_RISK_CHANGED`를 발행하지 않는다. 비교 대상이 없으면 "변화"가 아니다.
7. **`processing_mode=REPLAY`** → 재평가는 하되 발행하지 않는다.
8. **Kafka는 살아 있는데 DB가 죽었다** → 멱등 기록 트랜잭션이 실패하고 기록도 함께 롤백된다. 재전달에서 다시 시도한다.
9. **Outbox 발행이 5회 실패** → `FAILED`로 남고 한 건 실패가 나머지를 막지 않는다 (`OutboxPublisher` 기존 동작). 알림이 안 갈 뿐 재평가 결과는 저장돼 있다.

## 테스트 기준

**정상 흐름**

| # | 검증 |
|---|---|
| T-1 | `FINANCIAL_TWIN_UPDATED` 1건 → ACTIVE 1개에 대해 `jobType=REEVALUATION`·`triggerType=TWIN_UPDATED`·`status=QUEUED` Job이 **정확히 1개** 생성된다 |
| T-2 | 같은 사업장의 SAVED 시나리오에는 Job이 생기지 않고 저장 당시 결과가 그대로 남는다 (BR-048) |
| T-3 | 세 지표 중 하나라도 바뀌면 `SCENARIO_RISK_CHANGED`가 `outbox_event`에 **결과 저장과 같은 트랜잭션으로** 적재되고, payload가 `event-contract.md` 표와 필드·타입까지 일치한다 |
| T-4 | `dedupKey`가 `SCENARIO_RISK:{scenarioId}:twin{twinVersion}` 형식이다 |
| T-5 | `changeReason`이 수신한 값 그대로 실린다. 없으면 `null` |
| T-6 | payload에 `severity`가 **없다** |

**실패·억제 흐름**

| # | 검증 |
|---|---|
| T-7 | 같은 `eventId` 2회 전달 → Job이 **1개**다 (`processed_event` 멱등) |
| T-8 | ACTIVE 없음 → Job 0개, 예외 없음, 멱등 기록은 남는다 |
| T-9 | 세 지표가 전부 동일 → `SCENARIO_RISK_CHANGED` **발행 없음** |
| T-10 | 이전 결과 없음(최초 재평가) → 발행 없음 |
| T-11 | `processing_mode=REPLAY` → 재평가는 수행, 발행 없음 |
| T-12 | `schemaVersion` 초과 → 재시도 없이 DLT |
| T-13 | payload 필수 필드 누락 → 즉시 DLT |

**Edge Case**

| # | 검증 |
|---|---|
| T-14 | twin 7 Job이 `QUEUED`인 상태에서 twin 8 이벤트 도착 → twin 7 Job이 `CANCELLED`, **대기 Job은 twin 8 하나만 남는다** (FR-RES-021) |
| T-15 | twin 7 Job이 `RUNNING`인 상태에서 twin 8 이벤트 도착 → **twin 7은 취소되지 않고** 시작 Twin으로 완료한다 (BR-020). twin 8은 `QUEUED`로 대기 |
| T-16 | 같은 `eventId` 동시 2건 → DB 제약에서 하나만 이기고 Job 1개로 수렴 |
| T-17 | 사용자 `SIMULATION` Job과 자동 재평가가 함께 대기 → 워커가 **사용자 Job을 먼저** 집는다 (`SimulationJobRepository:111-114` CASE 식) |
| T-18 | 카드 입력 검증 실패 → Job 0개, DLT로 가지 않고 경고 로그 |

**회귀**

| # | 검증 |
|---|---|
| T-19 | `SimulationJob.queued(...)` 시그니처 변경 후 기존 사용자 접수·재시도 Job의 `triggerType`이 여전히 `USER_REQUESTED`다 |
| T-20 | `SimulationJobWorkerTest.reevaluationNotYetSupported()` — BE-039가 실행 검증으로 교체한다. **이 Spec의 §구현 범위 B가 그 위에 올라간다** |

**실행 명령**

```bash
./gradlew :simulation-service:test --tests '*TwinUpdatedReevaluationTest'
./gradlew :simulation-service:test --tests '*ScenarioRiskChangePublisherTest'
./gradlew :simulation-service:test --tests '*FinancialTwinUpdatedRoundTripTest'
./gradlew :simulation-service:test --tests '*SimulationJobIntakeTest'
./gradlew :simulation-service:test --tests '*SimulationJobWorkerTest'
./gradlew :simulation-service:test
```

`FinancialTwinUpdatedRoundTripTest`는 Testcontainers로 실제 Kafka 왕복을 검증한다 — `financial/outbox/KafkaRoundTripTest`가 선례다. **발행측이 없으므로 테스트가 이벤트를 직접 발행한다** (OQ-048 결정 ①).

## 완료 판정

1. `FINANCIAL_TWIN_UPDATED` 한 건에 ACTIVE 1개만 자동 Job이 생성되고 SAVED는 명시적 `RES-04` 호출 전까지 저장 결과가 유지된다 (T-1 · T-2)
2. 위험도가 바뀐 경우에만 `SCENARIO_RISK_CHANGED`가 발행되고 payload가 계약과 일치한다 (T-3 · T-9)
3. 같은 `eventId` 재전달 시 Job이 중복 생성되지 않는다 (T-7)
4. 이전 Twin의 대기 자동 재평가가 취소되고 최신 Twin 대기 Job 하나로 수렴한다 (T-14 · T-15)
