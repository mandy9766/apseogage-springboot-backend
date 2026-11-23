# 유형 정하기 — 남겨둘 비율을 두 유형 공통으로 · V8 정책 전송

Jira: 미정 (사용자 확인 필요)

작성일: 2026-09-25

근거 Requirement:
- FR-SCN-027 (유보 비율은 두 유형 모두에서 확인받는다, `V8_20260924` — 2026-09-24 개정)
- FR-SCN-026 (5단계 진행 — 이전 단계로 이동해도 비율 유지)
- FR-SCN-028 (운영 유형은 배치 평가 기준에만 쓴다)
- FR-SCN-031 (지키기형 순위: 미달 합계 → 최저 월말 잔액)
- FR-OPT-007 (최고 매출형 순위: 매출 합계 → 최저 월말 잔액)
- FR-OPT-008 (유형별 상위 최대 10개 — 두 목록을 한 탐색에서 만든다)
- BR-040 (유보 비율은 두 유형 모두 확인받는다)
- BR-046 (V8은 두 유형 모두 확인한 비율로 같은 목표를 만든다 — 기준 월 순현금흐름 × 비율, 음수 달은 기준값)
- FR-TWIN-008 (값이 없으면 숫자를 만들지 않는다)

관련 API:
- CARD-07 `PATCH …/scenarios/{scenarioId}/timeline` — 3단계 저장이 `operatingPolicy`를 이 경로로 보낸다 ([card.md](../api-spec/endpoints/card.md))
- OPT-01/OPT-02 — 4단계 추천 요청이 같은 `operatingPolicyInput`을 쓴다 ([opt.md](../api-spec/endpoints/opt.md))
- OperatingPolicy 공통 객체 ([prototype-v6.md §2](../api-spec/prototype-v6.md))

관련 Event:
- 없음

이전 Spec:
- docs/specs/2026-09-24-search-v2-reduction-and-top10-ranking.md (§9 "FE `editorInput.ts` V6 기본값은 후속 작업" — 이 Spec이 그 후속)
- docs/specs/2026-09-18-simtype-baseline-revenue-459.md (3단계 그래프를 기본 예상 매출로 그림 — 이 Spec이 금액 표시 부분을 대체)
- docs/specs/2026-09-17-sim-when-type-steps-fe013.md (3단계 화면 원형)

요구사항과 차이:
- 없음. Requirement·API는 2026-09-24 V2 개정에 이미 반영됐고, FE만 V6 기본값에 남아 있다.

API 변경 여부:
- 없음 — 이미 명세에 있는 `V8_20260924` 조합을 FE가 보내기 시작한다.

Event Contract 변경 여부:
- 없음

---

## 목표

운영 서버의 3단계 화면은 "남겨둘 비율"을 지키기형 카드 안에서만 받는다. 저장할 때는 `V6_20260908`로 보내고, 최고 매출형이면 `reserveRatio=null`을 보낸다(`editorInput.ts:108-114`).
V8(FR-SCN-027 · BR-046)에서 비율은 **두 유형이 함께 쓰는 값 하나**다. 탐색도 한 번만 돌고, 거기서 지키기형·최고 매출형 상위 10개가 함께 나온다(FR-OPT-008). 이 Spec은 다음 세 가지를 바꾼다.

1. 비율 입력을 유형 카드 **밖** 공통 영역으로 옮긴다. 유형 카드는 "무엇을 먼저 따질지"만 고르는 칸이 된다.
2. 저장·추천 요청의 정책을 유형과 무관하게 `V8_20260924` + 확인한 `reserveRatio`로 보낸다.
3. V8 동작과 다른 문구를 고치고, FE가 V6 공식으로 만들던 목표 금액 표시를 없앤다(§핵심 설계 2).

## 구현 범위

### 1. `SimType` 화면 (`frontend/src/pages/ui/simulation.tsx` `prototypeWindow.SimType`)

**배치 (위 → 아래)**

```
[단계 막대]
무엇을 먼저 챙길까요?
두 기준으로 모두 찾아보고, 고른 쪽을 먼저 추천해 드려요. 다음 화면에서 언제든 바꿀 수 있어요.   [‹ 이전] [카드 배치하러 가기 ›]

┌ 공통 — 달마다 남겨둘 비율 ─────────────────────────────┐
│ [ − ]  30 %  [ + ]                                    │
│ 그 달 기준 순현금흐름(들어온 돈 − 나간 돈)의 30%를 남기는 것을 목표로 해요. │
│ 두 유형 모두 이 비율을 써요. 달마다 얼마인지는 카드 배치 화면에서 계산해 보여드려요. │
└──────────────────────────────────────────────────────┘

┌ ● 지키기형 ───────────────┐  ┌ ○ 최고 매출형 ─────────────┐
│ 이 유형이 먼저 보는 것       │  │ 이 유형이 먼저 보는 것        │
│ 남길 돈                   │  │ 매출                       │
│ (본문) · (맞는 경우/주의)    │  │ (본문) · (맞는 경우/주의)     │
└──────────────────────────┘  └───────────────────────────┘
```

