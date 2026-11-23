# 경우의 수 V2 — 여유액 기반 축소 · 2단계 순위 · 유형별 상위 10개

Jira: 미정 (사용자 확인 필요)

작성일: 2026-09-24

근거 Requirement:
- FR-OPT-003 (상한을 넘으면 Backend 결정론 축소 ⓪~③ 후 전수 탐색 — 2026-09-24 개정)
- FR-OPT-007 (지키기형 미달 합계 → 최저 월말 잔액, 최고 매출형 매출 합계 → 최저 월말 잔액. 허용오차 없음 — 2026-09-24 개정)
- FR-OPT-008 (유형별 상위 최대 10개, 각 1등이 추천안, 두 1등이 같으면 동일 배치 안내 — 2026-09-24 개정)
- FR-SCN-027 (유보 비율은 두 유형 모두 확인받는다, `V8_20260924` — 2026-09-24 개정)
- FR-SCN-031 (지키기형 순위에서 미달 월 수 제외 — 2026-09-24 개정)
- BR-040 · BR-046 (정책 버전별 유보 목표 식. V8은 두 유형 모두 같은 비율로 목표를 만든다)
- FR-SIM-023 (개선 제안은 실제 Engine 재계산 후보에서 만든다 — 변경 없음, 소스만 바뀐다)
- NFR-002 (같은 입력은 같은 결과)

관련 API:
- CARD-06 `POST …/scenarios/{scenarioId}/operating-profile` ([card.md](../api-spec/endpoints/card.md))
- OPT-02 `GET …/optimizations/{optimizationId}` ([opt.md](../api-spec/endpoints/opt.md))
- OperatingPolicy 공통 객체 ([prototype-v6.md §2](../api-spec/prototype-v6.md))

관련 Event:
- 없음

이전 Spec:
- docs/specs/2026-09-14-be033-auto-placement-candidate-search.md (허용오차 밴딩·순위 — 이 Spec이 대체)
- docs/specs/2026-09-14-be035-plan-selection-and-improvements.md (추천안 2개·`is_duplicate` — 이 Spec이 대체)
- docs/specs/2026-09-18-optimization-search-capacity.md (Backend 축소·경계 힙 1만 — 기준과 크기를 이 Spec이 대체)
- docs/specs/2026-09-21-keep-reserve-net-cashflow-goal.md (V7 목표식 — V8이 그대로 계승)

요구사항과 차이:
- 없음. 요구사항·API는 2026-09-24에 먼저 개정했다(SDD §22 순서).
- 의존: OQ-036(`OPEN`, Financial) — 최고 매출형 순위는 기준 매출·운영비 공급을 전제로 한다. 미공급 시 동작은 §예외 상황.

API 변경 여부:
- 있음 — 명세는 이미 반영됨. 이 Spec은 구현을 명세에 맞춘다.
  - OperatingPolicy: `V8_20260924` 추가, V8에서 MAX_REVENUE `reserveRatio` 필수
  - OPT-02 `plans[]`: 관점당 최대 10개(`rank` 1~10), 두 1등 모두 `duplicateAcrossProfiles=true`로 남김

Event Contract 변경 여부:
- 없음

---

## 목표

2026-09-24 사용자가 확정한 "시뮬레이션 로직, 경우의 수 V2"를 구현한다. 세 가지를 바꾼다.

1. **축소 기준** — 미달액(0 이하 절삭) 대신 **해당 월 유보 목표 대비 여유액(+/−)**으로 후보 월을 줄인다.
   지금 코드는 미달이 전혀 없는 가게에서 모든 점수가 0이 되어 카드 ID 순으로 아무 슬롯이나 지운다
   (`SearchSpaceTrimmer.riskAmount`). 여유액은 미달이 없어도 차이가 난다.
2. **순위** — 두 단계로 줄이고 허용오차 밴딩을 없앤다. 차례대로 엄격히 비교하면 상위 K개를 스트리밍으로
   유지해도 순위가 틀어지지 않아, 후보 버퍼 1만 개가 필요 없어진다.
