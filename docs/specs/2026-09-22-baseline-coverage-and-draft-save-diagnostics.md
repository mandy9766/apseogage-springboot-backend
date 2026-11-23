# 기준 미래 dataStatus 가 항상 INCOMPLETE 인 문제와 초안 저장 실패의 원인 은폐

Jira: 없음 (사용자 지시, 2026-09-22 — 이슈 없이 진행)

작성일: 2026-09-22

근거 Requirement:
- FR-TWIN-008 — 자료가 부족한 구간은 신뢰 수준·부족 항목·근사 가정·검증 한계를 표시해야 한다. 3개월 미만 자료나 미확인 원가를 확정값으로 표현하지 않는다
- FR-TWIN-009 — 사용자는 장기 매출·비용 가정과 비용 항목의 연동 기준·적용 범위·효력 기간을 확인·수정할 수 있어야 한다. 시스템 추정과 사용자 승인값을 구분한다
- FR-TWIN-012 — 기본 예상은 최근 매출 수준·영업일·완만한 추세와 근거 있는 계절성을 반영하고 비용은 성격별로 전망해야 한다
- FR-SCN-019 — 사용자는 타임라인에서 실행 월을 추가·해제·이동하고 배치·잠금 변경을 되돌리거나 다시 실행할 수 있어야 한다. 현재 입력 버전의 응답만 적용한다
- FR-SCN-027 — 지키기형/최고 매출형 선택 (2026-09-21 V7 개정. 화면 전환은 이 Spec 범위 밖 — §6)
- BR-034 — 지출 나비효과 분모는 기본 예상 대상 운영비 기준이며 없는 값을 지어내지 않는다
- BR-046 — 월말 보유 목표 = max(사업장 최소 유지 희망 잔액, 기본 예상 해당 월 매출 × 확인한 비율)
- NFR-001 — 동일 엔진 버전 + 동일 입력 → 원 단위까지 동일 결과
- NFR-016 — 실패 시 마지막 성공 시각과 재시도 수단을 제공한다
- NFR-024 — Sync·Import·Simulation·AI 의 성공·실패를 추적해야 한다. requestId 로 로그 연결
- NFR-006 / NFR-008 — 계좌번호·개인정보·Token 원문을 화면·로그에 남기지 않는다

관련 API:
- TWIN-05 기준 미래 조회 (`GET /api/v1/businesses/{businessId}/stores/{storeId}/baseline`, `TwinBaselineResponse`) — **계약 변경 없음.** 필드는 그대로이고 `dataStatus` 값만 실제 판정을 반영한다
- CARD-07 타임라인 실행 월 편집 (`PATCH .../scenarios/{scenarioId}/timeline`) — **계약 변경 없음.** 호출자의 실패 처리만 바뀐다

관련 Event:
- 없음

이전 Spec:
- `docs/specs/2026-09-21-baseline-complete-months.md` — 같은 파일(`BaselineInputReader.read`)의 같은 인자 목록을 고쳤다. 그 Spec 이 `completeCashMonths` 만 채우고 바로 앞 세 자리의 `Coverage.INCOMPLETE` 리터럴은 남겼다. 이 Spec 은 그 나머지 절반이다
- `docs/specs/2026-09-18-simtype-baseline-revenue-459.md` — 유형 정하기 화면이 기본 예상 매출·동결 최소 유지 잔액을 쓰도록 연결한 Spec. 화면 쪽 계약은 그대로 두고 데이터만 채운다
- `docs/specs/2026-09-21-keep-reserve-net-cashflow-goal.md` — FR-SCN-027 의 V7 개정. 그 Spec 의 제외 범위가 FE-013 화면을 다음 작업으로 넘겼다

요구사항과 차이:
- 없음. `.claude/harness/open-questions.md` 에 Coverage·dataStatus 관련 미해결 OQ 는 없다 (grep 확인)

API 변경 여부:
- 없음

Event Contract 변경 여부:
- 없음

