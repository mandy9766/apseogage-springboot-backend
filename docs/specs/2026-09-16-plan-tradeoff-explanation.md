# 추천안의 Trade-off·실행 행동 설명

| 항목 | 내용 |
| --- | --- |
| Jira | `S15P21A308-296` |
| 업무 코드 | `AI-005` |
| 담당자 | 고대영 |
| Story Point | 3 |
| 작성일 | 2026-09-16 |
| 선행 작업 | `AI-004`(완료) · `BE-035`(완료) · `BE-033`(완료) |
| 관련 요구사항 | `FR-AI-004` ~ `FR-AI-015` (특히 `FR-AI-007`·`FR-AI-008`·`FR-AI-009`·`FR-AI-010`) |
| 계약 | `docs/api-spec/endpoints/opt.md` `[OPT-02]` |

---

## 배경

`FR-AI-008` 은 네 가지를 설명하라고 한다 — **변경·유지 목표·Trade-off·실행 행동**.

`OPT-02` `plans[]` 는 그 넷을 그대로 필드로 갖고 있다.

| `FR-AI-008` | `OPT-02` 필드 | 생산자 | 상태 |
| --- | --- | --- | --- |
| 변경 | `plans[].changes[]` | `BE-035` | 채워진다 |
| 유지 | `plans[].kept[]` | `BE-035` | 채워진다 |
| Trade-off | `plans[].tradeOff` | **없음** | 항상 누락 |
| 실행 행동 | `plans[].actions[]` | **없음** | 항상 누락 |

`OptimizationResultController` 가 스스로 적어 두었다 — "`plans[].tradeOff`·`actions` 는 채우지
않는다 — 선택 필드이고 생산자가 없다". **그 생산자가 이 작업이다.**

---

## 목표

탐색이 만든 추천안 각각에 대해, 무엇을 감수하는지와 무엇을 해야 하는지를 사용자가 읽을 수
있는 문장으로 만든다. 금액·날짜는 Engine 이 확정한 값만 인용하고, 어긋나면 문장을 버린다.

---

## 구현 범위

1. 탐색 완료 시점에 관점별 추천안(`selected=true`)마다 `tradeOff` 한 문장과 `actions` 최대 3개를
   생성해 저장한다.
2. `OPT-02` 는 저장된 값을 그대로 내린다. 조회 시점에 다시 만들지 않는다.
3. 생성 실패·AI 장애·유효 후보 없음이면 두 필드를 비우고 탐색 결과는 그대로 내린다.
4. 생성한 문장을 `SummaryVerifier` 로 교차검증하고, `SafetyPolicyGuard`(`AI-006`)를 통과시킨다.
5. Migration `V21` — `optimization_candidate` 에 `trade_off`·`actions` 를 추가한다.
6. `SIM-02` `improvementSuggestions[].tradeoffs` — 저장된 같은 문장을 싣는다 (아래 §핵심 설계 6).

## 제외 범위

- **`comparisonMetrics` 채우기.** `additionalFinanceCost`·`newDebt`·`scheduleDelayDays`·
  `changedCardCount` 는 카드 전개 비교의 몫이고 항상 0 이다 (`S15P21A308-441`). **Engine 이
  계산할 숫자지 AI 가 쓸 문장이 아니다.**
- **`AI-09` `plans[].tradeOff`.** AI CFO Agent 탐색(`AI-08`·`AI-09`) 경로는 별도 업무다.
- **`metrics` 의 세 값 채우기.** `additionalFinanceCost`·`scheduleDelayDays`·`newDebt` 는 카드 전개
  비교의 몫이다 (`S15P21A308-441`).

---

## 핵심 설계

### 1. 조회가 아니라 탐색 완료 시점에 만든다

`goalEvaluation` 이 이미 이 관례다 — 탐색이 끝난 시점에 계산해 `V17` 에 저장하고 "조회 때 그대로
내리므로 재계산하지 않는다".

같은 이유가 셋이다.

- `OPT-02` 는 저장된 결과를 읽는 동기 GET 이다. 여기에 LLM 호출을 넣으면 **조회 응답 시간이
  모델에 묶인다.**
- 같은 결과를 두 번 조회하면 **다른 문장이 나온다.** 사용자가 새로고침할 때마다 감수할 점이
  바뀌면 그 문장을 믿을 수 없다.
- AI 장애 시 **탐색 결과 조회 자체가 영향을 받는다.** 숫자는 이미 확정돼 있는데 설명 때문에
  못 보는 것은 제1원칙에 어긋난다.

### 2. 인용할 수 없는 값은 Safe Context 에 넣지 않는다