3. **결과** — 유형별 상위 10개. 유보 비율을 두 유형 모두 받아(V8) 실행 정책과 무관하게 두 목록을 한 탐색에서 만든다.

## 구현 범위

### 1. OperatingPolicy V8 (`engine/domain/OperatingPolicy.java`)

- 리터럴 `POLICY_VERSION_V8_20260924 = "V8_20260924"` 추가. 조합은 `BASELINE_NET_CASHFLOW` / `MONTH_NET_CASHFLOW` / `V8_20260924`.
- 비율 검증:
  - V8: 두 유형 모두 `reserveRatio` 0.10~0.70 필수.
  - V6·V7: 지금 그대로(KEEP_RESERVE 필수, MAX_REVENUE null 필수) — 저장분 복원을 막지 않는다.
- `isNetCashflowGoal()` → V7 **또는** V8이면 `true`.
- `toJson()` 변경 없음(비율이 숫자면 숫자로 직렬화).

### 2. 유보 목표 (`MonthlyGoals.of`, `GoalEvaluation`)

- V8의 MAX_REVENUE는 **KEEP_RESERVE와 같은 V7 식**으로 목표 12칸을 만든다(`baselineNetCashflow × reserveRatio`, 음수 달은 기준값).
- V6·V7의 MAX_REVENUE는 지금 그대로(V7=0, V6=`storeReserveWish`).
- `GoalEvaluation`에서 `V7_20260921` 문자열을 직접 비교하는 곳이 있으면 `isNetCashflowGoal()`로 바꾼다.

### 3. 단독 여유액 (`CardMonthScore`, `CardMonthScorer`)

- `CardMonthScore`에 `Money placementMonthMargin`(nullable) 추가 — **배치 시작 월 한 달의** `(비교 대상 − targetBalance)`.
  V7·V8의 비교 대상은 그 달 계획 순현금흐름, V6은 월말 잔액(GoalEvaluation `monthly[]`와 같은 정의).
  반복 배치 카드는 **첫 회차 시작 월**이다. 목표를 못 만들면(`evaluable=false`) `null`.
- 12개월 `shortfallTotal`·`minimumCashBuffer`는 그대로 둔다(열거 순서·등급 판정이 쓴다).
- 호출자가 어느 달이 "배치 시작 월"인지 넘긴다 — `score(...)` 시그니처에 `YearMonth placementMonth` 추가.

### 4. 축소 (`SearchSpaceTrimmer`)

설계 원문의 ⓪~③을 그대로 구현한다. 모든 값은 원 단위 정수이고 임의 가중치가 없다.

| 단계 | 지금 | V2 |
|---|---|---|
| ⓪ 등급 | A등급(기간 안·단독 Cash Gap 없음)만 남김, 없으면 원본 | **변경 없음** |
| ① 단독 값 | `riskAmount` = 12개월 미달 합계(없으면 음수 잔액) | `margin(card, month)` = §3의 `placementMonthMargin` |
| ② 쌍별 표 | `together − riskA − riskB`(추가분) | `pairMargin(A, B, m)` = 두 카드를 함께 놓은 **해당 월 여유액** 그대로 |
| ② 후보 점수 | `crowding` = 살아 있는 짝 추가분의 합 | 살아 있는 짝의 `pairMargin` 중 음수가 있으면 **음수만 합산**, 모두 ≥0이면 **최솟값**, 짝이 없으면 **①의 단독 여유액** |
| ③ 선택 | `crowding − lossIfBestRemoved` 최대 1개 | 후보 점수 오름차순 하위 **최대 3개**(동점: 카드 ID → 월) → 그중 `loss` 오름차순 → 후보 점수 오름차순 → 카드 ID → 월의 첫 번째를 지움 |
| `loss` | 최선 월일 때 `차선 risk − 최선 risk` | 최선 월일 때 `margin(최선) − margin(남은 월 중 최선)`, 최선이 아니면 0 |