DB 변경 여부:
- 없음 (`financial.data_source` · `financial.pos_daily_sales` 를 읽기만 한다. Migration 없음)

---

## 1. 증상

### (A) 유형 정하기 화면이 항상 "자료 부족" (2026-09-22 운영 확인)

`내 계획 → 3단계 유형 정하기` 에서 지키기형 카드가 금액 대신 `자료 부족` 을 표시한다.
같은 화면 오른쪽 최고 매출형 카드도 `기본 예상 매출을 확인하면 달마다 매출 흐름을 그래프로 보여드려요` 상태다.

최고 매출형 카드의 안내 문구는 `hasSales` 하나만 본다 (`simulation.tsx:2551`).
최소 유지 잔액과 무관하므로 **막힌 쪽이 매출임이 화면만으로 확정된다.**

12개월 예상 비용·예상 순현금흐름·지출 나비효과 분모도 같은 원인으로 전부 미제공이다.

### (B) 초안 저장 실패의 원인을 화면도 로그도 알려주지 않는다

`저장하지 못했어요. 현재 입력을 확인하고 다시 시도해 주세요.` 가 뜨지만
어떤 요청이 어떤 이유로 거부됐는지 아무 데도 남지 않는다.
게다가 이 문구가 단계를 옮겨도 사라지지 않아, **한 번의 실패가 모든 단계에 남는다.**

---

## 2. 원인

### (A) Coverage 세 개가 리터럴로 박혀 있다

`BaselineInputReader.read` (`:78-81`) — 운영에서 `BaselineInput` 을 만드는 **유일한** 경로다.

```java
actual, scheduled, Coverage.INCOMPLETE, Coverage.INCOMPLETE, Coverage.INCOMPLETE,
//                 revenueCoverage      costCoverage         cashCoverage
completeCashMonths(scope, asOf), recurring.size(), ...
```

`grep -rn "new BaselineInput(" backend/financial-service/src/main` 결과는 두 곳이며,
다른 하나(`ApprovedBaselineProjector:77`)는 이 값을 그대로 물려받는다.

전파 경로:

| 위치 | 코드 | 결과 |
|---|---|---|
| `BaselineAssembler:77` | `new DataStatus(input.revenueCoverage(), ...)` | 12개월 **전부** `dataStatus.revenue=INCOMPLETE` |
| `BaselineAssembler:43` | `costsComplete = costCoverage==AVAILABLE && revenueCoverage==AVAILABLE` | `cost` 12칸 전부 null |
| `BaselineAssembler:34` | `cashComplete = cashCoverage==AVAILABLE && ...` | `cashIn`·`cashOut`·`endingBalance` 전부 null |
| `rippleBasis.ts:46` `usableAmount` | `dataStatus != 'AVAILABLE'` 이면 null | 금액이 있어도 버린다 |
| `rippleBasis.ts:165` `baselineRevenueManWon` | 12개월 중 하나라도 null 이면 null | 화면 `hasSales=false` |
| `simulation.tsx:2374` | `hasTargets = hasSales && Number.isFinite(reserve)` | **자료 부족** |

**데이터 양과 무관한 결정적 결함이다.** 관측이 아무리 많아도 화면은 바뀌지 않는다.

### (A-2) 승인 경로는 판정을 이미 갖고 있으면서 쓰지 않는다

`ApprovedBaselineProjector` 는 그 경로가 필요한 준비 상태를 **이미 지역 변수로 계산한다.**

| 지역 변수 | 뜻 | 실제 쓰임 |
|---|---|---|
| `costsReady` (`:88`) | 운영비 확인이 `UNKNOWN` 이 아니고 발생주의 blocker 가 없다 | `cost` 계산 여부 |
| `amounts.complete()` | 그 달 비용 구성이 완전하다 | `cost` 계산 여부 |
| `ready` (`:73`) | blocker 가 하나도 없다 | `cashIn`·`cashOut` 계산 여부 |

