# v6 카드·배치·결과 API 연결 규칙

상태: **REVIEW** · 제품 기준: [v6 반영 기준](../PROTOTYPE_V6_ALIGNMENT.md) · 요청 접두사 `/api/v1`.

이 문서는 새 엔드포인트를 중복 정의하지 않는다. 아래 공통 객체는 각 API 상세의 요청·응답에 그대로 포함한다. 동명의 필드를 다르게 해석하지 않는다. 기존 API 계약의 인증·권한·낙관적 락·멱등성 규칙은 유지한다.

## 1. 5단계 호출 순서

| 단계 | API | 계약 |
| --- | --- | --- |
| 초안/카드 선택 | SCN-02, CARD-01 → CARD-02·03 | 초안 생성 후 금액/단위 입력. 일정 미선택 카드는 INCOMPLETE 저장 가능. SCN-03으로 재접속 복원 |
| 선택 카드 추천 | CARD-10 | 정성적인 나비효과 후보만 제공. 카드 값·기간 생성/저장 금지. AI 실패해도 직접 입력 가능 |
| 기간 지정 | CARD-03·05·07 | 회차 시작 월·회차 길이·허용 월·잠금 저장. 비연속 월 보존 |
| 유형/배치 | CARD-06 → 승인 CARD-07 | 두 유형별 추천은 같은 기준 Snapshot 사용. 승인 전 저장 금지. 승인 시 유형·비율·배치 원자적 반영 |
| 나비효과 편집 | CARD-03 → CARD-09·08 | 모달의 %·비용 분모·기간·켜짐 저장. 요약은 입력값 설명, Preview는 Engine 계산 |
| 결과/저장 | SIM-01 → JOB-01 → SIM-02·03 → RES-01·02 | 12개월 매출·비용·현금·목표별 결과. 결과 Snapshot과 활성화 정책 유지 |
| 히스토리/대시보드 | SCN-01·03, RES-04·05·06, SIM-02, DASH-01 | 저장 당시 유형/비율/입력과 새 평가를 분리. 기본 예상의 유형은 null |

## 2. OperatingPolicy

CARD-05·06·07, SCN-03, SIM/RES/DASH에서 공통 `operatingPolicy` 객체를 사용한다. 구형 `reservePolicy`/`operatingProfile` 필드는 v6 입력으로 조용히 혼용하지 않으며 아래 이행 규칙을 따른다.

| 필드 | 타입 | 필수·규칙 |
| --- | --- | --- |
| profileType | enum | KEEP_RESERVE / MAX_REVENUE. 기존 STABLE/BALANCED/GROWTH는 역사 조회 전용 |
| reserveRatio | number 또는 null | **V8**: 두 유형 모두 0.10~0.70 필수. **V6·V7**: KEEP_RESERVE에서 0.10~0.70, MAX_REVENUE에서 null. UI 기본값 0.30은 사용자 확인 후 저장 |
| basis | enum | **V7·V8**: `BASELINE_NET_CASHFLOW` — 자동 배치 카드를 뺀 월별 순현금흐름. **V6**: `BASELINE_REVENUE` |
| targetMetric | enum | **V7·V8**: `MONTH_NET_CASHFLOW` — 그 달의 순현금흐름. **V6**: `MONTH_END_CASH_BALANCE` |
| policyVersion | string | `V8_20260924`, `V7_20260921` 또는 `V6_20260908`. 결과 및 구형 입력 이행 식별 |

> **2026-09-24 — 유보 비율을 두 유형 모두에서 받는다 (`V8_20260924`, `FR-SCN-027`, `BR-046`).**
> 한 번의 탐색으로 지키기형·최고 매출형 상위 10개를 함께 내려면([OPT-02](endpoints/opt.md)) 최고 매출형으로
> 실행해도 지키기형 목표선이 있어야 한다. V8의 목표 계산식은 V7과 같고 **MAX_REVENUE도 같은 비율로 목표를 만든다**는
> 점만 다르다. 최고 매출형 순위에는 이 목표를 쓰지 않는다 — 지키기형 순위와 탐색공간 축소에만 쓴다.
> 신규 저장만 `V8_20260924`이며, `V6`·`V7`로 저장된 시나리오는 옛 규칙 그대로 계산한다(MAX_REVENUE 비율 null 유지).
> V8에서 MAX_REVENUE의 `reserveRatio=null`은 `400 VALIDATION_ERROR`다.

