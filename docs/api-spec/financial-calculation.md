# 기본 예상·공헌이익·나비효과 API 보완 계약

상태: **REVIEW** · 정리일: 2026-09-08

2026-09-23 자동 기본 예상 후속의 실제 전송 계약은 [baseline-completion](baseline-completion.md)과
[Financial 내부 API](internal/financial.md)를 따른다. schema3의 자동 추정은 기존 schema2의
사용자 승인과 별개이고, 근거가 부족한 부분을 확인 완료로 바꾸지 않는다. 아래 예측/비용 필드안이
모두 구현되었다는 뜻은 아니다. [진행 중 검증](../verification/2026-09-23-auto-baseline-demo.md).

계산 의미의 기준은 [상세 정책](../FINANCIAL_SIMULATION_POLICY.md)과 연결된 FR·BR이다. 아래 필드명·Enum·이행 방식은 FE·BE·AI 검토안이며 `READY` 계약이나 구현 완료를 의미하지 않는다. v6에서 CARD-10 정성 추천을 추가하여 등록 122건·활성 검토 111건이다. 직접 금액·분모·기간·두 운영 유형은 [v6 계약](prototype-v6.md)을 함께 적용한다.

## 1. 적용 범위와 호환성

| 계약 | 보완 내용 |
| --- | --- |
| TWIN-01~05 | 예측·원가 가정의 버전/출처, 카드 없는 기본 예상, 기준월 포함 12개월 |
| CARD-01~03·07 | 원인·대상·단위·증분/대체·비용 연동·확정 상태 저장/복원 |
| CARD-08, SIM-01~03 | 확정 입력 검증, 공헌이익/현금흐름 분리, 위험 해상도 |
| CARD-09 | 기존 직접 입력 요약만 유지. 정성 추천을 같은 응답에 조용히 추가하지 않음 |
| BT-01~02 | 예측 거리별 검증 범위, MAE/WAPE, 단순 기준 방법 비교 |
| RES 및 DASH | 동일 Result 참조, 월중 최저와 월말 최저 구분, 새 수치 재계산 금지 |

CARD-02·03·09와 SCN-03의 효과 예시는 v6 공통 필드를 반영했다. 남은 세부 원가 구성·Adapter 합의와 DTO 검토는 별도로 수행하며 구형 단순 effectType+value 형식을 새 요청에 섞지 않는다. 기존 카드의 의미를 복원할 수 없다면 `INCOMPLETE`와 부족 필드를 표시하는 방향으로 이행한다. 숫자 0이나 추정 원가를 넣어 `READY`로 승격하지 않는다.

관련 API가 `READY`로 전환되기 전에 기존 예시·DTO·저장 매핑·소비자와 이 문서의 필드/검증/오류를 함께 확정해야 한다. DB Enum과 API Enum이 같다고 가정하지 않는다.

## 2. 카드 효과의 계산 의미

기존 [효과 공통 계약](card-effect.md)의 실행 월·DIRECT/RANGE·반복·결제 필드는 유지한다. 다음은 **매출·원가 계산에 사용하는 효과**의 추가 필드안이다. 정산일 이동 등 관계없는 유형에 억지로 요구하지 않는다.

| 추가 필드안 | 형식 | 의미·검증 |
| --- | --- | --- |
| effectRole | DIRECT / BUTTERFLY | 카드 자체 변화와 선택한 파급 가정 구분 |
| rateBasis | BASELINE_REVENUE / BASELINE_OPERATING_EXPENSE / BASELINE_COST_ITEM 또는 null | 나비효과 매출/운영비/선택 비용의 분모. 지출을 매출 기준으로 계산 금지 |
| periodAnchor/enabled/direction | 공통 효과 계약 | 첫 실행/회차별 적용, 켜짐, 대상 증감 방향 |
| changeCause | SALES_VOLUME / SELLING_PRICE / COST_CHANGE / USER_ESTIMATE | 판매량/가격/비용 또는 사용자 확인 집계 가정. 원가 연동에 필요한 정보가 없으면 임의 추론하지 않고 누락 안내 |
| scope.type | STORE / MENU / CHANNEL / COST_ITEM | 계산이 적용되는 범위. 서버가 실제 지원 가능한 범위만 허용 |
| scope.referenceKey | string 또는 null | 품목·채널·원가 항목 식별자. STORE 외에는 필수. 사업장 소유/가용성 확인 |
| valueUnit | KRW / RATE / RATE_POINT | 원 정수 / 상대 비율 / 비율 차이. RATE·RATE_POINT의 0.05는 5%·5%p |
| valueOperation | DELTA / REPLACE | 기존 대비 증감 / 새 총값으로 대체. 조합별 허용 범위 검증 |
| costLink.driver | VOLUME / REVENUE / FIXED | 비용 변화일 때 판매량·관련 매출·고정 금액 중 연동 기준 |
| costLink.referenceMonth | YYYY-MM 또는 null | 기준 판매량에서의 월 비용 증감 등 참조 금액을 입력할 때 필수 |
| costLink.referenceBasis | object 또는 null | 기준월의 수량 또는 가격/구성 일정으로 확인된 집계 기준 참조. 실제 구조·식별자 확정 필요 |
| source | USER_INPUT / PRESET / AI_SUGGESTION | 내용 출처. AI가 작성했음을 확정값 신뢰도로 해석하지 않음 |
| confirmedByUser | boolean | 선택만 한 상태가 아니라 수치·원인·대상·기간 확인 여부 |