그런데 같은 루프에서 상태를 적을 때는 이 값을 쓰지 않고 입력의 리터럴을 쓴다.

```java
var status = new DataStatus(input.revenueCoverage(), input.costCoverage(), input.cashCoverage());
expenses.add(new OperatingExpense(month.toString(), cost, input.costCoverage(), ...));
```

그 결과 **금액은 계산됐는데 상태가 `INCOMPLETE`** 인 조합이 나온다.
프론트 `usableAmount` 는 상태를 먼저 보므로 계산된 금액을 버린다.

### (A-3) 덤 — 승인이 항상 부분 이력 수락을 강요한다

`ApprovedBaselineProjector:46`

```java
if (input.revenueCoverage() != Coverage.AVAILABLE && !assumptions.revenue().acceptedPartialHistory())
    blockers.add("PARTIAL_HISTORY_NOT_ACCEPTED");
```

`revenueCoverage` 가 항상 `INCOMPLETE` 이므로, 관측 이력이 완전한 사업장도
`acceptedPartialHistory=true` 를 주지 않으면 승인이 막힌다.
사용자에게 "부족한 이력을 감수하겠다"는 확인을 근거 없이 받아온 셈이다.

### (B) 오류를 통째로 버리고, 버린 문구가 화면을 따라다닌다

`useLiveScenario.ts:57-65`

```js
} catch {
  if (!controller.signal.aborted && current.current === identity)
    setCommand({ scope: identity, busy: false, error: '저장하지 못했어요. ...' })
  return false
}
```

`ApiError` 는 `status`·`body.code`·`body.requestId` 를 이미 담고 있다 (`shared/api/client.ts:72-83`).
`catch {}` 가 바인딩조차 하지 않아 전부 폐기된다.
`observability` Skill 의 Must Not — "로그 없이 조용히 실패 삼키기(`catch` 후 무시)" 에 정면으로 걸린다.

`command.error` 는 다음 `execute` 시작 또는 `retry()` 에서만 지워진다.
`ScopedEditor` 의 `key` 는 `scope` 뿐이라 단계 이동으로 리마운트되지 않는다.
→ 유형 정하기에서 실패한 뒤 `이전` 을 누르면 기간 정하기에도 같은 배너가 남는다.
**실패가 한 번이어도 "계속 실패하는 것처럼" 보인다.**

### (B-2) 낙관적 갱신과 백그라운드 재조회가 경쟁한다

`useQuery` 가 `staleTime: 0` 이고 `refetchOnWindowFocus` 만 꺼져 있다.
`refetchOnMount`·`refetchOnReconnect` 는 기본값(true)이다.
저장 직후 `client.setQueryData(key, result)` 로 올려둔 새 버전을,
저장보다 먼저 출발한 재조회 응답이 **옛 버전으로 덮어쓸 수 있다.**
다음 저장이 낡은 `expectedScenarioVersion` 을 보내면 `CardStorageService:253` 에서 409 다.

### (B-3) 원인 후보에서 제외한 것 (조사 완료)

| 후보 | 확인 결과 |
|---|---|
| Nginx 가 PATCH 차단 | `infra/nginx/nginx-tls.conf` 에 `limit_except`·메서드 조건 없음 |
| 엔드포인트 미기동 | `InternalTimelineController` 와 `InternalScenarioDraftController` 가 같은 `@Profile("api")`. 조회가 되면 저장 경로도 떠 있다 |
| 공개 경로 불일치 | `CardGatewayController` `SCENARIO` 상수 + `API_BASE='/api/v1'` 가 프론트 `base()` 와 일치 |
| `Content-Type` 누락 | `client.ts:88` 이 body 가 있으면 `application/json` 을 넣는다 |
| 요청 형식 불일치 | `docs/api-spec/endpoints/card.md` [CARD-07] 필수 필드와 프론트 payload 가 일치 |
| V29 CHECK 가 V6 정책 거부 | `V29__keep_reserve_net_cashflow_policy.sql` 이 V6 조합을 `OR` 로 유지 |