> **2026-09-21 — 지키기형 목표가 "월말 누적 잔액"에서 "그 달 순현금 유보"로 바뀌었다 (`FR-SCN-027`).**
> `basis`·`targetMetric` 리터럴이 함께 바뀌므로 **`policyVersion`으로 구분한다.** `V6_20260908`으로
> 저장된 시나리오는 **옛 규칙 그대로 계산**한다 — 사용자가 이미 승인한 계획의 점수가 말없이
> 바뀌면 안 된다. 신규 저장만 `V7_20260921`이다. 두 버전의 리터럴 조합은 서로 섞을 수 없다
> (`V7` + `BASELINE_REVENUE` 같은 조합은 거부).

사업장 희망 잔액은 STORE 설정 Snapshot에서 읽고 별도 사용자 Hard Constraint와 혼동하지 않는다. 클라이언트는 계산된 목표 금액을 수정 필드로 보내지 않는다. **V7에서 희망 잔액은 유보 목표(흐름)에 섞지 않는다** — 단위가 다르다. 희망 잔액은 잔액 지표로만 남는다.

```json
{
  "profileType": "KEEP_RESERVE",
  "reserveRatio": 0.30,
  "basis": "BASELINE_NET_CASHFLOW",
  "targetMetric": "MONTH_NET_CASHFLOW",
  "policyVersion": "V8_20260924"
}
```

```json
{
  "profileType": "MAX_REVENUE",
  "reserveRatio": 0.30,
  "basis": "BASELINE_NET_CASHFLOW",
  "targetMetric": "MONTH_NET_CASHFLOW",
  "policyVersion": "V8_20260924"
}
```

V7 이하로 저장된 MAX_REVENUE는 `"reserveRatio": null`, `"policyVersion": "V7_20260921"`로 복원된다.

## 3. GoalEvaluation

아래 필드는 CARD-06/08 Preview, SIM-02 최종 결과, RES-06 비교 열, DASH-01 적용 결과에서 제공한다. SCN-03의 evaluation은 해당 resultId를 참조한다. 결과가 없거나 운영 유형이 없는 BASELINE의 goalEvaluation은 null이며 0으로 위장하지 않는다. 기본 예상의 현금 위험은 기존 summary로 제공한다.

| 필드 | 타입 | 의미 |
| --- | --- | --- |
| operatingPolicy | object 또는 null | 위 객체의 저장 Snapshot. 기본 예상은 null |
| goalEvaluation.monthly | array | 기준월 포함 12개. 일반 month별 결과와 키/순서 동일 |
| monthly[].month | YYYY-MM | 예측 월 |
| monthly[].baselineRevenue | int64 | 목표선 분모(**V6**). V7에서는 표시용으로만 남는다 |
| monthly[].baselineNetCashflow | int64 | **V7 신설** — 목표선 분모. 자동 배치 카드를 뺀 그 달 순현금흐름. **음수 가능** |
| monthly[].storeReserveWish | int64 | 해당 실행에서 확인한 사업장 희망 잔액. **V7의 유보 목표에는 섞지 않는다** |
| monthly[].targetBalance | int64 | **V6**: max(storeReserveWish, baselineRevenue × ratio). **V7·V8**: 아래 §3-1 참조. V6·V7의 MAX_REVENUE는 비율 항이 0이고, V8은 두 유형 모두 같은 식 |
| monthly[].endingBalance | int64 | 계획 월말 현금 잔액 |
| monthly[].netCashflow | int64 | **V7 신설** — 계획 반영 후 그 달 순현금흐름. V7의 미달 판정 대상 |
| monthly[].shortfall | int64 | **V6**: max(0, targetBalance − endingBalance). **V7**: max(0, targetBalance − netCashflow) |
| goalEvaluation.shortfallMonthCount | integer | shortfall > 0인 월 수 |
| goalEvaluation.totalShortfall | int64 | 월별 shortfall 합계. 실제 대출 필요액/최대 부족액과 다름 |
| goalEvaluation.minimumGoalMargin | int64 | **V6**: min(endingBalance − targetBalance). **V7**: min(netCashflow − targetBalance). 최저 잔액에서 평균 목표를 빼지 않음 |
| goalEvaluation.totalRevenue | int64 | 12개월 계획 매출 합계. 대출/자기자금 입금 제외 |
| goalEvaluation.totalOperatingResult | int64 | 모델에 포함된 운영손익 합계. 회계 순이익 보장 아님 |
| goalEvaluation.hardConstraintsSatisfied | boolean 또는 null | 모든 명시 Hard Constraint 평가 결과. 데이터 부족 시 null |
| goalEvaluation.status | enum | MET / TARGET_SHORTFALL / INFEASIBLE / NOT_EVALUABLE |
| goalEvaluation.riskResolution | enum | DAILY / MONTHLY / MIXED |
| goalEvaluation.limitations | array<string> | 일별 자료가 없는 구간, 가정 한계 등 |

