# Simulation Job 상세 계약

2026-09-09 사용자 승인. FR-JOB-003~008의 Simulation·Optimization·재평가·Backtest에 적용한다.
기능 구현 완료나 계산 DTO의 READY 전환을 의미하지 않는다.

## 내부 접수

`POST /internal/simulation-jobs`. 외부 공개 금지. Gateway가 사용자 인증과 Ownership을 확인하고 Simulation이 자원 관계와 입력을 검증한다.

| 위치 | 필드 | 계약 |
| --- | --- | --- |
| Header | Authorization | 기존 서비스 인증이 있으면 통일. 없으면 짧은 수명의 서비스 JWT로 Gateway 신원 검증. 서명·issuer·audience·만료 검증 및 내부망 접근 제한 |
| Header | Idempotency-Key | 필수. 동일 요청 복구 시 유지 |
| Header | X-Request-Id | Gateway가 전달하는 추적 ID |
| Body | businessId, storeId | 모든 작업의 필수 자원 식별자 |
| Body | scenarioId | SIMULATION·OPTIMIZATION·REEVALUATION에서 필수. BACKTEST에서는 없음 |
| Body | jobType | SIMULATION, OPTIMIZATION, REEVALUATION, BACKTEST |
| Body | scenarioVersion | SIMULATION·OPTIMIZATION·REEVALUATION의 고정 버전. BACKTEST에서는 없음 |
| Body | twinVersion | 기준 Twin 버전. 필수. 실행 중 Twin이 갱신돼도 이 버전으로 완료한다 (BR-020, FR-JOB-007) |
| Body | input | 작업 종류별 계산 입력. Simulation·Optimization·재평가는 고정 `baseDate`·`baseMonth`와 Gateway가 Auth/Core의 서버 소유 설정에서 확인한 `minimumReserveAmount`를 포함한다. BACKTEST는 `datasetType`, 조건부 `seedVersion`, `evaluationBaseMonth`를 포함하고 BT-01을 따른다. 임의 필드를 허용하지 않음 |
| Response | jobId, type, status, scenarioVersion, twinVersion, acceptedAt, reused | 최초 202/reused=false, 재사용 200/reused=true. `scenarioVersion`은 해당 작업에만 포함하며 Gateway는 외부 API 응답 Body를 구성한다 |

`scenarioVersion`·`twinVersion`은 Gateway가 만들어낼 수 없다 — 시나리오는 `simulation`, Twin은 `financial` 소유다.
SIM-01은 두 값을, BT-01은 `twinVersion`을 요청 Body로 받고 Gateway는 검증 후 그대로 중계한다.
서버가 "최신 확정"을 해석하지 않는다: 접수 경로에 Financial 조회를 넣으면 접수 가용성이 Financial에 묶인다.

`minimumReserveAmount`는 `core`의 사업장 설정이 원본이다. 외부 Client가 값을 지정하거나 Gateway가 캐시 miss를 0원으로 보정하지 않는다. Gateway는 Ownership 확인과 함께 Auth의 승인된 내부 계약으로 유효 값을 조회해 중계하고, Simulation은 접수 시 그 값을 불변 `input` Snapshot과 requestHash에 포함한다. 조회 실패·누락은 fail-closed이며 접수 성공이나 `jobId`를 반환하지 않는다. 구체적인 Auth 경로와 DTO는 `AUTH-I01` 소유자 검토 후 확정한다.

`scenario_version_id` FK 해석(공개 시나리오 ID + 버전 번호 → 내부 PK)은 Scenario 도메인 구현 시 연결한다.
그 전까지 접수는 공개 식별자와 버전 번호를 그대로 보존하며, 존재하지 않는 시나리오 검증은 Scenario 도메인이 담당한다.