- **공통 비율 영역** — `.simulation-type-columns` 위에 둔다. 기존 조절기(−/+ 5%p, 10~70, 비활성 조건, `aria-label` `남겨둘 비율 줄이기`/`남겨둘 비율 늘리기`)를 그대로 옮긴다.
  - 조절기 버튼은 **선택 유형을 바꾸지 않는다** — 지금의 `setSel('KEEP_RESERVE')`(`simulation.tsx:2417`)를 없앤다.
  - 숫자 강조색은 유형 선택과 무관하게 `var(--brand)`다.
  - 영역 안내 문구(`{pct}`는 현재 값):
    - `그 달 기준 순현금흐름(들어온 돈 − 나간 돈)의 {pct}%를 남기는 것을 목표로 해요.`
    - `두 유형 모두 이 비율을 써요. 달마다 얼마인지는 카드 배치 화면에서 계산해 보여드려요.`
- **유형 카드 두 장** — 같은 구조를 쓴다: 라디오 버튼 + 이름 + 한 줄 규칙, `이 유형이 먼저 보는 것` + 큰 글자, 본문, 구분선 아래 맞는 경우·주의.

| 항목 | 지키기형 | 최고 매출형 |
|---|---|---|
| 한 줄 규칙 (`rule`) | `남길 돈을 먼저 지키기` | `1년 동안 매출을 가장 많이` (유지) |
| 큰 글자 | `남길 돈` | `매출` (유지) |
| 본문 (`body`) | `남길 돈에 가장 덜 모자라는 배치를 먼저 찾아요. 모자라는 금액이 같으면 통장에 돈이 더 많이 남는 배치를 앞에 둬요.` | `1년 매출이 가장 많아지는 배치를 먼저 찾아요. 매출이 같으면 통장에 돈이 더 많이 남는 배치를 앞에 둬요. 남길 돈에 얼마나 모자라는지도 함께 보여드려요.` |
| 맞는 경우·주의 (`fit`+`note`) | 유지 | 유지 |

  - 본문의 순위 설명은 FR-SCN-031 · FR-OPT-007의 사전식 순서를 그대로 옮긴 것이다. 최고 매출형 본문에 "비율이 순위를 바꾼다"는 식의 문장을 넣지 않는다 — 최고 매출형 순위에는 유보 목표를 쓰지 않는다(FR-SCN-027).
- **없애는 것**
  - 화면 부제 `고른 쪽에 맞게 카드 순서를 찾아드려요. …` → 위 새 부제로 교체.
  - 최고 매출형 `남길 돈은 정하지 않아요` 문구.
  - FE 목표 금액 계산 전체: `reserve`·`hasTargets`·`targets`·`avgTgt`·`loTgt`·`hiTgt`·`avgSales`, 그리고 이 값을 쓰는 표시(`평균 …만원`/`자료 부족`, `달마다 남길 돈`, 금액을 넣은 본문 문장, 지키기형 막대 그래프·범례·빈 사유 문구, `?` 버튼과 `이 금액은 어떻게 나왔나요?` 대화상자).
  - 최고 매출형 막대 그래프. `카드로 늘어나는 매출` 막대 높이가 `(k / 11) * 14`로 **지어낸 값**이라 라이브 화면에 둘 수 없다.
- **유지하는 것** — `onDraftChange(sel, pct)`·`onNext(sel, pct)` 시그니처, `SimStepBar at={2}`, 이전/다음 버튼, `saving` 비활성, 카드 전체 클릭으로 유형 선택.
- **Props 정리** — `liveRevenue`·`liveReserve`·`liveMonths`를 이 화면에서 더 쓰지 않으면 매개변수에서 뺀다. `live`는 다른 곳에서 쓰지 않으면 함께 뺀다.

### 2. 정책 입력 (`frontend/src/features/scenario-draft/editorInput.ts` `operatingPolicyInput`)

