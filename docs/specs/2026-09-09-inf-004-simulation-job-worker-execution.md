# Simulation Job Worker 실행·진행률·복구 (INF-004)

작성일: 2026-09-09

Jira: S15P21A308-254 (Sprint 2) — 문서 업무 INF-004.
Jira 본문은 커넥터 장애(403 `The app is not installed on this instance`)로 미대조.
`docs/요구사항 정의서.md` #work-inf-004를 정본으로 사용했으며, Jira에 추가 코멘트가 있으면 구현 착수 전 대조한다.

상태: 초안 — 팀원 확인 대기.

이 Spec은 **접수된 Job을 Worker가 실행하는 구간**만 다룬다. 접수·멱등성 계약은
[2026-09-09-durable-simulation-job-acceptance.md](2026-09-09-durable-simulation-job-acceptance.md),
Kafka 전달 구조는 [2026-09-09-kafka-async-execution-structure.md](2026-09-09-kafka-async-execution-structure.md),
사용자 대면 계약 상세는 [Simulation Job 상세 계약](../api-spec/simulation-job-contract.md)이 정본이다.
같은 내용을 여기서 다시 서술하지 않는다.

근거 Requirement:
- FR-JOB-001
- FR-JOB-002
- FR-JOB-003
- FR-JOB-004
- FR-JOB-005
- FR-JOB-006
- FR-JOB-007
- FR-JOB-008
- FR-RES-012
- FR-RES-021
- FR-OPT-002
- FR-OPT-009
- FR-OPT-010
- FR-SIM-001
- FR-SIM-002
- FR-SIM-003
- NFR-003
- NFR-007
- NFR-016
- NFR-020
- NFR-024
- BR-020

관련 API:
- JOB-01 · JOB-02 · JOB-03 · JOB-04
- SIM-01 · OPT-01 · RES-04

관련 Event:
- SIMULATION_JOB_REQUESTED

이전 Spec:
- docs/specs/2026-09-09-durable-simulation-job-acceptance.md
- docs/specs/2026-09-09-kafka-async-execution-structure.md

요구사항과 차이:
- 없음. 진행률 백분율 충돌은 `docs/open-questions.md` OQ-018로 확정됐고 FR-JOB-004에 반영돼 있다.
- OQ-017(`public_id` ULID 통일·`operation_scope`·`request_hash`)은 2026-09-09 `RESOLVED`이며 V2 Migration에 반영됐다.
- OQ-019(`REEVALUATION` 접수가 `scenario_version_id`를 채우지 못함)는 `OPEN`이다. **재평가 Job은 Scenario 도메인이 붙기 전까지 접수 자체가 불가능하다** — 이 Spec의 REEVALUATION 실행 경로는 그 이후에 검증할 수 있다.

API 변경 여부:
- 있음 — JOB-01·JOB-02에 `unit`·`updatedAt` 추가, `progress`·`phase` nullable 완화. OPT-01·RES-04에 실행 계약 연결.

Event Contract 변경 여부:
- 있음 — `docs/event-contract.md` §5에 INF-009/INF-004/BE-042 업무 경계를 명시. payload 스키마 변경 없음.

---

## 목표

접수되어 DB에 영속화된 Simulation 계열 Job을 **Worker가 안전하게 실행**하고,
진행 상태·취소·Timeout·장애 복구·결과 확정을 사용자와 운영자가 신뢰할 수 있게 만든다.

"실행이 시작됐는지, 어디까지 갔는지, 왜 실패했는지, 다시 해도 되는지"에 항상 답할 수 있어야 한다.

## 구현 범위

1. **Worker Coordinator** — Kafka Consumer가 넘긴 실행 신호로 DB에서 Job을 조건부 선점한다.
2. **동시 실행·우선순위 제어** — 사업장당 계산 Job 1개, 사용자 요청 우선, ACTIVE 자동 재평가 수렴.
3. **진행 정보 기록** — `phase` · `unit` · `processedCount` · `totalCount` · 갱신 시각.
4. **Heartbeat / Lease / 실행 시도 번호** — 죽은 Worker 복구와 이전 Worker의 늦은 쓰기 차단.
5. **Timeout** — Simulation·재평가 60초, Optimization 30초. 환경설정으로 분리.
6. **협력적 취소** — 안전한 확인 지점에서 중단하고 부분 결과를 공개하지 않는다.
7. **실패 분류** — 안정적인 오류 코드와 `retryable` 판정.
8. **결과 확정** — Result 저장과 `SUCCEEDED` 전이를 한 트랜잭션으로. ACTIVE/SAVED 반영 규칙.
9. **관측성** — 구조화 로그·메트릭·Liveness/Readiness.