서비스 JWT는 사용자 JWT와 구별한다. 키 발급·배포 설정은 구현 시 기존 인증 인프라와 연결하고 비밀을 문서에 기록하지 않는다.
Simulation이 operationScope를 jobType에서 결정한다. 클라이언트 지정 scope와 requestHash는 신뢰하지 않는다.
scope는 SIMULATION / OPTIMIZATION / REEVALUATION / BACKTEST다. 영속 요청 매핑은 `(businessId, operationScope, idempotencyKey)`를 UNIQUE로 갖고 requestHash와 canonicalJobId를 저장한다.
해시는 자원 ID·조건부 시나리오 버전·Twin 버전·작업 종류·계산 입력을 포함한 의미 있는 요청을 정규화하여 서버에서 계산한다. BACKTEST는 `datasetType`·`seedVersion`·`evaluationBaseMonth`·고정 9→3 계약도 포함한다. 추적 ID와 인증 토큰은 제외한다.
Job과 요청 해시, Outbox는 한 트랜잭션으로 저장하고 commit 확인 뒤에만 성공을 반환한다.

**카드 실행 조건 검증 (BE-034, 2026-09-14).** `scenarioId`가 있는 작업(SIMULATION·OPTIMIZATION·REEVALUATION)은
멱등 판정 이후·Job 저장 이전에 해당 `scenarioVersion`의 카드를 검사한다. 실행 월 미선택은 `422 INCOMPLETE_CARD_EXISTS`,
중복·형식 오류·허용 월 밖 배치는 `422 INVALID_EXECUTION_MONTHS`이며 Job·Outbox를 만들지 않는다. 기준월은 접수
시각의 달(`YearMonth.now()`)로 고정한다 — Twin 조회 없이 판정 가능한 범위로 좁힌 결정이며, 실행 시점(Worker)의
Twin `baseMonth`와 다를 수 있다. 실행 시점 재검증은 이 계약 범위가 아니다. jobType별 클라이언트 표기는
`sim.md`(SIM-01)·`card.md`(CARD-06)를 따른다.

### 키가 다른 실행 중 중복 요청

- 같은 키·같은 해시는 영속 요청 매핑의 canonical Job을 상태와 무관하게 반환한다.
- 같은 키·다른 해시는 `409 IDEMPOTENCY_KEY_REUSED`다.
- 새 키라도 `(businessId, operationScope, requestHash)`가 같은 `QUEUED` 또는 `RUNNING` Job이 있으면 새 Job·Outbox를 만들지 않고 새 키를 기존 canonical Job에 매핑한 뒤 `200 reused=true`로 반환한다.
- 해당 Job이 최종 상태면 새 키는 명시적인 새 실행으로 접수할 수 있다. 이미 매핑된 키의 재요청은 최종 상태 이후에도 원래 canonical Job을 반환한다.
- 서로 다른 키의 동시 요청은 활성 Job의 부분 UNIQUE `(businessId, operationScope, requestHash) WHERE status IN ('QUEUED','RUNNING')`와 충돌 후 재조회로 하나에 수렴한다.
- 최초 키와 병합된 모든 키를 복원하려면 Job 행의 단일 idempotencyKey만으로 구현하지 않고 별도 영속 요청 매핑을 사용한다.

## 장애 응답

Simulation 연결 실패·DB 장애·commit 확인 불가: `503 SIMULATION_INTAKE_UNAVAILABLE`.
사용자 메시지: “접수 여부를 확인하지 못했습니다. 다시 시도해 주세요.”
성공 Body나 jobId는 반환하지 않는다. DB commit 자체가 없었다고 단정하지 않는다.
Client는 기존 멱등 키와 동일 본문으로 재요청한다. 입력 오류와 프로그램 오류를 일괄 503으로 변환하지 않는다.
같은 키·다른 본문은 409 IDEMPOTENCY_KEY_REUSED다.

## JOB-01 진행 정보

Simulation 서비스 장기 Job progress는 stage, unit, processedCount, totalCount, updatedAt을 제공한다. 여기의 stage는 **새 필드가 아니라 JOB-01·JOB-02 응답의 기존 `phase` 필드**다 — 같은 개념의 필드를 두 개 만들지 않는다 (`docs/open-questions.md` OQ-018).
stage는 PREPARING → CALCULATING → SAVING이며 QUEUED 상태에서는 null이다.
PREPARING의 unit과 건수는 null이다. CALCULATING은 Simulation·재평가·Backtest에 PERIOD, Optimization에 CANDIDATE를 사용하고, SAVING은 RESULT 0/1을 사용한다. Backtest의 CALCULATING은 검증 월 3개를 기준으로 `processedCount=0~3`, `totalCount=3`이다.
processedCount는 해당 단계의 실제 처리 건수이며 totalCount는 알 수 없으면 null이다. `progress` 백분율은 같은 단위의 totalCount가 있을 때만 계산하며 그 외에는 null이다. 단계가 바뀌면 건수 기준도 바뀐다.
진행 정보는 최대 1초 또는 설정한 처리 묶음마다 갱신한다. 실패 정보는 error.code, error.message와 retryable로 표현하며 내부 예외·개인정보를 노출하지 않는다.
성공 결과의 위치는 기존 resultRef 계약을 유지한다.

