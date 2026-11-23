# 카드 효과 공통 계약

상태: REVIEW · 2026-09-08 v6 반영. CARD-02·03·09, SCN-03, OPT-02·03에서 입력·수정·복원에 같은 객체를 사용한다. [제품 기준](../PROTOTYPE_V6_ALIGNMENT.md), [계산 정책](../FINANCIAL_SIMULATION_POLICY.md), [v6 연결 규칙](prototype-v6.md)을 함께 읽는다.

> 2026-09-10 S15P21A308-276 / BE-028(FR-SCN-020·BR-034): V7에 역할·개별 켜짐·증감 방향·분모·
> 범위·원인·원가 연동 저장 컬럼을 추가한 로컬 리뷰안을 작성했다. 기존 현금 방향(IN/OUT)과
> 증감 방향(INCREASE/DECREASE)은 별도 컬럼으로 보존하고, 기존 값을 backfill하지 않는다.
> [저장 보완안](prototype-v6.md#9-카드-효과-메타데이터-저장-보완--2026-09-10-리뷰안).
> 이는 DB 저장 기반이며 이 HTTP 계약의 READY 승인·카드 CRUD/실데이터 연결 완료가 아니다.

## 필드

> 2026-09-10 S15P21A308-277 / BE-029(FR-SCN-020·FR-RES-010·BR-034): 승인된 내부 저장
> 구현은 기존 논리 cardId/effectId를 유지하고 버전별 새 행을 생성한다. V10의 유일성 범위는
> 카드 `(scenario_version_id, public_id)`, 효과 `(scenario_card_id, public_id)`다.
> 조회·수정은 부모/버전 범위를 함께 사용하며 과거 행을 덮어쓰지 않는다.
> [277 Spec](../specs/2026-09-10-card-crud-be029.md). 이는 공개 HTTP 계약의 READY 승인이 아니다.
> 2026-09-11 Develop의 결과 저장 V8·V9와 번호가 겹쳐 카드 ID Migration만 V10으로 이동했다.

| 필드 | 형식 | 검증·의미 |
| --- | --- | --- |
| effectId | string | 저장된 효과 수정/조회에 필수. 신규 요청은 생략 |
| effectRole | DIRECT / BUTTERFLY | 카드 직접 입력 / 사용자 확정 파급 가정 |
| effectType | enum | ONE_TIME_EXPENSE, RECURRING_EXPENSE, ONE_TIME_INCOME, REVENUE_RATE_CHANGE, EXPENSE_RATE_CHANGE 등 프리셋 Schema의 유형 |
| enabled | boolean | 적용 여부. false이면 값 보존·계산 제외 |
| inputMode | DIRECT / RANGE | v6 기본 UI는 DIRECT. RANGE는 기존 고급 계약의 REVIEW 이력이며 미합의 대표값으로 실행하지 않음 |
| value / rangeMin / rangeMax | int64 또는 number | 금액 원 정수, 비율 소수. DIRECT는 value, RANGE는 min/max만 사용. 미입력 null과 확정 0 구분 |
| valueUnit | KRW / RATE / RATE_POINT / DAY | v6 직접 비용은 KRW, 나비효과는 RATE. 정산 지연 등은 해당 Schema 단위. RATE_POINT는 원가율 고급 변경에만 사용 |
| direction | INCREASE / DECREASE | 대상 값의 증감. EXPENSE_RATE_CHANGE의 INCREASE는 비용 증가·현금 감소. 숫자 자체는 양수 |
| valueOperation | DELTA / REPLACE | 변화량 / 새 총값. v6 나비효과는 DELTA |
| rateBasis | BASELINE_REVENUE / BASELINE_OPERATING_EXPENSE / BASELINE_COST_ITEM 또는 null | 매출/운영비/선택 비용 항목의 분모. 비율이 아닌 효과는 null. value만으로 분모 추론 금지 |
| scope.type | STORE / MENU / CHANNEL / COST_ITEM | 대상 범위. MVP 기본 STORE. 실제 자료로 지원하는 세부 범위만 허용 |
| scope.referenceKey | string 또는 null | STORE는 null, 나머지는 권한 확인한 대상 식별자 |
| changeCause | SALES_VOLUME / SELLING_PRICE / COST_CHANGE / USER_ESTIMATE | 판매량/가격/비용/사용자 집계 가정. 원가 연동 여부를 임의 추론하지 않음 |
| costLink | object 또는 null | 원가 연동이 필요하면 driver(VOLUME/REVENUE/FIXED), referenceBasis·referenceMonth. 고정 금액은 driver=FIXED만 사용 가능. 세부 구성은 계산 계약 보완안 참조 |
| periodAnchor | FIRST_EXECUTION / EACH_EXECUTION | v6 나비효과 기본 FIRST_EXECUTION, 직접 비용은 EACH_EXECUTION |
| startOffsetMonths | integer 또는 null | 기준 실행 월부터 0 이상. 입력 전 null은 INCOMPLETE. 계산 기간 밖 시작은 오류가 아니며 계산에서 빠진다 (BR-047 · OQ-062) |
| durationMonths | integer 또는 null | 1 이상. v6 모달은 "첫 실행 후 N달 뒤부터 M달 동안"을 입력해 정수 저장 (OQ-062). 고급 계약의 명시적 계산 종료까지와 누락 null은 구분 |
| recurrence | NONE / WEEKLY / MONTHLY | 월 반복 비용은 MONTHLY. 비율은 지정 기간의 각 월에 한 번 적용, recurrence=NONE |
| paymentTerms | object 또는 null | 금액 유출만 사용. mode=LUMP_SUM/INSTALLMENT, installmentMonths, upfrontRate. 비율은 null |
| source | USER_INPUT / PRESET / AI_SUGGESTION | 입력 출처. 추천 문구 출처와 사용자 입력 숫자 출처를 혼동하지 않음 |
| confirmedByUser | boolean | 활성 계산값·단위·분모·기간에 대한 사용자 확인 |
| resolvedPeriod | object, 응답 전용 | 실제 startMonth/endMonth. 상대 기간 원본을 대신하지 않음 |
| resolvedBasis | object 또는 null, 응답 전용 | metric, twinVersion, componentIds, monthly[{month,amount}]. 실제 분모와 버전 확인 |

`EXPENSE_RATE_CHANGE`는 비용 **금액**의 비율 변화다. 기존 매출 대비 원가율 변경과 의미를 혼용하지 않는다. `rateBasis=BASELINE_REVENUE`인 지출 나비효과 요청은 400 VALIDATION_ERROR다. 수수료율 변경처럼 원래 매출에 연동되는 직접 비용 계약은 별도 Schema를 사용한다.

## 생성·수정 예시

광고비 회차당 100만 원(일회)과 첫 집행 월부터 3개월간 운영비 +10%라는 **사용자 가정**이다. 설명용 값이지 프리셋 기본 확정값이 아니다.

```json
{
  "effects": [
    {
      "effectRole": "DIRECT",
      "effectType": "ONE_TIME_EXPENSE",
      "enabled": true,
      "inputMode": "DIRECT",
      "value": 1000000,
      "valueUnit": "KRW",
      "direction": "INCREASE",
      "valueOperation": "DELTA",
      "rateBasis": null,
      "scope": {"type": "STORE", "referenceKey": null},
      "changeCause": "COST_CHANGE",
      "costLink": {"driver": "FIXED"},
      "periodAnchor": "EACH_EXECUTION",
      "startOffsetMonths": 0,
      "durationMonths": 1,
      "recurrence": "NONE",
      "paymentTerms": {"mode": "LUMP_SUM", "installmentMonths": 1, "upfrontRate": 0},
      "source": "USER_INPUT",
      "confirmedByUser": true
    },
    {
      "effectRole": "BUTTERFLY",
      "effectType": "EXPENSE_RATE_CHANGE",
      "enabled": true,
      "inputMode": "DIRECT",
      "value": 0.10,
      "valueUnit": "RATE",
      "direction": "INCREASE",
      "valueOperation": "DELTA",
      "rateBasis": "BASELINE_OPERATING_EXPENSE",
      "scope": {"type": "STORE", "referenceKey": null},
      "changeCause": "COST_CHANGE",
      "costLink": null,
      "periodAnchor": "FIRST_EXECUTION",
      "startOffsetMonths": 0,
      "durationMonths": 3,
      "recurrence": "NONE",
      "paymentTerms": null,
      "source": "USER_INPUT",
      "confirmedByUser": true
    }
  ]
}
```

매출 효과의 조합은 `BUTTERFLY + REVENUE_RATE_CHANGE + RATE + BASELINE_REVENUE`다. 판매량/가격 원인과 원가 구성은 확인된 입력만 사용한다. `USER_ESTIMATE`는 집계형 매출·추가 비용 가정임을 사용자가 확인해야 하며, 누락 비용을 0으로 확정하거나 관측된 원가 구성인 것처럼 설명하지 않는다. 원가 정보가 필요한데 부족하면 해당 계산은 미완성으로 반환한다.

## 계산·기간 규칙

- 동일 월의 계획 미적용 기본 예상이 분모다. 비용 증가율은 매출에 곱하지 않는다. 기준 비용에 카드 직접 비용·다른 나비효과·자동 변동비 증가분을 다시 넣지 않는다.
- 운영비 전체 분모의 구성/제외는 제품 기준 §2를 따른다. 장비·대출 원금·세금 납부·이체는 운영비와 분리한다. 세부 항목 지정은 해당 항목 금액만 기준이다.
- 비율 증가량은 Engine 정밀도로 계산 후 최종 원 단위 반올림/잔액 배분 규칙을 적용한다. UI는 10%, API는 0.10이다.
- v6 나비효과 입력 범위는 0~60%(0~0.60), 1%p UI 증감이다. 이는 프로토타입 입력 범위이며 효과의 현실성을 보장하지 않는다. 범위 확장은 Schema/정책 개정으로 관리한다. 감소 효과는 최종 비용·매출이 음수가 되지 않도록 검증한다.
- 복리 없음. 같은 월의 같은 분모는 모든 카드에 공통 Snapshot으로 사용한다. 중복 가정 합산은 사용자 확인 전 차단한다.
- FIRST_EXECUTION은 카드의 가장 이른 시작 월부터 한 번, EACH_EXECUTION은 각 회차 기준이다. 같은 금액 유출을 카드 기간·효과 기간·분할 개월로 중복 반복하지 않는다.
- 분할은 일회 금액 유출만 허용한다. 원금 합계를 보존하고 나머지는 마지막 회차에 반영한다. 반복 비용은 MONTHLY와 기간으로 표시하고 LUMP_SUM이다. 이자·수수료는 별도 확인 효과이며 임의 생성하지 않는다. 일시불 installmentMonths=1/upfrontRate=0, 분할 installmentMonths≥2/0≤upfrontRate<1이다.
- CARD-03의 effects 배열은 전체 교체다. 생략은 유지, 빈 배열은 유효성 검증, 남겨둘 효과는 effectId 포함. 꺼짐과 삭제를 구분한다.

API·DB Enum은 동일하다고 가정하지 않는다. 2026-09-09 합의한 기간 매핑은 `periodAnchor → scenario_card_effect.period_anchor`, `startOffsetMonths → start_offset_month`, `durationMonths → duration_months`다. `FIRST_EXECUTION`/`EACH_EXECUTION`을 명시 저장하고 기존 NULL은 재확인한다. [v6 저장 매핑](prototype-v6.md#8-물리-저장-매핑--2026-09-09-합의)을 따른다. 나머지 분모·방향·효과 속성의 저장 Adapter는 아래 §저장 어휘 매핑이다 (2026-09-15, S15P21A308-300). 분모 없는 과거 효과를 자동으로 비용 기준으로 바꾸지 않는다.

## 카드 실행 월이 바뀌면 효과 구간 확정을 해제한다 — 2026-09-18 (S15P21A308-462)

> **2026-09-25 대체 — [OQ-062](../open-questions.md)**. 효과 기간은 첫 실행 월 기준 상대값(`startOffsetMonths`·`durationMonths`)이며
> **카드와 함께 움직이고 확정을 유지한다.** 12개월 계산 기간 밖 부분은 막지 않고 계산하지 않는다(BR-047).
> 아래 본문은 이력으로 남긴다. Spec: `docs/specs/2026-09-25-live-ripple-relative-period-and-fixed-lanes.md`

`startOffsetMonths`는 **기준 실행 월부터의 상대 월**이므로, 화면이 효과 구간을 절대 월로 들고
있으면 카드 실행 월을 옮기는 것만으로 같은 구간이 다른 상대 월을 뜻하게 된다.
QA-004 통합 검증에서 이 불일치를 확인했다(QA004-B). 사용자가 시작·종료 달을 직접 고른 뒤
카드를 한 달 뒤로 옮기면 `startOffsetMonths`가 1에서 0으로 바뀌는데 `confirmedByUser`는 그대로였다.

**결정: 절대 월을 유지하고 확정을 해제한다.** 카드 실행 월이 바뀌면

- 사용자가 지정한 실제 적용 월(`from`/`to`)은 임의로 옮기지 않는다.
- 새 기준 실행 월로 `startOffsetMonths`를 다시 계산한다.
- 그 효과는 **미확정**으로 떨어지며 사용자가 바뀐 기간을 다시 확인할 때까지 계약에 싣지 않는다.

구간을 카드와 함께 옮기는 선택안은 채택하지 않았다. 사용자가 달을 직접 골랐다는 것은 절대 월에
대한 의도일 수 있고, `BR-047`이 "겹침·기간 초과를 확인 없이 수정하지 않는다"고 정한 취지와
어긋나기 때문이다. 배치 이동 경계 자체는 이 결정의 범위 밖이다([OQ-056](../open-questions.md)).

프리셋 기본 구간은 이전부터 배치를 따라 다시 해결되며 같은 규칙으로 확정이 풀린다. 두 갈래 모두
확정 시점의 **기준 실행 월·값·해결된 구간**을 함께 기록해 대조한다. 값 비교이므로 되돌리기로
카드가 제자리에 오면 확정이 그대로 되살아난다.

## 저장 어휘 매핑 — 2026-09-15 (S15P21A308-300 · Spec 결정 ⑥)

2026-09-23 자동 기본 예상 통합 확인: 현재 `CardEffectExpander`는 저장된 `costLink`·`changeCause`로
매출 변화에 따른 재료비/수수료를 자동 재계산하지 않는다. 위 원가 연동 계산 정책의 구현 공백이며
schema 3 지원이 이를 해결한 것은 아니다. 이번 합성 시연 검증은 기본 예상의 재료 구매 비율과
원본 카드 지급 일정, 사용자가 별도로 확인한 `USER_ESTIMATE` 매출 효과·추가 비용·분할 지급을
구분한다. 자동 재료비 연동 또는 정확한 공헌이익 검증 완료로 표시하지 않는다.
`SETTLEMENT_DELAY`는 아래 표의 기존 MVP 제외/400 계약을 유지한다.

위 문단이 "해당 CRUD 구현에서 계약 전체와 대조한다"고 넘긴 어댑터다. 구현은 `simulation-service`
`card/presentation/CardEffectPayload` **한 곳**이고, 양방향 라운드트립 테스트(`CardEffectPayloadTest`)가 이 표를 고정한다.
**표를 바꾸면 그 클래스와 테스트를 같이 바꾼다.** 각 행은 `CardInputValidator` 의 허용값 집합과 `CardPreset.EffectMeaning` 에서 도출했다.

| 공개 (이 문서 · `endpoints/card.md`) | 저장 (`scenario_card_effect` · `CardEffectSnapshot`) |
| --- | --- |
| `effectType=ONE_TIME_EXPENSE` / `ONE_TIME_INCOME` | `effect_type=ONE_TIME`, `direction=OUT` / `IN` |
| `RECURRING_EXPENSE` / `RECURRING_INCOME` | `RECURRING`, `OUT` / `IN` |
| `REVENUE_RATE_CHANGE` / `EXPENSE_RATE_CHANGE` | `SALES_RATE, IN` / `COST_RATE, OUT` |
| `SETTLEMENT_DELAY` · `valueUnit=DAY` | 저장 어휘 없음 → `400 VALIDATION_ERROR` (MVP 제외 명시) |
| `valueUnit=KRW` + `value` | `unit=AMOUNT`, `value_type=AMOUNT`, `amount=value` (원 단위 정수. 소수는 `400`) |
| `valueUnit=RATE` + `value` | `unit=RATE`, `value_type=RATE`, `rate=value` |
| `inputMode=RANGE` + `rangeMin`/`rangeMax` | `value_type=RANGE`, `minimum_value`/`maximum_value`. `amount`·`rate` 는 NULL |
| `direction=INCREASE/DECREASE` | `value_direction` (저장의 `direction` 은 위 현금 방향 `IN/OUT` 이다) |
| `source=USER_INPUT` · `confirmedByUser` · `startOffsetMonths` | `effect_source=USER` · `user_confirmed` · `start_offset_month` |
| `scope{type, referenceKey}` | `scope_type`, `scope_reference_key` |
| `costLink{…}` · `paymentTerms{…}` | JSON 문자열 그대로 (`cost_link`, `payment_terms`). `CardPaymentTerms` 가 그 형식을 파싱한다 |
| `inputMode` · `valueOperation` · `rateBasis` · `changeCause` · `periodAnchor` · `durationMonths` · `recurrence` · `effectRole` · `enabled` | 동명 그대로 |
| `effectId` | 응답에서 복원. CARD-02 요청에 있으면 `400`, CARD-03 은 교체 목록 안의 식별자 |
| (공개 필드 없음) 효과 `name` · 카드 `source` · `creationMethod` | 저장 계층 필수값. 어댑터가 채운다 — `name` = 공개 `effectType` 문자열, 카드 `source=USER_INPUT`, `creation_method=DIRECT`. 응답에 내보내지 않는다 |
| (공개 필드 없음) `recurrence` 가 비었을 때 | 반복 아닌 유형은 `NONE` 으로 채운다. `RECURRING_*` 은 비워 두어 저장 계층이 `400` 으로 거절한다 |

응답은 역방향이다 — `IN/OUT × ONE_TIME/RECURRING/SALES_RATE/COST_RATE` 를 `…_INCOME/…_EXPENSE/REVENUE_RATE_CHANGE/EXPENSE_RATE_CHANGE` 로 되돌린다.
구형 행의 낯선 저장 값은 읽기에서 던지지 않고 그대로 내보낸다.