## 제외 범위

- **Simulation 계산식과 Optimization 탐색 알고리즘 자체** — BE-021~023, BE-033, BE-035가 담당한다. 이 Spec은 그것을 *호출하고 감싸는* 실행 골격만 정의한다.
- **접수 API·요청 멱등성·Job DB 스키마 소유** — BE-042.
- **Kafka Topic·Outbox 발행·Consumer 수신·Retry/DLT** — INF-009.
- **편집기 PREVIEW** — 동기 처리이며 Worker를 거치지 않는다.
- **Sync·Import·AI 관련 Job** — 접수 원칙만 공유하고 실행 계약은 각 담당자가 정의한다.
- **운영 알람 임계값·장애 대응 자동화** — INF-006.
- **`public_id` UUID↔ULID 전환** — OQ-017 결정 사항.

## 핵심 설계

### 실행 경로

```
Kafka Consumer (INF-009)
  → 영속 Job 존재·권한 확인
  → Worker Coordinator 실행 신호
  → DB 조건부 선점 (QUEUED → RUNNING, attempt_no 증가)
  → 입력 Snapshot 로드 · Twin 1회 조회
  → Engine 실행 (진행률·heartbeat·취소 확인)
  → Result 저장 + SUCCEEDED 전이 (같은 트랜잭션)
```

**장기 Engine 호출을 Kafka poll thread에서 수행하지 않는다.** poll이 막히면 Consumer 재조정이
반복되고, 그때 Job은 이미 실행 중이므로 중복 실행과 rebalance storm이 동시에 발생한다.

### 선점과 동시성

- A/B는 같은 Consumer Group을 쓰고, 실행 권한은 **DB 조건부 갱신**이 결정한다. `QUEUED → RUNNING` 전이에 성공한 Worker만 실행한다.
- 사업장당 `RUNNING` 계산 Job은 최대 1개다. 서로 다른 사업장은 A/B에서 병렬 실행한다.
- 우선순위: ① 사용자 Simulation·Optimization ② SAVED 사용자 재평가 ③ ACTIVE 자동 재평가. 같은 우선순위는 `created_at` 순.
- ACTIVE 자동 재평가가 연속 도착하면: 실행 중 Job은 시작 Twin으로 완료하고, 이전 Twin의 `QUEUED` 자동 재평가는 `CANCELLED`로, 최신 Twin 대기 Job 하나만 남긴다. 같은 Twin 버전 이벤트는 멱등 처리한다.

### 입력 Snapshot 불변성 (BR-020, FR-JOB-007)

접수 시 고정한 Snapshot으로만 실행한다 — `scenarioVersion`, `twinVersion`, 기준 시점,
카드·실행 월·직접 입력 금액·효과 가정, Hard Constraint, SearchPolicy, 운영 목표·월별 보유 목표,
`simulationEngineVersion`, `forecastRuleVersion`, `inputSchemaVersion`, `requestHash`.

Twin은 `GET /internal/twins/{businessId}/versions/{twinVersion}`로 **Run당 한 번** 읽는다
(CLAUDE.md §6, `1 SimulationRun = 1 Twin Snapshot`). 후보마다 다시 읽지 않는다.
실행 중 최신 Twin이 생겨도 시작 버전으로 완료하고, 최신 계산은 **새 Job**이다.

### Lease 와 실행 시도 번호

| 항목 | 기본값 |
|---|---|
| Heartbeat 주기 | 10초 |
| Lease 유효시간 | 30초 |
| 전체 실행 시도 (최초 포함) | 3회 |
| Simulation·재평가 Timeout | 60초 |
| Optimization Timeout | 30초 |

- 시간 기준은 **DB 서버 시간**이다. Worker 로컬 시계를 신뢰하지 않는다.
- 결과·진행률·heartbeat 쓰기는 **현재 `attempt_no`와 일치할 때만** 반영한다. 멈췄다 살아난 이전 Worker의 늦은 쓰기는 거부된다.
- Lease가 만료되면 다른 Worker가 `attempt_no`를 증가시키고 복구한다. 계산 동안 DB Lock을 잡고 있지 않는다.
- 3회를 모두 소진하면 최종 `FAILED`다.