**남은 후보는 409(버전 경쟁) · 422(실행 월/잠금) · 503 이며, 로그가 없어 판별할 수 없다.**

---

## 3. 목표

1. 기준 미래 12개월의 `dataStatus` 가 **실제 근거를 진술**하게 한다. 충분한 자료를 부족하다고 말하지 않고, 부족한 자료를 충분하다고도 말하지 않는다 (FR-TWIN-008 양방향).
2. 초안 저장이 실패했을 때 **무엇이 왜 거부됐는지 남게** 한다 (NFR-024). 원인 수정은 그 다음이다.

---

## 4. 핵심 설계 — Coverage 는 무엇으로 판정하는가

`BaselineInput` 의 계약을 지킨다.

> Coverage is an explicit source attestation, never row existence.

행이 존재한다는 사실로 판정하지 않는다. 이미 계산돼 있는 진술만 쓴다.

| Coverage | 판정 근거 | 이미 있는가 |
|---|---|---|
| `revenueCoverage` | POS 관측 이력이 **90일 이상이고 그 구간에 구멍이 없다** | `RevenueForecaster:137-139` 의 `sufficientHistory` |
| `costCoverage` | **사용자가 TWIN-04 로 비용·정산·지급 가정을 확인 저장했다** | `BaselineInputReader.read` 의 `approved` 인자 |
| `cashCoverage` | `completeCashMonths` 가 평균 창 `base-12..base-1` 12개월을 **전부** 덮는다 | `completeCashMonths` (이전 Spec 에서 추가) |

### 4-1. 매출 — 판정 규칙을 복제하지 않는다

`RevenueForecaster` 가 이미 같은 판정을 한다.

```java
boolean sufficientHistory = ChronoUnit.DAYS.between(firstKnown, today) >= 90
        && completeRange(known, firstKnown, today.minusDays(1));
if (!sufficientHistory) limitations.add("SHORT_OR_INCOMPLETE_HISTORY");
```

`>= 90일` 은 FR-TWIN-008 의 **"3개월 미만 자료"** 경계와 정확히 같다.
`completeRange` 는 관측 구간에 빠진 날이 없는지 본다.

`BaselineInputReader` 는 예보 결과를 볼 수 없다 — 예보기가 리더의 산출물(`salesDays`)을 입력으로 받기 때문이다.
그래서 **같은 규칙을 리더에도 적는 것이 아니라**, 예보기의 판정을 재사용 가능한 형태로 노출하고 리더가 그것을 호출한다.
규칙이 두 곳에 생기면 한쪽만 고쳐져 화면과 예보가 서로 다른 말을 한다.

`knownDays` · `completeRange` 는 이미 `RevenueForecaster` 의 `private static` 이다.
같은 클래스 안에서 재사용하므로 새 클래스·새 설정 항목을 만들지 않는다.

**관측이 하나도 없을 때**(`RevenueModels.fit` 이 비어 `NO_OBSERVED_OPEN_SALES_DAYS` · `months=[]`)는
`sufficientHistory` 판정 이전에 `INCOMPLETE` 다. 12칸이 아예 없으므로 화면도 기존대로 자료 부족이다.

### 4-2. 비용 — 사용자의 확인이 곧 진술이다 (사용자 결정 2026-09-22)

비용에는 매출·현금과 달리 **출처가 진술할 수집 구간이 없다.**
`BaselineInputReader` 가 `OPERATING_COST_COVERAGE_UNKNOWN` 을 무조건 limitations 에 넣는 것이 그 사실의 기록이다.
비용은 확정 반복 지출과 사용자 승인 가정에서만 오고, "이 사업장의 비용을 전부 안다"고 말할 주체가 시스템에 없다.

**사용자가 TWIN-04 로 가정을 확인 저장한 것을 그 진술로 본다.**
`BaselineInputReader.read(..., boolean approved)` 의 `approved` 가 정확히 그 뜻이며
(`TwinBaselineWriter:31` 이 `approval != null` 을 넘긴다), 이미 시그니처에 있다.

