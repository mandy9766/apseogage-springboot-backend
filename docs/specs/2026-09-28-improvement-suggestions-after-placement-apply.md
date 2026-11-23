# 추천 배치 적용 뒤 결과의 "다른 후보 배치"가 비는 문제 수정 + 월말 잔액 비교 막대

작성일: 2026-09-28
Jira: 미정 — 확인 필요

근거 Requirement:
- FR-SIM-023 (개선 제안은 Engine으로 다시 계산한 후보에서 만들고, 제안마다 변경 조건·예상 최저 잔액·차이·재계산 결과 ID를 둔다)
- FR-OPT-008 (유형별 상위 최대 10개를 순위대로 제시)
- BR-013 (금액·날짜는 Engine 또는 승인 입력으로 추적 가능)
- BR-014 (유효 대안이 없으면 임의 대안을 만들지 않는다)

관련 API:
- SIM-02 (`GET /api/v1/businesses/{businessId}/stores/{storeId}/simulation-results/{resultId}`) — `improvementSuggestions[]`
- SIM-I01 (Simulation 내부 결과 조회 — SIM-02의 몸통)

관련 Event:
- 없음

이전 Spec:
- docs/specs/2026-09-14-be035-plan-selection-and-improvements.md (`improvementSuggestions` 최초 조립)
- docs/specs/2026-09-24-search-v2-reduction-and-top10-ranking.md (관점별 상위 10개 저장)

요구사항과 차이:
- 없음. FR-SIM-023의 "재계산 결과"는 그대로 저장된 후보 결과를 쓴다. 조회 시점에 Engine을 다시 돌리지 않는다 (sim.md 기존 규칙 유지).

API 변경 여부:
- 있음 — SIM-02 / SIM-I01 응답 `improvementSuggestions[]`에 `monthlyEndingBalances` 필드 **추가**(기존 필드 변경·삭제 없음). Living Document(`docs/api-spec/endpoints/sim.md`, `docs/api-spec/internal/simulation.md`) 갱신은 사용자 승인 후.

Event Contract 변경 여부:
- 없음

## 목표

시연 흐름(유형 정하기 → 배치 화면에서 AI 추천 [적용] → [이 배치로 확정])에서 결과 화면 오른쪽 개선 패널이 항상
"지금은 더 나은 배치를 찾지 못했어요."로 나온다.

원인: 추천 탐색(`optimization_run`)은 **적용 전 버전**(예: v3)에 저장된다. 적용하면 카드 PATCH마다
`CardStorageService.mutate → versions.copy()`로 새 버전(v4)이 생기고 최종 결과는 v4로 계산된다.
`JdbcOptimizationRunRepository.findImprovementSuggestions`는 `scenario_version_id = 결과 버전`만 찾으므로 0건이다.

이 작업은
1. 같은 시나리오의 **직전 탐색**에서 저장된 관점별 상위 10개를 찾아 싣고,
2. 이미 적용한 배치는 빼고,
3. 화면에서 "다른 후보 배치"로 이름을 바꾸고 **지금 배치 vs 후보 배치 월말 잔액 막대**를 보여 준다.

모든 숫자는 Engine이 저장한 값이다. 새로 계산하지 않는다.

## 구현 범위

### 1. 탐색 찾기 — `JdbcOptimizationRunRepository.findImprovementSuggestions`

결과 행의 `(scenarioVersionId, twinVersionId)`로 쓸 `optimization_run` 1건을 고른다.

1. `status='SUCCEEDED'`
2. `twin_version_id = 결과 twinVersionId` (자료 기준이 다른 탐색은 쓰지 않는다 — BR-020 취지)
3. 탐색 버전이 **결과와 같은 시나리오**(`scenario_version.scenario_id` 동일)이고 `version_no ≤ 결과 version_no`
4. 순서: `version_no DESC, completed_at DESC` 첫 건

기존처럼 `perspective = 결과 operatingPolicy.profileType`, `is_duplicate=false`, `rank_no` 오름차순, 최대 10개.
반환 행에 **탐색의 `scenario_version_id`** 와 **후보 결과의 `profile_evaluation`**(월별 `month`·`endingBalance` 추출용)을 추가한다.

### 2. 옛 탐색 사용 조건 — `SimulationResultQuery.improvementSuggestions`

탐색 버전 ≠ 결과 버전이면, 두 버전의 카드(`JdbcCardSnapshotRepository.findAll`)를 비교해 **실행 월만 다를 때만** 쓴다.

- 같아야 하는 것: 카드 ID 집합, 카드별 `enabled`·`scheduleMode`·`runDurationMonths`·허용 월(월 값)·`effects`(레코드 전체)
- 달라도 되는 것: `executionMonths`, `locked`, `createdAt`/`updatedAt`, AI 요약 필드
  - `locked`는 배치 저장(`livePlacementInput.placementChanges`)이 실행 월과 함께 바꾸는 배치 속성이다.