12개월 밖 날짜를 임의 채우지 않는다. 일별 부족일/30일 진단은 기존 위험 해상도 계약을 따른다. `TARGET_SHORTFALL`은 목표 미달이지 Cash Gap/하드 제약 실패가 아니다.

### 3-1. V7 유보 목표 계산식 (KEEP_RESERVE)

```
baselineNetCashflow[m] >= 0  →  targetBalance[m] = baselineNetCashflow[m] × reserveRatio
baselineNetCashflow[m] <  0  →  targetBalance[m] = baselineNetCashflow[m]      (비율을 곱하지 않는다)
```

**음수 달에 비율을 곱하지 않는 이유.** 기준 순현금 −200만에 0.30을 곱하면 −60만이 되어 목표선이
아래로 내려간다 — "적자를 60만 더 내도 된다"는 뜻이 되어 부호가 뒤집힌다. 기준값 자체를 목표로
두면 **적자를 유지하면 달성, 더 키우면 미달**이 된다.

| 기준 순현금 | 목표 | 카드 지출 | 실제 순현금 | shortfall |
| --- | --- | --- | --- | --- |
| +500만 | +150만 | −300만 | +200만 | 0 |
| +500만 | +150만 | −400만 | +100만 | 50만 |
| −200만 | −200만 | 0 | −200만 | 0 |
| −200만 | −200만 | −100만 | −300만 | 100만 |

매출을 올리는 나비효과(`SALES_RATE`)가 붙으면 실제 순현금이 기준보다 좋아져 적자 달에도
`shortfall = 0`이 될 수 있다 — **"비수기에는 돈 쓰는 카드 말고 돈 버는 카드를 놓아라"**가 별도
규칙 없이 이 식에서 나온다.

**V7**의 `MAX_REVENUE`는 비율 항이 없어 `targetBalance = 0`이다(V6의 `storeReserveWish` 자리를 비운다). **V8**의 `MAX_REVENUE`는 위 식을 그대로 쓴다 — 목표선은 지키기형과 같고 최고 매출형 순위에는 쓰지 않는다.

## 4. 일정·효과 저장과 재현