```
costCoverage = approved ? AVAILABLE : INCOMPLETE
```

#### 채택하지 않은 대안

| 대안 | 기각 사유 |
|---|---|
| 비용을 계속 `INCOMPLETE` 로 둔다 | 지키기형은 살아나지만 12개월 예상 비용·순현금흐름이 영구히 미제공이다. FR-TWIN-009 가 정의한 "확인" 흐름이 아무 결과도 만들지 않는다 |
| 반복 지출이 1건이라도 있으면 `AVAILABLE` | `BaselineInput` 계약이 금지하는 row-existence 판정이다. 이전 Spec 이 `completeCashMonths` 에서 같은 이유로 이미 기각했다 — 반쪽 자료가 분모에 들어가 위험을 왜곡한다 |

#### 받아들이는 한계

가정 확인을 하지 않은 사업장은 **여전히 비용·순현금흐름이 자료 부족이다.**
이것은 결함이 아니라 이 결정의 정의다. 확인하지 않은 비용을 안다고 말하지 않는다.

### 4-3. 현금 — 이미 있는 달별 판정을 12개월로 합친다

`completeCashMonths` 는 `data_source.collection_start_at`/`collection_end_at` 이 그 달을 통째로 덮을 때만 그 달을 담는다.
평균 창과 같은 `base-12..base-1` 12개월이 **전부** 들어 있을 때만 `cashCoverage = AVAILABLE` 이다.

새 조회를 만들지 않는다. `BaselineAssembler.actualMonth` 의 달별 판정은 그대로 `completeCashMonths` 를 직접 보므로
**이전 Spec 이 고친 월평균은 이 변경의 영향을 받지 않는다.**

`cashComplete` (`BaselineAssembler:34`) 는 `cashCoverage` 외에 `cashBalanceCoverage` 와
예정 현금의 대사 상태(`UNKNOWN` 없음, 미결 `UNMATCHED` 없음)를 함께 본다. 그 관문은 그대로 둔다.

### 4-4. 승인 경로 — 스스로 계산한 값을 스스로 쓰게 한다

`ApprovedBaselineProjector` 의 월별 루프에서 상태를 그 경로의 준비 상태와 일치시킨다.

| 필드 | 지금 | 바꿀 것 |
|---|---|---|
| `DataStatus.cost` | `input.costCoverage()` | 그 달 `cost` 가 계산됐는가 (`costsReady && amounts.complete()`) |
| `DataStatus.cash` | `input.cashCoverage()` | 그 달 `cashIn`·`cashOut` 이 계산됐는가 (`ready`) |
| `OperatingExpense.dataStatus` | `input.costCoverage()` | 같은 달 `cost` 판정과 동일 |
| `DataStatus.revenue` | `input.revenueCoverage()` | 그대로 (§4-1 로 이미 올바른 값이 된다) |

**금액이 null 인데 상태가 `AVAILABLE` 이거나, 금액이 있는데 `INCOMPLETE` 인 조합을 남기지 않는다.**

`diagnosticInput` (`:77-79`) 의 `Coverage.INCOMPLETE` 세 번째 인자는 **그대로 둔다.**
바로 위 주석이 "never ask the legacy assembler to compute a cash balance" 라고 의도를 적었다.
이 Spec 은 그 결정을 바꾸지 않는다.

### 4-5. 프론트 — 원인을 보이게 한다

| 항목 | 지금 | 바꿀 것 |
|---|---|---|
| 오류 본문 | `catch {}` 로 폐기 | `ApiError` 면 `status`·`body.code`·`body.requestId` 를 보존한다 |
| 로그 | 없음 | 저장 실패 시 `status`·`code`·`requestId` 를 남긴다. **금액·카드 제목·응답 본문 전체를 찍지 않는다** (NFR-006·NFR-008) |
| 사용자 문구 | 항상 같은 한 줄 | 409 / 422 / 그 외를 구분하고, 어느 경우든 `requestId` 를 함께 보여 문의 시 추적 가능하게 한다 (NFR-016) |
| 배너 수명 | 단계를 옮겨도 남는다 | 단계(`view`)가 바뀌면 해제한다 |
| 낙관적 갱신 경쟁 | 재조회가 새 버전을 덮을 수 있다 | 저장 성공 이후에 도착한 낡은 응답이 최신 상태를 덮지 않게 한다 |