- 유형 검증은 지금과 같다(`KEEP_RESERVE`/`MAX_REVENUE` 외에는 오류).
- 비율 검증(`10 ≤ percent ≤ 70`, 유한수)을 **두 유형 모두**에 적용한다. 오류 문구는 `남겨둘 비율을 확인해 주세요.`로 유지한다.
- 반환값은 `current`를 펼치지 않고 **항상** 아래 값을 쓴다.
  ```ts
  {
    profileType,                      // 'KEEP_RESERVE' | 'MAX_REVENUE'
    reserveRatio: percent / 100,      // 두 유형 모두
    basis: 'BASELINE_NET_CASHFLOW',
    targetMetric: 'MONTH_NET_CASHFLOW',
    policyVersion: 'V8_20260924',
  }
  ```
  - 저장된 초안이 V6·V7이어도 3단계에서 다시 저장하면 V8이 된다. 사용자가 이 화면에서 비율을 다시 확인했기 때문이다(§핵심 설계 3).
  - `current` 매개변수가 더 필요 없으면 뺀다. 호출자는 `LiveScenarioEditor.savePolicy`, `useRecommendations.request` 둘이다.

### 3. 라이브 편집기 (`frontend/src/features/scenario-draft/LiveScenarioEditor.tsx`)

- `SimType`에 넘기던 `liveRevenue`·`liveReserve`(`:395-400`)를 뺀다. 그러면 `revenue`(`:86`)와 `baselineRevenueManWon`·`readRippleBasis` import를 쓰는 곳이 없어지는지 확인하고, 없어지면 뺀다.
- `pct` 초기값(`:412-418`)은 지금 규칙 그대로다 — 저장된 `reserveRatio`가 있으면 그 값, 없으면(V6·V7 최고 매출형) 30.

### 4. 프로토타입 경로 초안 (`frontend/src/features/scenario-draft/operatingPolicy.ts`)

`SimType`을 같이 쓰는 `PrototypeV7App`의 초안 규칙을 V8에 맞춘다(화면이 같으니 확인 규칙도 같아야 한다).
- `reserveRatio(policy)` — 유형과 무관하게 `reserveRatioConfirmed`이면 `percent / 100`, 아니면 `null`.
- `confirmProfile` — 어느 유형으로 다음 단계에 가든 `reserveRatioConfirmed = true`.
- `selectProfile`은 지금 그대로다(보기만 해서는 확인되지 않는다 — BR-046 "확인한 비율").
- 파일 머리 주석의 "`MAX_REVENUE`면 `null`" 설명을 V8 기준으로 고친다.

## 제외 범위

- **4단계(카드 배치) 화면** — `SimPlace` 추천 문구(`simulation.tsx:1089`), `goalUnavailable`이 최고 매출형에서 목표를 숨기는 조건(`:839`), OPT-02 `plans[]` 최대 20개 표시(V2 Spec §예외 "FE plans 최대 2개 가정"). 별도 작업이다.
- 3단계에서 **월별 목표 금액을 미리 보여주는 기능** — 표시하려면 Engine 값이 필요하고, 새 API가 필요하다(§핵심 설계 2 선택지 C).
- 예전 V6·V7 최고 매출형 초안에서 3단계를 거치지 않고 4단계로 바로 가 유형을 바꾸는 경우. `useRecommendations`가 비율 `null`을 30%로 채우는 동작(`useRecommendations.ts:54`)은 **지금도 있는 동작**이고 바꾸지 않는다.
- BE·Gateway 변경 — V8 수용은 V2 작업에서 끝났다.
- Requirement·API 명세 수정 — 필요 없다.

## 핵심 설계

1. **비율은 하나다.** V8에서 목표는 유형과 무관하게 `기준 월 순현금흐름 × 비율`이다(BR-046). 입력 칸을 유형마다 두면 값이 두 개인 것처럼 보이고, 한쪽을 바꿀 때 다른 쪽이 같이 바뀌어 더 헷갈린다. 그래서 공통 영역 하나에만 둔다.
2. **3단계에서 목표 금액을 FE가 계산하지 않는다 (확인 필요 — §결정 요청).**
   지금 그래프·평균·근거 대화상자는 V6 식 `max(최소 유지 잔액, 기본 예상 매출 × 비율)`을 FE에서 계산한다(`simulation.tsx:2327-2332`, 대화상자 문구 `:2579`). V8 목표는 이것과 다르다.
   - 분모가 **기준 순현금흐름**이다.
   - 음수인 달은 기준값을 그대로 쓴다.
   - 기준에는 **잠금·직접 선택 카드가 반영되고 자동 배치 카드는 빠진다**(FR-SCN-027).

   FE는 이 기준을 가지고 있지 않다. 흉내 내어 그리면 Engine 값과 다른 금액이 화면에 나온다(제1원칙 · FR-TWIN-008).
   월별 목표 금액은 4단계에서 CARD-08 미리보기의 `goalEvaluation.monthly`(Engine 값)로 이미 보여준다(`LiveScenarioEditor.tsx:831`). 그래서 3단계는 **비율과 식만** 말하고 금액은 4단계로 넘긴다.
