# Simulation Job 영속 접수와 Outbox 실행 전환

작성일: 2026-09-09

Jira: 문서 업무 BE-042 = S15P21A308-269 / INF-009 = S15P21A308-255 (Sprint 2).
Jira 본문 대조는 커넥터 403으로 미완이며 설계 선행 조건이 아니다.

상태: 2026-09-09 사용자 승인 추천안 반영 + 같은 날 검토 보완(아래 `검토 보완` 절).
Backend 구현은 이 Spec과 [Kafka 실행 구조 Spec](2026-09-09-kafka-async-execution-structure.md)으로 나누어 진행한다.
상세 HTTP 계약: [Simulation Job 계약](../api-spec/simulation-job-contract.md).

근거 Requirement:
- FR-JOB-001
- FR-JOB-002
- FR-JOB-003
- FR-JOB-004
- FR-JOB-005
- FR-JOB-006
- FR-JOB-007
- FR-JOB-008
- NFR-003
- NFR-007
- NFR-016
- NFR-017
- NFR-018
- NFR-019
- NFR-020
- NFR-024
- BR-019
- BR-020
- BR-021
- BR-022

관련 API:
- SIM-01
- JOB-01
- JOB-02
- JOB-03
- JOB-04

관련 Event:
- SIMULATION_JOB_REQUESTED

이전 Spec:
- docs/specs/2026-09-07-deploy-topology-v53.md

요구사항과 차이:
- OQ-012에서 기존 Gateway Redis 선점·선응답·직접 Kafka 발행 경로를 폐기하고 Simulation 영속 접수 경로로 확정
- OQ-013 **미해결** — JOB-02 목록의 `progress` 백분율 필수와 "Simulation은 추정 백분율을 만들지 않는다"가 충돌한다.
  결정 전까지 Simulation 내부 목록 조회는 백분율을 반환하지 않고 `stage`·`processedCount`·`totalCount`만 제공한다.
- SIM-01의 `scenarioVersion`·`twinVersion`을 **필수로 승격**한다 (2026-09-09 사용자 결정).
  기존 계약은 `twinVersion`이 선택이고 미지정 시 서버가 "최신 확정"으로 해석했으나,
  그 해석은 Financial이 소유한 최신 Twin 조회를 접수 경로에 넣어 접수 가용성을 Financial에 묶는다.
  두 값은 `202` 응답의 필수 필드이므로 접수 시점에 확정돼야 한다.

API 변경 여부:
- 있음

Event Contract 변경 여부:
- 있음

## 목표

- 외부 접수 성공과 복원 가능한 Job 기록의 존재를 일치시킨다.
- Gateway의 DB 미보유 원칙을 유지하면서 Simulation이 Job과 이벤트 발행 책임을 함께 소유하게 한다.
- DB commit 후 Kafka가 일시 장애여도 접수된 Job을 잃지 않고 Outbox로 재발행할 수 있게 한다.
- Kafka Consumer는 공개 Job을 새로 만드는 접수자가 아니라 이미 영속 접수된 Job의 실행자가 되게 한다.

## 구현 범위

- Gateway의 기존 Redis 선점·`jobId` 생성·Kafka 직접 발행 경로를 Simulation 내부 접수 호출로 교체
- Simulation 소유 내부 접수 API와 DTO 추가
- Simulation Job에 요청 해시와 연산 범위 저장
- Job과 `SIMULATION_JOB_REQUESTED` Outbox를 같은 짧은 DB 트랜잭션으로 저장
- DB 복합 UNIQUE `(business_id, operation_scope, idempotency_key)`로 동시 중복 접수 중재
- 같은 키·같은 요청은 기존 canonical Job 반환, 같은 키·다른 요청은 `IDEMPOTENCY_KEY_REUSED`
- Simulation Outbox Publisher가 이벤트를 발행하고 A/B Consumer가 저장된 Job을 조회해 멱등 실행
- Job 조회에서 영속 기록이 없는 ID와 타 사업장 ID를 `404`로 처리
- requestId·jobId·eventId 연계 및 Outbox 발행 실패 상태·재시도 관측
- 기존 접수·조회·Consumer·Migration 테스트를 새 계약에 맞게 교체
- 접수 시 `scenarioVersion`·`twinVersion`을 필수로 받아 Job에 고정하고 요청 해시에 포함
- 사용자 재시도가 원본의 계산 입력·`scenarioVersion`·`twinVersion`을 그대로 복사
- Simulation 내부 진행 중 Job 목록 조회 (JOB-02의 Simulation 몫)
- 접수 응답에 `type`·`scenarioVersion`·`twinVersion`·`acceptedAt`·`reused` 포함 (Gateway가 SIM-01 Body를 구성할 수 있게)
- `X-Request-Id` 미전달 시 서버가 추적 ID를 생성 (NFR-024)