서버가 보관할 확인 시점·기준 Snapshot은 클라이언트가 임의 확정하지 않는다. `source=AI_SUGGESTION`이어도 수치·기간은 사용자 입력/승인 근거를 별도로 보존한다. 추천 참조와 실행 가능한 effectId는 구분한다.

### 2.1 입력 의미 예시

| 사용자 입력 | 해석 |
| --- | --- |
| 판매량 +10% | SALES_VOLUME, RATE=0.1, DELTA. 해당 범위 매출과 판매량 연동 비용을 함께 계산 |
| 판매가격 +10% | SELLING_PRICE, RATE=0.1, DELTA. 판매량 유지, 해당 매출 수수료 재계산 |
| 월 고정 광고비 30만 원 추가 | COST_CHANGE, KRW=300000, DELTA, FIXED |
| 기준 판매량에서 원두비 월 100만 원 추가 | COST_CHANGE, KRW=1000000, DELTA, VOLUME와 기준 참조. 판매량 +10%면 추가분도 110만 원 |
| 기존 원두 비용 100→200만 원 | COST_CHANGE, 새 총값 REPLACE. 기존 비용 위에 200만 원을 더하지 않음 |
| 수수료율 2%→3% | RATE_POINT=0.01, DELTA 또는 RATE=0.03, REPLACE. 기존 2%에 상대 +1%와 다름 |

새 총값 대체에 필요한 기존 항목과 기준 단위가 없으면 임의 대체하지 않는다. 비율은 소수로 전송하고 화면에서 % 또는 %p로 표시한다. v6는 양수 크기와 direction=DECREASE로 감소를 표현한다. 음수 value와 direction을 중복 사용하지 않는다. 원가율 전체가 아닌 특정 비용 비중 변경은 적용 대상을 명시해야 한다.

### 2.2 저장·편집·실행 검증

- CARD-02·03은 추가 의미 필드를 정규화하여 저장하고 조회·편집 복원 및 CARD-09 입력에서도 유지한다.
- 미선택 추천은 `effects`에 넣지 않는다. 선택된 미완성 효과는 초안의 `INCOMPLETE`로 표현할 수 있지만 실행하지 않는다.
- `value=0`과 필드 누락은 다르다. RANGE는 최솟값≤최댓값이며 대표값을 몰래 중간값으로 정하지 않는다.
- 서버는 사용자 입력 원가 항목·기준월이 실제 기준 Snapshot과 같은 사업장인지 확인한다.
- 실행 월 이동 시 상대 시작/지속 기간을 다시 해석한다. 비연속 실행 월은 유지하되 같은 기간에 겹치는 효과를 무조건 더하지 않는다.
- 상태 변경형 원가 대체와 반복 지출을 구분한다. 겹침·종료 복원·RANGE 평가 정책이 미정인 입력을 `READY`로 저장하지 않는다.
- 미완성 상태 허용 여부는 저장/실행을 구분한다. 형식·단위 오류는 기존 400 `VALIDATION_ERROR`, 활성 미완성 효과가 있는 실행은 기존 422 `INCOMPLETE_CARD_EXISTS`를 사용하고 `details`에 카드/효과/필드를 식별한다. v6 겹침 검증은 422 OVERLAPPING_EFFECTS_REQUIRE_CONFIRMATION, 구형 입력 재확인은 422 LEGACY_CARD_RECONFIRMATION_REQUIRED로 문서화했다.

