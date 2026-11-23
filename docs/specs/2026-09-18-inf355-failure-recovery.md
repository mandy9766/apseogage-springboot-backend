# S15P21A308-355 / INF-006-3 장애·수동 재시도·복구 검증

## 범위와 근거

사용자 승인: #354 이후 기존 복구 기능 검증, 병렬 #250 보존. NFR-015·016·019·020·024,
FR-JOB와 `docs/api-spec/simulation-job-contract.md`의 실패·재시도·멱등·lease 계약을 따른다.
고정 아키텍처, 공개 API URL·응답 형식, UI, 자동 재평가 기본 비활성 설정은 변경하지 않는다.
후속 사용자 승인으로 JOB-01/03의 소유자 조회 조건을 보완한다. Financial의 일시 장애는
Simulation 소유 조회로 이어지며, 소유를 확인하지 못하면 503을 유지한다. 확인된 타 매장은
404, 권한 오류는 원래 오류 유지, 재시도 POST 실패는 다른 소유자에게 재전송하지 않는다.

## 검증 설계

기존 `BaselineE2eTest`의 실제 Auth→Gateway→Financial/Simulation→Kafka 경로에
`-PcoreE2e=true -PrecoveryE2e=true`로만 실행하는 장애 시나리오를 추가한다.
PostgreSQL/Redis/Kafka와 서비스 프로세스는 테스트 소유의 격리 자원이다.
외부 계좌/POS는 기존 mock fixture이며 실제 외부 제공자 장애 인수를 뜻하지 않는다.

1. FINAL 성공 결과와 저장 Snapshot을 먼저 확보한다. 같은 기준의 완료 재평가가 있으면
   기존 Job을 재사용하므로 첫 재평가를 장애 시나리오로 실행한다.
2. Simulation의 소비자와 대기 Job sweep을 끈 상태로 재시작하고 공개 재평가를 접수한다.
   QUEUED를 확인한 후 테스트 소유 Financial과 Simulation 프로세스를 강제 종료한다.
3. Simulation만 정상 실행 설정으로 재시작한다. 같은 DB의 접수 Job이 처리되어
   `FAILED / TWIN_SERVICE_UNAVAILABLE / retryable=true`로 끝나야 한다.
   이전 결과는 Financial 장애와 Simulation 재시작에도 공개 GET으로 동일하게 조회돼야 한다.
4. Financial 복구 후 공개 JOB-03을 호출한다. 새 Job의 원본 연결·입력 버전 보존,
   같은 Idempotency-Key 재전송의 동일 Job 반환, 성공 결과 1개만 추가됨을 확인한다.
5. 성공 Job의 재시도는 409이며 기존 실패 Job·저장 결과를 덮어쓰지 않는다.
6. RUNNING lease 만료·stale worker·Outbox 중복·source별 실패 격리는 기존 회귀 테스트로 확인한다.
   실제 RUNNING 중 프로세스 종료를 검증했다고 확대 보고하지 않는다.

## 구현·실행 계획

- [x] financial-service/build.gradle: 명시적인 recoveryE2e 프로퍼티 전달.
- [x] BaselineE2eTest: 자기가 시작한 프로세스만 재시작, 재시작 로그 보존,
  정상 core 흐름 뒤 공개 HTTP 복구 시나리오 실행. 잘못된 모드 조합은 즉시 실패.
- [x] 격리 Docker E2E와 Worker/Outbox/Sync failure·lease 회귀 실행: 회귀 80건 통과,
  최초 공개 E2E는 Financial 중단 시 Job 조회 503으로 실패. 승인된 보완 후 최종 E2E 통과.
- [x] 실제 결과·미검증 경계 및 진단→복구→재조회 절차를 verification 문서에 기록.
- [x] CURRENT_STATE 최신 항목과 diff 확인. 커밋·푸시는 별도 요청 전 하지 않는다.
- [x] 승인된 장애 격리 방침·재평가 재시도 제약 보정 후 공개 E2E 전체 통과 확인.

## 문서 영향

Job 계약의 장애 시 소유 조회 조건과 Gateway 설명을 함께 갱신한다.
실제 복구 중 REEVALUATION 재시도가 기존 basis UNIQUE와 충돌함을 확인했다.
FR-JOB-005 이행을 위해 Simulation V28로 원본만 basis 중복 제한하고, 재시도는 기존 멱등 키를 유지한다.
basis 재사용 조회는 최신 재시도를 포함한 1건을 선택한다. ERD에 실제 migration 보정을 주석으로 연결하고
schema-ownership·Job 계약을 동기화한다. 이벤트·고정 아키텍처·소유권·입력 구조는 바뀌지 않는다.
실제 제공자 장애, 공유환경 배포, DB 백업 복원, 자동 재평가 활성화는 별도 인수다.