## 제외 범위

- 실제 Simulation·Optimization 계산 알고리즘 구현 또는 변경
- Kafka Topic 추가·삭제와 Envelope schemaVersion 변경
- Financial Sync와 AI 답변 Job의 접수 구조 일괄 전환
- Gateway의 DB 커넥션·JPA·Flyway 추가
- 외부 SIM-01의 계산 입력·결과 DTO 확정 및 `READY` 전환
- Retry 횟수·backoff·DLT 보관 기간의 별도 정책 변경
- `EDGE_PORT` 등 기존 운영 환경변수 rename
- **Gateway의 외부 HTTP 표면**(SIM-01·JOB-01~04 Controller) — Gateway에 JWT 검증·Ownership 판정 모듈이 아직 없다.
  이번 범위는 Gateway의 중계 계층(`SimulationJobAcceptor` + Internal REST Client)까지다.
- **`scenario_version_id` FK 해석** — Scenario 도메인이 미구현(빈 패키지)이라 공개 시나리오 ID·버전 번호를
  내부 PK로 바꿀 수 없다. 접수는 두 값을 그대로 보존하고, 존재하지 않는 시나리오 검증도 Scenario 도메인 몫이다.
- **"최신 확정 Twin 버전" 서버 해석** — Financial의 Twin Internal REST가 미구현이다.
  `scenarioVersion`·`twinVersion` 필수 승격으로 이번 범위에서는 필요하지 않다.
- Gateway 집계 JOB-02(financial·simulation·AI Job 통합 목록) — OQ-013 결정 후 진행한다.

## 핵심 설계

### 접수 흐름

```
Client
  → Gateway: SIM-01 + Authorization + Idempotency-Key
  → Gateway: JWT·Ownership·businessId/storeId·요청 형식 검증
  → Simulation: 내부 영속 접수 요청
  → Simulation DB Transaction:
       1. idempotency key + request hash 판정
       2. Simulation Job(QUEUED) 저장
       3. SIMULATION_JOB_REQUESTED Outbox(PENDING) 저장
  ← commit 성공 + canonical jobId
  ← Gateway: 최초 202 또는 동일 요청 재사용 200

Simulation Outbox Publisher → Kafka
Simulation A/B Consumer → 기존 Job 조회 → RUNNING → SUCCEEDED/FAILED
```

### 트랜잭션

- Job과 Outbox 저장은 하나의 Simulation DB 트랜잭션이다.
- Gateway → Simulation Internal REST 호출과 Kafka 발행을 DB 트랜잭션 안에 넣지 않는다.
- DB rollback·접속 실패·commit timeout으로 commit을 확인하지 못하면 Gateway는 성공 응답과 `jobId`를 반환하지 않는다.
- commit 후 Kafka 발행 실패는 Job과 Outbox를 `PENDING` 또는 추적 가능한 실패 상태로 남기고 Publisher가 재시도한다.

### 멱등성

- DB UNIQUE 범위는 `business_id + operation_scope + idempotency_key`다.
- 요청 본문은 정규화된 canonical representation으로 해시한다. JSON 필드 순서 등 의미 없는 차이가 다른 요청으로 판정되지 않아야 한다.
- 같은 키·같은 요청 해시: 기존 Job의 현재 상태와 canonical `jobId` 반환.
- 같은 키·다른 요청 해시: `409 IDEMPOTENCY_KEY_REUSED`, 새 Job·Outbox 없음.
- 동시 접수는 선조회가 아니라 DB UNIQUE 충돌 결과를 다시 조회해 단 하나의 Job으로 수렴한다.
- Redis는 조회 가속에만 사용할 수 있고 DB 판정을 대체하지 않는다.

