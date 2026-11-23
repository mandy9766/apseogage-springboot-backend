# 챗봇 답변 오케스트레이션 (`AI-11`)

작성일: 2026-09-09

Jira: S15P21A308-415 (Sprint 3)

이전 Spec:
- [2026-09-08-ai-tool-gateway.md](2026-09-08-ai-tool-gateway.md) — Tool Gateway 기계 (동결)
- [2026-09-08-diagnostics-summary-ai.md](2026-09-08-diagnostics-summary-ai.md) — Tool·데이터 경로 (동결)
- [2026-09-09-diagnostics-summary-assembly.md](2026-09-09-diagnostics-summary-assembly.md) — 조립·교차검증 (동결)
- [2026-09-09-diagnostics-summary-controller.md](2026-09-09-diagnostics-summary-controller.md) — `/internal` 엔드포인트 패턴 (동결)

근거 Requirement: `FR-AI-010` · `FR-AI-013` · `FR-AI-014` · `FR-AI-016` · `FR-AI-017` · `FR-AI-018` · `FR-AI-019` · `FR-AI-020` · `FR-AI-021` · `BR-044` · `BR-045` · `NFR-007` · `NFR-034`

근거 결정: [`OQ-011`](../open-questions.md) (대화 무저장) · `OQ-012` (계약 위치) · `OQ-013` (문맥 전달) · `OQ-015` (AI Service 위치·루프 소유) · `OQ-016` (AI 장애 응답) · `OQ-020` (기준 버전 전달)

계약: [`AI-11`](../api-spec/endpoints/ai.md) · [`AI-I01`](../api-spec/internal/ai.md) · [`AI-I02`](../api-spec/internal/ai.md) · [`FIN-I02`](../api-spec/internal/financial.md)

관련 Event: 없음

API 변경 여부: **있음** — `AI-11` 의 `expectedBasis` 를 선택 → **필수**로 승격(`OQ-020`, FE 파괴적 변경) · `AI-I01` 에 `asOf` 필수 추가 · `AI-I01` 의 `parameters` 를 map → 배열로 변경 · `FIN-I02` 상태를 `REVIEW` → `구현됨`

Event Contract 변경 여부: 없음

요구사항과 차이: `OQ-016`(AI 장애 시 `200`) · `OQ-020`(기준 버전 전달). `OQ-020` 의 `BR-020` 인용 오류는 `OQ-026` 에서 정정했다

> 이 세 항목은 SDD §9 필수인데 최초 작성 시 빠뜨렸다 (2026-09-10 보완). `API 변경 여부: 있음` 이 처음부터 적혔다면 `AI-11` 의 파괴적 변경이 소비자 확인 없이 넘어가지 않았을 것이다.

---

## 0. 이 Spec이 늦게 작성된 사실

**이 작업의 일부는 Spec 없이 먼저 구현됐다.** SDD §25 기준으로 서비스 간 연동 + AI Pipeline은 "반드시 Spec 확인 후 구현" 등급이고, 순서를 지키지 않았다.

아래 §1의 표에서 **이미 구현된 것**과 **이 Spec으로 착수하는 것**을 구분한다. 이미 구현된 부분은 사후 기록이며, 남은 부분(§4 오케스트레이션)이 이 Spec의 본래 목적이다.

---

## 1. 범위

| 구분 | 항목 | 상태 |
|---|---|---|
| AI Service | `AI-I01` Tool 계획 · `AI-I02` 문장 생성 · `AI-I03` 구조화 | **구현됨** |
| AI Service | GMS 프록시 경유 `gpt-4o-mini` Structured Output | **구현됨** |
| Financial | `FIN-I02` 챗봇용 금융 Safe Context | **구현됨** |
| Simulation | `StoreFinancialReadTool` — `FIN-I02` 소비 | **구현됨** |
| 공통 | 시점(날짜) 교차검증 · 검증 기계 복제 | **구현됨** |
| **Simulation** | **`AI-11` 오케스트레이션 · 예산 · 재생성 루프** | **이 Spec** |
| **Simulation** | **`AI-11` Controller · 응답 조립** | **이 Spec** |