### 취소 (FR-JOB-008)

Java Thread 강제 종료를 쓰지 않는다. 계산 단계 사이에서 **협력적으로** 중단한다.

확인 지점: Twin 조회·입력 검증 전후 / Simulation 기간 계산 사이 / Optimization 후보·후보 묶음 사이 / 결과 저장 직전. 실행 중에는 최대 1초 간격으로 확인한다.

취소 요청과 결과 확정은 같은 Job 행에 대한 **조건부 갱신으로 중재**한다. 취소가 먼저면 성공 결과를 공개하지 않고, 완료가 먼저면 `409 JOB_ALREADY_FINISHED`다. 부분 계산 결과는 `resultRef`로 노출하지 않는다.

### 실패 분류

`retryable=true` — `TWIN_SERVICE_UNAVAILABLE` · `WORKER_INTERRUPTED` · `JOB_EXECUTION_TIMEOUT` · `RESULT_SAVE_FAILED`

`retryable=false` — `INVALID_JOB_INPUT` · `SNAPSHOT_NOT_FOUND` · `UNSUPPORTED_INPUT_VERSION` · `UNSUPPORTED_ENGINE_VERSION` · `ENGINE_EXECUTION_FAILED`

**유효 Optimization 후보 0건은 실패가 아니다.** `SUCCEEDED`로 끝나고 OPT-02가 `feasible: false`와 충돌 조건·평가 후보 수를 반환한다 (FR-OPT-010). 장애와 사업 결과를 같은 `FAILED`로 묶으면 프론트가 의미 없는 재시도 버튼을 띄운다.

Kafka·Outbox 발행 지연은 Job 실패로 바꾸지 않고 `QUEUED`를 유지한다.

### 결과 확정과 반영

- `SIMULATION`·`REEVALUATION` → `resultRef.type = SIMULATION_RESULT`, `OPTIMIZATION` → 기존 enum `OPTIMIZATION` (`docs/api-spec/common.md` §Job 결과 유형).
- Result 저장과 `SUCCEEDED` 전이는 **같은 트랜잭션**이다. 저장에 실패하면 성공으로 바꾸지 않는다. `jobId`당 최종 Result는 하나다. `CANCELLED`에는 `resultRef`가 없다.
- ACTIVE 재평가 성공 결과만 Dashboard 현재 적용 결과의 후보가 된다. 실행 중 ACTIVE가 해제됐거나 더 최신 Twin 결과가 이미 적용됐으면 **조건부 갱신으로 덮어쓰기를 막고** 이력으로만 보존한다.
- SAVED 재평가는 저장 당시 결과를 보존하고 최신 재평가 결과를 별도로 연결한다. SAVED를 자동 활성화하지 않는다 (FR-RES-012).

## API 영향

| API | 변경 |
|---|---|
| JOB-01 | `progress` 필수 → nullable, `phase` nullable, `unit`·`updatedAt` 추가. Simulation 계열 `phase` = `PREPARING`/`CALCULATING`/`SAVING` |
| JOB-02 | 같은 완화 + `content[].unit` 추가 |
| JOB-03 | 시스템 복구는 같은 `jobId` 유지. 사용자 재시도만 새 Job + `retryOfJobId` |
| JOB-04 | `QUEUED` 200 즉시 취소 / `RUNNING` 202 접수 후 확정 |
| OPT-01 | `unit=CANDIDATE`, 30초 Timeout, 후보 0건은 `SUCCEEDED` |
| RES-04 | `trigger` → Job `triggerType`. 조회 API는 Job을 만들지 않음 |
| SIM-01 | 변경 없음 (접수 계약은 이전 Spec에서 확정) |

`stage`라는 **새 필드를 만들지 않는다.** 계약 문서의 `stage`는 기존 `phase` 필드다 (OQ-018).

## DB 영향

스키마 소유자는 Simulation이다. 적용된 Migration은 수정하지 않고 새 버전으로 쌓는다.

현재 미커밋 초안 `V3__job_intake_identity_and_hash.sql` · `V4__job_lifecycle_lease_retry_cancel.sql`이
ERD baseline(`V1__init_simulation.sql`) 위에 이미 다음을 갖고 있다.

```
worker_id · attempt_no · lease_expires_at · processed_count · total_count
cancel_requested_at · cancelled_at · input(JSONB) · retry_of_job_id · retryable
scenario_public_id · scenario_version_no
ix_simulation_job_lease_recovery · ix_simulation_job_active
```