### Consumer

- Consumer는 Event payload의 `jobId`로 이미 존재하는 Job을 조회하며 새 공개 `jobId`를 발급하지 않는다.
- at-least-once 전달을 전제로 같은 이벤트와 같은 Job을 중복 실행하지 않는다.
- A/B는 같은 Consumer Group을 사용하고, 애플리케이션 멱등성으로 재전달·재시작 경계를 방어한다.

## API 영향

- 외부 `SIM-01`의 Path·요청·성공 Body는 유지한다.
- 최초 접수는 영속 commit 후 `202 Accepted`와 `Location`, 동일 키·같은 본문은 기존 Job을 `200 OK`로 반환한다.
- 같은 키·다른 본문은 `409 IDEMPOTENCY_KEY_REUSED`다.
- 접수 장애·commit 확인 불가는 503 SIMULATION_INTAKE_UNAVAILABLE이며 같은 키·본문으로 복구한다. 입력 오류와 프로그램 오류를 일괄 503으로 바꾸지 않는다.
- 내부 접수는 POST /internal/simulation-jobs다. 기존 서비스 인증을 우선하고 없으면 짧은 수명의 서비스 JWT와 내부망 제한을 사용한다. DTO는 상세 HTTP 계약을 따른다.
- `JOB-01`은 영속 접수된 Job만 조회하고 미등록·타 사업장 ID를 `404 JOB_NOT_FOUND`로 처리한다.
- SIM-01 요청 Body의 `scenarioVersion`·`twinVersion`이 **필수**가 된다. 누락은 `400 VALIDATION_ERROR`다.
- 접수 성공 Body는 `jobId`·`type`·`status`·`scenarioVersion`·`twinVersion`·`acceptedAt`이다.
  내부 접수는 여기에 `reused`를 더해 Gateway가 202/200을 가르게 한다.
- `Location`은 `202`에만 붙인다 (API 공통규약 §7 — `201`·`202` 필수). 재사용 `200`에는 붙이지 않는다.
- `JOB-03`은 재시도 불가 상태를 `409 JOB_NOT_RETRYABLE`로 거부한다.
- `JOB-04`는 성공·실패가 먼저 확정된 Job을 `409 JOB_ALREADY_FINISHED`로 거부한다.
- `JOB-02`의 Simulation 몫은 진행 중(`QUEUED`·`RUNNING`) Job을 사업장 범위로 반환한다.
  백분율은 반환하지 않는다 (OQ-013 결정 전 방침).

## DB 영향

- `simulation` 스키마의 Job 저장 구조에 `operation_scope`, `request_hash`와 복합 UNIQUE가 필요하다.
- `SIMULATION_JOB_REQUESTED`를 담을 Simulation 소유 Outbox 저장 구조가 필요하다.
- 실제 기존 컬럼·테이블과 Migration 버전은 구현 착수 시 확인한다.
- 적용된 Flyway Migration은 수정하지 않고 새 Migration으로 추가한다.
- 접수가 고정한 `scenarioVersion`·`twinVersion`을 담을 컬럼이 필요하다.
  `scenario_version_id`(FK)와 **다른 컬럼**이다 — FK는 내부 PK를 가리키고 이 값들은 버전 번호다.
- 실행 워커의 `worker_id`·`attempt_no`·`lease_expires_at`, 취소의 `cancel_requested_at`·`cancelled_at`,
  재시도의 `retry_of_job_id`·`retryable`, 진행 정보의 `processed_count`·`total_count`가 필요하다.
- Gateway에는 DB 변경이 없다.

## Event 영향

- Topic 이름, Key(`businessId`), Envelope 필수 필드는 유지한다.
- Producer는 Gateway에서 **Simulation Outbox Publisher**로 확정한다.
- Consumer는 Simulation A/B이며 이벤트로 Job을 생성하지 않고 영속 Job을 실행한다.
- payload는 jobId, jobType, storeId, requestId다. 실행 입력·시나리오 버전·Twin 버전은 영속 Job에서 조회한다. 기존 DTO와 파괴적 변경 여부를 검증하고 필요한 버전 이행은 별도 계약으로 명시한다.

### 승인된 실행·복구 설계