- `runDurationMonths`: 카드 한 실행 회차의 길이(1~12). `executionMonths`는 회차 시작 월 집합이다. `allowedMonths`도 시작 월 범위다. 회차 전체가 유효 기간에 들어오는지 확인한다.
- v6 표준 나비효과는 `periodAnchor=FIRST_EXECUTION`과 상대 시작/기간을 저장한다. 전체 회차별 복제 적용을 하지 않는다. 서버는 조회 시 `resolvedPeriod={startMonth,endMonth}`를 제공한다. 실제 월 문자열만 저장해 드래그 때 효과가 남겨지지 않게 한다.
- CARD-02는 선택 단계에서 일정이 비어 있는 카드를 INCOMPLETE로 저장하고 missingFields를 반환할 수 있다. 유효하지 않은 숫자·단위는 400, 아직 안 정한 일정은 미완성 상태다. 다음 단계에서 CARD-03·07로 완료한다. 설정하지 않은 기간을 자동 1개월로 확정하지 않는다.
- 카드 직접 금액은 `effects[effectRole=DIRECT].value`에만 둔다. 중복 `card.amount`를 추가하지 않는다. 프리셋의 `directInputSchema`가 요구한 단위/효과를 사용한다.
- 나비효과는 [CardEffect](card-effect.md)의 `rateBasis`, `scope`, `enabled`, `confirmedByUser`, `periodAnchor`를 응답에서도 빠짐없이 복원한다.
- 비용 비율을 적용할 대상 구성은 서버가 Twin Snapshot에서 해결한다. 응답 `resolvedBasis={metric,twinVersion,componentIds,monthly:[{month,amount}]}`는 읽기 전용이다. 기준을 못 구하면 NOT_EVALUABLE와 누락 항목을 반환한다.
- 자동 비용 연동과 수동 나비효과가 같은 항목을 설명하면 `422 OVERLAPPING_EFFECTS_REQUIRE_CONFIRMATION`으로 충돌 effectId와 componentId를 반환한다. 단순 이름 유사성이 아니라 대상·기간·계산 driver로 검사한다.
- 원가 구조가 없으면 매출 증가를 자동 판매량 증가로 가정하지 않는다. `changeCause=USER_ESTIMATE`는 사용자가 확인한 집계 가정만 사용하고 자동 원가 연결을 추정하지 않는다. 필요한 비용 정보가 누락되면 INCOMPLETE로 반환하며, 비용을 0으로 계산하거나 안전한 추천으로 표시하지 않는다. 명시적으로 0을 확인한 경우와 미입력은 구분한다. 판매량/가격 원인이 확인된 경우 기존 공헌이익 정책을 적용한다.

## 5. 오류·동시성·이행

| HTTP | code | 조건·FE 처리 |
| --- | --- | --- |
| 400 | VALIDATION_ERROR | 음수 금액, 비율/단위/분모 조합 오류, 기간 종료가 시작보다 빠름. errors/details에서 필드 위치 표시 |
| 409 | VERSION_CONFLICT | 입력 변경 후 예전 후보/요약 승인. 최신 Snapshot을 확인하고 재계산 |
| 422 | INCOMPLETE_CARD_EXISTS | 켜진 효과의 비율/기간/기준 자료 또는 직접 금액 미확정. 해당 입력으로 이동 |
| 422 | INVALID_EXECUTION_MONTHS | 회차 겹침·기간 초과·중복 시작 월. 원본 입력 보존 |
| 422 | OVERLAPPING_EFFECTS_REQUIRE_CONFIRMATION | 같은 분모·기간 효과 중복. 상세 설명 후 수정/비활성화/명시 합산 확인 |
| 422 | LEGACY_CARD_RECONFIRMATION_REQUIRED | 구형 분모/유형/기간을 현재 정책으로 복원할 수 없음. 사용자 재확인, 무단 변환 금지 |
| 422 | NO_VALID_PLACEMENT | 하드 제약을 충족하는 후보 없음. 목표 미달만으로 이 오류를 반환하지 않음 |

CARD-06 후보 응답은 `source={scenarioVersion,twinVersion,engineVersion,policyVersion}`을 포함한다. CARD-07 승인 요청은 이 source와 정책/moves를 함께 전달하고 하나라도 현재 버전과 다르면 409다. CARD-03에서 금액/효과를 고친 후 이전 결과를 최종 저장하지 않는다. 재시도/If-Match/타 사업장 404 규칙은 [공통 규약](common.md)을 유지한다.

## 6. 최소 계약 테스트

