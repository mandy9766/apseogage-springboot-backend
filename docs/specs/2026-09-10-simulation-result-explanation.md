# 시뮬레이션 결과 설명 — WHEN · HOW MUCH · WHY · WHAT IF

작성일: 2026-09-10

Jira: [S15P21A308-294](https://ssafy.atlassian.net/browse/S15P21A308-294) (Sprint 3) — `[AI-004] Tool 결과 전용 금융 설명·가정·기준 시점 표시 구현` · 고대영

> **`AI-004`(Jira 업무 코드)와 `AI-06`(API 계약)은 같은 작업이다.** 번호 체계가 둘이라
> 헷갈린다. `AI-004` 의 상세 동작 "기본 예상과 계획 1개의 Engine 결과, 원인, 가정과
> 기준 시점을 사용해 **WHEN·HOW MUCH·WHY·WHAT IF** 를 설명한다" 가 `AI-06` 응답의
> `when`·`howMuch`·`why`·`whatIf` 네 필드다.
>
> 한 글자 차이인 **`AI-006`(Jira `S15P21A308-295`, 장애 Fallback·금융 안전정책)은
> 다른 작업**이다. 이 Spec 의 범위가 아니다.

이전 Spec:
- [2026-09-08-ai-tool-gateway.md](2026-09-08-ai-tool-gateway.md) — Tool Gateway · 읽기 전용 도구 (동결)
- [2026-09-08-diagnostics-summary-ai.md](2026-09-08-diagnostics-summary-ai.md) — 진단 요약 AI 설계 (동결)
- [2026-09-09-diagnostics-summary-assembly.md](2026-09-09-diagnostics-summary-assembly.md) — 교차검증 기계 (동결)
- [2026-09-09-chatbot-answer-orchestration.md](2026-09-09-chatbot-answer-orchestration.md) — 같은 조립 흐름의 선례 (동결)
- [2026-09-10-request-id-log-traceability.md](2026-09-10-request-id-log-traceability.md) — 감사 로그 추적 (동결)

근거 Requirement:
- `FR-AI-008` · `FR-AI-009` — Tool 결과만으로 설명한다
- `FR-AI-010` — 설명의 금액·날짜가 Engine 결과와 다르면 **AI 응답을 폐기**하고 Engine 값을 표시한다
- `FR-AI-014` — 설명에 사용한 **가정·데이터 기준 시점**을 표시한다
- `FR-AI-015` — 단계별 상태·지연·오류를 요청 ID 로 추적한다
- `FR-SIM-012` — 카드·요인별 결과 기여도를 계산한다 (**생산자는 `BE-025`, 이 Spec 아님**)
- `FR-SIM-022` — **미제공 근거는 원래 위치에 상태·사유를 표시한다** (§5-3 의 근거)

관련 API: `AI-06`

관련 Event: 없음

이전 Spec: 위 목록

요구사항과 차이: **있음** — `OQ-032` (§5-3). `why[]` 와 `basis.assumptions` 는 계약상 필수(`O`)인데 **데이터 생산자가 없다.**

API 변경 여부: **있음** — 내부 계약 `AI-I02`(`POST /internal/ai/narratives`) 응답에 선택 필드 `sections` 를 추가한다 (§5-4). 공개 계약 `AI-06` 은 바꾸지 않는다.

Event Contract 변경 여부: 없음

DB 변경 여부: 없음 (읽기만 한다)

---

## 1. 목표

저장된 시뮬레이션 결과 하나를 **사람이 읽는 설명**으로 바꾼다. 단, 숫자는 AI 가 만들지
않는다 — Engine 이 계산한 값만 인용하게 하고, 인용이 어긋나면 문장을 버린다.

진단 요약(`AI-15`)·챗봇(`AI-11`)과 **같은 문제, 같은 기계**다. 다른 것은 입력이
"가게 실적"이 아니라 "시뮬레이션 결과"라는 점뿐이다.

## 2. 지금 무엇이 있고 무엇이 없는가

먼저 조사했다. **네 구획 중 둘은 채울 데이터가 아예 없다.**

| 응답 구획 | 출처 | 상태 |
|---|---|---|
| `when` (언제 문제가 생기나) | `simulation_result.first_cash_gap_at` · `first_reserve_breach_at` · `minimum_balance_at` · `cash_gap_recovery_at` | **있음** |
| `howMuch` (얼마가 부족한가) | `maximum_shortfall` · `minimum_balance` · `safety_margin` · `ending_balance` | **있음** |
| `why[]` (왜 부족해졌나) | `simulation_result.cause_contributions` (JSONB) | **없음** — 컬럼은 있으나 **쓰는 코드가 없다** |
| `whatIf` (뭘 바꾸면 되나) | `simulation.simulation_suggestion` | **없음** — 테이블에 쓰는 코드가 없다 |
| `basis.twinVersion` · `engineVersion` | `simulation_run` | 있음 |
| `basis.dataSyncedAt` | `simulation_result.source_synced_at` | 있음 |
| `basis.assumptions` | `simulation_result.assumption_snapshot` (JSONB) | **없음** — 쓰는 코드가 없다 |

확인 방법: `SimulationResult` 엔티티가 저장하는 컬럼은 16개이고 `cause_contributions` ·
`assumption_snapshot` 은 그 안에 없다. `simulation_suggestion` 은 main 소스 어디에서도
참조되지 않는다.

`why[]` 와 `assumption_snapshot` 의 생산자는 **`BE-025` — 기본 예상·계획 1개 비교와
원인 기여도 계산 구현 (최태선 · Highest · 3 SP)** 이다. 아직 착수 전이다.

## 3. 구현 범위

`simulation-service` 에 엔드포인트 하나와 조립 경로를 만든다.

| 새로 만드는 것 | 역할 |
|---|---|
| `ai/explanation/presentation/ResultExplanationController` | `GET /internal/stores/{storeId}/simulation-results/{resultId}/explanation` |
| `ai/explanation/presentation/ResultExplanationResponse` | `AI-06` 응답 모양 |
| `ai/explanation/application/ResultExplanationService` | 조회 → Safe Context → AI → 교차검증 → 조립 |
| `ai/explanation/application/ExplanationMetricAssembler` | 결과 행 → 인용 가능한 확정 수치 목록 |
| `ai/explanation/domain/ResultExplanation` · `ExplanationBasis` | 도메인 모델 |
| `ai/explanation/infrastructure/ResultExplanationReader` | `resultId` 기준 SELECT · `PREVIEW` 판정 |
| `ai/explanation/infrastructure/AiServiceExplanationNarrator` | `AI-I02` 호출 (`purpose=RESULT_EXPLANATION`) |

**재사용하는 것** — 새로 만들지 않는다.

| 기존 | 쓰는 이유 |
|---|---|
| `ai/summary/application/SummaryVerifier` · `FigureExtractor` | 문장에서 금액·날짜를 뽑아 확정 수치와 대조하는 기계. **이미 `simulation-service` 에 있다** (parity 로 복제됨) |
| `ai/summary/domain/SummaryStatus` | `VERIFIED` / `DISCARDED` / `UNAVAILABLE` — `AI-06` 의 `explanationStatus` 와 **값이 정확히 같다** |
| `ai/summary/domain/SafeContext` · `SummaryMetric` | 외부로 나가는 것을 구조적으로 제한하는 타입 |
| `common/web/InternalContextResolver` | 문맥 헤더 해석 |
| `common/error/GlobalExceptionHandler` | 오류 응답 |

**AI Service** 는 `purpose=RESULT_EXPLANATION` 을 이미 계약에 갖고 있다. §5-4 의
`sections` 필드만 추가한다.

## 4. 제외 범위

- **`why[]` 계산** — `BE-025` (최태선). 이 Spec 은 있으면 읽고 없으면 빈 배열이다
- **`whatIf` 근거 계산** — Engine 개선안. 생산자가 정해지면 그때 채운다
- **`assumption_snapshot` 생성** — `BE-025` 범위
- **Gateway 라우팅** — 공개 경로 `/api/v1/businesses/.../explanation` 매핑은 별도 이슈
- **화면** — `FE-014` (박재명)
- **기본 예상 ↔ 계획 Trade-off 설명** — `AI-005` (`296`)
- **장애 Fallback 정책·금융 안전정책** — `AI-006` (`295`)
- **`ANOMALY_EXPLANATION`** — `AI-07`. 담당자 표기가 문서마다 다르고 화면도 제거됐다 (`OQ` 후보, §8)

## 5. 핵심 설계

### 5-1. `simulation-service` 에 둔다

결과를 소유한 서비스다. `simulation_result` · `simulation_run` · `simulation_timeline`
이 전부 `simulation` 스키마에 있다. 다른 서비스에 두면 남의 스키마를 직접 읽게 된다.

진단 요약(`AI-15`)이 `financial-service` 에 있는 것과 같은 이유다 — 각자 자기 데이터를
설명한다.

### 5-2. 진단 요약의 검증 기계를 그대로 쓴다

`SummaryVerifier` 는 문장에서 금액·비율·날짜를 뽑아 확정 수치와 대조하고, 하나라도
어긋나면 문장 전체를 버린다. **부분 수정하지 않는다** — 문장은 하나의 주장이므로 폐기
단위도 문장 전체다 (`FR-AI-010`).

이 기계는 이미 `simulation-service` 에 복제돼 있다 (parity 검사 대상 42개 파일에 포함).
새로 쓰면 두 구현이 갈라지고, 갈라지면 한쪽이 틀린다.

`SummaryStatus` 의 세 값이 `AI-06` 의 `explanationStatus` 와 이름까지 같아서 변환이
필요 없다.

### 5-3. 데이터가 없는 구획은 **비우고 이유를 말한다** — 만들어내지 않는다

`why[]` 와 `basis.assumptions` 는 계약상 필수(`O`)인데 생산자가 없다 (§2).
세 가지 선택지가 있었다.

| 안 | 내용 | 판단 |
|---|---|---|
| A | 이 Spec 에서 기여도를 계산한다 | **안 된다.** 숫자 판정은 Engine 몫이고 `BE-025` 가 별도 업무로 잡혀 있다. 내가 계산하면 `BE-025` 와 값이 갈라진다 |
| B | AI 에게 원인을 추정하게 한다 | **안 된다.** `FR-AI-010` 위반이다. AI 가 만든 금액은 대조할 기준이 없어 교차검증 자체가 성립하지 않는다 |
| C | 빈 배열 + 사유 표시 | **채택** |

C 의 근거는 `FR-SIM-022` 다 — "**미제공 근거와 미연동 액션은 원래 위치에 상태/사유를
표시한다**". 구획을 지우지 말고, 비어 있는 이유를 그 자리에 남기라는 규칙이 이미 있다.

동작:

```
cause_contributions 가 NULL      →  why: []           + notice 에 사유
assumption_snapshot 이 NULL      →  basis.assumptions: []
simulation_suggestion 이 없음    →  whatIf: null      (계약상 선택 필드 `X`)
```

`when` · `howMuch` 는 정상 동작한다. **`BE-025` 가 들어오면 코드 변경 없이 채워진다** —
읽는 자리를 지금 만들어 두기 때문이다.

> 이 판단을 `OQ-032` 로 올린다. "필수 필드를 빈 값으로 두는 것이 계약 위반인가,
> 아니면 미연동 표시인가" 는 팀이 정할 문제다. 결정 전까지 C 로 간다.

### 5-4. 내부 AI 계약에 `sections` 를 더한다

`AI-I02` 응답은 `headline` + `body[]` 로 **이름이 없는** 문단 배열이다. `AI-06` 은
`when` · `howMuch` · `whatIf` 라는 **이름 붙은 세 문장**을 요구한다.

`body[0]`=when, `body[1]`=howMuch 처럼 순서로 맞추지 않는다. 모델이 문단을 두 개만
주거나 순서를 바꾸면 **엉뚱한 자리에 들어가고, 그래도 교차검증은 통과한다** — 숫자는
맞으니까. 조용히 틀리는 종류라 순서 의존을 만들지 않는다.

```
NarrativeResponse
  headline   : str
  body       : list[str]
  limitations: list[str]
  followUpQuestions: list[str]
+ sections   : dict[str, str]   기본 {} — purpose 별 이름 붙은 문단
```

`RESULT_EXPLANATION` 일 때 키는 `when` · `howMuch` · `whatIf` 다. 다른 purpose 는
안 쓰므로 기존 소비자에 영향이 없다.

`sections` 의 각 문장도 **전부 교차검증 대상**이다. 하나라도 어긋나면 세 문장을 함께
버린다 — 한 결과에 대한 하나의 설명이므로 폐기 단위도 전체다.

### 5-5. `whatIf` 는 지금 생성하지 않는다

`whatIf` 는 "머신 구매를 12월로 미루면 2월 최저 잔액이 0원 이상으로 회복됩니다" 같은
문장이다. 이건 **다시 계산해야 알 수 있는 값**이다.

`AI-I02` 계약이 명시한다 — "**예측값을 만들지 않는다.** 향후 전망은 `TWIN-05`·`SIM-*`
영역이다". AI 에게 시키면 계약 위반이고, 대조할 Engine 값이 없어 검증도 못 한다.

Engine 개선안이 저장되기 전까지 `whatIf` 는 `null` 이다. 계약상 선택 필드라 계약 위반이
아니다.

### 5-6. `PREVIEW` 결과는 설명하지 않는다 — `409`

`simulation_run.result_type` 이 `PREVIEW` 면 `EXPLANATION_NOT_AVAILABLE_FOR_PREVIEW`
로 거절한다. Preview 는 저장 전 임시 계산이라 기준 버전이 고정돼 있지 않고, 설명의
근거로 삼으면 사용자가 본 화면과 다른 값을 설명하게 된다.

### 5-7. 남의 사업장 결과는 `404` 다 — `403` 아님

`403` 은 "있지만 권한이 없다"를 알려준다. 그 자체가 정보다. 공통 규약대로 `404` 로
합친다. 조회 SQL 의 `WHERE` 에 `business_id` · `store_id` 를 넣어 **애초에 안 나오게**
한다 — 조회 후 비교하면 비교를 빠뜨릴 수 있다.

### 5-8. AI 실패는 `200` 이다

`AI-I02` 가 `4xx`·`5xx`·타임아웃이면 `200` + `explanationStatus=UNAVAILABLE` + 수치만
돌려준다 (`OQ-016` `RESOLVED`, `AI-I02` §6). 설명이 없어도 결과 숫자는 보여야 한다
(`FR-AI-013`).

`503 AI_UNAVAILABLE` 은 계약의 상태표에 있으나 **이 경로에서는 쓰지 않는다.**
계약 §Status 의 `503` 은 결과 자체를 못 읽는 경우를 위한 것이고, AI 장애는 `UNAVAILABLE`
로 흡수하는 것이 `FR-AI-013` 에 맞다. 이 해석을 `OQ-032` 에 함께 적는다.

## 6. API 영향

**공개 계약 `AI-06`: 변경 없음.** 응답 모양을 그대로 구현한다.

**내부 계약 `AI-I02`: 응답에 `sections` 추가** (§5-4). `docs/api-spec/internal/ai.md`
를 함께 고친다. 기존 소비자(진단 요약·챗봇)는 이 필드를 읽지 않으므로 영향 없다.

**경로**: 도메인 서비스는 `/internal` 아래에 낸다 (`AI-11`·`AI-14`·`AI-15` 와 동일).
공개 경로 매핑은 Gateway 몫이고 이 Spec 범위가 아니다.

## 7. DB · Event 영향

없음. `SELECT` 만 한다. 마이그레이션을 만들지 않는다.

`cause_contributions` · `assumption_snapshot` 컬럼은 **이미 존재한다** — 채우는 코드가
없을 뿐이다. 컬럼을 추가하지 않는다.

## 8. 예외 상황

| 상황 | 응답 |
|---|---|
| 결과 없음 · 남의 사업장 | `404` `RESULT_NOT_FOUND` |
| `PREVIEW` 결과 | `409` `EXPLANATION_NOT_AVAILABLE_FOR_PREVIEW` |
| AI 장애·타임아웃·빈 응답 | `200` + `UNAVAILABLE` + 수치만 |
| AI 문장의 숫자 불일치 | `200` + `DISCARDED` + 수치만 + `notice` |
| `cause_contributions` 없음 | `200` + `why: []` + `notice` 에 사유 |
| 문맥 헤더 없음 | `401` (`InternalContextResolver`) |

## 9. 테스트 기준

**정상 흐름**
- [ ] 저장된 결과에 대해 `200` 과 계약이 정한 모양이 온다
- [ ] `when` · `howMuch` 문장의 모든 금액·날짜가 결과 행의 값과 일치한다
- [ ] `basis` 의 twin·engine 버전과 기준 시각이 `simulation_run` · `simulation_result` 값과 같다
- [ ] 숫자가 전부 맞으면 `explanationStatus=VERIFIED`

**실패 흐름**
- [ ] AI 문장에 결과에 없는 금액이 하나라도 있으면 `DISCARDED` 이고 문장이 비며 수치는 남는다
- [ ] AI Service 가 `503` 이면 `200` + `UNAVAILABLE` 이고 수치는 남는다
- [ ] AI Service 가 타임아웃이면 같다
- [ ] 없는 `resultId` → `404`
- [ ] 다른 사업장의 결과 → `404` (`403` 아님)
- [ ] `PREVIEW` 결과 → `409`

**Edge Case**
- [ ] `cause_contributions` 가 `NULL` 이면 `why: []` 이고 `notice` 에 사유가 있다 — **500 이 되지 않는다**
- [ ] `assumption_snapshot` 이 `NULL` 이면 `basis.assumptions: []`
- [ ] 개선안이 없으면 `whatIf: null`
- [ ] 자금 부족이 없는 결과(`first_cash_gap_at` 이 `NULL`)도 설명된다 — 그건 **가장 좋은 결과**이지 오류가 아니다
- [ ] 응답에 내부 PK(BIGINT)가 없다 — `public_id` 만 나간다
- [ ] 금액이 정수다. 시각에 offset(`+09:00`)이 있다
- [ ] `X-Request-Id` 가 응답 헤더에 있다
- [ ] `sections` 의 세 문장 중 하나만 어긋나도 셋 다 버려진다

**배선** (이번 스프린트에 세 번 나온 종류 — `2026-09-10-request-id-log-traceability.md` §1-2)
- [ ] `AI-I02` 호출에 `purpose=RESULT_EXPLANATION` 이 실제로 실린다
- [ ] Safe Context 에 원문 거래·계좌번호가 담길 수 없다 (타입으로 강제)
- [ ] 감사 로그에 조회 결과 payload 가 남지 않는다

## 10. 이 Spec 으로 완료되지 않는 것

| 남는 것 | 누구 |
|---|---|
| `why[]` · `basis.assumptions` 실제 값 | `BE-025` 최태선 |
| `whatIf` 근거 (Engine 개선안) | 미정 — `OQ-032` |
| 공개 경로 Gateway 라우팅 | 별도 이슈 |
| 결과 리포트 화면 | `FE-014` 박재명 |

`AI-07`(이상변화 상세 설명)은 담당자 표기가 `docs/api-spec/endpoints/ai.md`(최태선)와
`docs/API_WORK_ASSIGNMENT.md`(고대영)에서 어긋난다. 이상변화 화면은 `S15P21A308-308`
로 제거됐는데 계약은 그대로다. 이 Spec 범위가 아니며 별도로 올린다.