- **"좋은 달"의 순서** — `rankedMonthsByCard`는 지금 12개월 미달 기준으로 정렬돼 온다. ③의 "남은 월 중 최선"은 **①의 단독 여유액 내림차순**(동점은 월 오름차순)으로 새로 고른다. 열거 순서(`RankSumEnumerator`)용 정렬은 바꾸지 않는다.
- **`pairMargin`이 없을 때** — 둘을 함께 놓은 여유액을 계산할 수 없으면(목표 평가 불가) 그 짝은 계산에서 뺀다. 단독 여유액이 없는 후보(전개 불가 월·V6 분모 부재)는 그 후보의 `minimumCashBuffer`로 대체한다 — 지금 `riskAmount`의 폴백과 같은 원칙(0으로 가장하지 않는다). 전개 불가 월은 ⓪ 등급에서 대안이 있으면 이미 빠지므로 남는 경우는 그 카드의 모든 월이 같은 폴백을 쓴다. (구현 중 정정 — 처음 문구는 "카드 전체가 null일 때"였다.)
- 쌍별 표는 한 번만 만든다(두 슬롯만의 값이다). 반복마다 다시 계산하는 것은 "아직 살아 있는 짝"뿐이다.
- **전개 불가 월**(⓪에서 A등급이 없어 남은 월)은 여유액을 모르므로 항상 가장 먼저 지운다 — 쌍별 표에서 빼고, 후보 점수를 최하로 두고, 최선 월이 될 수 없다(2026-09-24 리뷰 M-1).
- 종료 조건·`n-floor`·카드당 마지막 1개 보호·`reachedTarget`은 지금 그대로.

### 5. 순위 (`LexicographicRanking`)

- 허용오차 밴딩을 제거한다. 파라미터 `tolerance`도 제거한다.
- 두 개의 `Comparator` 상수를 **순위의 단일 정의**로 둔다.
  - `KEEP_RESERVE_ORDER` = `shortfallTotal` asc → `minimumCashBuffer` desc → 배치 순서(`compareAssignments`)
  - `MAX_REVENUE_ORDER` = `plannedRevenueTotal` desc → `minimumCashBuffer` desc → 배치 순서
- `KeepReserveCandidate.shortfallMonthCount`, `MaxRevenueCandidate.operatingResult`는 **표시용으로 레코드에 남긴다**(순위에 쓰지 않음).
- `rankKeepReserve/rankMaxRevenue(list)` = 위 Comparator로 정렬만 한다.

### 6. 탐색 중 보관 (`AutoPlacementSearch`)

- `CANDIDATE_BUFFER_LIMIT = 10_000` → `TOP_K = 10`.
- 힙 Comparator는 §5 상수의 `reversed()`(맨 앞 = 10개 중 가장 나쁜 것)만 쓴다. 지금의 별도 `*_WORST_FIRST`(candidateId 동점)는 제거한다 — 두 기준이 다르면 순위 안에 들 후보가 먼저 버려진다.
- 삽입: `size < 10`이면 넣는다. 차 있으면 `ORDER.compare(new, heap.peek()) < 0`일 때만 `poll()` 후 `add()`.
- **숫자 먼저 비교** — 탈락 후보는 `candidateId` 문자열·`assignments` 리스트를 만들지 않는다. 숫자(1·2순위)만으로 승부가 나지 않을 때만 배치 정보를 만든다(실측: 후보 1개 ≈ 1.1KB 중 ID 문자열 472B·배치 리스트 376B).
- **KEEP_RESERVE 수집 조건** — 지금은 실행 정책이 KEEP_RESERVE일 때만 모은다(비율을 몰라서). V8에서는 **정책과 무관하게** `goalEvaluable`이면 모은다. V6·V7 MAX_REVENUE 실행은 지금처럼 KEEP_RESERVE 목록이 비어 있다.
- `candidatesDropped` 경고 로그 제거(버림이 정상 동작이다).
- **결과 상태 판정** — 두 관점 중 하나라도 목록이 있으면 `INFEASIBLE`이 아니다(§예외 "매출·운영비 미공급", 2026-09-24 리뷰 H-1).
- 탐색 종료 후 두 힙을 리스트로 옮겨 §5 Comparator로 **다시 정렬**한다(`PriorityQueue` 순회 순서는 정렬이 아니다).
- `Input.tolerance` 제거.