1. 매출 10,000,000원·대상 운영비 6,000,000원에서 비용 +10%는 600,000원. 직접 광고비 1,000,000원은 분모에 포함하지 않는다.
2. 비용 6,000,000/8,000,000원인 두 달의 +10%는 600,000/800,000원이며 전월 결과에 재적용하지 않는다.
3. 금액을 안 정한 카드는 INCOMPLETE, 0원은 허용하는 Schema에서만 확정값. 미선택 나비효과는 실행 가능, 켠 미완성 효과는 422.
4. 시작 10월·1월, 회차 2개월의 월 반복비는 10·11·1·2월만 적용. 일회 장비비는 각 시작 월만 적용.
5. FIRST_EXECUTION 나비효과 1개월 뒤·3개월은 11~1월 한 번. 카드 묶음을 1개월 이동하면 12~2월 한 번.
6. 월 순현금 -2,000,000원, 기초 현금 5,000,000원이면 월말 3,000,000원. 순현금 음수라는 이유로 자금 부족 판정 금지.
7. 모든 후보가 희망 목표에 미달해도 하드 제약 유효 후보는 TARGET_SHORTFALL 추천 가능. 현금 음수 후보는 제외.
8. 유형 변경은 같은 배치/입력의 매출·비용을 바꾸지 않음. MAX_REVENUE 순위는 잔액 합계가 아닌 계획 매출 합계 사용.
9. SCN-03 복원 → CARD-03 수정 → SIM-02 결과 → SCN-03/RES-06/DASH-01에서 금액·비율·분모·기간·유형이 일치.

이는 작성된 인수 기준이며 런타임 테스트 통과 보고가 아니다.

## 7. 최종 오프라인 UI 추가 계약

> 2026-09-10 S15P21A308-305 / FE-021(FR-SCN-015·016, FR-RES-007·008·010): 단일 초안의 입력 격리·단계 왕복, 로컬 배치 메모와 이름/새 초안 확인 및 전체 상세 검증 경계를 구현했다. 이는 FE 내부 상태이며 새 HTTP DTO·임시 저장 API를 정의하지 않는다. 시작 시 확인한 Develop `a779891`에 공개 Gateway SCN/CARD/RES Controller가 없어 실제 앱은 명시적 예시 세션·비활성 서버 임시 저장을 유지한다. 실제 상세/카드 편집기 매핑, 인증 맥락과 공개 API가 준비돼야 SCN-03 재접속 복원과 영속 저장을 연결한다. REVIEW 상태는 유지하며 [305 Spec](../specs/2026-09-10-draft-workspace-fe021.md)에 연결/검증 경계를 기록한다.

2026-09-08 [최종 프로토타입 반영 기준](../PROTOTYPE_FINAL_ALIGNMENT.md)을 적용한다. `policyVersion=V6_20260908`과 기존 API ID는 유지하며 오프라인 파일명 변경만으로 새 계산 버전을 만들지 않는다.

- 인라인 금액 편집은 CARD-02/03의 DIRECT 효과 value를 사용한다. UI의 만원은 정확히 정수 원으로 환산하고 방향은 별도 필드로 보낸다. `1.5만원=15000원`, 빈 값은 null/미완성이지 0이 아니다. 잘못된 문자열에서 숫자만 추출해 금액을 바꾸지 않는다.
- 수정 응답 ETag/scenarioVersion을 보관하고 해당 입력 버전에 대한 CARD-08만 표시한다. 편집 직후 STALE, 요청 중 계산 중, 실패 시 재시도를 표시하며 과거 요청의 늦은 응답을 버린다.
- 배치 화면 상단은 CARD-08 `monthly[].endingBalance` 막대다. 목표선은 같은 월의 `goalEvaluation.monthly[].targetBalance`이며 순현금흐름(`netCashFlow`)과 별개다. 월말값에서 월중 최저일을 산출하지 않는다.
- undo/redo·배치 메모는 현재 편집 세션의 배치/잠금과 기준 입력 버전을 대상으로 한다. 실제 초안의 배치 버전("버전 N")은 이 브라우저에 초안별로 보관하고(`localStorage`), 카드 구성(카드·기간·후보 월)이 바뀌면 지운다 — 보존 범위를 화면에 표시한다 (2026-09-25, Spec placement-recommendation-flow F-11). 메모 삭제는 서버 결과 삭제/보관이 아니다. 최종 결과 저장·활성화는 성공한 SIM 결과로만 RES-01/02를 호출한다. RES-03은 보관 API이므로 메모 삭제 버튼에서 사용하지 않는다.
- 화면의 자동 재계산은 Preview 갱신이며 비동기 최종 SIM-01 Job의 완료·저장과 구분한다. 화면 밖 영속 초안 복원은 기존 SCN-03을 사용한다. 로컬 메모를 위한 새 서버 엔드포인트는 추가하지 않는다.