문구는 계약이 아니라 지침이다. 구현 시 기존 화면 어투(존댓말·쉬운 말)를 따른다.

- 409 — 다른 곳에서 먼저 바뀌었다는 뜻이므로 **다시 불러오기**를 권한다
- 422 — 입력을 고쳐야 하므로 **어떤 입력인지** 가리킨다
- 그 외 — 잠시 후 재시도를 권하고 `requestId` 를 보여준다

---

## 5. 구현 범위

| 파일 | 변경 |
|---|---|
| `financial/twin/domain/RevenueForecaster.java` | `sufficientHistory` 판정을 재사용 가능한 형태로 노출. `forecast()` 자신도 그것을 호출한다 (규칙 1곳) |
| `financial/twin/infrastructure/BaselineInputReader.java` | `Coverage.INCOMPLETE` 리터럴 3개 → §4 판정식 |
| `financial/twin/domain/ApprovedBaselineProjector.java` | 월별 `DataStatus`·`OperatingExpense.dataStatus` 를 그 경로의 준비 상태와 일치 (§4-4) |
| `frontend/src/features/scenario-draft/useLiveScenario.ts` | §4-5 |
| `frontend/src/features/scenario-draft/LiveScenarioEditor.tsx` | 단계 이동 시 오류 해제 배선 (필요한 최소 범위) |
| `financial-service` 테스트 | §9 |
| `frontend` 테스트 | §9 |

새 클래스·테이블·설정 항목·환경변수·Topic 을 만들지 않는다.
`BaselineAssembler` 는 **고치지 않는다** — 입력이 올바른 값을 넘겨받는 순간 기존 로직이 그대로 맞는다.

---

## 6. 제외 범위

- **FE-013 유형 정하기 화면의 V7(순현금흐름) 전환.** FR-SCN-027 정본은 2026-09-21 에 V7 로 개정됐으나, `docs/specs/2026-09-21-keep-reserve-net-cashflow-goal.md` §제외 범위가 화면 문구를 담당자 협의로 넘겼다. 이 Spec 은 그 경계를 넘지 않는다. 이 변경으로 화면은 **V6 의미(기본 예상 매출 × 비율)의 숫자를 다시 표시하게 되며, 그것이 현재 의도된 이월 상태다**
- **`minimumReserveAmount` 가 승인 전 null 인 것.** `TwinViewService:75` 가 승인 기준이 있을 때만 값을 준다. 설계대로이며 이번에 바꾸지 않는다. 매출이 살아난 뒤에도 가정 확인 전 계정은 자료 부족이 남는다 — 안내 문구 개선은 별도 작업
- **초안 저장 실패의 근본 원인 수정.** 이번 범위는 **원인이 보이게 만드는 것**과 확정적으로 틀린 두 가지(배너 수명·낙관적 갱신 경쟁)까지다. 로그로 사유가 확인된 뒤 별도 작업으로 고친다
- **`diagnosticInput` 의 의도적 `Coverage.INCOMPLETE`** (§4-4 말미)
- **`is_mock` 소스를 평균에서 분리하는 문제.** 이전 Spec §6-1 이월 항목이며 판단 근거가 여전히 없다
- **이미 동결된 Twin 버전의 소급 수정** (§7-1)

---

## 7. 영향 범위

- **서비스**: Financial(기준 미래 생성) · Frontend. Gateway · Auth · Simulation · AI · Notification **변경 없음**
- **DB**: Schema·Migration **없음**. `financial.data_source` · `financial.pos_daily_sales` 읽기만
- **Event**: **없음**
- **인프라·환경변수**: **없음**