`V5__job_idempotency_key_mapping.sql`(2026-09-09 추가)이 키가 다른 중복 접수 병합을 완성했다 — BE-042 범위.

```
job_idempotency_key (business_id, operation_scope, idempotency_key) UNIQUE
                    -> canonical_job_id  (FK, ON DELETE CASCADE)
simulation_job_active_request_uq
  UNIQUE (business_id, operation_scope, request_hash) WHERE status IN ('QUEUED','RUNNING')
```

`V6__job_execution_progress_and_business_lock.sql`(2026-09-09 구현)이 나머지를 정리했다.

| 항목 | 결정 |
|---|---|
| `progress_percent` NULL 허용 | 완화했다 (OQ-018). Worker는 이 컬럼을 쓰지 않는다 — 진행은 `current_stage`·`unit`·`processed_count`·`total_count`로 표현한다 |
| `unit VARCHAR(20)` + CHECK | 추가했다. `PERIOD` / `CANDIDATE` / `RESULT` |
| 진행 정보 갱신 시각 | **별도 컬럼을 만들지 않는다.** 진행 갱신은 항상 `updated_at`을 함께 올리고, JOB-01의 `updatedAt`은 그 값이다. 두 시각이 갈라질 이유가 없다 |
| 사업장당 RUNNING 하나 | 부분 UNIQUE `simulation_job_one_running_per_business_uq (business_id) WHERE status='RUNNING'`. 조회로는 두 워커가 동시에 통과하므로 DB가 심판이다 |

결과 영속화는 V1 테이블을 그대로 쓴다 — `simulation_run`(1 Run = 1 Twin Snapshot, `twin_version_id` 값 복사)과 `simulation_result`. `simulation_timeline` 행은 이번 범위가 아니다(SIM-02 결과 상세가 필요할 때).
`simulation_result.risk_verdict` 값은 `SAFE` / `RESERVE_BREACH` / `CASH_GAP`이다 — V1에 CHECK가 없어 여기서 고정한다.

`docs/ERD.sql`에는 V3·V4·V5의 변경이 아직 반영되지 않았다. Migration과 ERD를 한 번에 동기화해야 한다 (OQ-017이 정한 관례).

## 구현 기록 (2026-09-09)

- **`@EnableScheduling`이 없었다.** Simulation의 Outbox Publisher·lease 복구 `@Scheduled`는 한 번도 돌지 않는 상태였다 — 접수는 되는데 `SIMULATION_JOB_REQUESTED`가 Kafka로 나가지 않았다. `common/config/SchedulingConfig`로 켰다 (Financial에는 원래 있었다).
- Consumer는 멱등 기록·존재 확인만 짧은 트랜잭션으로 commit하고, **그 밖에서** `SimulationJobWorker.dispatch()`로 신호만 보낸다. 선점·Engine·저장은 전용 풀(`sim-job-*`)에서 돈다.
- Timeout은 두 겹이다 — 확인 지점의 협력적 검사 + heartbeat 스레드의 강제 확정·인터럽트. Engine이 멈춰도 RUNNING에 영원히 남지 않는다.
- **OPTIMIZATION·REEVALUATION은 실행 경로가 아직 없다** (후보 엔진 BE-033/035, Scenario 도메인 OQ-019). Worker는 이를 `ENGINE_EXECUTION_FAILED`(retryable=false)로 확정한다 — QUEUED에 영원히 두거나 retryable로 표시해 프론트가 재시도 버튼을 띄우게 하는 것보다 낫다. 경로가 붙으면 이 분기를 제거한다.
- 기준일은 Twin `asOf`, 최소 유지 잔액은 `input.minimumReserve`(없으면 0원). 둘 다 SIM-01·FIN-I01 계약에 없는 값이라 Scenario/Store 설정이 붙을 때 정식 경로로 바꾼다.
- 검증: `./gradlew :simulation-service:test` — 203 tests, 0 failures. Worker 테스트 13건(정상·결정론·실패 4종·동시성 3종·취소·시도 소진).

## Event 영향

payload 스키마는 바뀌지 않는다 (`jobId`, `jobType`, `storeId`, `requestId`).
`triggerType`은 **Job DB에만** 저장하고 payload에 넣지 않는다 — Consumer는 영속 Job에서 읽으므로 중복이고, payload에 넣으면 두 값이 어긋날 여지가 생긴다.