- 하나라도 다르면 빈 배열 (카드 구성이 바뀐 뒤의 옛 후보를 싣지 않는다 — BR-014)

카드 ID·효과 ID·효과 생성 시각은 버전 복사 시 그대로 옮겨진다 (`CardStorageService.mutate` → `JdbcCardSnapshotRepository.insert`).
그래서 `effects`는 레코드 전체를 비교한다.

`ResultExplanationReader`(AI 설명 whatIf)도 같은 조회를 쓴다. 이전 버전 탐색의 1등은 이미 적용한 배치일 수 있으므로
그쪽은 **탐색 버전 = 결과 버전**인 후보만 쓰도록 필터해 기존 동작을 유지한다.

### 3. 이미 적용한 배치 제외

후보 `modifiedConditions`(`{cardId: "YYYY-MM"}`)의 모든 항목이 결과 버전 카드의 첫 실행 월(`executionMonths` 최소 월)과 같으면 그 후보를 뺀다.
빼고 남은 후보를 기존 순위 그대로 싣는다 (`rank` 값은 저장값 유지, 재번호 매기지 않음).

### 4. 응답 필드 추가 — `improvementSuggestions[].monthlyEndingBalances`

- 형태: `[{ "month": "YYYY-MM", "endingBalance": number }]` (12개, 월 오름차순)
- 출처: 후보 `simulation_result.profile_evaluation.monthly[].endingBalance` (저장값 그대로)
- `profile_evaluation`이 없거나 `monthly`가 비면 `null` (0원으로 채우지 않는다)

### 5. Gateway 투영 — `SimulationResultProjection.report`

`improvementSuggestions` 항목 허용 필드에 `monthlyEndingBalances`를 추가한다.
현재 `fields()`는 leaf 배열 원소가 문자열이 아니면 거부하므로, `dataBasis.actualRange`와 같은 방식으로
항목마다 `monthlyEndingBalances`를 `month endingBalance` 필드만 가진 객체 배열로 **별도 투영**한다.
그 밖의 구조는 계속 거부한다.

### 6. 프론트 — `PublicResultSections.tsx`의 `ResultSuggestions`

- 제목 `이렇게 바꿔보면` → `다른 후보 배치` (eyebrow `계산된 개선 방법`, 빈 문구, `다음 안 보여주기`는 유지). 결과를 불러오기 전 같은 자리의 대기 패널(`PublicResultReport.tsx`)도 같은 제목으로 맞춘다.
- `result-api.ts` 스키마에 `monthlyEndingBalances: z.array({month, endingBalance: money}).nullish()` 추가
- 문구 아래에 **월말 잔액 비교 막대** (인라인 SVG, 높이 약 150px, 새 파일·라이브러리 없음)
  - 달마다 막대 2개: 회색 = 지금 배치(`report.scenarioMonthly[].endingBalance`), 초록 = 이 후보(`monthlyEndingBalances`)
  - 후보 막대가 최소 유지 잔액(`report.dailyRisk.minimumReserveAmount`) 미만이면 주황, 0원 미만이면 빨강
  - 최소 유지 잔액 높이에 점선 기준선, 0원 기준선
  - x축 짝수 달만 월 이름, y축은 만원 단위 눈금 3개(`manwon`)
  - `aria-label="지금 배치와 이 후보의 월말 잔액 비교"`
  - "다음 안 보여주기"로 넘기면 초록 막대만 바뀐다
  - 두 배열의 월이 12개로 맞지 않거나 `monthlyEndingBalances`가 없으면 그래프를 그리지 않는다(문구만)

## 제외 범위

- 탐색 원본 추적 컬럼(Migration) 추가 — 버전 비교로 충분하다
- 조회 시 Engine 재실행, 후보 재계산
- 후보 결과에 일별·월별 타임라인 저장
- OPT-02 `plans[]`, 배치 화면(`LiveScenarioEditor`) 변경
- 배치 화면의 추천 탭(지키기형/최고 매출형) 전환이 결과 유형을 바꾸게 하는 것 — 결과 유형은 계속 "유형 정하기"에서 저장한 `operatingPolicy.profileType`
- 기존 큰 차트(`ComparisonChart`) 변경·재사용
- AI 설명(`tradeoffs`) 생성 범위 변경

## 핵심 설계

