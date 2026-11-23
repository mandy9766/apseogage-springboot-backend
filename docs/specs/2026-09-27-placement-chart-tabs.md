# 카드 배치 그래프 탭 — 통장 잔액 · 매출 · 현금 유보

작성일: 2026-09-27

Jira: 미정 — 확인 필요

근거 Requirement:
- FR-SCN-027 — 지키기형은 기준 월 순현금흐름 × 확인한 비율을 그 달의 순현금 유보 목표로 쓴다. 최고 매출형은 12개월 계획 매출 합계를 우선한다
- FR-SCN-031 — 지키기형 순위 = 유보 목표 미달 합계 → 12개월 최저 월말 잔액
- FR-OPT-007 — 운영 유형의 목표로 유효 후보의 순위를 정한다
- FR-OPT-008 — 두 유형의 상위 배치를 유형별로 제시하고 사용자가 한 안을 고른다
- BR-040 — 지키기형은 순현금 유보 목표 미달 합계, 최고 매출형은 12개월 계획 매출 합계로 배치를 평가한다
- BR-001 — POS 매출은 현금 유입으로 간주하지 않는다 (매출 축과 현금 축을 섞지 않는다)

관련 API:
- CARD-08 편집기 미리보기 (`docs/api-spec/endpoints/card.md` §CARD-08) — 응답 `monthly[]` 에 필드 추가

관련 Event:
- 없음

이전 Spec:
- docs/specs/2026-09-14-be044-editor-preview-and-result-kind.md (CARD-08 미리보기 응답)
- docs/specs/2026-09-21-keep-reserve-net-cashflow-goal.md (지키기형 목표 = 월 순현금 유보)
- docs/specs/2026-09-25-placement-recommendation-flow.md (배치 화면 추천안 적용 흐름)

요구사항과 차이:
- 없음. CARD-08 계약의 "`netCashFlow`를 잔액으로 대신 표시하지 않는다"(card.md §CARD-08)는 지킨다. 현금 유보 탭은 순현금을 **순현금이라고 이름 붙여** 별도 축에 그린다. 잔액 자리에 대신 쓰지 않는다

API 변경 여부:
- 있음 — CARD-08 `200` 응답의 `monthly[]` 에 `baselineRevenue` · `plannedRevenue` 추가 (nullable, 추가만 하고 기존 필드는 그대로). 미리보기 응답의 `goalEvaluation.totalRevenue` · `totalOperatingResult` 를 같은 계산으로 채운다(지금은 항상 `null`)

Event Contract 변경 여부:
- 없음

## 목표

카드 배치 화면의 그래프는 지금 **월말 통장 잔액**만 보여준다. 그래서 지키기형이 "매달 목표만큼 남겼는지", 최고 매출형이 "매출을 얼마나 키웠는지"가 화면에 드러나지 않는다.

같은 그래프 자리에 탭 세 개(**통장 잔액 · 매출 · 현금 유보**)를 둔다. 각 유형이 1등을 정한 기준을 그 기준의 단위와 눈금으로 보여준다.

## 구현 범위

### 1. Simulation — CARD-08 미리보기 응답에 월별 매출 추가
`ScenarioPreviewService`
- 계획 배치 계산(`plan`)과 같은 카드·같은 Twin 입력으로 `PlannedRevenueCalculator.compute(resolve(stored), baseMonth, 기본 예상 매출 월별, 기본 예상 운영비 월별)`를 한 번 부른다.
  - 최고 매출형 순위(`CandidateEvaluator`)가 쓰는 **같은 계산기**다. 화면의 매출이 순위 기준과 갈라지지 않는다.
- 응답 `monthly[]` 각 행에 두 필드를 싣는다.

| 필드 | 뜻 | 없을 때 |
|---|---|---|
| `baselineRevenue` | 그 달 기본 예상 매출(원, 카드 0장) | `null` |
| `plannedRevenue` | 그 달 카드 매출 효과를 반영한 계획 매출(원) | `null` (`Result.resolved=false`) |

