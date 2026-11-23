# 9→3 Backtest 실행 및 예측 오차 지표 검증

작성일: 2026-09-09

Jira: S15P21A308-253 (Sprint 2) — 문서 업무 QA-009

상태: 2026-09-09 사용자 승인 추천안 반영. Backend 구현 전 팀 대조 필요.

근거 Requirement:
- FR-BT-004
- FR-BT-005
- FR-BT-006
- FR-BT-007
- FR-BT-008
- FR-JOB-003
- FR-JOB-004
- FR-JOB-006
- FR-JOB-007
- NFR-001
- NFR-004
- NFR-020
- NFR-021
- BR-020
- BR-023
- BR-030

관련 API:
- BT-01 · BT-02
- JOB-01 · JOB-02 · JOB-03 · JOB-04

관련 Event:
- SIMULATION_JOB_REQUESTED

이전 Spec:
- docs/specs/2026-09-09-durable-simulation-job-acceptance.md
- docs/specs/2026-09-09-kafka-async-execution-structure.md
- docs/specs/2026-09-09-inf-004-simulation-job-worker-execution.md

요구사항과 차이:
- 기존 Simulation Job 계약의 실행 종류를 `BACKTEST`로 확장하되 INF-004 완료 범위에는 소급하지 않는다.

API 변경 여부:
- 있음

Event Contract 변경 여부:
- 있음

## 목표

고정 데이터 버전과 평가 기준 월로 9개월 입력·3개월 검증 Holdout Backtest를 재현 가능하게 실행하고, 실제값·예측값·단순 기준 방법을 같은 기간에서 비교한다.

## 구현 범위

- BT-01 영속 비동기 접수와 `operationScope=BACKTEST`
- `datasetType=BUSINESS_HISTORY|SEED`, 고정 `twinVersion`, 조건부 `seedVersion`, 필수 `evaluationBaseMonth`
- 서버 고정 `trainMonths=9`, `testMonths=3`
- `SIMULATION_JOB_REQUESTED`의 `jobType=BACKTEST`
- A/B Consumer·DB 조건부 선점·Lease·executionAttempt·취소·재시도 재사용
- Backtest 전용 입력 Snapshot과 별도 timeout 설정
- 미래 정보 누수 차단
- 전체·예측 거리별 매출/비용/순현금흐름 MAE·WAPE와 종료 잔액 MAE
- PRIMARY `RECENT_3_MONTH_SAME_WEEKDAY_AVERAGE`, SECONDARY `PREVIOUS_MONTH_SAME_DAY`
- 월별 실제/예측과 구조화된 한계, 전체 재현 버전 저장·조회

## 제외 범위

- Rolling Origin과 3개월을 넘는 예측 거리 검증
- 고정 정확도 퍼센트를 배포 성공 기준으로 사용
- 새 Kafka Topic
- AI가 예측값·오차·한계를 계산하거나 수정하는 경로
- INF-003 Seed 파일 생성과 QA-003 Engine 골든 회귀 테스트

## 핵심 설계

### 기간과 데이터 고정

`evaluationBaseMonth`는 검증 첫 월이다. 해당 월 직전 9개월만 Feature·모델 선택·가정 입력으로 사용할 수 있고 이후 3개월은 평가에만 사용한다. 예를 들어 `2026-06`이면 학습은 `2025-09-01~2026-05-31`, 검증은 `2026-06-01~2026-08-31`이다. 서버 시계와 `LocalDate.now()`를 사용하지 않는다.

Request hash는 businessId, storeId, jobType, datasetType, twinVersion, seedVersion, evaluationBaseMonth, 고정 9/3, 입력·Feature·모델·예측 규칙·Benchmark·가정·Engine 버전을 정규화해 계산한다. 같은 키·본문은 기존 Job, 같은 키·다른 본문은 `IDEMPOTENCY_KEY_REUSED`, 키가 달라도 활성 상태의 같은 hash는 하나의 canonical Job으로 수렴한다.

### 실행과 동시성

Simulation Outbox가 기존 `SIMULATION_JOB_REQUESTED`를 발행한다. Payload 구조는 `jobId`, `jobType`, `storeId`, `requestId`로 유지하고 값에 `BACKTEST`를 추가한다. Consumer가 BACKTEST를 인식하는 버전을 먼저 배포한 뒤 Producer를 활성화한다.

A/B Worker는 기존 조건부 선점, workerId, executionAttempt, leaseExpiresAt, heartbeat를 재사용한다. CALCULATING 단계는 `unit=PERIOD`, `processedCount=0~3`, `totalCount=3`이다. 각 검증 월 완료 후 건수를 올리고 SAVING은 `RESULT 0/1`을 사용한다. 현재 executionAttempt와 다른 진행·결과 저장은 거부한다. Result 저장과 SUCCEEDED 전이는 같은 트랜잭션으로 확정한다.