3. **3단계 저장은 V8로 올린다.** V2 Spec은 "V6·V7 저장분은 옛 규칙으로 읽는다"고 했다. 그 뜻은 이미 저장된 값을 **말없이** 다시 해석하지 않는다는 것이다. 사용자가 3단계에서 비율을 다시 확인하고 저장하는 것은 새 확인이므로 V8로 저장해도 이 원칙에 맞는다. 새 저장은 V8이라는 Gateway OpenAPI 설명(`New saves use V8`)과도 같다.
4. **탐색이 한 번이라 유형은 "먼저 보여줄 쪽"이다.** V8에서 어느 유형으로 실행해도 두 목록이 함께 나온다(V2 Spec §6). 그래서 부제를 "두 기준으로 모두 찾아보고, 고른 쪽을 먼저 추천해 드려요"로 바꾼다. 유형 선택이 배치 평가에만 쓰이고 매출·비용 예측을 바꾸지 않는다는 원칙(FR-SCN-028)은 그대로다.
5. **결정론·단위** — 화면이 다루는 값은 정수 퍼센트(10~70)뿐이다. 계약 값 `reserveRatio`는 `percent / 100`이다(지금과 같은 변환).

## API 영향

- 계약 변경 없음.
- FE가 보내는 값만 달라진다. CARD-07 · OPT-01 요청의 `operatingPolicy`가 `V6_20260908`/`BASELINE_REVENUE`/`MONTH_END_CASH_BALANCE`에서 `V8_20260924`/`BASELINE_NET_CASHFLOW`/`MONTH_NET_CASHFLOW`로 바뀌고, 최고 매출형도 `reserveRatio`를 가진다.
- 응답 파싱(`scenarioEditorApi.ts:93-104`, `recommendationApi.ts:12-21`)은 이미 `policyVersion: string`, `reserveRatio: number | null`이라 바꿀 필요가 없다.

## DB 영향

- 없음. V8 조합은 V30 Migration CHECK가 이미 허용한다(V2 Spec §DB 영향).

## Event 영향

- 없음.

## 예외 상황

| 상황 | 처리 |
|---|---|
| BE가 아직 V8을 모르는 환경에 FE가 먼저 배포됨 | CARD-07이 `400 VALIDATION_ERROR`를 준다. **배포 순서: BE V2(V8 수용) 배포 확인 후 FE 배포.** 운영에 V2가 이미 나가 있는지 배포 전에 확인한다 |
| 비율이 10 미만·70 초과·NaN (두 유형 모두) | `operatingPolicyInput`이 `남겨둘 비율을 확인해 주세요.`를 던지고 저장하지 않는다 |
| 저장된 초안이 V6·V7 최고 매출형(`reserveRatio=null`) | 3단계 조절기 초기값은 30%다. 사용자가 "카드 배치하러 가기"를 누르면 그 값으로 V8 저장 |
| 저장된 초안이 V6·V7 지키기형 | 저장된 비율로 복원하고, 저장 시 V8로 바뀐다 |
| 기본 예상 매출·최소 유지 잔액을 확인하지 못함 | 3단계는 금액을 보여주지 않으므로 `자료 부족`이 없다. 유형 선택과 다음 단계 진행은 그대로 된다 |
| 비율만 바꾸고 이전 단계로 갔다 돌아옴 | `policyInput`(scenarioVersion 기준)이 비율을 유지한다(FR-SCN-026, 지금과 같다) |

## 테스트 기준

실행 명령 (`frontend/`):

```
npx vitest run src/app/prototype/simTypeBaseline.test.tsx src/features/scenario-draft/__tests__/editorInput.test.ts src/features/scenario-draft/operatingPolicy.test.ts src/features/scenario-draft/__tests__/LiveScenarioEditor.test.tsx src/app/integration/qa004/policy-and-preview.test.ts
npx vitest run
npx tsc --noEmit
```

`simTypeBaseline.test.tsx`는 FE가 V6 목표 금액을 그리는 동작을 검증하던 테스트다. **요구사항 변경(FR-SCN-027 · BR-046 V8)을 근거로** 새 기대값으로 바꾸고, 바꾼 테스트 목록을 MR에 적는다.