- `goalEvaluation` 이 있으면 `totalRevenue` = `plannedRevenue` 12칸 합계, `totalOperatingResult` = 계산기의 운영손익 합계로 채운다. 계산하지 못하면 지금처럼 `null`이다.
- 두 값은 **매출 축**이다. 잔액·순현금 계산(현금 축)에 섞지 않는다 (BR-001).
- 새 계산은 계획 배치 하나에 한 번이다. 기준 미래(카드 0장)의 매출은 `baselineRevenue` 입력 그대로다.

### 2. Gateway — OpenAPI 스키마만
- Gateway는 미리보기 본문을 그대로 중계한다(`RestCardClient.preview`). 로직은 바꾸지 않는다.
- `CardOpenApiCustomizer` 의 `CardPreviewMonth` 에 `baselineRevenue` · `plannedRevenue`(nullable int64)를 추가한다. 필수 목록에는 넣지 않는다.

### 3. FE — 파싱
`features/scenario-draft/editorPreview.ts`
- `monthly[]` 에 `baselineRevenue` · `plannedRevenue`(정수·nullish)를 추가한다.
- `goalEvaluation.monthly[]` 는 지금 필드(`targetBalance`·`shortfall`)를 그대로 쓴다.
- `LiveScenarioEditor` 가 두 값을 `live.monthly` 로 SimPlace 에 넘긴다(지금 전달 경로 그대로).
- `frontend/src/shared/api/schema.d.ts` 를 OpenAPI 에서 다시 생성한다.

### 4. FE — 그래프 탭 (`pages/ui/simulation.tsx` SimPlace "달마다 통장에 남는 돈" 카드)
그래프 제목 줄에 탭 `[통장 잔액] [매출] [현금 유보]`를 둔다. 같은 자리에서 그래프만 바뀌고, x축(12개월)은 공통이다. **탭마다 y축을 따로 잡는다.**

| 탭 | 그리는 것 | 강조 |
|---|---|---|
| 통장 잔액 (기본) | 지금 막대 그대로 (`endingBalance`) | 지금의 가장 적은 달·가장 많은 달, 지키기형 목표 표시 그대로 |
| 매출 | `plannedRevenue` 꺾은선 + `baselineRevenue` 회색 점선 | 제목 옆 요약: "1년 매출 ○만 · 기본보다 +○만" |
| 현금 유보 | `netCashFlow` 꺾은선 + 목표선(`goalEvaluation.monthly[].targetBalance`, 점선) + 0선 | 목표에 못 미친 달(`shortfall > 0`)은 빨간 점 + "목표 −○만". 제목 옆 요약: "12달 중 ○달 목표 달성" |

- **유형 연결:** 추천안을 판에 적용할 때(`recPick` 이 바뀔 때) 지키기형이면 현금 유보 탭, 최고 매출형이면 매출 탭으로 전환한다. 화면 첫 진입의 기본은 통장 잔액이다. 사장님이 탭을 직접 고른 뒤에는 추천안을 적용해도 탭을 옮기지 않는다.
- **값이 없을 때:**
  - `plannedRevenue` 가 한 칸이라도 `null`이면 매출 탭 본문에 "매출 기준이 없어 보여 드릴 수 없어요"를 보인다. 0으로 채우지 않는다.
  - 현금 유보 탭에서 `goalEvaluation` 이 없으면(유형 미선택) 순현금 선과 0선만 그리고, 요약 대신 "유형을 고르면 목표선이 보여요"를 보인다.
- **라벨:** 현금 유보 탭의 선은 "그 달 들어온 돈 − 나간 돈"으로 설명한다. 잔액이라고 부르지 않는다.
- **비연결 프로토타입:** `live` 가 없으면 탭을 그리지 않고 지금 그래프만 둔다.
- 단위는 지금과 같이 만원 표시(원 → 만원 반올림)다.

## 제외 범위
- 새 그래프 영역·카드 추가 (같은 자리의 탭 전환만)
- 추천안 카드(지키기형·최고 매출형 버튼)의 문구·숫자 변경
- 두 추천안을 동시에 겹쳐 그리는 비교 그래프
- 결과 화면(`simulation-result`) 그래프
- 매출·순현금 계산식 변경, 순위 기준 변경
- 일별 해상도