- operationScope는 서버가 jobType에서 SIMULATION / OPTIMIZATION / REEVALUATION으로 결정한다.
- progress 단계는 PREPARING / CALCULATING / SAVING이다. 실제 처리 건수와 nullable totalCount, updatedAt을 제공한다.
- 사용자 재시도는 새 Job과 retryOfJobId, 원본 입력·Twin 버전을 보존한다. 시스템 복구는 같은 Job이다.
- QUEUED 취소는 즉시 200, RUNNING 취소는 요청 기록 후 202다. 결과 저장과 취소를 원자적으로 중재한다.
- A/B는 같은 Consumer Group에서 DB 조건부 갱신에 성공한 워커만 실행한다.
- Job에 workerId, 실행 시도 번호, leaseExpiresAt, cancelRequestedAt, retryOfJobId가 필요하다.
- heartbeat로 lease를 갱신하고 만료된 실행은 복구한다. 결과·진행률·heartbeat 갱신은 현재 실행 시도 번호로 검증하여 이전 워커의 쓰기를 거부한다.
- 장기 계산 중 DB 잠금을 유지하지 않는다. 복구 시 계산 자체가 반복될 수 있으나 최종 결과 확정은 한 번만 허용한다.
- lease/heartbeat 주기는 실행 시간 측정에 따른 운영 설정이며 설정 관계와 복구 테스트를 구현 시 검증한다.
- Sync·Import·AI Answer의 영속 접수 원칙은 공유하되 이번 상세 구현에서 제외한다.

### 추가 검증 기준

- 접수 응답 유실 후 같은 키 재요청은 같은 Job이며 scope가 다르면 독립 Job이다.
- 사용자 재시도 중복 요청은 새 Job 한 건, 원본 입력·Twin 버전 불변이다.
- 취소 우선/완료 우선 각각의 경합 결과 및 반복 취소 응답을 검증한다.
- 워커 lease 만료·복구 후 이전 워커 결과 저장과 heartbeat를 거부한다.
- 알 수 없는 totalCount를 백분율로 표시하지 않고 내부 오류를 사용자에게 노출하지 않는다.
- 서비스 JWT의 잘못된 서명·대상·만료를 거부하고 외부 내부 API 접근을 차단한다.

## 예외 상황

- DB 저장 실패 또는 commit 미확인: 접수 실패, 성공 응답·공개 Job ID 없음.
- DB commit 후 Gateway 응답 유실: 같은 키·같은 요청 재시도로 기존 Job ID 복원.
- DB commit 후 Kafka 장애: Job·Outbox 보존, 재발행 가능, 새 Job 생성 없음.
- 같은 키·다른 본문: `409 IDEMPOTENCY_KEY_REUSED`.
- Redis 초기화·TTL 만료: DB에서 기존 Job 복원.
- 같은 요청 동시 도착: DB UNIQUE로 Job과 Outbox 각각 하나.
- Kafka 중복 전달·Consumer 재시작: 기존 Job 중복 실행 없음.
- 미등록 또는 타 사업장 Job 조회: 정보 은닉을 위해 `404`.

## 테스트 기준

### 정상 흐름

- 최초 요청 후 Job과 Outbox가 같은 commit에 각각 한 건 생성되고 `202`의 `jobId`가 DB와 일치한다.
- Publisher 발행 후 A/B 중 하나가 기존 Job을 `RUNNING`으로 전이하고 결과를 저장한다.
- 같은 키·같은 본문 재요청은 `200`과 같은 canonical `jobId`를 반환한다.

### 실패 흐름

- Job 또는 Outbox 저장 예외·DB rollback·commit timeout에서는 성공 응답이 없다.
- commit 후 Kafka 발행 실패에도 Job과 Outbox가 남고 재시도 후 같은 이벤트가 발행된다.
- 같은 키·다른 본문은 `409`이며 Job·Outbox 건수가 증가하지 않는다.
- 미등록·타 사업장 Job ID는 `404`다.

### 주요 Edge Case

- Redis를 초기화한 뒤 동일 요청을 보내도 기존 DB Job ID를 반환한다.
- 동일 요청을 여러 스레드에서 동시에 접수해도 Job과 최초 Outbox는 각각 한 건이다.
- 같은 Kafka 메시지를 두 번 전달하거나 Consumer를 재시작해도 계산·결과가 중복되지 않는다.
- Gateway 장애로 최초 응답이 유실된 뒤 재요청해도 새 Job을 만들지 않는다.
- Simulation A/B를 함께 실행해도 한 Job을 동시에 중복 실행하지 않는다.