`docs/event-contract.md` §5에 INF-009(전달) / INF-004(실행) / BE-042(접수·조회) 경계를 명시했다.

## 예외 상황

| 상황 | 처리 |
|---|---|
| Worker 프로세스 사망 | Lease 만료 → 다른 Worker가 `attempt_no`+1로 복구. 3회 초과 시 `FAILED` `WORKER_INTERRUPTED` |
| 멈췄던 이전 Worker가 뒤늦게 결과 저장 | `attempt_no` 불일치로 거부. 이미 확정된 결과를 덮지 않는다 |
| 취소와 완료가 동시 확정 | DB 조건부 갱신이 승자를 결정. 취소 승리 시 결과 미공개, 완료 승리 시 `409` |
| Financial 장애로 Twin 조회 실패 | `TWIN_SERVICE_UNAVAILABLE`(retryable). 다른 스키마를 직접 조회하지 않는다 |
| 고정 `twinVersion`이 존재하지 않음 | `SNAPSHOT_NOT_FOUND`(retryable 아님). 최신 Twin으로 몰래 대체하지 않는다 |
| Timeout 초과 | `JOB_EXECUTION_TIMEOUT`(retryable). 부분 결과 미공개 |
| 실행 중 ACTIVE 해제 | 결과는 이력으로 저장하되 현재 결과로 적용하지 않는다 |
| 더 최신 Twin 결과가 이미 적용됨 | 조건부 갱신으로 과거 결과의 덮어쓰기를 차단 |
| 연속 ACTIVE 재평가 | 실행 중 Job 보존, 대기 Job은 최신 Twin 하나로 수렴 |
| 같은 사업장에 계산 Job 2개 도착 | 하나만 `RUNNING`, 나머지는 `QUEUED` 대기 |

## 테스트 기준

**정상 흐름**
- 접수 → 선점 → `PREPARING`/`CALCULATING`/`SAVING` 진행 정보 노출 → `SUCCEEDED` + `resultRef`
- Optimization은 `unit=CANDIDATE`, Simulation·재평가는 `unit=PERIOD`, 저장은 `RESULT` 0/1 → 1/1
- `totalCount`를 모르는 단계에서 `progress`가 `null`이고 지어낸 값이 없다

**실패 흐름**
- Twin 조회 실패 → `TWIN_SERVICE_UNAVAILABLE`, `retryable=true`
- Timeout 초과 → `JOB_EXECUTION_TIMEOUT`, 부분 결과 미공개
- 재시도 불가 코드에 JOB-03 호출 → `409 JOB_NOT_RETRYABLE`
- 실행 시도 3회 소진 → 최종 `FAILED`, 자동 재실행 없음

**동시성·복구 (이 Spec의 핵심)**
- Worker 강제 종료 → Lease 만료 후 다른 Worker가 복구, `attempt_no` 증가, 결과 1건
- 이전 `attempt_no`로 결과·진행률 저장 시도 → 거부
- 같은 사업장 Job 2개 동시 도착 → `RUNNING` 1개
- 서로 다른 키·같은 요청 본문 동시 접수 → Job 1개, Outbox 1건, 두 키 모두 같은 `jobId` 복원
- 같은 Twin 버전 `TWIN_UPDATED` 중복 수신 → Job 1개
- 연속 Twin 갱신 → 실행 중 Job 완료 + 대기 Job 1개(최신 Twin)
- 취소와 완료 경합 → 최종 상태 하나, 부분 결과 미노출

**결정론**
- 같은 입력 Snapshot으로 복구 재실행 → 같은 결과 (`testing-verification` 골든 데이터셋 기준)

**관측성**
- 상태 전이 로그에 `requestId`·`jobId`·`eventId`·`workerId`·`attempt_no`·`durationMs`·`errorCode`가 있고 요청 원문·개인정보·Token이 없다
- 메트릭 label에 `jobId`·`businessId`·`requestId`가 없다
- Readiness가 DB·Kafka 연결과 Worker 수용 가능 여부를 반영한다

**실행 명령**

```
./gradlew :simulation-service:test --tests '*SimulationJob*'
./gradlew :simulation-service:test --tests '*Worker*'
./gradlew :gateway-api:test --tests '*SimulationJobAcceptance*'
```

Lease 만료·경합 테스트는 실제 시간을 기다리지 않도록 Timeout·Lease 값을 테스트 프로파일에서 축소한다 (`application-test.yml`).
