# 대시보드 API

2026-09-08 v6 반영: [카드·배치·결과 연결 규칙](../prototype-v6.md)의 OperatingPolicy·GoalEvaluation과 [CardEffect](../card-effect.md)를 따른다. API 상태는 REVIEW이며 코드/저장소 반영 완료를 뜻하지 않는다.

> ID 접두사: `DASH` · 등록 1건 · 기준 버전: v1.5

가게 현황과 적용 결과 대시보드 계약을 관리한다. 공통 인증·오류·날짜·금액 규칙은 [API 공통 규약](../common.md)을 따른다.

| ID | API 이름 | Method | Path | 상태 | 담당자 |
| --- | --- | --- | --- | --- | --- |
| `DASH-01` | 대시보드 조회 | `GET` | `/businesses/{businessId}/stores/{storeId}/dashboard` | `REVIEW` | 박재명 팀장 |

## v6 결과 확장

최종 결과 또는 현재 적용 결과 응답에 `operatingPolicy`와 `goalEvaluation`을 추가한다. [GoalEvaluation](../prototype-v6.md#3-goalevaluation)의 월별 targetBalance/shortfall·계획 매출·운영손익·목표 미달/현금 부족 상태를 같은 Result Snapshot에서 읽는다. `BASELINE`은 operatingPolicy=null이다. 기존 스칼라 reserveFloor만으로 월별 목표를 표현하지 않는다. 역사 결과의 단일 기준은 당시 정책 버전과 함께 유지한다.

## 상세 명세

## [DASH-01] 대시보드 조회

| 항목 | 내용 |
| --- | --- |
| 상태 | `REVIEW` |
| 담당자 | 박재명 팀장 |
| 담당 서비스 | Financial / Simulation — Scenario는 Simulation 내부 도메인 |
| 요구사항 | FR-TWIN-007, FR-TWIN-010, FR-TWIN-011, FR-TWIN-013, FR-TWIN-014, FR-TWIN-016, FR-TWIN-018, FR-TWIN-019, FR-TWIN-020, FR-TWIN-022 · FR-SCN-027, FR-SCN-028 · FR-RES-009, FR-RES-018, FR-RES-019 · FR-SIM-010 · NFR-035 · BR-007, BR-008, BR-028, BR-036, BR-037, BR-039, BR-040, BR-046 |
| 인증 | Bearer Access Token |

한 화면에서 현재 실제 현금 상태, 직전 12개월 실적, ACTIVE 계획 또는 기본 예상의 향후 12개월 결과와 확인할 변화를 조회한다.

### 1. Request

`GET /api/v1/businesses/{businessId}/stores/{storeId}/dashboard`

Query: `baseMonth=YYYY-MM`, `historyMonths=12`, `forecastMonths=12`.

요청 본문 없음.



### 2. Response — 200 OK

| 필드 | 설명 | 타입 |
| --- | --- | --- |
| businessId/storeId | 응답이 속한 권한 경계와 분석 단위 | string/string |
| baseMonth | 전망 12개월의 첫 달. 적용 Result의 기준월 | YYYY-MM |
| asOf | 데이터 기준 시각 | datetime |
| current | 현재 잔액·사용 가능 현금과 차감 구성·이번 달 실제 유입/유출/순현금 | object |
| operatingPolicy | v6 운영 목표 Snapshot. 기본 예상은 null | object/null |
| goalEvaluation | 적용 결과의 월별 목표·미달·성과·해상도. BASELINE은 null | object/null |
| appliedResult | ACTIVE_PLAN 또는 BASELINE과 결과 ID·Twin·Scenario·Engine 버전 | object |
| historicalMonthly | 직전 12개월 실제 유입·유출·순현금흐름 | array |
| forecastMonthly | 적용 결과의 향후 12개월 월별 값 | array |
| forecastSummary | 향후 3개월/연간/월평균 순현금·음수 월 수·최저 순현금 월과, SIM-02 `monthlyRisk`에서 그대로 읽는 월말 위험 지표(최저 월말 잔액과 월·Cash Gap·최소 유지 잔액 위반·목표 마진·회복 월)·종료 잔액·해상도·한계 | object |
| upcomingCashflows | 향후 30일 예정 유입·유출 | array |
| planSchedule | 현재 적용 결과의 12개월 카드/효과 일정. 아래 상세 정의 참고. BASELINE은 빈 배열, 조회 불가는 null | array/null |
| changes | 미확인 중요 변화 | array |
| dataQuality | 수집 범위·신뢰 수준 | object |

```json
{
  "businessId": "biz_01JAV8Q3M7XKPZ9WY2RTBCDEF",
  "storeId": "str_01JAV8Q3M7XKPZ9WY2RTBCDEG",
  "baseMonth": "2026-09",
  "asOf": "2026-09-02T10:00:00+09:00",
  "current": {
    "cashBalance": 12800000,
    "availableCash": 7600000,
    "availableCashBreakdown": {
      "remainingFixedCosts": 4200000,
      "taxReserve": 1000000
    },
    "currentMonthCashIn": 9500000,
    "currentMonthCashOut": 8100000,
    "currentMonthNetCashFlow": 1400000
  },
  "appliedResult": {
    "type": "ACTIVE_PLAN",
    "scenarioId": "scn_01",
    "resultId": "res_01",
    "label": "겨울 확장 계획",
    "twinVersion": 14,
    "scenarioVersion": 5,
    "engineVersion": "1.3.0"
  },
  "historicalMonthly": [
    {
      "month": "2025-09",
      "cashIn": 9800000,
      "cashOut": 8700000,
      "netCashFlow": 1100000
    }
  ],
  "forecastMonthly": [
    {
      "month": "2026-09",
      "cashIn": 23000000,
      "cashOut": 20500000,
      "netCashFlow": 2500000,
      "endingBalance": 8100000
    }
  ],
  "forecastSummary": {
    "nextThreeMonthsNetCashFlow": 6800000,
    "annualNetCashFlow": 25000000,
    "averageMonthlyNetCashFlow": 2083333,
    "negativeNetCashFlowMonthCount": 2,
    "lowestNetCashFlowMonth": "2026-11",
    "minimumMonthEndBalance": 4200000,
    "minimumMonthEndBalanceMonth": "2027-01",
    "riskResolution": "MONTHLY",
    "endingBalance": 7600000,
    "firstCashGapMonth": null,
    "firstReserveBreachMonth": "2027-01",
    "reserveBreachMonthCount": 1,
    "maximumMonthEndShortfall": 0,
    "minimumGoalMargin": -1800000,
    "cashGapRecoveryMonth": null,
    "reserveRecoveryMonth": "2027-02",
    "limitations": [
      "2026-10 이후는 월말 해상도입니다."
    ]
  },
  "upcomingCashflows": [],
  "planSchedule": [
    {
      "id": "schedule_01",
      "resultId": "res_01",
      "cardId": "card_01",
      "effectId": "effect_01",
      "month": "2026-09",
      "title": "광고비 집행",
      "cashDelta": -1000000
    }
  ],
  "changes": [],
  "dataQuality": {
    "actualFrom": "2025-09-01",
    "actualTo": "2026-09-01",
    "confidence": "HIGH"
  },
  "operatingPolicy": {
    "profileType": "KEEP_RESERVE",
    "reserveRatio": 0.3,
    "basis": "BASELINE_REVENUE",
    "targetMetric": "MONTH_END_CASH_BALANCE",
    "policyVersion": "V6_20260908"
  },
  "goalEvaluation": {
    "monthly": [
      {
        "month": "2026-09",
        "baselineRevenue": 20000000,
        "storeReserveWish": 2000000,
        "targetBalance": 6000000,
        "endingBalance": 8100000,
        "shortfall": 0
      },
      {
        "month": "2027-01",
        "baselineRevenue": 20000000,
        "storeReserveWish": 2000000,
        "targetBalance": 6000000,
        "endingBalance": 4200000,
        "shortfall": 1800000
      }
    ],
    "shortfallMonthCount": 1,
    "totalShortfall": 1800000,
    "minimumGoalMargin": -1800000,
    "totalRevenue": 276000000,
    "totalOperatingResult": 24000000,
    "hardConstraintsSatisfied": true,
    "status": "TARGET_SHORTFALL",
    "riskResolution": "MONTHLY",
    "limitations": [
      "월말 자료 기반이며 월중 자금 부족을 배제할 수 없습니다."
    ]
  }
}
```

배열 예시는 SIM-02의 동일 res_01에서 일부 월만 발췌했다. 실제 forecastMonthly/goalEvaluation.monthly는 12개월이며 같은 월의 잔액이 일치해야 한다. `nextThreeMonthsNetCashFlow`는 `baseMonth` 다음 달부터 3개월의 `forecastMonthly[].netCashFlow` 합계다. `annualNetCashFlow`·`averageMonthlyNetCashFlow`·`negativeNetCashFlowMonthCount`의 정의와 반올림 규칙은 SIM-02와 같다. `lowestNetCashFlowMonth`는 12개월 중 순현금흐름이 가장 작은 월이며 최저 잔액 발생 시점과 같은 개념이 아니다. 위험 시점은 `riskResolution`이 나타내는 원래 계산 해상도를 유지하고 판정 한계는 `limitations`에서 숨기지 않는다.

#### forecastSummary 위험 지표 필드명 정렬 — REVIEW, 2026-09-11

`forecastSummary`의 위험 지표는 **SIM-02 `monthlyRisk`의 같은 저장값**이다. 두 문서가 같은 값을 다른 이름으로 정의하고 있어 SIM-02와 엔진 구현(`MonthlyRisk`)의 이름으로 통일한다. DASH-01 소유자 확인 전이므로 상태는 `REVIEW`이며, 이전 이름을 쓰던 소비자는 아래 표로 옮긴다 ([OQ-035](../../open-questions.md)).

| 이전 이름 | 현재 이름 | 정정 사유 |
| --- | --- | --- |
| `minimumBalance` | `minimumMonthEndBalance` | 월말 배열 평가값이다. 일별 축의 `dailyRisk.minimumBalance`(월중 최저)와 이름이 겹쳐 FR-TWIN-014·FR-SIM-007의 해상도 구분이 무너졌다 |
| `minimumBalanceAt` | `minimumMonthEndBalanceMonth` | 값이 `YYYY-MM`인데 이름이 일자를 암시했다 |
| `firstCashGapAt` / `firstReserveBreachAt` | `firstCashGapMonth` / `firstReserveBreachMonth` | 같은 이유. 월 단위 값이다 |
| `maximumShortfall` | `maximumMonthEndShortfall` | `max(0, -minimumMonthEndBalance)`. 일별 `dailyRisk.maximumShortfall`과 다른 값이다 |
| `safetyMargin` | `minimumGoalMargin` | BR-007의 `min(월말 잔액 - 해당 월 목표)`다. 목표가 없으면 `null`이며 0원으로 채우지 않는다 |
| `recoveryAt` | `cashGapRecoveryMonth` / `reserveRecoveryMonth` | FR-SIM-010이 두 회복 시점을 **각각** 계산하도록 요구한다. 하나의 필드로 합치면 어느 쪽 회복인지 구분할 수 없다 |

`dailyRisk`의 30일 지표는 이 객체에 담지 않는다. 30일 축이 필요하면 같은 `resultId`의 SIM-03을 읽는다.

### 2-1. 맞춤 계획 일정 — 최종 프로토타입 정합화, REVIEW

`planSchedule`은 신규 저장 엔티티가 아니라 Simulation이 소유하는 적용 계획·카드/효과·결과를 읽어 만든 조회 모델이다. 이 문서 보완은 서버 구현이나 소비자 승인 완료를 뜻하지 않는다. 기존 `upcomingCashflows`는 Financial의 향후 30일 예정 거래이며 이 필드를 대체하지 않는다.

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| id | string | 같은 결과 내 일정 항목의 유일한 식별자 |
| resultId | string | `appliedResult.resultId`와 같아야 함. 다른 결과 일정 혼합 금지 |
| cardId | string | 적용 결과에 연결된 카드 식별자 |
| effectId | string/null | 개별 효과인 경우 해당 효과 식별자. 카드 전체 일정이면 null |
| month | YYYY-MM | `forecastMonthly`의 12개월 안에 있는 실행/효과 적용 월 |
| title | string | 표시 이름. 카드 직접 지출과 나비효과를 구분할 수 있는 이름 |
| cashDelta | integer won | 해당 일정이 그달 입출금에 미치는 부호 있는 현금 변화액. 계산 엔진이 제공하며 FE가 효과율에서 재계산하지 않음 |

- 응답은 월 오름차순이며 같은 월 안의 일정 순서는 서버가 안정적으로 유지한다. 반복 카드/다월 효과는 월별 일정으로 펼치되 같은 효과·회차를 중복 집계하지 않는다.
- 오른쪽 일정의 월말 잔액은 동일 `forecastMonthly[month].endingBalance`를 읽는다. 각 일정 금액의 합계만으로 잔액을 계산하지 않는다.
- `[]`은 일정 없음, `null` 또는 이 확장 전 응답의 필드 누락은 일정 미제공/조회 불가다. 없는 일정을 샘플로 채우지 않는다. 다른 사업장/다른 Result/기간 밖 일정은 표시하지 않는다.
- UI의 만원 표시는 원 단위 정수를 정확히 환산한 표현이다. API는 원 단위를 유지한다. `cashDelta`는 조회 증감값이며 카드 생성 요청의 절댓값 규칙을 바꾸지 않는다.

### 3. 오류 계약

| HTTP | code | 조건 |
| --- | --- | --- |
| 401 | UNAUTHORIZED | 인증 실패 또는 Access Token 만료 |
| 404 | RESOURCE_NOT_FOUND | 사업장·매장·대상 리소스가 없거나 접근할 수 없음 |
| 409 | VERSION_CONFLICT | If-Match 또는 기준 버전 충돌 |

### 4. 프런트 처리

- 현재 잔액·사용 가능 현금·순현금흐름을 서로 다른 용어로 표시한다.
- [최종 프로토타입](../../PROTOTYPE_FINAL_ALIGNMENT.md)의 99% 충실 구현 원칙에 따라 한 줄 결과 요약·왼쪽 차트·오른쪽 맞춤 계획 일정을 먼저 배치한다. KPI·데이터 기준은 접힌 상세에서 조회하며 첫 화면에 별도 KPI 줄을 강제하지 않는다.
- 비교/전망 전환은 같은 Result를 유지한다. 일정이나 월을 선택하면 해당 월의 정확한 원 단위 수치를 표시한다.
- ACTIVE가 없으면 적용 결과 라벨을 `기본 예상`으로 표시한다.

### 5. 백엔드·데이터 구현 메모

- [고정 아키텍처](../../아키텍쳐_v2.html)를 따른다. 브라우저는 같은 오리진의 `/api/v1`을 통해 Nginx → Gateway로 요청한다. Financial/Simulation의 Private 주소나 DB에 직접 접근하지 않는다.
- 현재 금융정보는 Financial, 적용 계획·Run·Result는 Simulation 책임이다. 이 문서는 별도 Scenario Service 신설을 뜻하지 않는다. 통합 응답을 조합하는 구체적 내부 구현은 서비스 간 계약과 함께 확인하며 FE가 금융 수치를 재계산하지 않는다.
- KPI와 forecastMonthly는 동일 resultId·baseMonth에서 생성한다.
- current의 실제 확정값과 forecastMonthly의 전망값을 섞지 않는다. `availableCash`는 `cashBalance - remainingFixedCosts - taxReserve`이며 부채를 차감하거나 상계하지 않는다.
- 직전 12개월 실제와 향후 12개월 예측을 연속된 하나의 시계열로 위장하지 않는다.
- `forecastSummary`·`operatingPolicy`·`goalEvaluation`은 조회 시점에 다시 계산하지 않고 같은 `resultId`에 저장된 Engine 값을 그대로 반환한다. 계산 소유는 BE-024이며 저장·조회 일관성은 BE-023이다.

### 6. 검증 항목

- [ ] ACTIVE 유무에 따라 appliedResult가 정확히 전환된다.
- [ ] 월 라벨이 결과 상세와 한 칸도 어긋나지 않는다.
- [ ] `businessId`·`storeId`·`baseMonth` 및 appliedResult의 resultId·Twin·Scenario·Engine 버전이 SIM-02의 동일 결과와 일치한다.
- [ ] forecastMonthly 12개월의 현금 필드·월말 잔액·요약 KPI가 SIM-02의 같은 배열과 원 단위까지 일치한다.
- [ ] 향후 3개월 누적은 기준월을 제외한 다음 달부터 3개월이며, 자료 부족·미관측을 0원으로 채우지 않는다.
- [ ] 현재 잔액·가용 현금·이번 달 실제 순현금·전망 순현금·월중 최저·최저 월말잔액을 서로 다른 개념으로 유지한다.
- [ ] 계획 일정의 결과 ID·월말 잔액이 현재 적용 Result/forecastMonthly와 일치한다.
- [ ] 일정 없음·조회 전 상태에서 임의 일정/금액을 채우지 않는다.
- [ ] `forecastSummary`의 월말 위험 지표가 SIM-02 `monthlyRisk`의 같은 이름 필드와 원 단위까지 일치한다.
- [ ] `minimumGoalMargin`이 목표 없는 기본 예상에서 `null`이고 0원으로 채워지지 않는다.
- [ ] `cashGapRecoveryMonth`와 `reserveRecoveryMonth`가 분리되어 제공된다.
