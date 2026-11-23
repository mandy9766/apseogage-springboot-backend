# Kafka Producer·Consumer·비동기 실행 구조 구성 (INF-009)

작성일: 2026-09-09

Jira: S15P21A308-255 (Sprint 2) — 문서 업무 INF-009. 접수 상세는 BE-042 = S15P21A308-269.
Jira 본문은 커넥터 장애(403)로 미대조. `docs/요구사항 정의서.md` #work-inf-009를 정본으로 사용했으며, Jira에 추가 코멘트가 있으면 구현 착수 전 대조한다.

상태: 초안 — 팀원 확인 대기. Simulation Job 접수·실행 계약의 상세는
[2026-09-09-durable-simulation-job-acceptance.md](2026-09-09-durable-simulation-job-acceptance.md)와
[Simulation Job 계약](../api-spec/simulation-job-contract.md)이 정본이고,
이 Spec은 그 계약을 성립시키는 **서비스 공통 Kafka 실행 구조(인프라 구조)**를 정의한다. 두 문서를 중복 서술하지 않는다.

근거 Requirement:
- FR-JOB-001
- FR-JOB-002
- FR-JOB-003
- FR-JOB-005
- FR-JOB-006
- FR-JOB-007
- FR-JOB-008
- NFR-003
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
- SIM-01 (외부 계약 변경 없음 — 내부 접수 경로 전환만)
- JOB-01

관련 Event:
- SIMULATION_JOB_REQUESTED
- FINANCIAL_TWIN_UPDATED
- ANOMALY_DETECTED
- SCENARIO_RISK_CHANGED
- FINANCIAL_SYNC_REQUESTED (토픽만 — Producer/Consumer 구현 제외)
- AI_EXPLANATION_REQUESTED (토픽만 — Producer/Consumer 구현 제외)

이전 Spec:
- docs/specs/2026-09-09-durable-simulation-job-acceptance.md
- docs/specs/2026-09-07-deploy-topology-v53.md

요구사항과 차이:
- 없음 (OQ-009 Topic 6개, OQ-012 영속 접수 경로 — 둘 다 RESOLVED 결정을 그대로 따른다)

API 변경 여부:
- 없음 (외부 HTTP 계약은 이전 Spec에서 이미 확정 — 이 Spec은 계약을 바꾸지 않는다)

Event Contract 변경 여부:
- 없음 (Topic·Envelope·payload는 `docs/event-contract.md` 현행 그대로. Producer 소유자 이관은 이전 Spec에서 확정됨)

## 목표

- `SIMULATION_JOB_REQUESTED`의 발행 주체를 Gateway 직접 발행에서 **Simulation Outbox Publisher**로 이관하는 데 필요한 실행 구조를 만든다 (OQ-012).
- Simulation Consumer를 "이벤트로 Job을 생성하는 접수자"에서 "영속 Job을 조회해 실행하는 실행자"로 전환한다.
- 모든 Consumer(Simulation·Notification)에 동일한 방어 순서(Version Guard → 멱등 → 처리 → Retry/DLT)를 적용한다 (NFR-017, NFR-018, BR-021).
- INF-009 완료 기준 충족: Topic별 Producer·Consumer·Message Schema가 문서와 코드에서 일치하고, DB 실패 시 접수 실패 / commit 후 Kafka 실패 복구 / 중복 접수·중복 메시지 테스트가 통과한다.

## 구현 범위

### Simulation 서비스 (신설)
- Outbox 구조 이식: `OutboxEvent`(PENDING/PUBLISHED/FAILED) + `OutboxAppender`(`Propagation.MANDATORY`) + `OutboxPublisher` + 발행 스케줄러.
  Financial의 기존 구현([OutboxAppender.java](../../backend/financial-service/src/main/java/com/ssafy/apseogage/financial/outbox/application/OutboxAppender.java) 외)과 동일 계약: 재시도 상한 5 → `FAILED`, 발생 순서 발행, 트랜잭션 밖 적재 거부.
