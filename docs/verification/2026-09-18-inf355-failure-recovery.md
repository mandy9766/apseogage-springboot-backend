# S15P21A308-355 / INF-006-3 장애 주입·수동 재시도·복구

기준: Develop `f72e0ee4`, #354 추적 연결 포함. [검증 설계](../specs/2026-09-18-inf355-failure-recovery.md).
이 문서의 신규 실행 결과는 아래에 기록한다. 이전 #344·354 결과를 이번 검증으로 집계하지 않는다.

## 재현 명령

저장소 루트에서 Java 21·Docker 사용:

```sh
./gradlew :financial-service:baselineE2e -PcoreE2e=true -PrecoveryE2e=true
./gradlew :gateway-api:test --tests '*SimulationJobRoutingTest*' --tests '*DeliveryImportGatewayTest*' --tests '*TwinGatewayTest*' --tests '*RestScenarioSimulationJobTest*'
./gradlew :simulation-service:test --tests '*SimulationJobWorkerTest*' --tests '*SimulationJobLifecycleTest*' --tests '*SimulationJobIntakeTest*' --tests '*SimulationOutboxTest*'
./gradlew :financial-service:test --tests '*SyncFailureIsolationTest*' --tests '*SyncJobLeaseTest*' --tests '*OutboxTest*'
```

기본 coreE2e·seedPublicAcceptance 동작은 그대로다. recovery는 core와 함께만 실행하며 seed와 혼합할 수 없다.
서비스 로그는 `backend/financial-service/build/baseline-e2e/`, JUnit 결과는 해당 모듈 `build/test-results/`에 생성된다.
재시작 로그는 append하여 직전 장애 근거를 보존한다. 모든 프로세스는 테스트가 생성한 핸들로만 종료한다.

## 운영 복구 절차

1. **진단**: 공개 `GET /api/v1/businesses/{businessId}/jobs/{jobId}`에서 상태,
   `error.code`, `error.retryable`, 입력 버전과 resultRef를 확인한다.
   응답 requestId와 Job ID로 #354 서비스 로그를 조회한다. 토큰·금융 원문은 기록하지 않는다.
2. **읽기 유지**: 새 결과가 없으면 이미 저장된 result ID로 결과를 조회한다.
   실패를 성공으로 바꾸거나 과거 결과를 현재 계산 결과로 표시하지 않는다.
3. **원인 복구**: `TWIN_SERVICE_UNAVAILABLE`은 Financial 연결·상태를 복구한다.
   Worker 재시작 시 같은 PostgreSQL을 유지한다. 접수 Job/Outbox를 지우거나 직접 상태를 고치지 않는다.
   QUEUED는 소비자/sweep, 만료 RUNNING은 lease recovery가 처리한다.
4. **사용자 재시도**: FAILED이며 `error.retryable=true`인 Job만
   `POST /api/v1/businesses/{businessId}/jobs/{jobId}/retry`로 요청한다.
   하나의 재시도에 생성한 `Idempotency-Key`를 응답 유실 시에도 그대로 사용한다.
   반환된 새 Job을 폴링하며 원본 `retryOfJobId`와 버전을 확인한다. 자동 연속 재시도를 만들지 않는다.
5. **복구 확인**: 새 Job의 SUCCEEDED와 새 resultRef 조회를 확인한다.
   원본 실패 Job과 저장 결과는 유지되어야 한다. 409 JOB_NOT_RETRYABLE은 강제 우회하지 않는다.
6. **중단 조건**: 같은 일시 오류 반복, 버전 불일치, 비재시도 오류는 원인을 조사한다.
   자동 재평가는 별도 인수 전 기본 비활성을 유지한다.

## 신규 실행 결과

2026-09-18 로컬 격리 Docker에서 이번에 직접 실행:

| 검증 | 결과 |
| --- | --- |
| Gateway Job routing / Import / Twin / Simulation client | 최종 52건 통과, 실패·오류·skip 0 |
| SimulationJobWorkerTest / SimulationJobLifecycleTest / SimulationJobIntakeTest / SimulationOutboxTest | 최종 84건 통과, 실패·오류·skip 0 |
| SyncFailureIsolationTest / SyncJobLeaseTest / OutboxTest | 24건 통과, 실패·오류·skip 0 |
| 공개 장애·복구 E2E | 수정 후 1건 통과, 실패·오류·skip 0. 수정 전 두 결함 재현은 아래 기록 |

초기 E2E 작성 중 두 fixture 순서를 보정했다: ACTIVE 전환 뒤 SAVED 전용 재평가 요청(422),
이미 성공한 같은 기준 재평가를 새로 접수하려 한 요청(기존 Job 재사용 200).
첫 재평가를 장애 대상으로 사용하며 운영 코드나 재사용 정책은 변경하지 않았다.

### 발견한 계약 경계 — 승인 후 보완