범위 밖:
- **Gateway 라우팅** — 공개 경로 `/api/v1/...`는 일반 라우팅 계층 몫이고 그 계층 자체가 없다.
- **`COMMERCIAL_AREA_READ`** — 외부 상권 Adapter(`INF-001`)가 없다. `CAPABILITY_NOT_INTEGRATED`로 안내한다.
- **`AI-08`~`AI-09`** — Job 기반 탐색. 동기 챗봇과 예산·소유가 다르다.

---

## 2. 목표

사용자 질문 하나에 **동기로** 답한다. 답변의 모든 금융 숫자는 Tool 결과에서만 오고, 서버는 질문·답변을 저장하지 않는다.

```
질문 ─→ [AI-I01 Tool 계획] ─→ [Tool Gateway 실행] ─→ [수치 조립]
                                                        │
                                          ┌─────────────┘
                                          ↓
                              [AI-I02 문장 생성] ─→ [교차검증] ─→ VERIFIED
                                          ↑                │
                                          └── 재생성 1회 ───┘ (불일치)
```

---

## 3. 핵심 설계

### 설계 1 — 루프는 Simulation이 소유한다. AI Service는 무상태 조언자다

`OQ-015`가 정한 구조다. AI Service는 한 번의 호출 안에서만 판단하고, **재시도·검증·Tool 실행은 소유 서비스가 한다.**

그래서 재생성 루프가 AI Service에 들어갈 수 없다 — AI Service는 교차검증 결과를 볼 수 없고, Tool 실행 권한도 없다. 루프를 그쪽에 두면 LLM이 자기 답을 자기가 통과시킨다.

**LangGraph를 쓰지 않는다.** 판단 지점이 하나(어떤 Tool이 필요한가)이고 분기가 없다. 재생성은 2노드 루프이며 소유 서비스의 평범한 `for` 문이다. 그래프 런타임을 넣으면 루프 소유가 흐려져 `OQ-015`가 무의미해진다.

### 설계 2 — 경로는 `/internal`이다

`FIN-I03`이 세운 패턴을 따른다.

| 계층 | 경로 |
|---|---|
| Gateway (공개) | `POST /api/v1/businesses/{businessId}/stores/{storeId}/ai/questions` |
| Simulation (내부) | `POST /internal/stores/{storeId}/ai/questions` |

`businessId`를 내부 경로에 두지 않는다. **범위는 헤더가 정본이다** (`OQ-013`). 경로의 `storeId`가 `X-Store-Id`와 다르면 `404`다.

### 설계 3 — 챗봇은 `SafeContext`를 쓰지 않고 자기 타입을 갖는다

`SafeContext`는 `month`(`YearMonth`)를 필수로 요구한다. 챗봇 답변은 월 단위가 아니다 — "지난 3개월 재료비 추이"는 어느 한 달이 아니다.

`SafeContext`에 `purpose`·`question`을 더하고 `month`를 nullable로 바꾸는 방법도 있다. **그렇게 하지 않는다.** 이 타입은 두 서비스에 복제돼 있고 정합 검사가 바이트 일치를 요구한다 — 챗봇 때문에 진단 요약의 입력 타입을 느슨하게 만들면, `month`가 없는 진단 요약이 컴파일된다.

대신 `ai/chat/domain/ChatSafeContext`를 따로 둔다.

| | `SafeContext` (진단 요약) | `ChatSafeContext` (챗봇) |
|---|---|---|
| 대상 | 한 달 | 사용자 질문 |
| 필수 | `month` | `question` |
| 수치 | `List<SummaryMetric>` | `List<SummaryMetric>` ← **같은 타입** |

**검증 기계는 공유한다.** `SummaryVerifier.verify(draft, metrics, timepoints)`는 `SafeContext`를 받지 않으므로 그대로 쓴다. 챗봇과 진단 요약이 같은 숫자를 다르게 판정하는 일이 없다.

### 설계 4 — 수치는 Backend가 조립한다. AI는 인용만 한다

Tool 결과 `payload`(`Map<String, Object>`)를 `List<SummaryMetric>`으로 옮기는 것은 Backend다. AI Service에는 **이미 확정된 수치만** 넘어간다.