`plans[].metrics` 의 세 값은 **항상 0** 이다 — 카드 전개 비교가 없어 계산 근거가 없을 때의
기본값이지 측정값이 아니다 (`SimulationJobWorker.buildComparisonMetricsJson`).

| 키 | 값 | 의미 |
| --- | --- | --- |
| `additionalFinanceCost` | `0` | 모른다 |
| `scheduleDelayDays` | `0` | 모른다 |
| `newDebt` | `0` | 모른다 |

**모델에게 주지 않는다.** 주면 "추가 비용 없이 일정 지연도 없습니다" 라고 쓴다. 그것은 참이
아니라 미측정이고, 교차검증은 0 과 0 이 같으므로 잡지 못한다. **검증이 막지 못하는 거짓은
입력에서 빼는 수밖에 없다.**

대신 실제로 확정된 값만 싣는다 — `minimumBalance` · `safetyMargin` · `firstCashGapAt` ·
`changes[]` 의 카드 제목과 이동 월 · `kept[]` · `perspective` · `selectionReason`.

### 3. 최적이라고 쓰지 않는다

`FR-AI-009` — 하나의 Plan 을 절대적인 최적안으로 강요하지 않는다.

프롬프트로 금지하는 것으로는 부족하다. `SafetyPolicyGuard` 의 `ABSOLUTE_ASSERTION` 축이 이미
`최적입니다`·`최적의 선택`·`유일한 방법`·`무조건` 을 잡는다 (`AI-006`). **그 가드를 그대로
통과시킨다** — 새 정규식을 만들지 않는다.

`duplicateAcrossProfiles=true` 면 두 관점이 같은 배치를 가리킨다. 이때 서로 다른 Trade-off 를
쓰면 같은 것을 다르게 설명하는 셈이다. **한 번만 만들어 두 Plan 이 같은 문장을 쓴다.**

### 4. 문장의 숫자도 교차검증 대상이다

`ai/summary` 의 `SummaryVerifier` 를 그대로 쓴다. 확정 수치 목록은 위 2번에서 고른 값으로
만든다. 하나라도 어긋나면 **두 필드를 모두 비운다** — 한 문장만 버리면 `tradeOff` 와
`actions` 가 서로 다른 전제를 말하게 된다 (`FR-AI-010` 전부-아니면-전무).

**다만 `VerificationResult.passed()` 를 그대로 쓰지 않는다.** 그 메서드는 불일치가 없는
것에 더해 **숫자를 하나 이상 인용했을 것**을 요구한다. 진단 요약(`AI-15`)에는 맞는 규칙이다 —
그 계약이 요구하는 것이 "확정 수치를 근거로 한 요약"이고, 숫자가 없으면 요약이 아니기
때문이다.

Trade-off 는 다르다.

> 장비 구매가 미뤄지는 대신 직원 채용 일정은 그대로 유지됩니다.

숫자가 하나도 없지만 완전히 근거 있는 문장이다. 근거는 금액이 아니라 `changes[]`·`kept[]`
이고 그것은 Engine 이 확정한 배치다. 여기서 숫자를 요구하면 모델이 쓸 필요 없는 금액을 끼워
넣게 되고, 그 금액이 폐기 확률만 올린다.

그래서 **`mismatchCount == 0` 만 본다.** 근거 없는 숫자를 막는 일은 그대로 한다.

### 5. 없으면 없다고 둔다

아래는 전부 정상이며 오류가 아니다. `tradeOff=null`·`actions=[]` 로 두고 탐색 결과는 그대로
나간다.

| 상황 | 이유 |
| --- | --- |
| `resultState=INFEASIBLE` | 추천안이 없다. 감수할 것도 실행할 것도 없다 |
| `selected=true` 후보 없음 | 같음 |
| AI 호출 실패·시간 초과 | 숫자는 확정돼 있다. 설명 때문에 막지 않는다 |
| 교차검증 폐기 | 근거 없는 문장을 내보내지 않는다 |
| 안전정책 위반 | 같음 |
| `V21` 이전 행 | 컬럼이 `NULL` 이다. 0 이나 빈 문자열로 위조하지 않는다 |

---

### 6. 같은 후보를 두 화면이 다르게 보여주지 않는다

`SIM-02` `improvementSuggestions[].tradeoffs` 도 **같은 `optimization_candidate` 행**을 가리킨다 —
`OPT-02` `plans[]` 와 같은 포트(`findImprovementSuggestions`)로 읽는다. 한쪽만 채우면 같은 제안을
두고 한 화면은 설명하고 다른 화면은 비워 두게 된다.