## 8. 물리 저장 매핑 — 2026-09-09 합의

S15P21A308-224의 저장 매핑은 사용자 전달 담당자 동의로 확정했다. Simulation V2와 검토 ERD가 아래 위치를 사용한다. **HTTP 계약 전체는 기존 REVIEW이며, Migration 검증은 CRUD/Engine 구현 완료를 뜻하지 않는다.**

| API 필드 | Simulation 저장 위치 | 저장·복원 규칙 |
| --- | --- | --- |
| runDurationMonths | scenario_card.run_duration_months | INT NULL 또는 1~12. 기본값 없음. 미확정 상태/기존 행의 NULL을 1개월로 바꾸지 않음 |
| effects[].periodAnchor | scenario_card_effect.period_anchor | FIRST_EXECUTION / EACH_EXECUTION. 기존 start_offset_month·duration_months와 함께 복원. 기존 NULL은 재확인 필요 |
| 계획 operatingPolicy | scenario_version.operating_policy | §2의 JSON 키를 그대로 저장. KEEP_RESERVE 비율은 JSON 숫자, MAX_REVENUE는 V6·V7에서 명시적 JSON null, **V8에서 JSON 숫자**(2026-09-24 — DB CHECK 변경 Migration 필요) |
| 결과 operatingPolicy | simulation_result.assumption_snapshot.operatingPolicy | 해당 실행의 정책 값을 복사. 현재 매장/최신 계획 설정으로 재구성하지 않음 |
| 결과 goalEvaluation | simulation_result.profile_evaluation | §3의 goalEvaluation 객체 자체를 저장. 중복 goal_evaluation 컬럼/테이블 없음 |

- 운영 정책의 SQL NULL은 초안·구형 데이터용이다. JSON 객체의 필수 키 누락·잘못된 enum/비율은 허용하지 않는다. policyVersion은 V6_20260908이다.
- 결과 생성 시 정책 Snapshot과 목표 평가를 같은 트랜잭션에 저장한다. assumption_snapshot의 다른 가정 키도 보존한다. 결과 읽기는 해당 resultId의 Snapshot을 사용한다.
- 저장 당시 결과는 고정하고 재평가 결과는 새 run/result로 분리한다(BR-048). Migration은 UPDATE 방지 트리거를 추가하지 않으므로 불변성은 후속 저장 유스케이스에서 지켜야 한다.
- BASELINE/평가 없음의 goalEvaluation은 SQL NULL ↔ API null이며 0으로 채우지 않는다. NOT_EVALUABLE 상세 객체를 제공한다면 §3의 월 축/한계 규칙을 따른다.
- 기존 operation_mode·reserve_policy_*·profile_evaluation JSON은 과거 조회용으로 보존한다. 새 형식 판별은 결과의 operatingPolicy.policyVersion으로 하며, 구형 데이터에 v6 유형·목표를 추정해 붙이지 않는다.
- 카드의 직접 금액·분모 등 나머지 효과 속성을 이번 세 컬럼으로 대체하지 않는다. 저장 API 구현은 [효과 계약](card-effect.md) 전체에 대한 어댑터/검증이 필요하다.

구현·검증 범위: [V2 Spec](../specs/2026-09-09-simulation-storage-mapping.md).

## 9. 카드 효과 메타데이터 저장 보완 — 2026-09-10 리뷰안

S15P21A308-276 / BE-028(FR-SCN-020·BR-034)의 V7 로컬 구현은 효과별 역할·켜짐·증감·분모·범위·
원인·원가 연동을 nullable 컬럼으로 보존한다. 위 §8의 이미 합의된 V2와 달리 이번 추가 매핑은
DB 코드 리뷰 대상이며, CARD/SCN HTTP 계약의 REVIEW 상태를 변경하지 않는다.

- `effectRole → effect_role`, `enabled → enabled`, `direction → value_direction`,
  `valueOperation → value_operation`, `rateBasis → rate_basis`.
- `scope.type → scope_type`, `scope.referenceKey → scope_reference_key`,
  `changeCause → change_cause`, `costLink → cost_link`.