## JOB-03 재시도

시스템 전달 재시도·워커 복구는 같은 jobId를 유지한다.
사용자 재시도는 FAILED이고 retryable=true인 경우에만 새 Job을 생성하고 retryOfJobId로 원본을 연결한다.
재시도 요청에도 Idempotency-Key를 적용하여 중복 클릭은 같은 새 Job으로 수렴한다.
재시도 대상 원본 jobId를 요청 해시에 포함한다. 원본 실행 입력과 고정 Twin 버전을 유지한다.
최신 데이터 계산은 새 실행 요청이다. 재시도 불가 상태는 409 JOB_NOT_RETRYABLE다.
사용자 재시도 Job과 Outbox도 같은 트랜잭션으로 저장한다.

## JOB-04 취소

QUEUED는 즉시 CANCELLED로 전이하고 200을 반환한다.
RUNNING은 cancelRequestedAt을 기록하고 202를 반환한다. 응답은 jobId, status=RUNNING, cancelRequestedAt이며 cancelledAt은 아직 없다.
워커가 확인 지점에서 중단한 뒤 CANCELLED로 확정하고 cancelledAt을 기록한다. 새 공개 상태값은 추가하지 않는다.
취소 요청 기록과 성공 결과 저장은 동일 Job에 대해 DB에서 원자적으로 중재한다.
취소 요청이 먼저 확정되면 성공 결과를 공개하지 않는다. 성공·실패가 먼저 확정되면 409 JOB_ALREADY_FINISHED다.
취소 대기 중 반복 요청은 202, 이미 CANCELLED인 요청은 200으로 현재 상태를 반환한다.
Client는 202 이후 JOB-01로 실제 취소 완료를 확인한다. 타 사업장·미등록 Job은 404다.

## INF-004 Worker 실행 계약

### 범위와 우선순위

- INF-004의 기존 실행 대상은 SIMULATION, OPTIMIZATION, REEVALUATION이다. REEVALUATION triggerType은 TWIN_UPDATED, USER_OPENED, USER_REQUESTED다. PREVIEW는 제외한다. BACKTEST 확장은 QA-009가 담당하며 INF-004 완료 범위에 소급 포함하지 않는다.
- Kafka Consumer는 메시지를 검증·멱등 수신하고 영속 Job을 Worker Coordinator에 전달한다. 장기 Engine 호출을 Kafka poll thread에서 수행하지 않는다.
- A/B는 DB 조건부 갱신으로 Job을 선점하고 사업장당 CALCULATING Job 하나만 허용한다. 서로 다른 사업장은 병렬 실행할 수 있다.
- 순서는 사용자 Simulation·Optimization, SAVED 사용자 재평가, ACTIVE 자동 재평가 순이며 같은 우선순위는 createdAt 순이다.
- ACTIVE 자동 재평가가 연속되면 실행 중 Job은 고정 Twin으로 완료한다. 이전 Twin의 QUEUED 자동 재평가 Job은 CANCELLED로 남기고 최신 Twin의 대기 Job 하나만 유지한다.

### 입력 Snapshot

접수 시 공통으로 businessId, storeId, twinVersion, jobType, simulationEngineVersion, forecastRuleVersion, inputSchemaVersion과 requestHash를 불변 Snapshot으로 저장한다. Simulation·Optimization·재평가는 scenarioId, scenarioVersion, baseDate/baseMonth, 서버 확인 `minimumReserveAmount`, 카드·실행 월·직접 입력 금액·효과 가정, Hard Constraint, SearchPolicy, 운영 목표·월별 보유 목표를 추가 저장한다. Backtest는 datasetType, seedVersion, evaluationBaseMonth, 고정 trainMonths=9/testMonths=3, Feature·모델·Benchmark·가정 버전을 추가 저장한다. Worker는 `GET /internal/twins/{businessId}/versions/{twinVersion}`로 정확한 Twin을 한 번 읽으며 다른 스키마를 직접 조회하지 않는다. 복구·사용자 재시도도 같은 Snapshot을 사용하고, `minimumReserveAmount` 누락을 0원으로 보정하지 않는다.

