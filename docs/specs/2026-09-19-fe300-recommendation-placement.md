# S15P21A308-300 / FE-010 추천 배치 실제 연결 설계안

기준 Develop d047a4ea. 관련 306 / FE-013, BE-033, FR-SCN-018·023·027·028·030, FR-OPT-007·008·010, BR-041·047.
247은 사용자 확인에 따라 구현 완료·병합 대기로 간주하며 수정하지 않는다.

## 확인한 차이

- CARD-06 Gateway 접수와 Simulation 내부 OPT-02 구현이 있다. OPT-02 공개 Gateway 조회는 없다.
- 화면은 KEEP_RESERVE/MAX_REVENUE 두 추천 구획을 갖지만 live에서는 비활성이다.
- card.md는 동기 CARD-06과 비동기 OPT-02 필드 집합이 같다고 설명하나 실제 DTO는 다르다.
- 동기 SyncResponse는 source/operatingPolicy/placements를 제공한다. OPT-02는 plans/candidates와 modifiedConditions를 제공한다.
- CARD-07 승인에는 source 및 moves가 필요하다. 카드별 시작 월 한 개만 있는 modifiedConditions를 프론트가 전체 실행 회차로 임의 해석하면 안 된다.
- 내부 OPT-02는 businessId만 조회 조건으로 받으므로 공개 storeId 범위와 일치하는지 서버에서 검증해야 한다.

## 승인한 변경 — 2026-09-19 사용자 승인

1. 기존 OPT-02 필드를 유지한다. 후보별 source·operatingPolicy·전체 placements를 계산에 사용한 영속 snapshot에서 제공하도록 계약을 보완한다. 없는 값이나 최신 값을 과거 후보 값으로 대체하지 않는다.
2. Gateway에 OPT-02를 추가하고 인증된 사업장·매장 범위를 검증한다. 내부 서비스 접근은 기존 사설 경로를 따른다.
3. CARD-06 동기 200 결과와 202/재사용 Job→JOB-01→OPT-02 흐름을 각 실제 응답 형태에 맞춰 처리한다. 문서의 동일 응답 주장은 명시적인 두 형태와 공통 승인 정보로 정정한다.
4. 기존 두 추천 구획과 유형·비율을 유지한다. 미저장 입력은 먼저 저장이 필요함을 안내한다. 같은 기준 Twin/Scenario에서 계산하고 취소/실패/사업장 전환 시 이전 후보를 적용하지 않는다.
5. 사용자가 선택한 후보만 CARD-07로 승인한다. 승인 전 stale 검증, 잠금/허용 월/회차 길이 유지, 성공 후 실제 카드와 Preview 재조회. INFEASIBLE은 제약 안내, 부분 탐색은 한계를 표시한다.
6. 자료가 없는 tradeOff/actions는 임의 생성하지 않는다. 신규 알고리즘·UI 재설계·운영 활성화·DB 변경은 기본 범위에서 제외한다. 영속 정보가 부족하면 필요한 범위를 별도 확인한다.

## 작업 및 검증

- 병합 완료하고 깨끗한 be289-auto-reevaluation worktree를 재사용해 최신 Develop 기반 별도 300 후속 브랜치에서 진행 가능. 새 worktree·기존 브랜치 병합은 필요 없다.
- Gateway 권한/매장 격리, 동기·비동기·Job 재사용, 후보 없음을 정상 처리, stale/실패 입력 보존, 승인 전체 회차 보존 회귀 검증.
- 실제 Docker 공개 HTTP로 접수→Job→조회→승인→카드 재조회/계산 확인. 실제 AI 제공자 미사용 시 해당 한계를 명시한다.
- API·Spec·프로토타입 예외·검증/CURRENT_STATE 문서 동기화. 고정 아키텍처 보존.
- 커밋·푸시·MR·배포는 이 착수 요청에 포함하지 않는다.


## 구현 중 확인한 필수 보완

- Track B 입력 snapshot에 요청 operatingPolicy가 없어서 Worker가 저장된 초안 정책을 쓰던 경로를 수정한다. 기존 input_snapshot JSON에 requested policy와 placementScheduleVersion=1을 보존한다.
- 반복 실행 카드의 탐색 평가가 첫 실행 월 하나만 적용하던 경로를 공통 실행 월 resolver로 고친다. 평가·결과·승인은 같은 전체 실행 월을 사용하며 간격·길이·허용 월을 검증한다.
- 과거 결과에 해당 동결 정보가 없으면 approval을 제공하지 않는다. 최신 초안 정책을 과거 후보 정책인 것처럼 채우지 않는다.
- SimWhen의 명시 위임과 허용 월 grid를 연결한다. 현재 실행 회차는 그대로 보존하며 허용 월 목록에는 현재 회차를 포함한다. 사용자는 위임 전에 회차를 설정하고 위임 후 추가 허용 월을 고른다.