- `SimulationJobIntake`가 영속 Job·요청 해시와 같은 트랜잭션으로 `SIMULATION_JOB_REQUESTED` Outbox를 적재하도록 확장.
- `SimulationJobListener`를 실행자로 전환: payload의 `jobId`로 기존 Job을 조회하고 새 공개 Job을 만들지 않는다. DB 조건부 갱신(QUEUED→RUNNING)에 성공한 워커만 실행한다 (A/B 동일 Consumer Group).
- Consumer 멱등 테이블 `processed_event(event_id, processor, processor_version, processing_mode, processed_at)` + `UNIQUE(event_id, processor, processor_version)` 도입.

### Gateway
- `KafkaJobRequestSender`·직접 발행 경로 제거, `SimulationJobAcceptor`를 Simulation Internal REST(`POST /internal/simulation-jobs`) 중계로 교체. Gateway의 Kafka Producer 의존 제거.

### 공통
- `Topics.java` 4개 모듈(byte-identical) 동기화 유지 — 6개 Topic 상수 일치 검증.
- Topic 6개 존재 보장: 작업 큐 3(`SIMULATION_JOB_REQUESTED` 외 2개는 **토픽 생성만**, Producer/Consumer 미구현 유지) + 도메인 이벤트 3.
- Retry/DLT: 처리 실패 backoff 재시도 상한 후 `{topic}.DLT`, 파싱 실패·Version Guard 위반은 즉시 DLT, DLT 헤더에 원본 topic·partition·offset·예외. Notification의 `KafkaConsumerErrorConfig` 계약과 동일하게 Simulation에 적용.
- requestId·jobId·eventId 로그 연계 (NFR-024).

## 제외 범위

- Simulation·Optimization 계산 알고리즘 (INF-004/BE-02x 범위)
- `FINANCIAL_SYNC_REQUESTED`·`AI_EXPLANATION_REQUESTED`의 Producer/Consumer 구현 (토픽만)
- 접수 API의 idempotency 판정·취소·재시도·lease/heartbeat 상세 — 이전 Spec 정본 유지, 여기서 재정의하지 않음
- Topic 추가·삭제, Envelope `schemaVersion` 변경, Key(`businessId`) 변경
- Financial·Notification의 기존 구현 리팩터링 (계약 위반이 발견될 때만 별도 보고)
- Kafka 브로커 구성·파티션 수·Retention 변경 (`container-infra` 범위)
- Live/Replay Consumer Group 분리 구현 (P1 Replay에서)

## 핵심 설계

### 발행 — Transactional Outbox (NFR-020)
```
Simulation DB Transaction {
  SimulationJob(QUEUED) + request_hash 저장
  OutboxEvent(SIMULATION_JOB_REQUESTED, PENDING) 저장
}
→ commit 후 OutboxPublisher가 PENDING 조회 → Kafka 발행 → PUBLISHED
```
- DB 트랜잭션 안에서 Kafka를 직접 발행하지 않는다.
- commit 후 Kafka 장애: Job·Outbox 보존, Publisher 재시도로 복구. 재시도 상한 초과 시 `FAILED`로 남겨 관측 가능하게 한다 (NFR-016).
- Outbox 스케줄러의 이중 기동 금지: Simulation A/B 양쪽에서 Publisher가 돌면 이중 발행이므로, 발행 담당 인스턴스를 프로파일/설정으로 한정한다 (Financial의 `batch` 프로파일 한정과 동일 원칙). 중복 발행이 일어나도 Consumer 멱등으로 방어되지만 기본은 단일 Publisher다.