- 기존 `direction(IN/OUT)`은 그대로 보존한다. `value_direction(INCREASE/DECREASE)`과 서로 추론하지 않는다.
- 새 메타데이터는 기본값/backfill이 없다. 과거 NULL은 구형/미확정으로 구분해 재확인하고 실행 입력으로 자동 변환하지 않는다.
- `start_offset_month`는 nullable·기본값 없음으로 보완한다. 명시적 0과 미입력을 구분하고 기존 값은 바꾸지 않는다.
- 금액/비율·단위·출처·확정·기간은 기존 컬럼을 재사용한다. 나머지 물리 enum 변환과 실행 가능 조합은 277/279의 adapter·서비스 검증 대상이다.

이번 결과는 PostgreSQL 저장 구조 검증이며 카드 CRUD·버전 Snapshot 서비스·실제 Gateway 연결 완료가 아니다.

## 10. 카드 편집의 버전 복사 — 2026-09-10 승인 내부 구현

S15P21A308-277 / BE-029(FR-SCN-020·FR-RES-010·BR-034): 사용자가 승인한
[277 Spec](../specs/2026-09-10-card-crud-be029.md)에 따라 같은 논리 카드·효과 ID로 새 버전 행을 만든다.
V10에서 카드 ID는 버전 안에서, 효과 ID는 부모 카드 행 안에서 유일하게 제한한다.
2026-09-11 Develop의 V8·V9를 보존하도록 미병합 카드 ID Migration을 V8에서 V10으로 이동했다.
이전 V1~V7·기존 행·내부 PK/FK는 수정하지 않는다. 별도 SCN-06 시나리오 복제는 여전히 새 ID를 사용한다.

내부 DRAFT 편집은 시나리오 행 잠금 → 최신 버전 확인 → 카드·효과·월·정책·검색 제약 복사 →
현재 버전 포인터 변경을 같은 트랜잭션으로 처리한다. 다른 요청이 앞서 수정했으면 버전 충돌이다.
기존 Job·Result의 참조와 과거 입력을 보존하며 새 버전의 과거 AI 요약은 무효화한다.
DB 저장 모델의 AMOUNT/RATE·IN/OUT 등과 공개 HTTP 효과 코드는 별도 변환 대상이다.

이 구현은 공개 CARD/SCN 계약을 READY로 승격하지 않는다. 생성 멱등성·프리셋 변환·전체 입력 검증·
SAVED/ACTIVE 편집 정책·Auth/Gateway 경로와 실제 FE 연결은 각 계약/구현이 준비된 뒤 이어진다.
근거와 인계 범위: [276 Spec](../specs/2026-09-10-card-effect-storage-be028.md).

## 11. 실행 전 입력 점검 — 2026-09-11 내부 구현

S15P21A308-279 / BE-031(FR-SCN-004·014·020·023·030·BR-034)의
[279 Spec](../specs/2026-09-11-card-validation-be031.md)은 277 Snapshot을 재사용해
켜진 카드/효과의 누락·확인, 회차 중복/겹침, 고정 Twin 기준월 포함 12개월 범위를 검사한다.
FIRST_EXECUTION은 가장 이른 회차 기준 한 번, EACH_EXECUTION은 각 회차의 상대 기간을 검사한다.
입력 값을 이동/보완하거나 미완성 초안 저장을 차단하지 않는다. 구형 여부는 신뢰된 호출자가
카드 ID별로 명시하며 새 초안의 null을 자동으로 구형으로 분류하지 않는다. 구형 허용 범위가
남아 있으면 미해결 입력으로 반환하고 허용 월 목록과의 우선순위/변환을 추정하지 않는다.

내부 현재 버전 점검은 사업장/매장 범위 조회와 예상 버전 비교 후 문제 필드를 반환한다.
이는 HTTP DTO나 실행 허가가 아니다. Twin 분모 해석·자동/수동 원가 중복 확인·전체 Engine
실행 검증은 남아 있으며, 실제 접수에서는 버전을 원자적으로 다시 확인해야 한다.
이 입력 점검은 새 버전/Job 생성, 결과 저장, 공개 CARD/SCN 계약 READY 승격을 하지 않는다.