### 7-1. 배포만으로는 화면이 바뀌지 않는다

`BaselineInput` 은 Twin 버전을 만들 때 **동결**되어 `financial_twin_baseline.input_snapshot` 에 저장된다.
`TwinViewService.read` 는 그 동결본을 읽을 뿐 다시 계산하지 않는다.

**기존 Twin 버전은 배포 후에도 `INCOMPLETE` 그대로다.**
새 Twin 버전을 만들어야(수동 분석·재빌드) 화면이 바뀐다.
검증 시 반드시 새 버전을 만든 뒤 대조한다.

### 7-2. null 을 전제로 그리던 화면이 숫자를 받게 된다

`cost` · `cashIn` · `cashOut` · `endingBalance` 가 null 에서 값으로 바뀐다.
영향 대상: 진단 화면, 월 상세, 지출 나비효과 분모, 기준 미래 표.
이 화면들은 이미 "값 또는 미제공" 두 경우를 모두 처리하도록 만들어져 있으므로
**미제공 분기가 덜 타게 될 뿐 새 분기가 필요하지 않다.** §9-4 로 확인한다.

### 7-3. 승인 흐름의 blocker 가 하나 줄어든다

관측 이력이 충분한 사업장은 `PARTIAL_HISTORY_NOT_ACCEPTED` blocker 가 사라진다 (§2 A-3).
이력이 부족한 사업장은 지금과 같다. **승인이 더 쉬워지는 것이 아니라, 근거 없는 확인 요구가 없어지는 것이다.**

---

## 8. 예외 상황

| 상황 | 동작 |
|---|---|
| POS 관측이 하나도 없다 | `revenueCoverage=INCOMPLETE`. 예보 12칸 자체가 비어 화면은 기존과 같이 자료 부족 |
| POS 관측이 90일 미만 | `INCOMPLETE`. FR-TWIN-008 의 3개월 경계 |
| 관측 구간 중간에 빠진 날이 있다 | `INCOMPLETE`. `completeRange` 가 거짓 |
| 사용자 가정 확인 전 | `costCoverage=INCOMPLETE`. 비용·순현금흐름 미제공 (§4-2 한계) |
| 은행 소스가 없거나 `DISCONNECTED` | `completeCashMonths` 가 비어 `cashCoverage=INCOMPLETE` |
| 12개월 중 11개월만 완전 | `cashCoverage=INCOMPLETE`. 부분 인정하지 않는다 |
| 승인 경로에서 `cost` 가 계산되지 않은 달 | 그 달만 `dataStatus.cost=INCOMPLETE`. 달마다 다를 수 있다 |
| 저장 실패가 `ApiError` 가 아니다 (네트워크 단절·zod 파싱 실패 등) | `status`·`code` 가 없으므로 일반 문구. **로그에는 남긴다** |
| 저장 실패 후 다른 단계로 이동 | 배너 해제 |
| 요청이 `abort` 됐다 | 기존대로 오류로 표시하지 않는다 |

---

## 9. 테스트 기준

`testing-verification` §1 — 변경 성격은 **계산 입력 판정**과 **오류 처리**다.
결정론(NFR-001)은 필수. 골든 데이터셋은 계산식 자체가 바뀌지 않으므로 해당 없음.

### 9-1. 정상 흐름 (Financial)

1. POS 관측 90일 이상 + 구간 연속 → `dataStatus.revenue = AVAILABLE`, 12칸 매출이 채워진다
2. `completeCashMonths` 가 `base-12..base-1` 12개월 전부 → `cashCoverage = AVAILABLE`
3. `approved = true` → `costCoverage = AVAILABLE`, `costsComplete` 가 열려 `cost` 12칸이 채워진다
4. 승인 경로에서 `costsReady && amounts.complete()` 인 달 → `dataStatus.cost = AVAILABLE` 이고 `cost != null`

### 9-2. 실패·경계 흐름 (Financial)