이게 제1원칙("숫자 판정은 Backend")의 실행 형태다. 그리고 교차검증이 성립하는 전제다 — LLM이 본 숫자와 대조하는 숫자가 같은 출처여야 한다.

payload 키 → 지표 매핑은 Tool마다 고정한다. **모르는 키는 버린다.** Tool이 필드를 늘렸을 때 그것이 검증 없이 프롬프트로 흘러가면 안 된다.

### 설계 5 — 예산은 마감 시각으로 관리한다

`AI-11` 계약의 단계 상한.

| 단계 | 상한 |
|---|---|
| Tool 선택 (`AI-I01`) | 8초 |
| Tool 조회 (병렬) | 5초 |
| 답변 생성 (`AI-I02`, 재생성 포함) | 25초 |
| 교차검증 | 2초 |
| **합계** | **40초** |

단계마다 남은 시간을 계산해 **다음 단계를 시작할 수 있는지 먼저 본다.** 남은 시간이 없으면 그 단계를 건너뛴다 — 시작해 놓고 중간에 끊으면 Nginx(60s)에 먼저 걸린다.

| 상황 | 응답 |
|---|---|
| 예산 안에서 LLM만 실패·초과 | `200` + `UNAVAILABLE` + 조회한 수치 |
| 재생성까지 불일치 | `200` + `DISCARDED` + 수치 + `notice` |
| **전체 예산 초과** | `503` + `Retry-After` |

**부분 결과를 억지로 만들지 않는다.** 다만 수치가 이미 손에 있으면 버리지 않는다 (`OQ-016`).

### 설계 6 — 재생성은 1회다. 불일치 지표 코드만 알려 준다

첫 문장이 교차검증에서 어긋나면 한 번 더 요청한다. 그때 **어긋난 지표 코드**를 함께 보낸다 — 값은 보내지 않는다. 값을 보내면 모델이 그 값을 문장에 그대로 박아 통과시키므로, 검증이 "AI가 맞는지"가 아니라 "AI가 지시를 따랐는지"를 보는 것이 된다.

2회로 끝내는 이유는 예산이다. 25초 안에 20초 타임아웃 호출을 두 번 할 수 없으므로, 재생성 시도는 **남은 시간이 한 번 더 부를 만큼일 때만** 한다.

### 설계 7 — 기능 가용성 판정

| 기능 | 판정 |
|---|---|
| `PLAN_RESULT_READ` | 요청에 `scenarioId`가 있으면 `AVAILABLE`. 없으면 `UNAVAILABLE` + `NO_DATA_AVAILABLE` |
| `STORE_FINANCIAL_READ` | `FIN-I02` 연동(빈 존재)이면 `AVAILABLE`. 아니면 `CAPABILITY_NOT_INTEGRATED` |
| `COMMERCIAL_AREA_READ` | 동의(`allowExternalSources`)가 없으면 `EXTERNAL_SOURCE_CONSENT_REQUIRED`. 동의가 있어도 Adapter가 없으면 `CAPABILITY_NOT_INTEGRATED` |

**동의 판정을 미연동 판정보다 먼저 한다.** 동의하지 않은 사용자에게 "아직 연동되지 않았습니다"라고 답하면, 동의만 하면 쓸 수 있다는 오해를 준다.

`422 AI_CAPABILITY_UNAVAILABLE`은 **쓸 수 있는 기능이 하나도 없을 때만**이다. 하나라도 있으면 `200`으로 답하고 나머지를 `warnings`에 남긴다 (`FR-AI-017`, `FR-AI-018`).

### 설계 8 — `history`는 참고 텍스트다. 잘라내고 거절하지 않는다

10턴·4,000자를 넘으면 **오래된 턴부터 버린다.** 맥락은 보조 정보이므로 잘려도 답변이 성립하고, 거절하면 대화가 길어질수록 실패한다.

`history`는 `AI-I01`(Tool 선택)에만 넘긴다. **`AI-I02`(문장 생성)에는 넘기지 않는다** — 이전 턴의 숫자가 문장에 재인용되면 그 숫자는 이번 요청의 `metrics`에 없어서 전체가 폐기된다. 맥락은 "무엇을 조회할지"를 정하는 데만 필요하다.