### 소비 — 방어 순서 고정
```
1. Version Guard  모르는 schemaVersion → 재시도 없이 DLT
2. 멱등           processed_event 존재 시 조용히 커밋 (예외 금지)
3. 실행           jobId로 영속 Job 조회 → 없으면 재시도 대상(접수 트랜잭션 지연 가능), 상한 후 DLT
                  QUEUED→RUNNING 조건부 갱신 실패(이미 실행 중/완료/취소) → 정상 종료
4. 실패           backoff 재시도 상한 → {topic}.DLT (원인·offset 헤더)
```
- at-least-once 전제. 같은 메시지 2회 전달·Consumer 재시작에도 계산·결과가 중복되지 않는다 (NFR-003, BR-019).
- 실행 중 Twin 갱신과 무관하게 Job 시작 시점 Twin 버전으로 완료한다 (BR-020, FR-JOB-007).
- Redis는 판정에 관여하지 않는다. 멱등·Job 상태의 System of Record는 PostgreSQL (BR-022, NFR-019/020).

### 상태값
Job 상태는 `QUEUED / RUNNING / SUCCEEDED / FAILED / CANCELLED`만 사용한다 (FR-JOB-002).

## API 영향

- 외부 계약 변경 없음. SIM-01 내부 경로가 Kafka 직접 발행 → Internal REST 영속 접수로 바뀌는 것은 이전 Spec에서 확정된 사항의 구현이다.
- JOB-01은 영속 Job만 조회한다 — 미등록 ID를 `QUEUED`로 추정하는 기존 Gateway 경로 제거.

## DB 영향

- `simulation` 스키마 신규: Outbox 테이블, `processed_event` 테이블, Job 테이블의 `request_hash`·`operation_scope`·복합 UNIQUE (이전 Spec 정의 준수).
- 새 Flyway Migration으로만 추가. 적용된 Migration 수정 금지.
- Gateway·다른 스키마 변경 없음.

## Event 영향

- 계약 변경 없음. `docs/event-contract.md` §2 소유자 표와 코드 일치가 이 작업의 결과물이다:
  `SIMULATION_JOB_REQUESTED` Producer = Simulation Outbox (Gateway 발행 코드 제거로 성립).
- Envelope 필수 필드(`eventId`, `eventType`, `occurredAt`, `businessId`, `schemaVersion`, `payload`)와 Key=`businessId` 유지.

## 예외 상황

- Job 또는 Outbox 저장 실패·rollback: 접수 실패, 이벤트 미발행, 공개 `jobId` 없음.
- commit 후 Kafka 장애: PENDING 보존 → 재발행. 상한 초과 → `FAILED` + 로그.
- 이벤트가 Job commit보다 먼저 도착할 수 없음(같은 트랜잭션)이나, 복제 지연 등으로 Consumer가 Job을 못 찾으면 재시도 후 DLT.
- 같은 이벤트 중복 전달: `processed_event`로 skip.
- 모르는 `schemaVersion`·파싱 불가: 즉시 DLT.
- A/B가 같은 Job에 동시 도달: 조건부 갱신 승자만 실행.
- Publisher 이중 기동으로 같은 Outbox 행이 2회 발행: Consumer 멱등으로 결과 불변.

## 테스트 기준

### 정상 흐름
- 접수 1회 → Job·Outbox 각 1건 동일 commit → Publisher 발행 → Consumer가 기존 Job을 RUNNING으로 전이 (E2E).
- `OutboxTest` 계약 재사용: commit→발행 / rollback→미발행 / 트랜잭션 밖 적재 거부 / 발생 순서 발행.
- `Topics.java` 4개 모듈 byte-identical 검증.

### 실패 흐름
- DB 저장 예외 시 이벤트 미발행·성공 응답 없음.
- Kafka down 상태에서 접수 → Job·Outbox 잔존 → 복구 후 발행 (재시도 상한→FAILED 포함).
- 파싱 실패·미지원 schemaVersion → 즉시 DLT, 헤더에 원인·offset.
- 처리 예외 반복 → backoff 상한 후 DLT.

### 주요 Edge Case
- 같은 메시지 2회 전달 / Consumer 재시작 후 재전달 → 실행·결과 1회 (processed_event skip).
- Simulation A/B 동시 기동에서 한 Job 중복 실행 없음 (조건부 갱신).
- payload의 `jobId`가 DB에 없는 이벤트 → 새 Job 미생성, 재시도 후 DLT.
- Redis flush 후에도 멱등 판정·Job 조회가 DB 기준으로 동작.