v6 지출 증가율은 운영비 금액 변화다. 매출 대비 수수료율/원가율 변경과 별개이며 수량/매출 자동 비용 연동분과 중복되지 않는 추가 변화로 확인받는다. 기간/분모는 [CardEffect](card-effect.md)를 따른다.

## 3. 기본 예상 입력과 추적 필드

TWIN-02·03 조회, TWIN-04 가정 수정, TWIN-05 기본 예상 및 결과의 기준 정보에 아래 내용을 연결한다. TWIN-04의 기존 `materialCostRate` 하나만으로 재료·수수료·고정비 구성이 모두 확보됐다고 판단하지 않는다.

| 필드안 | 내용 |
| --- | --- |
| forecastBasis.asOf / baseMonth | 데이터 기준 시각과 12개월 시작 월 |
| forecastBasis.trainingPeriod | 실제 학습 시작·종료, 누락/휴무 구분 |
| forecastBasis.modelVersion / assumptionVersion | 숫자 모델 및 사용자 가정 버전 |
| forecastBasis.dataQuality | 부족 기간·누락 항목·근사 방식·근거 수준. HIGH/MEDIUM/LOW는 확률 아님 |
| costComponents | 확인된 비용 항목별 driver·범위·참조 금액/비율·효력 기간·출처·확인 상태 |
| currentMonthBasis | 월초/기준 시점 잔액, 실제 누적과 잔여 예상을 결합한 범위 |
| uncertainty | 검증 기반 구간 / 사용자 조건 범위 / 제공 불가를 구분. 상세 응답 형태는 담당자 확정 필요 |

새 데이터는 새 버전을 만든다. 기존 결과를 최신 가정으로 소급 재작성하지 않는다. POS 주문 건수를 음료 잔수로 자동 매핑하거나 자료 없는 메뉴별 원가를 생성하지 않는다.

시스템 기본 모델의 전망과 미승인 사용자/AI 가정을 구분한다. 모델 후보는 시스템 계산 규칙에 따라 선택·버전 고정할 수 있으나 미승인 카드 효과·기초 가정 수정은 적용하지 않는다. TWIN의 기존 `userConfirmed=false` 필드가 자동 적용을 허용한다는 뜻은 아니다.

## 4. 월별 결과와 비교 응답