계약이 `array` 라 한 문장을 담아 보낸다. **없으면 `null` 이다** — 빈 배열로 채우면 "고려할 점이
없다"로 읽히는데 사실은 "아직 만들지 않았다"다 (`BR-007`).

설명은 관점별 추천안(`selected=true`, 최대 2개)에만 붙는다. `SIM-02` 가 싣는 최대 10개 중 나머지는
`null` 로 남는다 — **후보마다 LLM 을 부르면 탐색 한 번에 10회다.** 1순위가 설명되고 나머지는
숫자로 비교하는 것이 이 화면의 쓰임에 맞는다.

---

## API 영향

**스키마 변경 없음.** `plans[].tradeOff`(`String`, 선택)·`plans[].actions`(`Array`, 선택)는 이미
`opt.md` `[OPT-02]` 계약에 있고, `improvementSuggestions[].tradeoffs`(`array/null`)도 이미
`sim.md` `[SIM-02]` 계약에 있다. 지금까지 항상 누락됐거나 `null` 로 하드코딩돼 있었을 뿐이다.

`OptimizationResultController` 의 javadoc 에서 "채우지 않는다 — 생산자가 없다" 문장을 정정한다.

## DB 영향

Migration **`V21`** — `optimization_candidate` 에 두 컬럼을 추가한다.

| 컬럼 | 타입 | NULL | 이유 |
| --- | --- | --- | --- |
| `trade_off` | `VARCHAR(500)` | 허용 | 없는 것이 정상이다 (§핵심 설계 5) |
| `actions` | `JSONB` | 허용 | 같음 |

`V20` 은 `feature/be-card-public-api-S15P21A308-300` 이 `V20__card_idempotency.sql` 로
선점했다. 백필하지 않는다 — 기존 행은 설명이 없는 것이 사실이다.

## Event 영향

없음.

---

## 예외 상황

1. **LLM 이 세 금지 metric 을 언급한다** — Safe Context 에 없으므로 근거 없는 숫자다.
   교차검증이 폐기한다.
2. **`actions` 가 3개를 넘는다** — 앞의 3개만 저장한다. 실행 행동이 열 줄이면 읽지 않는다.
3. **`trade_off` 가 500자를 넘는다** — 저장하지 않고 비운다. 잘라내면 문장이 중간에 끊겨
   반대 뜻으로 읽힐 수 있다.
4. **탐색은 성공했는데 설명 생성이 실패한다** — 탐색 결과 저장을 되돌리지 않는다. 설명은
   부가 정보다.
5. **같은 탐색을 재실행한다** — 후보 행이 새로 생기므로 설명도 새로 만든다. 기존 행은 그대로 둔다.

---

## 테스트 기준

### 정상 흐름

1. 관점별 추천안마다 `tradeOff` 와 `actions` 가 저장되고 `OPT-02` 응답에 실린다.
2. `duplicateAcrossProfiles=true` 인 두 Plan 이 **같은 문장**을 쓴다.
3. 저장된 값이 조회마다 같다 — 두 번 호출해 같은 문자열임을 확인한다.

### 실패 흐름

4. AI 호출이 실패하면 두 필드가 비고 `plans[]` 의 나머지는 그대로다.
5. 교차검증 불일치면 `tradeOff` 와 `actions` 가 **둘 다** 빈다 (한쪽만 남지 않는다).
6. 안전정책 위반(`최적입니다` 포함) 문장이 폐기된다.

### Edge Case

7. `resultState=INFEASIBLE` — 두 필드가 비고 `conflicts` 는 그대로 나간다.
8. `V21` 이전 행 — `tradeOff=null`, `actions=[]`. `500` 이 아니다.
9. 모델이 `additionalFinanceCost` 를 인용한 문장 — 확정 수치에 없으므로 폐기된다.

### 역돌연변이 — 테스트가 실제로 잡는지

- 세 금지 metric 을 Safe Context 에 도로 넣는다 → 9번이 실패해야 한다.
- 교차검증 실패 시 `actions` 만 비우고 `tradeOff` 를 남긴다 → 5번이 실패해야 한다.

### 실행 명령

```
./gradlew :simulation-service:test
./gradlew test
node docs/reviews/tools/validate-ai-contract-parity.cjs
```

---

## Living Document — 팀 확인 후 수정

- `docs/api-spec/endpoints/opt.md` `[OPT-02]` — `plans[].tradeOff`·`actions` 의 생산자가
  생겼음을 반영해야 한다. 필드 자체는 이미 계약에 있으므로 스키마 변경은 아니다.