5. 관측 89일 → `INCOMPLETE` / 90일 → `AVAILABLE` (경계 양쪽)
6. 관측 구간 중간 1일 결측 → `INCOMPLETE`
7. 관측 0건 → `INCOMPLETE` 이고 12칸이 비어 있다
8. `completeCashMonths` 11개월 → `cashCoverage = INCOMPLETE`
9. `approved = false` → `costCoverage = INCOMPLETE`, `cost` 12칸 null (§4-2 한계가 의도대로 동작)
10. 승인 경로에서 blocker 가 있는 달 → `cash` 금액 null 이고 `dataStatus.cash = INCOMPLETE` (**금액과 상태가 어긋나지 않는다**)
11. 관측 이력이 충분하면 `PARTIAL_HISTORY_NOT_ACCEPTED` blocker 가 붙지 않는다

### 9-3. 결정론

12. 같은 입력 2회 → 12칸 `dataStatus` 배열과 모든 금액이 원 단위까지 동일 (NFR-001)

### 9-4. 회귀

13. `BaselineAssembler` 의 월평균 12칸·미분류 집계가 이전 Spec 결과와 동일 (`completeCashMonths` 경로 불변)
14. `financial-service` 전체 테스트 통과

### 9-5. 프론트

15. 저장이 409 로 실패 → 버전 충돌 문구 + `requestId` 표시, 로그에 `status`·`code`·`requestId`
16. 저장이 422 로 실패 → 입력 확인 문구 (409 와 다른 문구)
17. 네트워크 오류(`ApiError` 아님) → 일반 문구, 로그에는 남는다
18. 로그 출력에 카드 제목·금액·응답 본문 전체가 없다 (눈으로 확인 — NFR-006·NFR-008)
19. 저장 실패 후 다른 단계로 이동 → 배너가 사라진다
20. 저장 성공 직후 도착한 낡은 재조회 응답이 최신 `scenarioVersion` 을 덮지 않는다

### 9-6. 실행 명령

```bash
./gradlew :financial-service:test --tests '*BaselineAssemblerTest'
./gradlew :financial-service:test --tests '*BaselineCompleteMonthsTest'
./gradlew :financial-service:test --tests '*RevenueForecasterTest'
./gradlew :financial-service:test --tests '*ApprovedBaselineProjectorTest'
./gradlew :financial-service:test --tests '*TwinBaselineIntegrationTest'
./gradlew :financial-service:test

npm --prefix frontend run test -- src/features/scenario-draft
npm --prefix frontend run test -- src/features/twin
npm --prefix frontend run build
```

### 9-7. 배포 후 운영 대조 (자동 테스트로 대체 불가)

동결 때문에 **새 Twin 버전을 만든 뒤** 대조한다 (§7-1).

| 확인 | 기대 |
|---|---|
| 유형 정하기 → 지키기형 | 금액과 12칸 막대가 보인다 (자료 부족 아님) |
| 유형 정하기 → 최고 매출형 | 매출 흐름 그래프가 보인다 |
| 가정 확인 **전** 계정 | 매출은 보이고 비용·순현금흐름은 자료 부족 (§4-2 의도) |
| 가정 확인 **후** 계정 | 비용·순현금흐름까지 보인다 |
| 초안 저장 실패 재현 | 화면에 사유 + `requestId`, 로그에 `status`·`code` |

---

## 10. 남는 문제 (이 Spec 범위 밖)

1. **초안 저장 실패의 진짜 사유.** 이번 변경은 그것을 보이게 할 뿐이다. 운영에서 사유가 확인되면 별도 Spec 으로 고친다
2. **FE-013 화면의 V7 전환.** FR-SCN-027 정본과 화면이 계속 어긋나 있다
3. **가정 확인 전 계정의 안내.** 비용이 자료 부족일 때 "가정을 확인하면 보입니다"로 유도하는 동선이 없다
4. **`is_mock` 소스 분리** — 이전 Spec §6-1 에서 이월