### Lease·Timeout·취소

- 기본값은 heartbeat 10초, lease 30초, 전체 실행 시도 최대 3회다. Simulation·재평가 timeout은 60초, Optimization은 **70초(탐색 60초 + 저장 유예 10초)**다 — 탐색이 Job 마감까지 다 쓰면 부분 결과(`BEST_SO_FAR`)를 저장할 시간이 남지 않아 Job 이 타임아웃으로 죽는다(2026-09-21). Backtest timeout은 별도 환경설정으로 분리하고 9→3 기준 실측 전 다른 작업의 값을 재사용하지 않는다.
- workerId, executionAttempt, leaseExpiresAt을 저장하고 DB 시간을 기준으로 갱신한다. 결과·진행률·heartbeat는 현재 executionAttempt와 일치할 때만 저장한다.
- Twin 조회·입력 검증 전후, Simulation 기간 사이, Optimization 후보 또는 후보 묶음 사이, 결과 저장 직전에 취소를 확인한다. 실행 중에는 최대 1초 간격으로 확인하며 부분 결과를 공개하지 않는다.
- Result 저장과 SUCCEEDED 전이는 같은 트랜잭션이다. 취소·완료·더 최신 결과 적용은 조건부 갱신으로 중재한다.

### 실패와 결과

| code | retryable | 조건 |
| --- | --- | --- |
| TWIN_SERVICE_UNAVAILABLE | true | Financial 일시 장애 |
| WORKER_INTERRUPTED | true | Worker 종료·Lease 복구 |
| JOB_EXECUTION_TIMEOUT | true | 실행 제한 초과 |
| RESULT_SAVE_FAILED | true | 결과 저장 일시 실패 |
| INVALID_JOB_INPUT | false | 고정 입력 오류 |
| SNAPSHOT_NOT_FOUND | false | 고정 Twin 버전 없음 |
| UNSUPPORTED_INPUT_VERSION | false | 입력 Schema 미지원 |
| UNSUPPORTED_ENGINE_VERSION | false | Engine 버전 미지원 |
| ENGINE_EXECUTION_FAILED | false | 재시도로 해결되지 않는 계산 오류 |

유효 Optimization 후보가 없으면 FAILED가 아니라 SUCCEEDED로 끝내고 OPT-02가 `feasible: false`와 충돌 조건·평가 후보 수를 반환한다 (FR-OPT-010). SIMULATION·REEVALUATION은 `SIMULATION_RESULT`, OPTIMIZATION은 `OPTIMIZATION`, BACKTEST는 `BACKTEST`를 resultRef.type으로 쓴다 (`common.md` §Job 결과 유형). Backtest 결과는 BT-02에서만 조회하며 성공 전 상태·실패 원인은 JOB-01을 사용한다. ACTIVE 최신 재평가만 Dashboard 현재 결과에 적용하고, SAVED·ACTIVE 해제·과거 Twin 결과는 기존 결과를 덮어쓰지 않는 이력으로 보존한다.

### 관측성

상태 전이 로그에는 requestId, jobId, eventId, businessId, storeId, jobType, triggerType, stage, workerId, executionAttempt, scenarioVersion, twinVersion, engineVersion, durationMs, errorCode를 포함한다. 요청 원문·카드 자유 입력·Token·개인정보·금융 원본은 기록하지 않는다. Queue/Running/가장 오래된 대기 시간/성공·실패·취소/단계별 시간/재시도/Lease 복구를 메트릭으로 제공하되 식별자를 메트릭 label로 쓰지 않는다. Liveness는 Worker loop, Readiness는 DB·Kafka 연결과 새 Job 처리 가능 여부를 구분한다.

## 적용 범위와 업무 연결

