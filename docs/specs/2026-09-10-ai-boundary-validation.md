# AI Service 경계 — 오류 반사 차단 · 출력 검증 · 자유 텍스트 마스킹

작성일: 2026-09-10

Jira: [S15P21A308-341](https://ssafy.atlassian.net/browse/S15P21A308-341) (Sprint 3) — `[BE-037-2] AI 요청·응답 검증·마스킹·감사 로그 구현` · 고대영

> **`341` 의 두 단계를 모두 담는다.** 1차는 재현된 결함 2건(오류 응답의 입력값 반사 · 잘못된 모델 출력의 `500`), 2차는 자유 텍스트 마스킹이다. 1차를 먼저 확정한 뒤 2차의 설계 판단(§8)을 정하고 이어 구현했다.

이전 Spec:
- [2026-09-08-ai-tool-gateway.md](2026-09-08-ai-tool-gateway.md) — Tool Registry · Capability · Gate (동결)
- [2026-09-09-chatbot-answer-orchestration.md](2026-09-09-chatbot-answer-orchestration.md) — `AI-11` 오케스트레이션 (동결)
- [2026-09-10-ai-query-context.md](2026-09-10-ai-query-context.md) — `AI-14` · `FIN-I04` (동결)

근거 Requirement: `FR-AI-013` · `FR-AI-019` · `FR-AI-021` · `NFR-006` · `NFR-034`

관련 API: `AI-I01` · `AI-I02` · `AI-I03` (공통 오류 처리)

관련 Event: 없음

요구사항과 차이: 없음

API 변경 여부: **있음** — 요청 형식 오류의 상태 코드가 `422` → **`400`** 으로 바뀐다. 계약(`internal/ai.md` §3)은 처음부터 `400 VALIDATION_ERROR` 였고 **구현이 FastAPI 기본값을 쓰고 있었다.** 문서가 맞고 코드가 틀린 경우다.

Event Contract 변경 여부: 없음

---

## 1. 무엇이 잘못돼 있었나

두 결함 모두 **Python 테스트 35건이 전부 통과하는 상태에서** 존재했다. 형식이 잘못된 입력·출력이 어떻게 처리되는지 아무도 확인하지 않았기 때문이다.

### 결함 ① — 오류 응답이 입력값을 그대로 되비친다

```
POST /internal/ai/narratives   { ..., "rawAccount": "SYNTHETIC_PRIVATE_SENTINEL" }

422 {"detail":[{"type":"extra_forbidden",
                "loc":["body","rawAccount"],
                "input":"SYNTHETIC_PRIVATE_SENTINEL"}]}
```

FastAPI 기본 검증 핸들러가 `input` 을 응답에 넣는다. 호출자가 실수로 계좌번호를 담은 필드를 보내면 **그 값이 오류 본문으로 되돌아오고 호출자의 로그에 남는다** (`NFR-034` · `NFR-006` · `FR-AI-019`).

`schemas.py` 가 `extra="forbid"` 로 **거절은 하고 있었다.** 문제는 거절하면서 값을 되돌려준다는 것이다 — **거절만으로는 부족하다.**

### 결함 ② — 모델이 잘못된 타입을 주면 미처리 `500`

```
LLM 이 {"headline": []} 반환  →  500 Internal Server Error
```

`routes.py` 가 `schemas.NarrativeResponse(**data)` 로 응답을 만드는데, `data` 의 타입이 계약과 다르면 Pydantic `ValidationError` 가 처리되지 않고 올라간다.

계약은 `422 AI_SCHEMA_ERROR` 다. `500` 이면 소비자가 **스키마 오류를 제공자 장애로 오인**해 `AI_UNAVAILABLE` 경로를 탄다 — 재생성으로 회복될 수 있는 상황인데 장애로 처리된다.

## 2. 목표

형식이 잘못된 AI 입력·출력이 **내부 오류나 민감정보 반사로 이어지지 않게** 한다. 실패해도 소유 서비스의 기존 수치 표시·Fallback 이 동작하게 한다 (`FR-AI-013`).

## 3. 구현 범위

**1차 — 오류 경계**

1. 요청 검증 실패 → `400 VALIDATION_ERROR`. 응답에 입력값·필드 경로·예외 문자열을 담지 않는다.
2. 응답 모델 검증 실패 → `422 AI_SCHEMA_ERROR`. 미처리 `500` 을 없앤다.
3. 오류 봉투를 `{code, message}` 로 고정한다.
4. 어느 필드가 틀렸는지는 **로그에만, 값은 빼고** 남긴다.

**2차 — 자유 텍스트 마스킹** (§8)

5. `question` · `history[].content` 를 외부 호출 직전에 지운다.
6. 금액·기간·비율·metric code 는 보존한다.

7. 위 전부에 회귀 테스트.

## 4. 제외 범위

- 감사 로그 필드 확장, `X-Request-Id` 형식 검증 — 2차.
- Java 소비자 변경. `4xx` 를 모두 예외로 바꾸는 현재 동작이 그대로 맞다.
- 입출금 분류·나비효과·카드 생성·Engine 계산·Financial 집계.
- Auth/Gateway 인증 구조, DB·Migration·Kafka·Redis, 대화 저장.
- 커밋·푸시·MR·Jira 상태 변경.

## 5. 핵심 설계

### 5.1 입력 오류와 출력 오류를 다른 코드로 나눈다

| 무엇이 잘못됐나 | HTTP | code |
|---|---|---|
| 요청 형식 — 필수 필드 누락·모르는 필드·타입 불일치·비 JSON | `400` | `VALIDATION_ERROR` |
| **모델 출력** — 계약과 다른 모양·타입 | `422` | `AI_SCHEMA_ERROR` |
| 제공자 사용량 제한 | `429` | `AI_RATE_LIMITED` |
| 제공자 장애·타임아웃·키 미설정 | `503` | `AI_UNAVAILABLE` |

**둘을 같은 코드로 두면 소비자가 구분하지 못한다.** 전자는 재시도해도 소용없고, 후자는 재생성 대상이다.

### 5.2 핸들러를 세 개 두는 이유

```python
RequestValidationError   → 400   요청 본문·쿼리 검증 (FastAPI 가 먼저 잡는 것)
ResponseValidationError  → 422   response_model 직렬화 실패
ValidationError          → 422   라우터에서 직접 NarrativeResponse(**data) 할 때
```

경로가 셋이라 셋 다 막는다. `ResponseValidationError` 와 `ValidationError` 는 발생 지점이 다르다.

**모든 예외를 잡는 핸들러는 만들지 않는다.** 그러면 진짜 버그가 `422` 로 위장돼 조용히 넘어가고, 장애를 못 본다. Pydantic 검증 오류만 잡는다.

### 5.3 로그에 무엇을 남기는가

```python
fields = sorted({".".join(str(p) for p in e.get("loc", ())) for e in exc.errors()})
log.warning("요청 형식 오류. path=%s fields=%s", request.url.path, fields)
```

**필드 경로만, 값은 빼고.** 경로가 없으면 개발 중 원인을 못 찾고, 값까지 남기면 이 작업을 한 이유가 사라진다.

트랜잭션·동시성·멱등성: 해당 없음. 상태를 만들지 않는다.

## 6. API 영향

`docs/api-spec/internal/ai.md` 에 반영했다 — 공통 오류 봉투 절 신설, 세 엔드포인트의 `400`·`422` 조건 정정.

**소비자 영향**: Java 쪽(`AiServiceAnswerNarrator`·`AiServiceAnswerPlanner`·`AiServiceSummaryGenerator`)은 `4xx` 를 모두 `NarrationException`/`PlanningException`/`SummaryGenerationException` 으로 바꾼다. `422` → `400` 변화가 동작을 바꾸지 않는다. Java 테스트로 확인했다.

## 7. DB · Event 영향

없음. AI Service 는 DB 계정과 업무 테이블이 없고 대화를 저장하지 않는다.

## 8. 2차 — 자유 텍스트 마스킹

`question` 과 `history[].content` 는 **선언된 자유 문자열**이다. `extra="forbid"` 는 *모르는 필드*만 막는다 — 계약에 계좌번호 필드가 없다는 사실이 사용자가 질문에 안 쓴다는 뜻은 아니다.

### 8.1 어디서 막는가 — Python, 외부 호출 직전

세 가지 이유로 정했다.

1. **단일 관문이다.** 모든 외부 호출이 프롬프트 조립을 지난다. 소비자(Java)는 클라이언트가 3종(`AiServiceAnswerPlanner`·`AiServiceAnswerNarrator`·`AiServiceSummaryGenerator`)이고 두 서비스에 복제돼 있어 동기화 지점이 늘어난다.
2. **실제 위험 경계가 외부 제공자다.** AI Service 는 private 네트워크 안이고 공개 포트가 없다. 진짜 유출은 GMS/OpenAI 로 나갈 때다.
3. 양쪽에서 막으면 **이중 마스킹**으로 문장이 깨질 수 있다.

**승급 조건**: AI Service 가 공개 포트를 갖거나 다른 호스트로 분리되면 송신 측에도 같은 규칙을 넣는다. `OQ-013` 이 헤더 신뢰에 붙인 조건과 같은 형태다.

### 8.2 무엇을 지우고 무엇을 남기는가

| 지움 | 방식 |
|---|---|
| 이메일 · 휴대전화(국내·`+82`) · 주민등록번호 | 형태 |
| JWT · `Bearer` · `Authorization` · `sk-`/`api_key-` · 문장 속 비밀번호 | 형태 |
| 계좌번호 | **문맥어(계좌·입금·출금·이체·송금) 근처일 때만.** 번호만 가리고 문맥어는 남긴다 — 모델이 무슨 이야기인지 알아야 답한다 |

| 남김 | 왜 |
|---|---|
| 금액 · 기간 · 비율 · 건수 · metric code | **교차검증(`FR-AI-010`)의 기준값**이다. 훼손하면 모델이 맞게 말한 문장이 폐기된다 |

**거절하지 않고 마스킹한다.** 거절하면 사용자가 고칠 수 없는 실패("왜 질문이 안 되지")가 생긴다. 값이 사라지면 목적은 달성된다.

### 8.3 한계 — 주장하지 않는 것

- **정규식이 모든 개인정보를 검출한다고 주장하지 않는다.** 이름·주소처럼 형태가 없는 것은 잡지 못한다.
- **문맥어 없는 계좌번호는 일부러 건드리지 않는다.** `매출이 1102345678 원이야` 의 숫자열은 계좌인지 금액인지 형태로 구분되지 않는다. 잡으려 들면 금액을 지운다 — **오탐을 줄이는 대신 미탐을 받아들인 선택**이고, 계약에 적었다.
- 근본 방어는 **Safe Context 설계**(구조화된 수치만 전달)이며 이 규칙은 자유 텍스트 경로의 보조 장치다.

### 8.4 아직 남은 것

- `X-Request-Id` 형식 검증 (로그 삽입 방지)
- LLM 의 `reason` 자유 텍스트가 감사 로그의 신뢰 필드로 쓰이는 문제
- 마스킹 발생 건수를 관측 지표로 남길지

## 9. 테스트 기준

### 1차 — 오류 경계

| 검증 | 기대 |
|---|---|
| 모르는 필드에 합성 표식 | `400`, 표식·필드명이 응답에 **없음** |
| 필수 필드 누락 | `400`, 본문 키가 `{code, message}` 뿐 |
| 비 JSON 본문 | `400` (`500` 아님) |
| 모델이 `headline: []` · 필수 키 없음 · `body` 가 문자열 · `headline: null` | `422 AI_SCHEMA_ERROR` (`500` 아님) |
| 모델 출력에 합성 표식 | `422`, 표식이 응답에 없음 |
| `429`·`503`·`LlmSchemaError` | 기존 코드 유지 |
| 정상 경로 · `/health` | `200` |

### 2차 — 마스킹

**보존 테스트가 탐지 테스트만큼 중요하다.** 개인정보를 지키려다 기능을 깨뜨리면 안 된다.

| 검증 | 기대 |
|---|---|
| 이메일 · 전화(국내·`+82`) · 주민번호 · JWT · `Bearer` · `Authorization` · `sk-`/`api_key-` · 비밀번호 | 원문이 사라지고 `****` |
| 문맥어 있는 계좌번호 | 번호만 가려지고 **문맥어는 남음** |
| 금액 `1,240,000원` · `-800000` | **그대로** |
| 기간 `2026-09-10` · `2026-09` · `asOf` | **그대로** |
| 비율 `25.5%` · 건수 `3건` · `SALES_2026_08` | **그대로** |
| 사업자번호 `123-45-67890` | 주민번호로 오인하지 않음 |
| 문맥어 없는 숫자열 | **건드리지 않음** (의도된 미탐) |
| 프롬프트 조립 경계 | `narrative`·`tool_plan` 양쪽에서 실제로 적용됨 |

### 실행

```bash
cd ai/ai-service && uv run --frozen pytest -q
```
```bash
./gradlew :simulation-service:test :financial-service:test --console=plain
```
```bash
node docs/reviews/tools/validate-ai-contract-parity.cjs
```

### 검증 결과 (2026-09-10)

- Python **89 passed** (35 → 46 → 89, 신규 54건). 경고 1개는 Starlette 의 httpx 중단 예고로 이 작업과 무관하다.
- 기존 6건이 입력 검증에 `422` 를 기대하고 있어 `400` 으로 고쳤다. **테스트를 약화한 것이 아니라 계약에 맞춘 것이다** — `internal/ai.md` §3 이 처음부터 `400 VALIDATION_ERROR` 였다. 고치면서 값 미반사 단언을 함께 넣었다.
- **가드가 실제 결함을 잡는지 확인했다.**
  - `app/main.py` 를 되돌리면 `TestErrorBoundary` 11건 중 **8건 실패** → 복구하면 전부 통과.
  - `prompts.py` 의 배선을 되돌리면 `TestAppliedAtPromptBoundary` **3건 실패** → 복구하면 전부 통과. 모듈만 있고 안 쓰이는 상황을 잡는다.
- 마스킹 규칙을 만들며 실제로 하나 걸렸다 — `+82 10-1234-5678` 국제 표기가 처음 정규식에 안 잡혔다. 앞자리 `0` 을 무조건 선택으로 두면 `1012345678` 같은 평범한 숫자열까지 전화로 보므로, **국가번호가 있을 때만** `0` 을 뺀 형태를 허용하도록 나눴다.
- Java: `simulation-service` · `financial-service` **BUILD SUCCESSFUL**. `4xx` 처리 방식이 같아 영향 없음.
- `validate-ai-contract-parity.cjs` **PASS** (42개 일치).

## 10. 이 Spec 으로 완료되지 않는 것

- **실제 GMS 호출로 검증하지 않았다.** 스텁으로 계약 모양만 확인했다.
- **마스킹은 부분 방어다** (§8.3). 이름·주소처럼 형태가 없는 것과 문맥어 없는 계좌번호는 잡지 못한다.
- `X-Request-Id` 형식 검증(로그 삽입 방지).
- LLM 의 `reason` 자유 텍스트가 감사 로그의 신뢰 필드로 쓰이는 문제.
- 마스킹 발생 건수를 관측 지표로 남길지.