- **읽기 전용.** 트랜잭션은 기존 `@Transactional(readOnly = true)` 그대로. 쓰기·동시성·멱등성 영향 없음.
- **탐색 선택 기준을 버전 번호로 둔다.** 결과 버전보다 뒤의 탐색(결과 이후에 다시 찾기)은 그 결과와 무관하므로 제외한다.
- **해상도 일치.** `minimumBalanceDelta`는 기존대로 후보 월별 최저 잔액 − 결과 `minimum_month_end_balance`(OQ-035 재발 방지 주석 유지). 막대도 양쪽 모두 월말 잔액이다.
- **추정하지 않는다.** 조건에 맞는 탐색이 없거나, 카드가 달라졌거나, 모두 제외되면 빈 배열 → 화면은 기존 빈 문구.
- 결과 화면에 뜨는 목록은 적용한 1등을 뺀 나머지라 `minimumBalanceDelta`가 대부분 음수다. 제목을 "다른 후보 배치"로 바꿔 "개선"으로 읽히지 않게 한다.

## API 영향

- SIM-02 / SIM-I01: `improvementSuggestions[].monthlyEndingBalances` 추가 (nullable). 기존 필드 의미 변경 없음.
- `improvementSuggestions` 채우는 조건 설명 변경: "같은 버전 탐색" → "같은 시나리오·같은 Twin의 결과 버전 이하 최신 탐색, 실행 월 외 카드 동일, 적용 배치 제외".
- 갱신 대상 Living Document (승인 후): `docs/api-spec/endpoints/sim.md` SIM-02 필드 표 / `docs/api-spec/internal/simulation.md` `improvementSuggestions` 행.

## DB 영향

- 없음 (Migration 없음). 기존 `optimization_run`·`optimization_candidate`·`simulation_result.profile_evaluation`·`scenario_version` 조회만 추가.

## Event 영향

- 없음

## 예외 상황

| 상황 | 동작 |
|---|---|
| 같은 시나리오에 성공한 탐색이 없다 | 빈 배열 |
| 탐색 Twin 버전이 결과와 다르다 | 그 탐색은 후보가 아니다 → 없으면 빈 배열 |
| 탐색 뒤 카드 추가·삭제·금액/효과/허용 월 변경 | 빈 배열 |
| 사용자가 적용 후 카드를 드래그해 배치가 1등과 다르다 | 1등도 제외되지 않고 목록에 남는다 (정상) |
| 모든 후보가 적용 배치와 같다 | 빈 배열 |
| 후보 `profile_evaluation`이 없다 | 그 후보의 `monthlyEndingBalances=null`, 화면은 그래프 없이 문구만 |
| `BASELINE`(운영 정책 없음) | 기존대로 빈 배열 |
| Gateway가 `monthlyEndingBalances`에서 허용 외 구조를 받는다 | 기존 규칙대로 `SERVICE_UNAVAILABLE` |

## 테스트 기준

### 정상 흐름
1. (Repository, Testcontainers — CI) 탐색 v3 + 결과 v4(같은 시나리오·Twin) → v3 탐색의 같은 관점 후보가 순위순으로 반환된다.
2. (Repository) 같은 시나리오에 v2·v3 탐색이 있으면 v3가 선택된다. v5 탐색(결과 v4 이후)은 선택되지 않는다.
3. (Query 단위) 카드가 실행 월만 다르면 후보가 실리고, 적용 배치와 같은 후보는 빠진다.
4. (Query 단위) `monthlyEndingBalances`가 후보 `profile_evaluation.monthly`의 월·잔액과 같다.
5. (Gateway 단위) `monthlyEndingBalances`가 `month`·`endingBalance`만 남기고 투영된다.
6. (FE vitest) 제목 `다른 후보 배치`, 그래프 `aria-label` 존재, 다음 안으로 넘기면 후보 막대 값이 바뀐다.
7. (FE vitest) 최소 유지 잔액 미만 후보 월은 주황, 0원 미만은 빨강 클래스/색.

### 실패 흐름
8. (Query) 탐색 뒤 카드 금액이 바뀌었으면 빈 배열.
9. (Query) Twin 버전이 다른 탐색만 있으면 빈 배열.
10. (Gateway) `monthlyEndingBalances` 원소에 객체 필드가 섞이면 거부.
11. (FE) `monthlyEndingBalances` 없음 → 그래프 없이 문구만, 빈 배열이면 기존 빈 문구 1회.

### Edge Case
12. 기존 같은 버전 탐색 테스트(`SimulationResultQueryImprovementSuggestionsTest`, `JdbcOptimizationRunRepositoryTest`, `SimulationResultGatewayTest`)가 그대로 통과한다.
13. 로컬 실행: 백엔드 단위 테스트(Query·Gateway), FE `npx vitest run src/features/result-comparison`, `npx tsc --noEmit`. Testcontainers 테스트는 CI에서 확인한다 (로컬 Docker 없음).