Sync·Import도 접수 성공 전에 복원 가능한 Job을 저장한다는 원칙을 공유한다. AI-11 챗봇은 동기·무저장이므로 Job·폴링·복원 대상에서 제외한다 (FR-JOB-001·003·004).
이번 상세 계약과 구현 대상은 Simulation 계열이며 다른 서비스의 접수·저장·실행 계약은 담당자와 별도로 정의한다.
문서 업무 ID INF-009(S15P21A308-255)는 Kafka/Outbox/Consumer 수신, BE-042(S15P21A308-269)는 접수/조회/멱등성/재시도/취소, INF-004(S15P21A308-254)는 Simulation·Optimization·재평가 Worker 실행, QA-009(S15P21A308-253)는 BACKTEST 접수 입력·실행·진행·결과에 연결한다.

INF-004의 실행 설계·DB 영향·테스트 기준은 [INF-004 Spec](../specs/2026-09-09-inf-004-simulation-job-worker-execution.md)에 있다.

## FE-013 공개 SIM/JOB adapter 보충 — REVIEW, 2026-09-17

Public SIM-01은 scenarioVersion/twinVersion을 명시하고 horizon12 전체 카드를 실행한다.
부분 includeCardIds는 현재 Worker 지원 전이므로 비어 있지 않으면 400이다.
Gateway가 Auth StoreView의 정확한 매장 override/상속 minimumReserveAmount를 확인해
내부 input.minimumReserve로 고정한다. 누락 금액을 0원 또는 사업장 기본값으로 대체하지 않는다.

먼저 `POST /internal/scenarios/{scenarioId}/simulation-replays`로 durable key를 조회한다.
body는 `{scenarioVersion,twinVersion,horizonMonths:12}`이며 Header는 인증된 numeric scope와
Idempotency-Key다. 일치한 publicOperation=SIM01 영수증은200, 없음204, 내용 충돌409다.
다른 requester/store는404다. 이 단계는 mutable StoreView/readiness/DRAFT 상태를 조회하지 않는다.
새 요청만 `/internal/scenarios/{scenarioId}/simulations`로 위 body와 확인한 minimumReserve를
보낸다. Simulation은 다시 replay를 확인한 뒤 작성자/현재 버전/활성 카드/readiness를 확인하고
기존 Job+Outbox 원자 접수 경로를 사용한다. 202/200은 실제 저장된 IntakeResponse다.

`GET /internal/public-simulation-jobs/{jobId}`는 private `{storeId,scenarioId,job:JobDetail}`이다.
SIMULATION은 requester user/business, REEVALUATION은 정확한 undeleted SAVED/ACTIVE/ARCHIVED
source scenario business/store로 제한한다. Gateway가 실제 store 접근권한을 추가 확인하고
public businessId/storeId/scenarioId를 붙인다. `/retry` POST는 store header까지 검사한 뒤 기존
재시도 서비스를 호출한다. 공개 JOB-01/03은 IMPORT/TWIN_BUILD의 JOB_NOT_FOUND 또는
SERVICE_UNAVAILABLE일 때 이 경로로 넘어간다(2026-09-18, S15P21A308-355 / INF-006-3 사용자 승인).
IMPORT 조회가 SERVICE_UNAVAILABLE이면 같은 Financial의 TWIN_BUILD를 다시 호출하지 않고
Simulation 소유를 확인한다. Simulation이 소유·매장 권한을 확인한 Job만 조회·재시도한다.
Financial이 일시 장애이고 Simulation에도 Job이 없으면 부재를 확정할 수 없으므로 503을 유지한다.
확인된 타 매장은 기존 404, 권한 오류는 원래 오류를 유지하며 다른 소유자로 넘기지 않는다.
재시도 POST 실행 오류에는 소유자 fallback을 적용하지 않는다. 공개 오류 원문·내부 PK는
반환하지 않는다. JOB-02는 이번 adapter에 추가하지 않았다.

### 2026-09-18 / INF-006-3 재평가 재시도 저장 보정

FR-JOB-005의 새 Job 재시도를 막던 basis UNIQUE는 Simulation V28에서 원본 Job만 대상으로 한다.
재시도는 동일 입력·버전과 `retryOfJobId`를 유지하며 기존 멱등 키 UNIQUE를 따른다.
일반 재평가의 같은 기준 재사용은 최신 재시도 Job까지 조회해 1건으로 반환한다.
원본 실패 Job과 저장 결과는 덮어쓰지 않는다. API URL·요청·응답 필드 변경은 없다.
