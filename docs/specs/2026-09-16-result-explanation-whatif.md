# 결과 설명의 WHAT IF 채우기

작성일: 2026-09-16
Jira: [S15P21A308-420](https://ssafy.atlassian.net/browse/S15P21A308-420) (Sprint 4) — `[AI-004-2] 결과 설명의 WHY·WHAT IF·가정 채우기 (BE-025 후속)` · 고대영

근거 Requirement:
- FR-AI-005 — Optimization·Simulation Tool 반환값만 금융 결과로 사용해야 한다
- FR-AI-010 — 잔액·Cash Gap을 직접 계산하거나 수정하지 않는다 · 불일치 시 Engine 값을 표시하고 AI 응답을 폐기한다
- FR-AI-014 — 설명에 사용한 가정·데이터 기준 시점을 표시해야 한다
- FR-SIM-022 — 미제공 근거와 미연동 액션은 원래 위치에 상태·사유를 표시한다
- FR-SIM-023 — 저장된 후보를 조회 시점에 다시 계산하지 않는다
- NFR-005 — AI 설명의 금융 숫자는 Engine 결과와 일치해야 한다
- BR-013 — AI의 모든 금액·날짜는 Engine 또는 승인 입력으로 추적 가능해야 한다

관련 API:
- AI-06 시뮬레이션 결과 설명

관련 Event:
- 없음

이전 Spec:
- `docs/specs/2026-09-10-simulation-result-explanation.md`
- `docs/specs/2026-09-11-ai-safety-policy-and-fallback.md`
- `docs/specs/2026-09-11-ai-regeneration-budget.md`
- `docs/specs/2026-09-11-baseline-plan-comparison.md` (BE-025 · 생산자)

요구사항과 차이:
- 없음. 다만 `AI-06` 계약 §7의 정정 1·3이 현재 사실과 어긋난다 — 아래 `Living Document` 참조.

선행 조건:
- **`whatIf` 만 충족됐다.** `BE-035`(개선안 후보 선정)가 머지되어 `optimization_candidate` 에
  후보가 저장되고, `JdbcOptimizationRunRepository.findImprovementSuggestions(...)` 로 꺼낼 수 있다.
- `why[]`·`basis.assumptions` 는 **여전히 불가능하다.** 제외 범위에서 사유를 적는다.

API 변경 여부:
- 없음

Event Contract 변경 여부:
- 없음

## 목표

**`AI-06` 의 `whatIf` 를 Engine 이 계산한 개선안으로 채운다.**

제품이 답하기로 한 네 질문 중 `WHAT IF` 가 지금 항상 `null` 이다.

| 구획 | 질문 | 현재 |
|---|---|---|
| `when` | 언제 문제가 생기는가 | 동작 |
| `howMuch` | 얼마가 부족한가 | 동작 |
| `why[]` | 무엇 때문인가 | **빈 배열** (카드 전개 미배선) |
| `whatIf` | 무엇을 바꾸면 해결되는가 | **항상 null** ← 이번에 채운다 |

`2026-09-10` 작성 시점에는 "개선안은 다시 계산해야 알 수 있는 값이고 생산자가 없다"는
이유로 비워 뒀다. **그 전제가 바뀌었다** — `BE-035` 가 탐색 결과를 저장하므로 이제
**다시 계산하지 않고 꺼내 쓰기만** 하면 된다 (`FR-SIM-023`).

## 구현 범위

1. **개선안 조회를 `AI-06` 경로에 연결** — `ResultExplanationReader` 가 결과를 읽을 때
   `findImprovementSuggestions(scenarioVersionId, twinVersionId, perspective, 1)` 를 함께 부른다.
   **`SimulationResultQuery` 의 조립 로직을 복제하지 않고 같은 포트를 쓴다.**
2. **`ResultFacts`·`ExplanationSafeContext` 에 개선안 전달** — 변경 요약과 개선 후 최저 잔액.
3. **개선안 숫자를 교차검증 대상에 포함** — 후보의 최저 잔액을 `metrics` 에 실어
   `SummaryVerifier` 가 대조한다. 싣지 않으면 AI 가 개선 효과를 지어내도 잡히지 않는다.
4. **프롬프트 연결** — 개선안이 있으면 그것만 인용해 `whatIf` 를 쓰게 하고, 없으면
   **빈 문자열로 두라고 지시한다** (기존 지시 유지).
5. **이제 거짓이 된 서술 정정** — `CauseContribution`·`ExplanationBasis` javadoc 이
   "생산자는 BE-025 이고 착수 전" 이라고 적고 있다. BE-025 는 머지됐다.

## 제외 범위

- **`why[]` 채우기.** `SimulationJobWorker` 가 `scenarioEntries = List.of()` 로 고정이라
  (카드 전개 `BE-028~033` 미배선) `cause_contributions` 가 **항상 빈 배열**이다. BE-025 는
  저장 구조만 완성했고 §예외상황 7 이 이 상태를 "결함이 아니다" 로 명시한다. 읽는 자리는
  이미 있으므로 카드 전개가 들어오면 **코드 변경 없이** 채워진다.
- **`basis.assumptions` 채우기.** 두 겹으로 막혀 있다.
  - 쓰는 쪽은 `{"operatingPolicy": …}` 를 저장하는데 읽는 쪽은 `.assumptions` 를 본다.
  - 더 근본적으로 계약의 예시(`"매출 추세 FLAT"`·`"재료비율 22%"`)는 **Twin 가정**이고,
    `TwinSnapshot` 에도 `FIN-I01` 계약에도 그런 필드가 없다. Simulation 까지 전달되지 않는다.
  - **키만 맞추지 않는다.** `operatingPolicy`(운영 목표 정책)를 가정으로 내보내면 다른 개념을
    같은 이름으로 표시하게 된다 (`NFR-035` 용어 일관성).
- **개선안을 새로 계산하는 것.** `FR-SIM-023` 이 금지한다. 저장된 후보만 인용한다.
- **`SIM-02` 의 `improvementSuggestions[]` 응답 형태 변경.** 그쪽은 `BE-035` 소유다.
- **`AI-06` 계약 문서 수정.** Living Document 라 사용자 승인 후에 한다.
- **카드 전개(`BE-028~033`) 착수.** 최태선 담당이다.

## 핵심 설계

### 1. 조회를 복제하지 않는다

`SimulationResultQuery` 가 이미 같은 후보를 읽어 `SIM-02` 에 싣는다. AI-06 이 자기 SQL 을
따로 쓰면 **같은 결과에 두 값이 나올 수 있다.** 같은 포트(`findImprovementSuggestions`)를
호출하고, 표현만 다르게 한다.

`perspective` 는 `assumption_snapshot.operatingPolicy.profileType` 이다 — `SimulationResultQuery`
가 쓰는 것과 같은 값을 같은 자리에서 읽는다.

### 2. 최대 1개만 인용한다

`SIM-02` 는 후보를 여러 개 보여주지만 `whatIf` 는 **문장 하나**다. 순위 1위만 쓴다.
여러 개를 문장에 욱여넣으면 어느 숫자가 어느 후보의 것인지 교차검증이 구분할 수 없다.

### 3. 해상도를 맞춘다 — `OQ-035` 재발 방지

후보의 `minimum_balance` 는 **월별** 축이고(`saveCandidateSimulationResult` 가 월별 값을 넣는다),
기준 결과의 `minimum_balance` 는 **일별 30일** 축이다. 그대로 빼면 안 된다.

`SimulationResultQuery` 가 이미 같은 함정을 겪고 기준 쪽도 월별
(`minimum_month_end_balance`)로 맞췄다. **같은 규칙을 따른다.**

`minimum_month_end_balance` 는 `V8` 에서 NULL 허용으로 추가돼 백필되지 않았다. `V8` 이전
행이면 `null` 이므로 **0 으로 위조하지 않고** 개선안을 인용하지 않는다 (`BR-001`).

### 4. 개선안 숫자도 확정 수치다

후보의 개선 후 최저 잔액을 `metrics` 에 `SummaryMetric` 으로 싣는다. 그러면 AI 가 그 값을
문장에 쓸 때 `SummaryVerifier` 가 대조하고, 다른 숫자를 지어내면 설명 전체가 폐기된다
(`FR-AI-010`). **싣지 않고 프롬프트로만 주면 검증을 빠져나간다.**

### 5. 없으면 없다고 둔다

개선안이 없는 경우가 정상이다 — BASELINE 결과(`operatingPolicy` 가 `null`), 최적화 미실행,
관점 불일치. 그때 `whatIf` 는 **빈 문자열**이고 `notice` 에 사유를 남긴다 (`FR-SIM-022`).
**추정하지 않는다.**

트랜잭션·동시성·멱등성 변경 없음. 읽기 경로이며 상태를 만들지 않는다.

## API 영향

요청·응답 **스키마 변경 없음.** `whatIf` 는 이미 계약에 있는 선택 필드(`X`)이고, 지금까지
항상 `null` 이던 것이 개선안이 있을 때 채워진다. `metrics` 에 항목이 하나 늘 수 있다.

## DB 영향

없음. Migration 없음. 새 컬럼·인덱스 없음. `SELECT` 만 추가한다.

## Event 영향

없음.

## 예외 상황

| 상황 | 처리 |
|---|---|
| 개선안 후보가 없다 | `whatIf` 빈 문자열 + `notice` 에 사유. 추정하지 않는다 |
| `operatingPolicy` 가 `null` (BASELINE) | 관점을 정할 수 없다. 조회하지 않고 없음으로 둔다 |
| 후보의 `minimum_balance` 와 기준의 해상도가 다르다 | 월별 축끼리 비교한다 (설계 3) |
| `minimum_month_end_balance` 가 `null` (V8 이전 행) | 개선안을 인용하지 않는다. 0 으로 채우지 않는다 |
| 개선안 조회가 실패한다 | 설명 전체를 실패시키지 않는다. 없음으로 두고 경고만 남긴다 (`FR-AI-013`) |
| AI 가 개선안에 없는 숫자를 썼다 | 기존 교차검증이 폐기한다. 재생성 1회는 그대로 동작한다 |
| 안전정책 위반 | 기존대로 즉시 폐기. 재생성하지 않는다 |

## 테스트 기준

### 정상 흐름
- [ ] 개선안이 있으면 `whatIf` 가 채워지고 `VERIFIED` 다
- [ ] 개선안의 최저 잔액이 `metrics` 에 실려 교차검증 대상이 된다
- [ ] 순위 1위 하나만 인용한다

### 실패 흐름
- [ ] 개선안이 없으면 `whatIf` 가 비고 `notice` 에 사유가 있다 — `when`·`howMuch` 는 정상
- [ ] `operatingPolicy` 가 `null` 이면 조회하지 않는다
- [ ] AI 가 개선안에 없는 잔액을 쓰면 `DISCARDED` 다
- [ ] 개선안 조회가 예외를 던져도 설명은 `when`·`howMuch` 로 응답한다

### Edge Case
- [ ] `minimum_month_end_balance` 가 `null` 이면 개선안을 인용하지 않는다
- [ ] 다른 사업장 결과의 개선안이 섞이지 않는다
- [ ] `why[]` 는 여전히 빈 배열이고 원인 미연동 안내가 유지된다 (제외 범위 확인)

### 역돌연변이 — 테스트가 실제로 잡는지
| 되돌릴 것 | 기대 |
|---|---|
| 개선안을 `metrics` 에 싣지 않기 | 교차검증 통과 테스트가 실패 |
| 후보 조회 제거 | `whatIf` 채움 테스트 실패 |
| 일별 축으로 비교 | 해상도 테스트 실패 |

### 실행 명령
```
./gradlew.bat :simulation-service:test :financial-service:test --rerun-tasks
node docs/reviews/tools/validate-ai-contract-parity.cjs
```

## Living Document — 팀 확인 후 수정

`docs/api-spec/endpoints/ai.md` `AI-06` §7 의 두 서술이 현재 사실과 어긋난다. **이 Spec 에서
수정하지 않는다.**

- **정정 1** — "생산자는 `BE-025` 이고 착수 전이다" → `BE-025` 는 2026-09-11 머지됐다.
  `assumption_snapshot`·`cause_contributions` 에 쓰는 코드가 생겼다. 다만 값은 여전히 비어
  있고 이유가 바뀌었다 (카드 전개 미배선 · 키 불일치).
- **정정 3** — "`whatIf` 는 현재 항상 `null` 이다 · 생산자가 정해지면 채운다" → 이 작업으로
  채워진다.