조작된 `history`가 위험하지 않은 이유도 같다. Tool 선택은 제안일 뿐이고 Gateway가 검증하며, 숫자는 매번 Tool 결과로 재검증된다.

### 설계 9 — 기준 버전은 요청이 준다 (`OQ-020` `RESOLVED`)

`AI-11`은 요청마다 기준 Twin 버전을 고정해야 한다 (`FR-AI-014`). 그런데 Simulation은 그 값을 알 방법이 없다.

- `financial` 스키마는 읽을 수 없다 (CLAUDE.md §6)
- **`FIN-I01`은 버전을 인자로 받는다** — `GET /internal/twins/{businessId}/versions/{twinVersion}`. "최신이 무엇이냐"에 답하는 계약이 아니다 (`BR-020`: 서버가 최신을 해석하지 않는다). 게다가 제공자가 아직 없다
- `simulation` 스키마에는 버전 번호 컬럼이 없다 (`OQ-014`)

**그래서 `expectedBasis.twinVersion`을 필수로 한다.** 서버가 고정할 수 없는 값을 선택 필드로 두면 "안 주면 무엇을 기준으로 답하는가"에 답이 없다. 값은 `AI-14`가 돌려준 `basis`를 그대로 넘긴다.

**임의의 값을 보내도 안전하다.** 범위는 헤더가 정하고(`OQ-013`), 조회 후 `FIN-I02`가 보고한 버전과 대조해 다르면 `409 VERSION_CONFLICT`다 — 사용자 화면이 오래된 것이므로 새로고침을 유도한다.

조회 **후에** 대조하는 이유: `FIN-I02`는 버전을 파라미터로 받지 않고 최신 확정 Twin을 스스로 고른 뒤 그 번호를 응답에 담는다. 조회 전에는 최신 버전을 알 수 없다.

**`FIN-I01`이 구현돼도 이 설계는 바뀌지 않는다.** 그쪽도 최신을 해석하지 않기 때문이다 — 최신을 아는 주체는 화면이고 그 값은 `AI-14`가 준다.

---

## 4. 구현 범위

| 파일 | 역할 |
|---|---|
| `ai/chat/domain/ChatQuestion.java` | 요청 값. `history` 잘라내기·길이 상한 |
| `ai/chat/domain/ChatSafeContext.java` | LLM에 가는 유일한 입력 (설계 3) |
| `ai/chat/domain/ChatAnswer.java` | 답변 결과 |
| `ai/chat/domain/AnswerStatus.java` | `VERIFIED` / `DISCARDED` / `UNAVAILABLE` |
| `ai/chat/domain/AnswerSource.java` | `sources[]` 항목 |
| `ai/chat/application/AnswerPlanner.java` | `AI-I01` 포트 |
| `ai/chat/application/AnswerNarrator.java` | `AI-I02` 포트 |
| `ai/chat/application/ChatMetricAssembler.java` | Tool payload → 확정 수치 (설계 4) |
| `ai/chat/application/CapabilityResolver.java` | 기능 가용성 판정 (설계 7) |
| `ai/chat/application/ResponseBudget.java` | 마감 시각 관리 (설계 5) |
| `ai/chat/application/ChatAnswerService.java` | 오케스트레이션·재생성 루프 |
| `ai/chat/infrastructure/AiServiceAnswerPlanner.java` | `AI-I01` 클라이언트 |
| `ai/chat/infrastructure/AiServiceAnswerNarrator.java` | `AI-I02` 클라이언트 |
| `ai/chat/infrastructure/ChatScenarioResolver.java` | 공개 계획 ID → 내부 PK·버전 |
| `ai/chat/presentation/ChatQuestionController.java` | `AI-11` |
| `ai/chat/presentation/ChatQuestionRequest.java` | 요청 DTO |
| `ai/chat/presentation/ChatAnswerResponse.java` | 응답 DTO |

---

## 5. 실패 시나리오