### 7. 선정·영속 (`OptimizationJobExecutor.selectForPersistence`, `JdbcOptimizationRunRepository`, `SimulationJobWorker`)

- 유형별 목록(최대 10개)을 그대로 행으로 만든다. `rankNo` 1~10, `selected = (rankNo == 1)`.
- **`isDuplicate`(유형 안 지표 동일) 판정을 없앤다** — 항상 `false`로 저장한다(컬럼은 남긴다, §DB 영향).
- **두 1등이 같은 배치** — 두 행을 모두 남기고 두 행 모두 `duplicateAcrossProfiles=true`, `selected=true`. 지금처럼 MAX_REVENUE 행을 `selected=false`로 낮추지 않는다.
- `goalEvaluation`(= 후보별 Engine 결과·`simulation_result`)을 **저장 대상 전부(최대 20개)**에 만든다. OPT-02 `plans[].simulationResultId`가 필수이기 때문이다. 같은 배치(두 관점에 모두 나온 행)는 한 번만 계산해 재사용한다(지금 `evaluated` 맵과 같다).
- `selectionReason` 문구:
  - KEEP_RESERVE: `"{n}순위 — 현금 부족 없이 {목표문구} 미달 합계 {x}원, 최저 잔액 {y}원"` (1순위는 접두 없이)
  - MAX_REVENUE: `"{n}순위 — 현금 부족 없이 12개월 계획 매출 {x}원, 최저 잔액 {y}원"`
- `SimulationJobWorker.OPTIMIZATION_CANDIDATE_STORAGE_LIMIT = 20` → `10`(관점별 상한, 저장소가 관점별로 자른다).
- SIM-02 `improvementSuggestions`(FR-SIM-023)는 같은 행을 그대로 읽는다 — `findImprovementSuggestions`의 조건(관점·순위 상한 10)이 새 행에서도 성립하는지 확인만 한다.

### 8. 조회 (`OptimizationResultController.PlanDto.of`, `approval`)

- `selected`만 내리던 필터를 **저장된 행 전부**(관점별 rank 오름차순, KEEP_RESERVE 전체 → MAX_REVENUE 전체)로 바꾼다.
- `duplicateAcrossProfiles` = `rankNo == 1`이고 다른 관점 `rankNo == 1`과 `modifiedConditions`가 같을 때만 `true`(지금 판정 유지, 2위 이하는 항상 `false`).
- `title`: `"지키기형 {n}순위"` / `"최고 매출형 {n}순위"`, 1순위는 `"지키기형 추천"` / `"최고 매출형 추천"`.
- `approval()` — 후보 관점이 실행 정책과 다를 때:
  - V8: 요청 정책의 `reserveRatio`를 **그대로** 복사해 관점만 바꾼다(양방향).
  - V6·V7: 지금 그대로(MAX_REVENUE는 null 비율로 바꾸고, KEEP_RESERVE 후보는 비율을 모르므로 `null`).

### 9. 입력·설정 정리

- `OptimizationInput`·`OperatingProfileService`의 `DEFAULT_TOLERANCE`와 `tolerance` 전달 경로를 제거한다(`OptimizationInput`이 `in.get("tolerance")`를 읽는 부분 포함). 저장된 과거 Job 입력에 `tolerance` 키가 남아 있어도 무시한다.
- Gateway `CardOpenApiCustomizer`의 `policyVersion` 허용값에 `V8_20260924`를 추가한다. `reserveRatio` 설명을 V8 기준으로 고친다.
- 신규 저장 기본 정책 버전을 V8로 안내한다 — Simulation·Gateway에는 정책 기본값을 만드는 곳이 없어 Gateway OpenAPI 설명(`New saves use V8`)만 바꾼다. 실제로 정책을 만드는 곳은 FE `editorInput.ts`(현재 V6 기본)이며 FE 제외 범위라 후속 작업이다(구현 중 확인).

## 제외 범위

