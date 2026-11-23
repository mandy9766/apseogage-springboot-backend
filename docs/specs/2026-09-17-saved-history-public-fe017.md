# S15P21A308-311 / FE-017 — 저장 히스토리·공개 생명주기 연결

2026-09-17. 기준 `baeced702`. 작업 브랜치 `feature/fe-saved-reevaluation-integration-S15P21A308-311`.

## 목적과 승인된 경계

실제 저장 계획을 인증된 Gateway 경로로 읽고, 저장 당시 결과를 보존한 채 사용자가 요청한 재평가를 접수한다. 기존 프로토타입의 배치·계획 목록·상세·확인 창을 유지한다. 샘플은 명시적 미리보기에서만 사용한다. 부모 작업에서 전달한 사용자 결정에 따라 RES-01은 계산 버전 7을 그대로 유지하고 별도 `snp_` ID를 저장한다. 내부 `eval_`로 대신하지 않는다.

SCN-01의 SAVED/ACTIVE/ARCHIVED 목록, RES-01 저장, RES-02 활성화, RES-04 요청 재평가의 Gateway·Simulation 및 실제 히스토리 FE를 구현한다. DRAFT SCN/최종 실행과 공통 Job 공개 조회·재시도는 306, 실제 SIM-02/03 및 결과 화면 저장 버튼은 303의 독립 작업이다. SCN 삭제·복제·저장 계획 이름 변경, RES-03/05/06, ACTIVE 자동 재평가 Worker를 이번 변경으로 새로 구현하지 않는다.

## 구현

- `SavedScenarioHistoryQuery`: Simulation 소유 저장 시각과 평가 포인터를 읽고 기존 `SimulationResultQuery`의 저장된 월말 지표를 투영한다. 조회로 계산하지 않는다. `LATEST_REEVALUATION`과 `SAVED_SNAPSHOT`을 구분하며 내부 Twin PK를 공개 버전으로 노출하지 않는다.
- SCN-01은 명시적 status/페이지를 사용한다. FE는 ACTIVE와 SAVED의 모든 페이지를 검증하고 결과 ID·ScenarioVersion·TwinVersion·최저 월말 잔액이 일치하는 SIM-02를 결합한다. 페이지 개수 변화·중복·누락·결과 불일치는 실패로 처리한다. 현재 season 필터는 400이며 조용히 무시하지 않는다.
- 완료 사실·카드 합산 금액 생산자가 없으므로 `completed=null`/금액 미제공을 표시한다. 실행 월이 지났다는 이유로 완료로 바꾸지 않는다. 저장 시각을 계산 시각으로 대체하거나 null 시각을 1970년으로 표시하지 않는다.
- `PublicScenarioLifecycle`은 기존 lifecycle의 정확한 현재 버전/성공 결과 검증·사업장 ACTIVE 잠금을 재사용한다. 공개 저장은 FINAL만 허용한다. V27의 `scenario_saved_snapshot`이 불변 입력 버전과 정확한 결과를 별도 ID로 묶는다. SCN-01에서 그 ID를 재조회하며 기존 저장 행에 없는 ID를 만들어 내지 않는다.
- RES-02는 기존 `RestNotificationClient.preferences`로 해당 사용자/사업장의 실제 동의를 먼저 읽는다. 조회 실패면 503이며 mutation을 호출하지 않는다. 반환 boolean은 동의 관측값이며 자동 실행의 보장이 아니다.
- RES-04는 기존 `SimulationJobIntake`/Job/Outbox/Worker를 재사용한다. V27의 접수 receipt가 사용자·매장·시나리오·입력 버전·Twin 버전·trigger·원본 결과·저장 결과의 최소 유지 잔액을 고정한다. 같은 키는 원래 조건으로 복원하여 현재 Twin 장애/상태 변화가 이미 접수한 요청을 막지 않는다. 다른 payload는 409다. 새 접수는 SAVED와 현재 ready Twin을 확인한다. 최소 유지 잔액이 없으면 0으로 보정하지 않고 거절한다.
- FE는 접수 전 UUID/입력 버전을 sessionStorage에 보존한다. 응답 유실 후 같은 키로만 재확인하며 목록 열기만으로 접수하지 않는다. 공통 `useJobStatus`를 재사용하고 306 Job 응답의 사용자/사업장/매장/시나리오/버전을 확인한다. retry-parent는 새 Job 상세에서 확인한다. 비재시도 실패/취소는 명시적으로 새 계산 준비로 돌아갈 수 있다.

## 적용 순서와 제한

공유 환경 반영 순서는 448의 V25 → 306의 V26 → 311의 V27이다. 서로 다른 번호만으로 독립 배포가 안전해지는 것은 아니다. 기본 Flyway `outOfOrder=false`를 우회하지 않는다. 이 작업에서는 합성 전용 격리 DB에만 V27을 적용했다. 448·394·451과 루트의 기존 변경은 수정하지 않았다.

전체 사용자 경로는 303의 SIM-02/03와 306의 SCN/DRAFT·공개 REEVALUATION JOB 조회/재시도가 함께 필요하다. 브랜치 병합·커밋·푸시는 하지 않았다. 실제 ready Financial → 재평가 Worker 완료 → 결과/히스토리 브라우저 왕복은 아직 검증하지 않았다. 검증 근거는 [검증 기록](../reviews/2026-09-17-saved-history-public-fe017-verification.md)을 따른다.

## 2026-09-17 Develop 038eac77 통합 보완

S15P21A308-311 / FE-017은 259 후속의 승인 기본 예상 구현을 재사용한다.
Financial `/internal/twin-views/current`의 `simulationReady=false`는 부분 입력 응답이며,
이를 완성된 공개 TWIN 준비 상태와 혼동하지 않는다. 선택한 현재 버전의 Financial
baseline 월별 readiness와 Simulation의 SUCCEEDED 기본 예상 결과를 함께 검사한다.
사업장·매장·Twin 버전·inputVersion·asOf·assumptionVersion·modelVersion·동결 최소 잔액이
일치해야 RES-04를 접수한다. 준비 중이면 TWIN_NOT_READY, 잘못된 하류 근거는
SERVICE_UNAVAILABLE로 막고, 기존 멱등 재접수는 최초 영수증을 그대로 사용한다.
Financial private 응답 또는 Gateway 계약을 변경하거나 공개 Gateway를 내부에서 재호출하지 않는다.
306 / FE-013의 초안·계산·공개 Job 경로는 다른 팀원의 범위로 보존한다.
Simulation V27은 번호를 유지하되 공유 DB 배포 순서는 V25 → 306 V26 → V27이다.