### 사용자 재시도 (FR-JOB-005)

- `FAILED` + `retryable=true`만 새 Job을 만들고 `retryOfJobId`로 원본을 연결한다.
- 재시도 Job의 계산 입력·`scenarioVersion`·`twinVersion`이 원본과 같다.
- 같은 재시도 키로 두 번 눌러도 새 Job은 한 건이다.
- `QUEUED`·`RUNNING`·`SUCCEEDED` 또는 `retryable=false`는 `409 JOB_NOT_RETRYABLE`이다.
- 타 사업장 원본은 `404`다.

### 취소 (FR-JOB-008)

- `QUEUED` 취소는 즉시 `CANCELLED` 확정이고 `cancelledAt`이 있다.
- `RUNNING` 취소는 `cancelRequestedAt`만 기록하고 `cancelledAt`은 아직 없다. 반복 요청도 같은 응답이다.
- 취소 요청이 먼저 확정되면 워커의 성공 확정이 거부되고 결과가 공개되지 않는다.
- 성공이 먼저 확정되면 취소는 `409 JOB_ALREADY_FINISHED`다.
- 이미 `CANCELLED`인 Job의 재요청은 현재 상태를 그대로 반환한다.

### 워커 lease 복구

- lease가 만료된 실행은 **같은 `jobId`로** 재큐되고 실행 요청 이벤트가 다시 발행된다.
- 복구 후 이전 실행 시도의 결과 저장·`heartbeat`·진행률 갱신이 모두 거부된다.
- 현재 실행 시도의 결과 확정은 성공하지만 **두 번째 확정은 거부**된다.
- 취소가 요청된 상태로 만료된 실행은 되살리지 않고 `CANCELLED`로 확정한다.

### 진행 정보 (FR-JOB-004)

- `QUEUED`의 `stage`는 `null`이다.
- `RUNNING`은 `stage`·`processedCount`·`updatedAt`을 제공하고 `totalCount`는 모르면 `null`이다.
- 어떤 응답에도 추정 백분율이 없다.
- `FAILED`는 `code`·사용자용 `message`·`retryable`을 제공하고 내부 예외·개인정보를 노출하지 않는다.
- 진행 중 Job 목록은 사업장 범위이며 타 사업장 Job이 섞이지 않는다.

## 검토 보완 (2026-09-09)

첫 작성본에서 빠져 있던 것을 이 개정에 반영했다. 이후 구현·리뷰는 이 절을 기준으로 대조한다.

| 항목 | 보완 내용 |
| --- | --- |
| JOB-02 | 관련 API·구현 범위에 추가. 미등록 ID를 `404`로 바꾼 결과 목록 조회 없이는 FR-JOB-004의 새로고침 복원이 불가능하다 |
| `twinVersion` 고정 시점 | 접수 시 고정으로 확정. `scenarioVersion`과 함께 SIM-01 필수 승격 |
| 접수 응답 Body | `type`·`scenarioVersion`·`twinVersion`·`acceptedAt`·`reused` 명시 |
| 에러 코드 | `JOB_NOT_FOUND`·`JOB_NOT_RETRYABLE`·`JOB_ALREADY_FINISHED`를 API 영향에 명시 |
| `Location` | `202`에만 붙이고 재사용 `200`에는 붙이지 않음을 명시 |
| 근거 Requirement | `FR-JOB-001`·`FR-JOB-002`·`BR-019`·`BR-020`·`NFR-019` 추가 |
| Gateway 외부 표면 | 제외 범위로 명시 (인증 인프라 부재) |
| `scenario_version_id` FK | 제외 범위로 명시 (Scenario 도메인 미구현) |
| Outbox Publisher 단일 기동 | [Kafka 실행 구조 Spec](2026-09-09-kafka-async-execution-structure.md)이 담당 |
| 테스트 기준 | 재시도·취소·lease·진행 정보를 `추가 검증 기준`에서 `테스트 기준` 절로 옮겨 완결 |