BE-020(2026-09-16)의 실제 내부 전송은 [FIN-I01 추가 계약](internal/financial.md#fin-i01-확정-twin-snapshot-조회)에 고정했다. `baselineOperatingExpenseMonthly[{month,amount,dataStatus,componentIds,excludedComponentIds}]`는 매출 예상과 같은 12개월이며 미확정 분모는 null/INCOMPLETE다. 현재 관측 POS 수집 완전성·전체 원가·현금 지급 조건이 없어 완전한 현금 전망으로 실행할 수 없다. 부분 구성 목록이 전체 비용 확인을 뜻하지 않는다. 공개 TWIN-05와 팀 REVIEW 상태는 유지한다.

TWIN-05 및 SIM-02의 기본/계획 월별 결과는 다음 의미를 공유한다. CARD-08도 같은 계산 의미를 사용하지만 `PREVIEW`로 유지한다.

| 필드안 | 타입·의미 |
| --- | --- |
| profitabilityMonthly[].month | YYYY-MM, 기준월 포함 12개 |
| profitabilityMonthly[].revenue | 원 정수, 발생 매출 |
| profitabilityMonthly[].variableCost | 원 정수, 해당 매출의 변동비 |
| profitabilityMonthly[].contributionMargin | 원 정수, revenue-variableCost |
| profitabilityMonthly[].operatingExpense | 원 정수, 모델에 포함한 고정·추가 운영비. 변동비 중복 포함 금지 |
| profitabilityMonthly[].operatingResult | 원 정수, contributionMargin-operatingExpense. 회계 순이익으로 명명하지 않음 |
| cashIn / cashOut / netCashFlow / endingBalance | 기존 현금흐름 필드. 정산·지급 일정 적용, 매출-비용으로 대체 금지 |
| effectImpacts[].comparisonBasis | BASELINE / DIRECT_ONLY. 무엇과 비교한 증감인지 필수 |
| effectImpacts[].revenueDelta / variableCostDelta / contributionMarginDelta | 원 정수. 같은 비교 기준의 항목별 차이 |
| effectImpacts[].cashFlowDelta | 정산·지급 일정 반영 후 현금 차이. 공헌이익 변화와 같다고 가정하지 않음 |
| effectImpacts[].sourceEffectIds / assumptionRefs | 계산을 재현할 근거 참조 |

아래는 **비교 의미만 보여주는 부분 예시**이며 전체 API Response가 아니다. 원두 교체로 기준 판매량에서 원가 100만 원 추가, 판매량 10% 증가, 관련 원가는 모두 판매량에 연동된 사례다.

```json
{
  "profitabilityMonthly": [{
    "month": "2026-10",
    "revenue": 11000000,
    "variableCost": 5500000,
    "contributionMargin": 5500000,
    "operatingExpense": 0,
    "operatingResult": 5500000
  }],
  "effectImpacts": [
    {"comparisonBasis":"BASELINE","revenueDelta":1000000,"variableCostDelta":1500000,"contributionMarginDelta":-500000},
    {"comparisonBasis":"DIRECT_ONLY","revenueDelta":1000000,"variableCostDelta":500000,"contributionMarginDelta":500000}
  ]
}
```

복수 카드 상호작용의 기여도 배분 방식은 별도 합의한다. 모든 카드를 한 개씩 제거한 차이를 단순 합산하면 전체 차이와 일치하지 않을 수 있으므로 합계가 정확한 것처럼 표시하지 않는다.

## 5. 위험 지표의 해상도

기존 `summary.minimumBalance`·`firstCashGapAt` 등은 평가 범위·해상도 없이는 의미가 모호하다. 일별 위험과 월별 위험을 아래처럼 분리하고 기존 필드를 월말 값으로 조용히 바꾸지 않는다.

- `dailyRisk`: `riskBasis {from,to,resolution:"DAILY",limitations}`, `minimumReserveAmount`, `firstCashGapAt`, `firstReserveBreachAt`, `minimumBalance`, `minimumBalanceAt`, `maximumShortfall`, `minimumReserveMargin`, `cashGapRecoveryAt`, `reserveRecoveryAt`.
- `monthlyRisk`: `riskBasis {from,to,resolution:"MONTHLY",limitations}`, `minimumMonthEndBalance`, `minimumMonthEndBalanceMonth`, `firstCashGapMonth`, `firstReserveBreachMonth`, `reserveBreachMonthCount`, `maximumMonthEndShortfall`, `minimumGoalMargin`, `cashGapRecoveryMonth`, `reserveRecoveryMonth`.
- `monthlyRisk`의 12칸은 `baseMonth`부터의 캘린더 월이며 일별 30일 뒤에 이어 붙이지 않는다. 두 축은 같은 입력 Snapshot·같은 `engineVersion`에서 각각 계산한다. `firstReserveBreachMonth`는 월말 잔액이 `minimumReserveAmount` 미만인 가장 이른 월, `maximumMonthEndShortfall`은 `max(0, -minimumMonthEndBalance)`다.
- `currentMonthBasis {month, monthStartBalance, actualThrough, actualCashIn, actualCashOut, expectedCashIn, expectedCashOut}`로 기준월 칸의 실제 누적과 잔여 예상을 분리한다. 월별 배열 첫 칸의 `cashIn`·`cashOut`은 각각 실제와 예상의 합이어야 하고 같은 흐름을 두 번 세지 않는다.
- `minimumGoalMargin`은 월별 보유 목표가 있을 때만 계산한다. OperatingPolicy가 없는 기본 예상에서는 `null`이며 목표를 0원으로 가정하지 않는다.
- `dailyRisk`는 `baseDate`부터 `baseDate + 29일`까지 정확히 30개 캘린더 날짜의 일별 원장으로 계산한다. 일 종료 잔액이 0원 미만일 때만 Cash Gap이고 `minimumReserveAmount` 미만일 때 Reserve Breach다. 기준과 같은 값은 위반이 아니다.
- `minimumReserveMargin`은 30일 일별 최저 잔액과 최소 유지 잔액의 차이다. `minimumGoalMargin`은 월별 보유 목표 대비 `min(월말 잔액 - 해당 월 목표)`다. API에서 둘을 `safetyMargin` 하나로 합치지 않는다.
- 일자형 필드의 `null`은 해당 `riskBasis` 범위 안에서 미발생 또는 미회복을 뜻한다. 원장이 없어 판정할 수 없으면 `limitations`와 별도 가용 상태로 표현하고 미발생으로 가장하지 않는다.
- SIM-03의 30일 상세는 유지하며 12개월 전체의 일별 상세가 있는 것처럼 표시하지 않는다. SIM-02·TWIN-05·DASH와 RES는 동일 결과의 원래 지표와 해상도를 사용하고 월말일을 가짜 발생일로 채우지 않는다.

## 6. 나비효과 정성 추천 — CARD-10

FR-SCN-029·FR-AI-004의 추천은 [CARD-10](endpoints/card.md#card-10-카드-나비효과-정성-추천)으로 제공한다. 기존 CARD-09는 입력 후 요약이며 서로 다른 목적이다. 자세한 경로·요청·출처·오류·권한은 CARD-10 정본을 따른다.

추천은 title·reason·direction·rateBasis·sourceRefs·limitations를 반환하며 증감 수치·기간·확률을 임의로 채우지 않는다. 후보가 충분하면 2~3개, 부족하면 더 적게 또는 없음으로 반환한다. 선택은 사용자 상태이고 조회 자체가 ScenarioVersion을 변경하지 않는다. 외부 문맥은 기본 비활성으로 사용자 허용과 제공 가능한 출처만 사용한다. 장애 시 직접 입력을 유지한다.



## 7. 백테스트 응답 보완

BT-01은 실행 시점의 오늘 날짜를 사용하지 않고 `datasetType`, 고정 `twinVersion`, 조건부 `seedVersion`, `evaluationBaseMonth`를 받는다. MVP는 평가 기준 월 직전 9개월을 입력으로 하고 이후 3개월을 검증하는 `HOLDOUT`으로 고정하며, 다른 기간 조합과 미래 정보 유입을 허용하지 않는다.

BT-02는 성공 결과에 `dataset`, `evaluationMethod`, `metrics`, `metricsByHorizon`, `sampleCount`, `evaluatedHorizons`, `benchmarks`, 월별 실제/예측, 전체 재현 버전과 구조화된 `limitations`를 제공한다. 검증된 예측 거리만 숫자를 제공하고 12개월 평가 자료가 없으면 그 한계를 표시한다. `QUEUED`·`RUNNING`·`FAILED`·`CANCELLED`는 결과 Body에 섞지 않고 JOB-01에서 조회한다.

WAPE는 `sum(abs(actual-predicted))/sum(abs(actual))`다. 실제값 합계가 아니라 **절댓값 합계**가 0일 때만 분모 0이며 값은 null과 `ZERO_ACTUAL_DENOMINATOR` 사유로 반환한다. MAE와 WAPE는 매출·비용·순현금흐름 각각 계산하고 종료 잔액 MAE를 추가한다. MAE는 마지막 단계에서 원 단위 `HALF_UP`, WAPE는 소수점 6자리로 산출한다. `balanceDiff`는 `actualEndingBalance - predictedEndingBalance`다.

기준 방법은 `RECENT_3_MONTH_SAME_WEEKDAY_AVERAGE`를 PRIMARY, `PREVIOUS_MONTH_SAME_DAY`를 SECONDARY로 고정하고 동일 기간·같은 실제값으로 계산한다. 상세 필드와 오류 계약은 [BT-01·02](endpoints/bt.md)를 정본으로 사용한다.

## 8. READY 전 점검

- [ ] 기존 effectType별 추가 필수 필드·지원 범위·단위·증분/대체 조합을 확정했다.
- [ ] 반복/지속·겹침·RANGE의 평가 정책과 미완성 저장/실행 오류를 합의했다.
- [ ] TWIN 가정과 CARD 편집 응답의 왕복 복원 및 기존 카드 이행 정책을 확인했다.
- [ ] 신규 원가/예측/위험 필드를 endpoint JSON·DTO·저장 매핑까지 일치시켰다.
- [ ] CARD-10 정성 추천의 요청/출처/장애 계약을 검토하고 CARD-09 요약 및 폐기된 AI-01~05와 구분했다.
- [ ] [상세 정책의 골든 사례](../FINANCIAL_SIMULATION_POLICY.md#9-인수골든-테스트-기준)를 실제 구현 테스트로 추가했다.
- [ ] FE·Financial·Scenario/Engine·AI·QA가 상태를 합의했다. 문서 검사 통과를 READY 승인으로 대체하지 않는다.