### 지표

`MAE = sum(abs(actual-predicted))/sampleCount`, `WAPE = sum(abs(actual-predicted))/sum(abs(actual))`다. MAE는 마지막 단계에서 원 단위 `HALF_UP`, WAPE는 소수점 6자리로 산출한다. WAPE 분모가 0이면 null과 `{code: ZERO_ACTUAL_DENOMINATOR, message}`를 저장·반환한다. `balanceDiff = actualEndingBalance - predictedEndingBalance`다.

BT-02는 SUCCEEDED 결과만 반환한다. 그 밖의 상태는 `409 BACKTEST_NOT_COMPLETED`이며 실제 상태와 실패 원인은 JOB-01을 사용한다.

## API 영향

- BT-01: `baseDate`, `trainMonths`, `testMonths` 제거. 결정론적 데이터·평가 기준 필드 추가
- BT-01: 최초 202, canonical 재사용 200, 키 충돌 409, 접수 commit 미확인 503
- BT-02: 상태 필드 제거, 성공 결과만 200
- BT-02: 평가 방식·표본 수·예측 거리·전체/거리별 Metric·두 Benchmark·월별 전체 항목·버전·구조화된 한계 추가
- JOB-01·02: BACKTEST 진행 단계 `PREPARING→CALCULATING→SAVING`, `unit=PERIOD`

## DB 영향

기존 `simulation.backtest_run`, `simulation.backtest_timeline`, `simulation.simulation_job`을 사용한다. `backtest_timeline`의 실제/예측 매출·비용·순현금흐름·종료 잔액과 차이 컬럼을 사용한다.

현재 `backtest_run`에는 입력 Schema·Engine·예측 규칙·Benchmark 버전, 평가 방식·표본 수·예측 거리별 지표·구조화된 한계를 완전히 저장할 컬럼이 없다. 구현 시 적용된 Migration을 수정하지 않고 새 Flyway Migration으로 보완한다. 구체 컬럼·JSONB 경계와 인덱스는 구현 직전 DB Spec에서 확정하며, 이 문서 수정만으로 DB 반영 완료로 간주하지 않는다.

## Event 영향

- Topic 추가 없음
- `SIMULATION_JOB_REQUESTED.payload.jobType` 허용값에 `BACKTEST` 추가
- Payload 필드와 Envelope schemaVersion 유지
- Consumer 선배포 후 Producer 활성화
- 기존 Outbox·이벤트 멱등 키 `(event_id, processor, processor_version)` 유지

## 예외 상황

- 지원하지 않는 요청 필드·기간 조합: `400 VALIDATION_ERROR`
- 사업장·매장·Twin·Seed 버전이 없거나 소유하지 않음: `404`
- 12개월 미만: `422 INSUFFICIENT_DATA_PERIOD`, Job 생성 없음
- 영속 접수 commit 미확인: `503 SIMULATION_INTAKE_UNAVAILABLE`, 성공 Body 없음
- WAPE 분모 0: Job 성공, 해당 WAPE만 null과 사유
- 검증 구간 데이터 누수 탐지: 실행 실패, 결과 미공개
- 결과 저장과 취소 경합: 먼저 조건부 확정한 상태가 승리하고 부분 결과 미공개
- Worker 중단·Lease 만료: 같은 Job·Snapshot으로 재실행하되 최종 결과는 한 번만 확정

## 테스트 기준

- `evaluationBaseMonth`로 정확한 9개월/3개월 경계 생성
- 검증 구간 행을 변경해도 학습 Feature·모델 선택·가정이 바뀌지 않는 누수 차단 테스트
- 동일 입력·버전 2회 실행 결과 원 단위 동일
- MAE/WAPE/종료 잔액 MAE와 HALF_UP·소수점 6자리 검증
- 실제값 절댓값 합 0일 때 WAPE null·구조화 사유
- 월별 `balanceDiff` 부호 검증
- 두 Benchmark가 같은 실제값·평가 기간을 사용
- 같은 키·본문, 같은 키·다른 본문, 다른 키·활성 동일 본문의 멱등 접수
- `jobType=BACKTEST` 이벤트 중복 전달 시 Worker 실행 신호 한 번
- A/B 동시 선점, Lease 복구, 이전 executionAttempt 결과 거부
- QUEUED/RUNNING/FAILED/CANCELLED의 BT-02 조회는 409, JOB-01에서 실제 상태 확인
- 타 사업장 Job·Backtest 조회는 404