`DeliveryImportGatewayController.job/retry`는 Financial IMPORT→TWIN_BUILD→Simulation 순서로
조회하며, 현재는 JOB_NOT_FOUND(404)일 때만 다음 소유자를 조회한다.
Financial이 SERVICE_UNAVAILABLE이면 Simulation이 정상이어도 그 Job 조회 경로에 도달하지 않는다.
`simulation-job-contract.md`에도 404만 허용하는 조건이 있어 먼저 사용자에게 확인했다.
후속 승인(“ㅇㅇ 해줘”)에 따라 일시 장애에서도 Simulation의 소유·권한을 확인하고 조회하되,
소유를 확인하지 못하면 503을 유지하도록 Gateway와 계약을 함께 보완했다.
권한 오류는 fallback하지 않으며, 확인된 타 매장은 404로 숨긴다. 실제 재시도 POST의 실패는
다른 서비스로 재전송하지 않는다. 같은 Financial에 중복 조회하지 않고 Simulation으로 이동한다.

실제 재현: 재시작 Simulation 로그의 `req-recovery355` / `job_01M2R25N0QA5WT4T4WQKSADG8R`가
`실행 실패 code=TWIN_SERVICE_UNAVAILABLE retryable=true` 및 `outcome=FAILED`를 기록했다.
그러나 같은 Job의 공개 GET은 `503 SERVICE_UNAVAILABLE`을 반환했다(01:13 KST 최종 응답).
따라서 실제 QUEUED 재시작 처리는 로그에서 확인했지만, 공개 실패 상태 조회 이후의
기존 결과 조회·Financial 복구·공개 수동 재시도·중복 결과 검증은 이 실행에서 도달하지 못했다.
테스트 종료의 finally에서 테스트 소유 프로세스·컨테이너를 정리했다.
이 기록은 수정 전 실패다. 수정 전 Gateway 회귀 8건 중 4건 실패를 확인한 뒤 보완했다.
수정 후 관련 Gateway 52건은 실패·오류·skip 없이 통과했다. 최종 공개 복구 E2E도 통과했다.

### 두 번째 실제 결함 — 재평가 재시도 UNIQUE 충돌

Gateway 수정 후 공개 조회·과거 결과 보존을 통과했으나, 복구 후 JOB-03에서
`simulation_job_reevaluation_basis_uq` 충돌로 새 REEVALUATION Job을 만들지 못했다.
새 PostgreSQL 회귀도 17건 중 1건 실패로 같은 문제를 재현했다.
V28은 basis UNIQUE를 원본 Job에만 적용하고 기존 idempotency UNIQUE는 유지한다.
원본 입력/버전·retryOfJobId·Outbox 원자 저장은 기존 구현을 그대로 사용한다.
일반 재평가 접수의 basis 조회는 최신 재시도까지 포함한 1건을 반환해 다건 조회 예외를 막는다.
API 필드·이벤트 구조 변경은 없다. 격리 테스트 외 DB에는 적용하지 않았다.

배포 시 Simulation V27 다음 V28을 적용해야 한다. index 교체 잠금을 고려하고,
이번 변경에 대해 Flyway repair·기존 이력 변경·데이터 일괄 보정은 하지 않는다.

### 최종 실제 HTTP 결과 — 2026-09-18 01:34 KST

`RECOVERY_PUBLIC_VERIFIED queuedRestart=true failure=TWIN_SERVICE_UNAVAILABLE previousResultPreserved=true retryIdempotent=true`

- 실패 Job: `job_01M2R3EMQHQTWMJ7C85Q3CG3A1`
- 새 재시도 Job: `job_01M2R3FQSN9J0MNRT3CJGS04C7`
- 재시도 결과: `res_01M2R3FRNYFVX46HY4QQF93RMM`
- 원본 FINAL: `res_01M2R3E426Y0PPC2V45KTAMNE6`, Snapshot: `snp_01M2R3E4MX4S8C114TF7JB80BE`

공개 API로 FAILED/error.retryable, retryOfJobId, scenarioVersion=3·twinVersion=2,
SUCCEEDED 및 12개월 말 잔액 331,500원을 확인했다. 같은 키 재전송은 같은 재시도 Job이며
simulation_run은 정확히 1개만 증가했다. 기존 FINAL 응답은 그대로이고 실패 원본은 FAILED,
저장 Snapshot·입력 버전도 유지됐다. 성공 Job 재시도는 409다.
같은 격리 PostgreSQL에서 Simulation 강제 종료·재시작 후 QUEUED 실행과 Financial 복구를 수행했다.
최종 실행은 BUILD SUCCESSFUL, diff 공백 검사 통과. 테스트 자원은 종료 시 정리했다.

기존 FE `features/job-status/useJobStatus.ts`는 공개 Job 조회·재시도와 retryable 조건을 사용한다.
URL·응답 형식을 유지하므로 추가 화면 변경 없이 보완된 경로를 사용한다. 이번 브라우저 UI 검증은 별도 실행하지 않았다.

## 검증 경계

실제 HTTP 인증·Gateway·DB·Kafka·서비스 재시작을 검증하며 외부 금융/POS 입력은 합성 fixture다.
RUNNING 중 강제 종료는 실제 HTTP E2E 범위가 아니며 lease/stale worker는 기존 DB 회귀로 검증한다.
공유환경 배포, 실제 외부 제공자 장애, PostgreSQL 백업 복원, Kafka/Redis 서버 장애,
AI 서비스 장애 및 자동 재평가 운영 활성화는 이번 결과에 포함하지 않는다.
