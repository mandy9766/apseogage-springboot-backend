# FR-JOB — 비동기 작업

2026-09-16 BE-020 사용자 승인 보완: 수동 TWIN_BUILD는 Financial 전용 영속 Job과 Outbox를
원자 접수하고, 재전달·복구·명시적 실패 재시도에 같은 Twin 생성 키를 사용한다. 성공은 Snapshot
저장 완료이며 시뮬레이션 준비 완료와 다르다. 모르는 진행률은 null이고 조회는 작업을 만들지 않는다.
기존 IMPORT·Simulation Job의 소유권·동작을 대체하지 않는다. 취소 기능 신규 구현은 제외하며
[TWIN_BUILD 공개 변형](../api-spec/twin-public-partial.md#3-job-0103-twin_build-변형)을 따른다.

2026-09-14 S15P21A308-240 / BE-009 사용자 승인 보완: IMPORT는 Financial의 영속 `sync_job`과
Outbox를 같은 트랜잭션으로 접수한다. 처리 단위는 ROW, 단계는 PREPARING/SAVING/COMPLETED이며
원본·명세·결과·Job 완료와 processed_event 저장 이후에만 성공으로 표시한다. 저장 완료는 현금흐름
반영과 구분한다. 실패 재시도는 같은 파일·해석·오류 행 정책으로 새 Job을 만들고 원본 Job을 보존한다
(FR-JOB-003~006). [Import 저장·완료 계약](../specs/2026-09-14-delivery-statement-storage-contract-be009.md).

2026-09-09 확정 보완: 모든 장기 Job은 접수 성공 전에 복원 가능한 영속 기록을 확보한다. Sync·Import의 서비스별 상세 전환은 별도 계약으로 진행한다. AI-11 챗봇은 동기·무저장이므로 Job·폴링·복원 대상이 아니다.
FR-JOB-004의 Simulation 진행 정보는 PREPARING / CALCULATING / SAVING, unit, processedCount, nullable totalCount, updatedAt이다. QUEUED의 stage는 null이며 실제 totalCount가 있을 때만 백분율을 계산한다. 실패는 code·사용자용 message·retryable로 표현한다.
FR-JOB-003·006의 내부 접수·scope·503 및 FR-JOB-005·008의 상세 응답은 [Simulation Job 계약](../api-spec/simulation-job-contract.md)을 따른다.

> ID 접두사: `FR-JOB` · 요구사항 수: 9 · 기준 버전: v1.5

이 문서는 비동기 작업 영역의 기능 요구사항 정본이다. 공통 관리 규칙은 [Requirements 안내](README.md)를 따른다.

<!-- GENERATED_RELATED_WORK_ITEMS_START -->
## 관련 구현 업무

아래 업무를 선택하면 통합 요구사항 정의서의 상세 동작·예외·완료 기준으로 이동한다.

<details>
<summary>관련 구현 업무 6건 보기</summary>

| 업무 ID | 업무명 | 담당자 | 우선순위 | 연결 요구사항 |
| --- | --- | --- | --- | --- |
| [BE-003](../요구사항%20정의서.md#work-be-003) | 데이터 소스 등록·연결 요약·상태·재시도 API 구현 | 김민서 | Highest | FR-JOB-009 |
| [BE-042](../요구사항%20정의서.md#work-be-042) | 공통 비동기 Job 상태·재시도·멱등성 API 구현 | 최태선 | High | FR-JOB-001, FR-JOB-002, FR-JOB-003, FR-JOB-004, FR-JOB-005, FR-JOB-006, FR-JOB-007, FR-JOB-008, FR-JOB-009 |
| [FE-020](../요구사항%20정의서.md#work-fe-020) | Initial Sync·Simulation·SAVED 재평가 Job 상태 UI 구현 | 박재명 | High | FR-JOB-001, FR-JOB-002, FR-JOB-003, FR-JOB-004, FR-JOB-005, FR-JOB-006, FR-JOB-007, FR-JOB-008, FR-JOB-009 |
| [INF-004](../요구사항%20정의서.md#work-inf-004) | 장기 Simulation·Optimization·재평가 비동기 Job 구성 | 최태선 | High | FR-JOB-001, FR-JOB-002, FR-JOB-003, FR-JOB-004, FR-JOB-005, FR-JOB-006, FR-JOB-007, FR-JOB-008 |
| [INF-009](../요구사항%20정의서.md#work-inf-009) | Kafka Producer·Consumer·비동기 실행 구조 구성 | 최태선 | High | FR-JOB-001, FR-JOB-002, FR-JOB-003, FR-JOB-004, FR-JOB-005, FR-JOB-006, FR-JOB-007, FR-JOB-008 |
| [QA-009](../요구사항%20정의서.md#work-qa-009) | 9→3 백테스트 실행 및 예측 오차 지표 검증 | 최태선 | High | FR-JOB-003, FR-JOB-004, FR-JOB-006, FR-JOB-007 |

</details>
<!-- GENERATED_RELATED_WORK_ITEMS_END -->

| ID | 요구사항 | 인수 조건 | 우선순위 |
| --- | --- | --- | --- |
| FR-JOB-001 | 동기화·Import, 장기 Simulation·Optimization·ACTIVE 자동 재평가·SAVED 사용자 재평가는 비동기 Job으로 식별해야 한다. | Simulation 계열은 `SIMULATION`, `OPTIMIZATION`, `REEVALUATION`, `BACKTEST` 유형과 `USER_REQUESTED`, `USER_OPENED`, `TWIN_UPDATED` trigger를 구분한다. `BACKTEST`는 [이벤트 계약](../event-contract.md) 2026-09-09 승인이 jobType 도메인에 포함한 값이며 이 인수 조건이 3개만 열거하던 불일치를 해소한 것이다. 각 장기 요청에 `jobId`와 `requestId`가 존재하고 편집기 PREVIEW와 구분된다. 동기 응답하는 챗봇 AI-11은 Job을 생성하지 않는다. | Highest |
| FR-JOB-002 | Job 상태를 `QUEUED`, `RUNNING`, `SUCCEEDED`, `FAILED`, `CANCELLED`로 구분해야 한다. | API·DB·화면이 같은 상태값을 사용한다. | Highest |
| FR-JOB-003 | 장기 Simulation·Optimization·재평가 접수 시 계산 완료를 기다리지 않고 Job 식별자를 반환해야 한다. | Simulation 계열 요청은 Simulation 서비스가 영속 Job·요청 해시·Outbox를 같은 DB 트랜잭션으로 commit한 뒤에만 Gateway가 최초 `202`와 `jobId`를 반환한다. Client는 Polling 또는 SSE로 진행 상황과 최종 결과 위치를 확인한다. 챗봇 AI-11의 답변은 같은 HTTP 요청의 동기 응답으로 받으며 Job 조회·폴링 대상에 포함하지 않는다. | Highest |
| FR-JOB-004 | Client는 진행 단계·처리 단위·처리 수·실패 원인을 표시해야 한다. | Simulation 계열은 `PREPARING`, `CALCULATING`, `SAVING`과 `PERIOD`, `CANDIDATE`, `RESULT` 단위를 사용한다. 전체 수를 아는 경우에만 백분율을 계산하고 새로고침 후에도 진행 중 Job을 복원한다. 미등록·타 사업장 `jobId`는 `404`다. 완료 결과는 JOB-01의 `resultRef`로 조회한다. 챗봇 대화·답변은 이 복원 대상이 아니며 새로고침·화면 이탈 시 사라진다. | Highest |
| FR-JOB-005 | 실패 Job은 안전한 경우 재시도할 수 있어야 한다. | Simulation 계열 시스템 복구는 같은 Job을 유지한다. 사용자 재시도는 FAILED 및 retryable=true일 때 새 Job과 retryOfJobId를 생성하며 원본 입력·Twin 버전을 유지한다. 재시도 요청도 멱등 처리하여 중복 결과를 만들지 않는다. | Highest |
| FR-JOB-006 | 동일 논리 요청은 중복 실행하지 않아야 한다. | Simulation 계열은 영속 `Idempotency-Key → canonical jobId` 매핑과 요청 해시로 같은 키를 판정한다. 다른 키라도 `(businessId, operationScope, requestHash)`가 같은 `QUEUED`·`RUNNING` Job이면 해당 키도 기존 Job에 매핑해 `200`으로 반환한다. 같은 키·다른 본문은 `409 IDEMPOTENCY_KEY_REUSED`이며 Redis 소실·동시 요청 뒤에도 Job과 최초 Outbox는 하나다. | Highest |
| FR-JOB-007 | 실행 중 Twin이 갱신되어도 시작 버전으로 완료해야 한다. | 접수 시 `scenarioVersion`, `twinVersion`, 기준 시점, 카드·가정·제약, Engine·예측 규칙 버전을 불변 입력 Snapshot으로 고정한다. 실행·복구·재시도는 같은 Snapshot을 사용하고 최신 데이터 계산은 새 Job으로 구분한다. | Highest |
| FR-JOB-008 | 사용자는 장기 탐색 Job을 취소할 수 있어야 한다. | Simulation 계열 QUEUED는 즉시 취소하고 RUNNING은 취소 요청을 202로 접수한 뒤 워커 중단 확인 시 CANCELLED로 확정한다. DB에서 취소 요청과 완료를 원자적으로 중재하며 취소 요청이 먼저 확정되면 성공 결과를 공개하지 않는다. | Medium |

| FR-JOB-009 | Initial Sync는 POS 조회·계좌 조회·정산 대사·거래 분류·반복 흐름 탐지 단계를 구분해 진행 상태를 제공해야 한다. | 단계별 처리 건수·완료·실패 상태를 표시하고 일부 실패 시 성공 데이터와 실패 범위를 구분한다. | Highest |

### 2026-09-22 UI 실행 흐름 보완

시뮬레이션 카드 배치의 명시적 결과 보기 요청은 전용 로딩으로 이어지며, 성공한 SIMULATION_RESULT ID 확인 후 자동으로 결과 화면으로 이동한다. 진행률/남은 시간은 추정하지 않는다. 조회 실패·접수 불확실·실패 재시도는 기존 멱등 키와 입력 버전을 유지한다. 이미 확인한 결과를 편집에서 다시 볼 때는 새 계산 없이 기존 결과를 연다. Job API·DB·이벤트 계약은 바꾸지 않는다.