**정상 흐름**
- [ ] 비율 조절기가 유형 카드 **밖**에 하나만 있다(`남겨둘 비율 늘리기` 버튼이 화면 전체에 1개이고, 어느 `.simulation-type-card` 안에도 없다).
- [ ] 최고 매출형을 고른 상태에서 비율을 올려도 선택이 최고 매출형으로 남는다. `onNext`가 `('MAX_REVENUE', 35)`로 불린다.
- [ ] 새 부제·공통 안내 문구·두 카드 본문이 §구현 범위 1의 문구와 같다. 안내 문구의 `{pct}`가 조절기 값을 따라간다.
- [ ] `operatingPolicyInput(null, 'MAX_REVENUE', 30)` → `{ profileType: 'MAX_REVENUE', reserveRatio: 0.3, basis: 'BASELINE_NET_CASHFLOW', targetMetric: 'MONTH_NET_CASHFLOW', policyVersion: 'V8_20260924' }`.
- [ ] `operatingPolicyInput(null, 'KEEP_RESERVE', 40)` → 같은 세 필드에 `reserveRatio: 0.4`.
- [ ] 저장된 V6 정책을 `current`로 넘겨도 결과는 V8 세 필드다.
- [ ] 라이브 편집기에서 3단계 저장 시 CARD-07 요청 본문의 `operatingPolicy`가 V8이고, 최고 매출형도 `reserveRatio`를 가진다(`LiveScenarioEditor.test.tsx`).
- [ ] 프로토타입 초안: `confirmProfile(policy, 'MAX_REVENUE', 40)` 후 `reserveRatio()`가 `0.4`다. `selectProfile`만 하면 `null`이다.

**실패 흐름**
- [ ] `operatingPolicyInput(null, 'MAX_REVENUE', 95)`·`(…, 5)`·`(…, NaN)`이 던진다(지금은 최고 매출형이면 통과한다).
- [ ] `operatingPolicyInput(null, '지키기형', 30)`이 던진다(유지).

**Edge Case**
- [ ] 3단계 화면 어디에도 `만원`·`자료 부족`·`이 금액은 어떻게 나왔나요?`·`남길 돈은 정하지 않아요`·`NaN`·`Infinity`가 없다(라이브·프로토타입 모두).
- [ ] 조절기 하한 10%에서 `−`, 상한 70%에서 `+`가 비활성이다(유지).
- [ ] 저장된 V6 최고 매출형(`reserveRatio=null`) 초안으로 열면 조절기가 30%다.
- [ ] 최고 매출형 카드에 12칸 막대 그래프가 없다.

**회귀**
- [ ] `npx vitest run` 전체 통과. `npx tsc --noEmit` 통과.

## 결정 요청 (Spec 확인 시)

§핵심 설계 2에서 **3단계 월별 금액 표시를 없애는 것**을 추천안으로 적었다. 확인이 필요하다.

| 선택지 | 내용 | 영향 |
|---|---|---|
| **A (추천)** | 3단계는 비율과 식만 보여주고, 금액은 4단계 Engine 값으로 본다 | FE만 바뀐다. 화면 숫자와 Engine 숫자가 어긋날 일이 없다. 3단계 그래프는 사라진다 |
| B | FE가 기본 예상 순현금흐름 × 비율로 그래프를 계속 그린다 | 잠금·직접 선택 카드가 반영되지 않아 Engine 목표와 달라진다. 제1원칙 위반 소지 |
| C | BE에 "유보 목표 미리보기" API를 새로 만들어 3단계에서 Engine 값을 그린다 | 정확하지만 새 API·BE 작업·명세 개정이 필요하다. 이 Spec 범위를 넘는다 |

FE-013 담당(박상은) 확인이 필요하다 — 3단계 화면의 소유자다.

## 변경 (2026-09-25 사용자 요청) — 숫자 없는 예시 그림

- 결정 A의 "3단계 그래프는 사라진다"를 고친다: 두 유형 카드에 **숫자 없는 12칸 예시 막대 그림**을 둔다. 막대 높이는 고정된 모양이고, 지키기형의 칠한 몫만 고른 비율을 따른다. 금액·달 표시는 없고 "예시 그림"이라고 적으며 보조기기에는 숨긴다(`aria-hidden`).
- FE는 여전히 목표 금액을 계산하지 않는다. 실제 금액은 4단계 CARD-08 미리보기(Engine 값)다.