| # | 상황 | 기대 동작 |
|---|---|---|
| E1 | AI가 없는 Tool 이름을 제안 | `ToolCode.resolve`가 거절. 나머지 Tool로 계속 |
| E2 | AI가 `businessId`를 파라미터로 실어 보냄 | `OwnershipGuard`가 버린다. 오류 아님 |
| E3 | AI가 4개 이상 Tool 제안 | 서버가 3개로 자른다 |
| E4 | `outOfScope` | `422 QUESTION_OUT_OF_SCOPE` |
| E5 | Tool 전부 비가용 | `422 AI_CAPABILITY_UNAVAILABLE` |
| E6 | Tool 일부만 성공 | `200` + `warnings` + 성공한 근거로 답변 |
| E7 | `AI-I01` 장애 | `200` + `UNAVAILABLE`. 수치도 없다 (조회 대상을 모른다) |
| E8 | `AI-I02` 장애·타임아웃 | `200` + `UNAVAILABLE` + 수치 |
| E9 | 첫 문장 불일치, 재생성 통과 | `200` + `VERIFIED` |
| E10 | 재생성도 불일치 | `200` + `DISCARDED` + 수치 + `notice` |
| E11 | 재생성할 시간이 없음 | `200` + `DISCARDED`. 예산을 넘기지 않는다 |
| E12 | 전체 예산 초과 | `503` + `Retry-After` |
| E13 | `expectedBasis` 불일치 | `409 VERSION_CONFLICT` (`BasisGuard`) |
| E14 | 확정 Twin 없음 | `409 TWIN_NOT_READY` |
| E15 | 경로·헤더 매장 불일치 | `404`. `403`이 아니다 |
| E16 | 문맥 헤더 누락 | `401` fail-closed |
| E17 | 문장에 수치가 하나도 없음 | 폐기 (`DISCARDED`) |
| E18 | 문장이 확정 시점과 다른 날짜를 말함 | 폐기 |
| E19 | `history`가 상한 초과 | 오래된 턴부터 잘라내고 계속 |
| E20 | `content`가 1,000자 초과 | `400 VALIDATION_ERROR` |
| E21 | **AI가 연도를 틀리게 환산** | `asOf`(기준일)를 요청에 넣어 막는다 — 아래 참조 |

### E21 — 실제로 발생한 결함

실제 모델로 확인하다가 나왔다. `asOf` 없이 `AI-I01`을 부르면 **"지난 3개월"을 `2023-07-01 ~ 2023-09-30`으로 환산했다.** LLM은 오늘이 언제인지 모르므로 학습 시점의 연도를 찍는다.

그러면 조회는 `200`으로 성공하고 `monthly`만 비어서, **답할 수 있는 질문에 "데이터가 없다"고 답한다.** 교차검증으로는 잡히지 않는다 — 문장의 숫자는 (비어 있는) 확정 수치와 일관되기 때문이다.

조치: `AI-I01` 요청에 `asOf`를 **필수**로 넣고, 프롬프트에 "연도를 추측하지 말라"를 명시했다. 회귀 테스트는 기준일이 프롬프트에 실제로 들어가는지 확인한다.

---

## 6. 검증 항목

- [ ] 답변의 모든 숫자가 Tool 결과에 있다 (`FR-AI-010`)
- [ ] `metrics`에 없는 숫자를 말하면 폐기된다
- [ ] 확정 시점과 다른 날짜를 말하면 폐기된다
- [ ] 재생성은 최대 1회다
- [ ] 재생성 요청에 값이 아니라 코드만 들어간다
- [ ] 예산 초과는 `503`, LLM 실패는 `200` + `UNAVAILABLE`이다
- [ ] Tool 하나만 성공해도 답변이 나온다
- [ ] 전부 비가용이면 `422`다
- [ ] 동의 없음이 미연동보다 먼저 판정된다
- [ ] `history`가 `AI-I02`로 가지 않는다
- [ ] 응답·로그에 계좌번호·거래 상대방 실명·프롬프트 원문이 없다
- [ ] 서버가 질문·답변을 저장하지 않는다 (`FR-AI-021`)
- [ ] `AI-I01`에 기준일이 실려 상대 기간이 올바른 연도로 환산된다