- 프론트엔드(`recommendationApi.ts` zod 스키마, 추천 목록 화면) — OPT-02 계약만 바꾸고 FE 팀이 따라온다. **배포 순서 주의**(§예외 상황).
- 쌍별 부담이 아닌 3장 이상 동시 부담 계산 — 설계상 제외(FR-OPT-003 한계). 전수 탐색이 걸러낸다.
- 축소에 반복 비용·지연 매출을 반영하는 확장(설계 1번 (a) 결정 — 한계만 명시).
- 최고 매출형 전용 축소 기준 — 축소는 유보 목표 여유액 하나로 한다. 최고 매출형 1등은 `BEST_IN_REDUCED`.
- OQ-036(매출·운영비 공급) 해소 — Financial 소관.
- `AiServiceSearchSpaceReducer`(연결 안 됨) 삭제 — 이 작업과 무관한 정리다.
- Rescue Plan(FR-AI-007, FR-RES-003) 개수.
- `is_duplicate` 컬럼 삭제 — 값만 `false`로 쓴다.

## 핵심 설계

1. **엄격한 사전식 + 상위 K 힙이 맞는 이유.** Comparator가 전순서(total order)이고 마지막에 배치 순서로 깨지므로, 어느 시점의 10등보다 나쁜 후보는 이후 어떤 후보가 와도 10등 안에 들 수 없다(10등의 수준은 올라가기만 한다). 그래서 즉시 버려도 "전체를 정렬해 앞 10개를 자른 것"과 결과가 같다. 허용오차 밴딩은 1등이 확정돼야 밴드를 알 수 있어 이 성질이 없었다.
2. **순위의 정의는 한 곳.** 힙 버림 순서와 최종 정렬이 같은 Comparator(`ORDER` / `ORDER.reversed()`)에서 나온다. 둘이 다르면(지금 코드: 힙은 candidateId, 순위는 배치 순서) 순위권 후보가 먼저 버려질 수 있다.
3. **여유액이 선형이라 쌍 값은 "두 카드만의 해당 월 여유액"이다.** 예시(8~12월 기본 여유 +480/+500/+450/+460/+800만)에서 모든 쌍 값이 `기본 + 효과A + 효과B`로 재현된다. 점수 규칙(음수 합 / 최솟값 / 단독)은 이 값의 해석이다.
4. **결정론.** 모든 동점 규칙이 카드 ID → 월로 끝난다. 쌍별 표·반복 순서·힙 모두 입력 순서에 의존하지 않는다(NFR-002).
5. **정책 버전으로 과거를 보호한다.** V6·V7 저장분은 옛 규칙으로 읽고, V8 신규만 새 규칙을 탄다 — 이미 승인한 계획의 점수·검증이 말없이 바뀌지 않는다(V7 도입 때와 같은 방식).
6. **메모리.** 탐색 중 보관은 유형별 10개(합 ≈ 22KB). 버퍼 초과 경고와 1만 개 상한이 사라진다.

## API 영향

- 명세는 2026-09-24에 반영 완료([card.md CARD-06 §4·§5](../api-spec/endpoints/card.md), [opt.md OPT-02](../api-spec/endpoints/opt.md), [prototype-v6.md §2·§3-1·§8](../api-spec/prototype-v6.md)). 이 작업은 구현을 명세에 맞춘다.
- CARD-06 Request: `operatingPolicy.policyVersion=V8_20260924` 수용, V8 MAX_REVENUE `reserveRatio=null` → `400 VALIDATION_ERROR`.
- OPT-02 Response: `plans[]` 최대 20개, `rank` 1~10, `title` 변경, 두 1등 모두 남김.
- **하위 호환**: 필드 추가·삭제는 없다. `plans[]` 길이와 `rank` 범위만 달라진다 — FE가 "최대 2개"를 가정하면 깨진다(§예외 상황).

## DB 영향

- **V30 Migration** — `simulation.scenario_version_operating_policy_ck`를 교체한다.
  - V6·V7 조합과 비율 규칙은 그대로 두고, V8 조합(`BASELINE_NET_CASHFLOW`/`MONTH_NET_CASHFLOW`/`V8_20260924`)을 OR로 추가한다.
  - 비율 CASE: `policyVersion = V8`이면 **두 유형 모두** `jsonb_typeof(reserveRatio)='number'` AND 0.10~0.70. 그 외 버전은 V29 규칙 그대로.
  - `COMMENT ON COLUMN` 갱신.