## 핵심 설계
1. **한 계산기, 두 사용처.** `plannedRevenue`는 최고 매출형 순위를 만든 `PlannedRevenueCalculator`와 같은 함수·같은 분모로 만든다. 그래야 "매출 탭에서 본 합계 = 최고 매출형이 이긴 기준"이 성립한다.
2. **축을 섞지 않는다.** 잔액(쌓인 돈), 매출(번 돈), 순현금(그 달 남긴 돈)은 성격과 크기가 다르다. 싸피식당 기준으로 잔액은 1,700~3,100만, 매출은 1,900~2,600만, 순현금은 −380~+370만이다. 이중 축이나 겹쳐 그리기를 하지 않고 탭으로 나눈다.
3. **모르면 비운다.** 분모가 없으면 `null`이고 화면은 안내한다. 0원 선을 그리지 않는다.
4. **트랜잭션·동시성·멱등성:** 해당 없음. CARD-08은 저장하지 않는 동기 계산이다. 늦은 응답 폐기(`inputVersion`) 규칙은 그대로다.

## API 영향
- CARD-08 `200` 응답 `monthly[]` 에 `baselineRevenue` · `plannedRevenue` 추가 (nullable, 추가 전용이라 기존 클라이언트와 호환)
- CARD-08 응답 `goalEvaluation.totalRevenue` · `totalOperatingResult` 가 계산 가능할 때 채워진다
- **Living Document 수정 필요 (승인 후):** `docs/api-spec/endpoints/card.md` §CARD-08 응답 표에 두 필드 행을 추가하고, `totalRevenue`·`totalOperatingResult` 설명을 "미리보기에서도 채운다"로 고친다

## DB 영향
- 없음

## Event 영향
- 없음

## 예외 상황

| 상황 | 동작 |
|---|---|
| 기본 예상 매출·운영비 분모가 없다 | `baselineRevenue`/`plannedRevenue` = `null`. 매출 탭은 안내 문구를 보인다 |
| 매출 효과가 있는 카드가 없다 | `plannedRevenue` = `baselineRevenue`. 두 선이 겹친다(정상) |
| 운영 유형 미선택 | `goalEvaluation` = `null`. 현금 유보 탭은 순현금 선과 0선만 그린다 |
| 목표가 음수인 달(기준 순현금 음수, FR-SCN-027) | 목표선이 0 아래로 내려간다. 그대로 그린다 |
| 미리보기 실패·STALE | 지금 그래프와 같은 처리. 탭은 마지막 성공 응답으로 그린다 |

## 테스트 기준

**Simulation (JUnit)**
1. 미리보기 `monthly[].plannedRevenue` 12칸이 같은 배치를 `CandidateEvaluator.evaluate` 에 넣었을 때의 `plannedRevenueTotal`과 합계가 같다
2. 매출 나비효과 카드가 걸린 달만 `plannedRevenue > baselineRevenue` 다
3. 분모가 없으면 `baselineRevenue`/`plannedRevenue` 가 `null`이고 `totalRevenue` 도 `null`이다
4. 기존 CARD-08 테스트(`ScenarioPreviewServiceTest` 등)가 그대로 통과한다. `endingBalance`·`netCashFlow` 값이 바뀌지 않는다

**Gateway**

5. OpenAPI 스키마 계약 테스트가 두 필드를 nullable 로 가진다

**Frontend (vitest)**

6. `editorPreview` 가 두 필드를 읽고, 필드가 없거나 `null`이어도 파싱이 실패하지 않는다
7. 탭 전환: 세 탭이 보이고, 매출 탭은 두 선을, 현금 유보 탭은 순현금 선·목표선·0선을 그린다
8. 현금 유보 탭에서 `shortfall > 0` 인 달만 미달 표시가 있고, 요약의 달성 달 수 = 12 − 미달 달 수다
9. 매출 탭 요약의 1년 합계 = `plannedRevenue` 합계, 증가분 = 합계 − `baselineRevenue` 합계다
10. 지키기형 추천 적용 → 현금 유보 탭, 최고 매출형 추천 적용 → 매출 탭으로 한 번 전환한다. 이후 사용자가 고른 탭은 유지한다
11. `plannedRevenue` 가 `null`이면 매출 탭에 안내 문구가 있고 선이 없다
12. `live` 가 없는 프로토타입에서는 탭이 없다
13. `npm run typecheck` · 전체 vitest 통과, Simulation·Gateway 전체 테스트 통과