- `optimization_candidate.is_duplicate` — 스키마 변경 없음. 신규 행은 항상 `false`.
- `optimization_candidate` 행 수 — 관점별 최대 20 → 최대 10. `simulation_result` 행 수 — 최대 12(추천 2 + 개선안 10) → 최대 20.
- 기존 행은 마이그레이션하지 않는다(과거 탐색 결과는 옛 행 그대로 조회된다 — `selected=false` 행도 이제 `plans[]`에 나온다는 점을 §예외 상황에서 다룬다).

## Event 영향

- 없음. `SIMULATION_JOB_REQUESTED` Payload·Outbox는 바뀌지 않는다(정책 JSON은 입력 스냅샷 안의 값이다).

## 예외 상황

| 상황 | 처리 |
|---|---|
| V8 MAX_REVENUE에 `reserveRatio=null` | `OperatingPolicy` 생성 실패 → CARD-06 `400 VALIDATION_ERROR`. DB CHECK까지 가지 않는다 |
| V7 이하 저장 시나리오 복원 | 옛 규칙으로 검증·계산. V8 규칙을 적용하지 않는다 |
| V6·V7 MAX_REVENUE 실행 | 지키기형 목표를 모르므로 KEEP_RESERVE 목록은 비어 있다(지금과 같다). 축소는 그 정책의 목표선(V7=0, V6=`storeReserveWish`) 대비 배치 월 여유액을 쓴다 — `MonthlyGoals`가 목표를 만들므로 폴백이 아니다 (2026-09-24 리뷰 L-1 정정) |
| 매출·운영비 미공급(OQ-036) | MAX_REVENUE 목록 0개, 해당 관점 `NOT_EVALUABLE`(OPT-02 `plans[]`에서 0개). 0원으로 채우지 않는다. **유효 후보가 있는 관점이 하나라도 있으면 `INFEASIBLE`이 아니다** — V8 MAX_REVENUE 실행이어도 KEEP_RESERVE 상위 10개를 그대로 내고, Run 의 `goalEvaluation`은 그 관점 1등으로 만든다. 두 관점이 모두 비면 지금처럼 `INFEASIBLE` (2026-09-24 리뷰 H-1, 사용자 결정 (a) — 처음 문구 "실행 정책 관점으로만 판정"은 FR-OPT-008·010과 모순이었다) |
| 유효 후보가 10개 미만 | 있는 만큼만 저장·표시 |
| 두 1등이 같은 배치 | 두 행 모두 남기고 둘 다 `duplicateAcrossProfiles=true` |
| 60초 예산 소진 | `BEST_SO_FAR` — 힙에 있는 상위 10개가 그때까지 본 것의 정확한 상위 10개다 |
| 과거 탐색(V29 이전 규칙) 조회 | 저장된 행 중 `rank_no ≤ 10`을 내린다. 과거 탐색은 추천안·개선안에만 결과가 있으므로 **결과가 없는 2위 이하 행은 내리지 않는다**(`plans[].simulationResultId` 필수). 1순위는 예전처럼 결과 유무와 무관하게 내린다 (2026-09-24 리뷰 M-2) |
| FE가 아직 "plans 최대 2개"를 가정 | BE 배포 전에 FE가 `rank`로 1순위를 고르도록 맞춘다. FE가 먼저 준비되지 않으면 BE 배포를 보류한다 |
| 쌍 여유액을 계산할 수 없음 | 목표선이 없거나 한쪽이 전개 불가 월이면 그 짝을 표에서 뺀다 |
| 전개 불가 월(A등급 월이 없는 카드에 남은 것) | 여유액을 모르므로 0원으로 가장하지 않고 **가장 먼저 지운다** — 후보 점수 `Long.MIN_VALUE`, 최선 월 후보에서 제외, 대체 감소액 0 (2026-09-24 리뷰 M-1 — 예전 자리표시자의 0원 때문에 전개 불가 월이 최선 월이 될 수 있었다) |

## 테스트 기준

실행 명령 (루트 `gradlew`):

```
./gradlew :simulation-service:test --tests "*SearchSpaceTrimmerTest" --tests "*LexicographicRankingTest" --tests "*AutoPlacementSearchTest" --tests "*OperatingPolicyTest" --tests "*MonthlyGoalsTest" --tests "*GoalEvaluationTest" --tests "*OptimizationJobExecutorTest" --tests "*JdbcOptimizationRunRepositoryTest" --tests "*SimulationStorageMigrationTest"
./gradlew :simulation-service:test
./gradlew :gateway-api:test
```

**정상 흐름**
- [ ] **설계 원문 예시 골든** — 카드 4장(인테리어·아르바이트·키오스크·광고), 8~12월 기본 여유 +480/+500/+450/+460/+800만, 단독 효과를 원문 표대로 둘 때: 쌍 값 9칸, 후보 점수 11개(−80/−55/−650/−80/−45/−400/+10/−10/−350/+380/+400만), 제거 후보 3개(인테리어@12, 아르바이트@12, 키오스크@12), 감소액(0/5/20만), **첫 제거 = 인테리어@12월**이 모두 일치한다.
- [ ] 미달이 전혀 없는 입력에서도 여유액으로 슬롯이 구분돼 지워진다(카드 ID 순 제거가 아니다).
- [ ] 같은 달 짝이 없는 후보는 단독 여유액을 점수로 쓴다(짝 많은 + 달보다 먼저 지워지지 않는다).
- [ ] 지키기형: 미달 합계가 같으면 최저 잔액 큰 쪽이 앞선다. 미달 월 수가 달라도 순위가 바뀌지 않는다.
- [ ] 최고 매출형: 매출이 같으면 최저 잔액 큰 쪽이 앞선다. 운영손익이 달라도 순위가 바뀌지 않는다.
- [ ] 유효 후보 수백 개를 무작위 순서로 넣어도 **힙 상위 10개 = 전체 정렬 후 앞 10개**(속성 테스트, 시드 고정).
- [ ] 힙에서 리스트로 옮긴 결과가 rank 오름차순이다.
- [ ] V8 MAX_REVENUE 실행에서 KEEP_RESERVE 상위 10개도 저장·조회된다.
- [ ] OPT-02가 관점별 최대 10개를 rank 순으로 내리고, 각 `simulationResultId`가 존재한다.
- [ ] SIM-02 `improvementSuggestions`가 새 행에서 최대 10개를 낸다.

**실패 흐름**
- [ ] V8 MAX_REVENUE `reserveRatio=null` → `IllegalArgumentException` / CARD-06 `400`.
- [ ] V7 MAX_REVENUE `reserveRatio=0.3` → 거부(옛 규칙 유지).
- [ ] V30 이후 DB에 V8 MAX_REVENUE 비율 null 저장 시도 → CHECK 위반. V6·V7 기존 행은 그대로 통과(`SimulationStorageMigrationTest`).
- [ ] 매출 미공급 → MAX_REVENUE 목록 0개, 예외 없이 `SUCCEEDED`.

**Edge Case**
- [ ] 두 1등이 같은 배치 → 두 행 모두 `selected=true`, `duplicateAcrossProfiles=true`. 2위 이하의 같은 배치는 `false`.
- [ ] 모든 카드가 후보 1개 → 축소가 멈추고 `reachedTarget=false`, 전수 탐색 진행.
- [ ] 후보 점수·감소액이 전부 같은 입력 → 카드 ID → 월 순으로 결정론적 제거, 두 번 실행해 결과 동일.
- [ ] `BEST_SO_FAR`(예산 소진)에서도 저장된 상위 10개가 정렬돼 있다.
- [ ] 과거 Job 입력에 `tolerance` 키가 있어도 실패하지 않는다.

**회귀**
- [ ] `./gradlew :simulation-service:test` 전체 통과. 허용오차 밴딩을 전제로 한 기존 테스트는 **요구사항 변경(FR-OPT-007)을 근거로** 기대값을 바꾸며, 바꾼 테스트 목록을 MR에 적는다.
