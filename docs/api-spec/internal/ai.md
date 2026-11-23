# Internal — AI Service

> 제공: AI Service (최태선·고대영) · 소비: Simulation·Financial·Notification
>
> 호출 규약은 [`common.md` §13](../common.md#13-내부-호출-규약-internal-rest)을 따른다.

> 2026-09-18 / INF-006-2 구현: 공통 `X-Request-Id`를 AI 애플리케이션 로그와 정상·처리된 오류 응답 헤더에 연결한다.
> 허용 문자는 ASCII 영숫자·`-`·`_`, 길이는 1~64자이며 누락·부적합·중복 헤더는 새 UUID를 사용한다.
> 기존 오류 Body와 아래 계약 REVIEW 상태는 유지한다. 미처리 예외도 요청 ID로 로그를 남기고 상위 서버로 전파하며,
> 이 경우 서버가 생성하는 500 응답의 헤더는 보장하지 않는다. [구현 범위](../../specs/2026-09-18-request-job-tool-observability-inf006-2.md).

| ID | 용도 | 소비자 | 상태 |
|---|---|---|---|
| [`AI-I01`](#ai-i01-tool-선택-제안) | Tool 선택 제안 | Simulation (`AI-11`) | `REVIEW` |
| [`AI-I02`](#ai-i02-문장-생성) | 문장 생성 | Simulation·Financial (`AI-11`·`AI-15`·`AI-06`·`AI-07`·`CARD-09`) | `REVIEW` |
| [`AI-I03`](#ai-i03-구조화-변환) | 자연어 → 구조화 | Simulation (`AI-08` 탐색 전략) | `REVIEW` |
| [`AI-I04`](#ai-i04-탐색공간-축소) | 탐색공간 축소 (Track B) | Simulation (`CARD-06` `202` 경로 / AI-003) | `REVIEW` |
| [`AI-I05`](#ai-i05-정성-추천-생성) | 정성 추천 생성 (숫자 없음) | Simulation (`CARD-10`) | `REVIEW` |
| [`AI-I06`](#ai-i06-거래-분류-제안) | 반복 거래 분류 제안 | Financial (`AI-007`) | `REVIEW` |

---

## AI Service의 위치 — `OQ-015` `RESOLVED`

> [!IMPORTANT]
> **AI Service는 무상태 조언자다. 루프는 항상 소유 서비스가 돌린다.**

```
소유 서비스 → AI Service ①   "이 질문에 어떤 Tool 이 필요해?"   → Tool 제안 (AI-I01)
소유 서비스   Tool Gateway 로 검증·거절·실행                    → Tool 결과
소유 서비스 → AI Service ②   "이 결과로 답 만들어"              → 문장 초안 (AI-I02)
소유 서비스   교차검증 → 불일치면 폐기
```

챗봇은 N=2회, AI CFO 탐색(`AI-08`)은 상한까지 N회. **호출 횟수만 다르고 구조는 같다.**

### 왜 이 구조인가

| 이유 | 근거 |
|---|---|
| **AI Service가 루프를 소유하면 턴 간 상태를 들어야 한다.** 스키마도 DB 계정도 없고, 인메모리에 두면 Simulation A/B 수평 확장에서 깨진다 | CLAUDE.md §5·§6 |
| **탐색 상한은 숫자 판정이다.** 후보 100/하드 1,000을 AI가 정하면 안 된다 | 제1원칙, `NFR-013` |
| **LLM은 Tool을 선택할 수 있으나 실행 권한을 갖지 않는다.** AI Service가 Tool Gateway를 부르면 그 요청에 `businessId`가 실려야 하고, AI Service가 주장하는 값을 신뢰할 수 없다 | CLAUDE.md §7 |
| **생성자와 검증자가 분리된다.** 숫자 교차검증을 소유 서비스가 하므로 AI가 자기 응답을 검증하는 구조가 되지 않는다 | `FR-AI-010` |
| `AI-08`은 이미 `202` + Job이다. Job 워커가 루프의 자연스러운 주인이다 | `AI-08`, `JOB-01~04` |

### LangGraph를 쓸 수 있는 범위

**단일 호출 안에서만** 쓴다 — 프롬프트 체이닝, 구조화 출력 재시도, 조건부 분기, 상한 있는 재생성 루프. `FR-AI-009`의 "불일치 응답 폐기·재생성"이 그 지점이다.

**Tool 실행은 절대 하지 않는다.** LangGraph 노드에서 HTTP로 Tool Gateway나 DB를 부르지 않는다.

### Grant 토큰은 만들지 않는다

LangGraph가 Tool을 직접 부르는 구조라면 불투명 Grant 토큰이 필요했다. **이 결정으로 필요가 사라졌다** — AI Service는 범위를 알 필요가 없다.

---

## [AI-I01] Tool 선택 제안

| 항목 | 내용 |
|---|---|
| 상태 | `REVIEW` |
| 소비 | Simulation (`AI-11` 챗봇 1단계) |
| 타임아웃 | 8초 (`AI-11` 40초 예산 안) |
| 근거 | `FR-AI-016`, `FR-AI-017`, CLAUDE.md §7 |

### 1. Request

```
POST /internal/ai/tool-plans
```

| 필드 | 필수 | 설명 |
|---|---|---|
| question | O | 사용자 질문 원문 |
| asOf | O | 요청 기준일 (`YYYY-MM-DD`, KST). **상대 기간을 이 날짜로 환산한다** |
| history | | 화면 세션의 이전 대화. 최대 10턴·4,000자. **서버에 저장하지 않는다** (`FR-AI-021`) |
| availableTools | O | 호출 가능한 Tool 목록. Backend가 정한 Allowlist다 |
| availableTools[].code | O | Tool 코드 |
| availableTools[].parameters | O | 이름·타입·필수 여부 |
| availableTools[].description | O | 무엇을 조회하는지 |

> [!IMPORTANT]
> **`asOf`가 없으면 모델이 연도를 찍는다.** LLM 은 오늘이 언제인지 모르므로 "지난 3개월"을 학습 시점 기준으로 환산한다 — 실제로 2026년 질문에 `2023-07-01 ~ 2023-09-30`을 제안했다. 그러면 조회는 성공하고 데이터만 비어, **답할 수 있는 질문에 "데이터가 없다"고 답한다.** 검증으로는 잡히지 않는 종류의 오류다.

> [!IMPORTANT]
> **`availableTools`는 요청마다 Backend가 넣는다.** AI Service가 Tool 목록을 갖지 않는다 — 갖고 있으면 Allowlist가 두 곳에 생기고 어긋난다. Allowlist 정본은 Backend의 `ToolCode` enum이다.

### 2. Response — 200 OK

| 필드 | 설명 |
|---|---|
| toolCalls | 제안. 최대 3개 |
| toolCalls[].code | Tool 코드 |
| toolCalls[].parameters | 파라미터. **`[{name, value}]` 배열이다** (아래 참조) |
| toolCalls[].reason | 왜 필요한지 (감사 로그용) |
| answerableWithoutTools | Tool 없이 답할 수 있는지 |
| outOfScope | 서비스 범위를 벗어난 질문인지 |

```json
{
  "toolCalls": [
    {
      "code": "STORE_FINANCIAL_READ",
      "parameters": [
        { "name": "from", "value": "2026-06-01" },
        { "name": "to", "value": "2026-08-31" }
      ],
      "reason": "최근 3개월 재료비 추이 비교"
    }
  ],
  "answerableWithoutTools": false,
  "outOfScope": false
}
```

> [!NOTE]
> **`parameters`가 객체가 아니라 배열인 이유.** 구조화 출력의 `strict` 모드는 자유 형태 객체를 표현할 수 없다 — 모든 객체에 `additionalProperties: false`와 명시된 `properties`가 강제된다. 키를 미리 알 수 없는 map 은 스키마로 쓸 수 없으므로 이름·값 배열로 받는다. 소비자가 `Map`으로 되돌린다.

> [!WARNING]
> **이 응답은 제안일 뿐이다.** Backend의 Tool Gateway가 Registry → OwnershipGuard → Validator → BasisGuard → CapabilityGate를 거쳐 검증·거절한다. AI가 없는 Tool 이름이나 범위 파라미터(`businessId`·`storeId`·`userId`·`scenarioId`·`twinVersion`·`scenarioVersion`)를 넣으면 **버려진다** — 오류로 만들지 않는다.

#### `WHAT_IF_SIMULATE` — 가정 질문의 카드 초안 (Spec `2026-09-26-ai-chat-demo-upgrade` §E)

"12월에 알바 한 명 더 뽑으면?" 같은 가정 질문에 고른다. **파라미터가 곧 카드 초안이다** — 이 호출 안에서 구조화를 끝낸다. `AI-I03`을 따로 부르지 않는 이유는 예산이다(Tool 선택 8초 + 구조화 + 문장 25초가 `AI-11` 40초 안에 들어가지 않는다). 구조화 규칙(허용 범위 안에서만 고른다, 금액·기간을 계산하지 않는다)은 이 프롬프트의 규칙 7로 옮겼다.

| 파라미터 | 뜻 |
|---|---|
| `presetId` | `description`에 나열된 금액형 프리셋 중 하나. 없으면 비운다 |
| `title` · `flow` | 프리셋이 없을 때만. `flow`는 `MONTHLY_EXPENSE` / `ONE_TIME_EXPENSE` / `MONTHLY_INCOME` / `ONE_TIME_INCOME` |
| `amount` | 사장님이 **말한** 금액(원 정수). 말하지 않았으면 넣지 않는다 |
| `startMonth` | 사장님이 말한 시작 달(`YYYY-MM`, `asOf` 기준 환산) |
| `durationMonths` | 사장님이 기간을 말했을 때만 |
| `items` | 계획을 **여럿 함께** 계산할 때만 (Spec `2026-09-27-chat-plan-basket`). JSON 배열 문자열, 원소는 위 6개 이름의 객체, 최대 5개(넘으면 앞 5개만 계산). 있으면 위 단일 파라미터 대신 쓴다. 앞 계획에 "~도 같이/추가로" → 원소 추가, "~말고/대신" → 교체, "~빼줘" → 제외(프롬프트 규칙 7-2). `WHAT_IF_BEST_START`·`WHAT_IF_LIMIT`에는 없다 |

> [!IMPORTANT]
> **AI가 채운 금액·달·기간은 그대로 Engine 입력이 되지 않는다** (FR-SIM-014). `items`면 원소마다 대조하고, 원소가 둘 이상이면 빠진 값을 앞선 말에서 채우지 않는다(어느 계획의 값인지 가릴 수 없어 되묻는다). Simulation의 `WhatIfDraftGuard`가 실행 전에 사장님 말(이번 질문 + 앞선 사용자 턴)에 그 값이 있는지 대조하고, 없으면 지운다. 지워진 값이 있으면 Tool은 계산하지 않고 `NEEDS_INPUT`을 돌려주고, 챗봇이 서버 문장으로 되묻는다. 빈 값·선언되지 않은 파라미터도 같은 자리에서 지운다 — 남기면 Validator가 질문 전체를 `400`으로 거절한다.

#### `WHAT_IF_BEST_START` · `WHAT_IF_LIMIT` — 서버가 여러 번 계산해 찾는 가정 질문 (Spec `2026-09-26-chat-explore-tools`)

파라미터 이름·뜻·가드는 `WHAT_IF_SIMULATE`와 같다(같은 6개를 선언한다). 다른 점은 **서버가 찾는 값 하나를 AI가 넣지 않는다**는 것뿐이다 — 넣어도 Tool이 쓰지 않는다. 프롬프트 규칙 7-1이 고르는 기준을 정한다.

| code | 고르는 질문 | 넣지 않는 값 | 되묻는 경우 |
|---|---|---|---|
| `WHAT_IF_BEST_START` | "언제 하는 게 제일 좋아/안전해?", "몇 월에(부터) 하는 게 나아?" | `startMonth` | 금액을 말하지 않음 |
| `WHAT_IF_LIMIT` | "얼마까지 늘려도 괜찮아?", "최대 얼마까지 써도 돼?" | `amount` | 무엇에 쓰는 돈인지 모름 (특정되지 않으면 `title`="매달 더 쓰는 돈", `flow`=`MONTHLY_EXPENSE`) |

시작 달과 금액을 다 말한 "~하면?"은 `WHAT_IF_SIMULATE`다. 문장 생성(`AI-I02`)은 지표 접두어(`BEST_START_*` / `LIMIT_*`)를 보고 전용 지시를 붙인다 — 시작 달 비교는 **비교 결과로만** 말하고 권하지 않는다(FR-AI-009).

### 3. 오류

| HTTP | code | 조건 |
|---|---|---|
| `400` | `VALIDATION_ERROR` | 요청 형식 오류 (필수 필드 누락·모르는 필드·타입 불일치·비 JSON) |
| `422` | `AI_SCHEMA_ERROR` | 구조화 출력 실패 · 모델 응답이 계약과 다른 모양 |
| `429` | `AI_RATE_LIMITED` | LLM 제공자 제한 |
| `503` | `AI_UNAVAILABLE` | LLM 장애 |

---

## [AI-I02] 문장 생성

| 항목 | 내용 |
|---|---|
| 상태 | `REVIEW` |
| 소비 | Simulation (`AI-11`·`AI-06`·`AI-07`) · Financial (`AI-15`) |
| 타임아웃 | 20초 |
| 근거 | `FR-AI-010`, `FR-AI-022`, `NFR-034` |

**`S15P21A308-409`의 `SummaryGenerator`가 부를 계약이다.**

### 1. Request

```
POST /internal/ai/narratives
```

| 필드 | 필수 | 설명 |
|---|---|---|
| purpose | O | `DIAGNOSTICS_SUMMARY` / `DIAGNOSTICS_YEAR_SUMMARY` / `CHAT_ANSWER` / `RESULT_EXPLANATION` / `ANOMALY_EXPLANATION` / `SETTLEMENT_ASSUMPTION_REVIEW` / `CARD_IMPACT_SUMMARY` |
| question | | 챗봇일 때 사용자 질문 |
| metrics | O | **인용 가능한 확정 수치.** 이 밖의 숫자를 쓰면 폐기된다 |
| metrics[].code / label | O | 지표 코드와 표시 이름 |
| metrics[].value / unit | O | 값과 `KRW` / `PERCENT` / `COUNT` / `DAYS` |
| metrics[].period | | 기준 기간 |
| coverage | | 다루지 못한 범위 (미분류·미대사 건수) |
| sources | | 근거 출처 (`PLAN` / `STORE` / `EXTERNAL`) |
| settlementReview | 조건부 | `purpose=SETTLEMENT_ASSUMPTION_REVIEW` 일 때만. 추정·결정 상태 (`BE-008`) |
| cardImpact | 조건부 | `purpose=CARD_IMPACT_SUMMARY` 일 때만. 저장 전 카드 입력 문맥 (`AI-002`) |

> [!NOTE]
> **용도 전용 문맥은 purpose 와 짝을 이룬다** (2026-09-16, `S15P21A308-292`).
>
> 문맥만 오거나 purpose 만 오면 `400 VALIDATION_ERROR`다. 문맥 없이 용도만 받으면 모델이
> 설명 대상을 지표 이름에서 추측하는데, 그 추측은 숫자가 아니라 **뜻**이라 소비자의
> 교차검증이 잡지 못한다 — 틀린 설명이 조용히 통과한다.
>
> `cardImpact` (`CARD-09` 저장 전 카드 영향 요약)
>
> | 필드 | 필수 | 설명 |
> |---|---|---|
> | title | O | 사용자가 쓴 카드명. 자유 텍스트라 프롬프트에서 마스킹을 거친다 |
> | effects | O | 1개 이상. 효과의 **뜻**만 담는다 |
> | effects[].metricCode | O | 이 효과의 숫자가 들어 있는 `metrics[].code` |
> | effects[].role | O | `DIRECT` / `BUTTERFLY` |
> | effects[].effectType | O | 프리셋 Schema 의 효과 유형 |
> | effects[].direction | O | `INCREASE` / `DECREASE` |
> | effects[].valueUnit | O | `KRW` / `RATE` / `RATE_POINT` / `DAY`. **값이 아니라 뜻이다** — 소비자가 `RATE`와 `RATE_POINT`를 같은 `PERCENT` 지표로 보내므로, 이것이 없으면 `2%p`를 `2%`로 쓴 문장이 교차검증을 통과한다 |
> | effects[].valueOperation | O | `DELTA` / `REPLACE` |
> | effects[].rateBasis | | 비율의 분모. 비율이 아니면 `null` |
> | effects[].recurrence | O | `NONE` / `WEEKLY` / `MONTHLY` |
> | scheduleMode | O | `USER_SELECTED` / `AUTO_PLACED` |
> | executionMonths / allowedMonths | | `yyyy-MM` 배열 |
>
> **`effects` 에 금액·비율을 담지 않는다.** 숫자는 `metrics` 로만 가고 `metricCode` 가 둘을
> 잇는다. 같은 값을 두 곳에 실으면 모델이 표기가 다른 쪽을 베끼는데, 소비자는 `metrics`
> 하고만 대조하므로 **멀쩡한 요약이 폐기된다**.

> [!IMPORTANT]
> **Safe Context만 보낸다** (`NFR-034`, `FR-AI-019`). 원문 거래·계좌번호·거래 상대방 실명·CI·Token을 넣지 않는다. 소비자 쪽은 담을 필드가 없는 타입(`SafeContext` record)으로 이 경계를 강제한다.

### 2. Response — 200 OK

| 필드 | 설명 |
|---|---|
| headline | 한 줄 요약 |
| body | 문단 배열 |
| limitations | 해석 한계 문구 |
| followUpQuestions | 이어 물을 만한 질문 (챗봇) |
| sections | **이름 붙은 문단.** `purpose=RESULT_EXPLANATION` 에서만 온다 (아래) |

> [!NOTE]
> **`purpose` 에 따라 구조화 출력 스키마가 다르다** (2026-09-10, `S15P21A308-294`).
>
> | purpose | 요구하는 필드 |
> |---|---|
> | `DIAGNOSTICS_SUMMARY` · `DIAGNOSTICS_YEAR_SUMMARY` · `CHAT_ANSWER` · `ANOMALY_EXPLANATION` · `SETTLEMENT_ASSUMPTION_REVIEW` · `CARD_IMPACT_SUMMARY` | `headline` · `body` · `limitations` · `followUpQuestions` |
>
> `DIAGNOSTICS_YEAR_SUMMARY` (2026-09-26, `OQ-065`): 요약 리포트의 최근 1년 요약. 입력·출력은 `DIAGNOSTICS_SUMMARY` 와 같고
> 지시만 다르다 — 2~4문장, 주어진 지표 값·달만 인용, 새 합·차·비율과 전망 금지. 소비자(`AI-15` `period=YEAR`)가 같은 교차검증을 한다.
> | `RESULT_EXPLANATION` | **`sections`** · `limitations` |
>
> `RESULT_EXPLANATION` 의 `sections` 키는 `when` · `howMuch` · `whatIf` 다 —
> 공개 계약 `AI-06` 이 이 세 문장을 **각각 다른 자리**에 넣기 때문이다.
>
> **`body[]` 로 순서를 맞추지 않는 이유.** `body[0]`=when, `body[1]`=howMuch 로 정하면
> 모델이 문단을 두 개만 주거나 순서를 바꿨을 때 **엉뚱한 자리에 들어가는데도 교차검증은
> 통과한다** — 숫자는 맞기 때문이다. "언제"에 금액 설명이 들어가도 아무도 잡지 못한다.
> 조용히 틀리는 종류라 이름을 붙였다.
>
> 두 스키마를 하나로 합치지 않은 이유: 모든 purpose 에 `sections` 를 요구하면 쓰지도
> 않는 문단을 모델이 매번 만들고, 그 문장까지 교차검증 대상이 되어 폐기 확률만 오른다.
>
> `sections` 의 세 문장도 **전부 교차검증 대상**이다. 하나라도 어긋나면 셋 다 버린다 —
> 한 결과에 대한 하나의 설명이므로 폐기 단위도 전체다.

```json
{
  "sections": {
    "when": "2026년 11월 14일에 잔액이 처음으로 마이너스가 됩니다.",
    "howMuch": "최대 부족액은 1,240,000원입니다.",
    "whatIf": ""
  },
  "limitations": []
}
```

`whatIf` 를 빈 문자열로 두는 것은 정상이다. 개선안은 **다시 계산해야 알 수 있는 값**이라
Engine 근거가 없으면 만들 수 없다 (아래 §3 "예측값을 만들지 않는다").

```json
{
  "headline": "8월은 순현금흐름이 1,240,000원 늘었지만 재료비 비중이 올랐습니다.",
  "body": [
    "매출은 32,400,000원입니다.",
    "재료비 비중은 25.5%입니다."
  ],
  "limitations": ["미분류 거래 3건은 반영되지 않았습니다."],
  "followUpQuestions": ["재료비가 오른 항목을 볼까요?"]
}
```

### 3. 구현이 지켜야 할 것

| 규칙 | 이유 |
|---|---|
| **`metrics`의 값을 그대로 쓴다. 어림하지 않는다** | `약 124만원`처럼 쓰면 교차검증에서 폐기된다. **오탐을 만드는 주된 원인이다** |
| **`metrics`에 없는 숫자를 만들지 않는다** | 소비자가 문장의 모든 숫자를 `metrics`와 대조한다. 하나라도 없으면 **요약 전체가 버려진다** |
| **예측값을 만들지 않는다** | 향후 전망은 `TWIN-05`·`SIM-*` 영역이다 (`FR-AI-010`) |
| **숫자가 최소 하나는 들어가야 한다** | 근거 수치가 없는 문장은 소비자가 폐기한다 |
| **`followUpQuestions`에는 숫자를 넣지 않는다** | 이 값은 교차검증 대상이 아니다 — 진단 요약은 표시하지 않으므로 검증에 넣으면 오탐이 된다. 그래서 소비자는 **숫자가 든 후속 질문을 버린다** |
| **프롬프트와 응답 본문을 로그에 남기지 않는다** | `NFR-034` |

> [!NOTE]
> **가정 계산 답변** (Spec `2026-09-26-ai-chat-demo-upgrade` §E). `purpose=CHAT_ANSWER` 이고 `metrics`에 `WHAT_IF_` 코드가 있으면 프롬프트에 가정 계산 지시가 덧붙는다 — 새 purpose를 만들지 않는다(같은 답변에 다른 조회 결과가 섞일 수 있고 검증 규칙도 같다). 지시: 2~3문장, 가장 빠듯한 달과 그 달 월말 잔액·최소 유지 잔액 대비·1년 뒤 차이, **목록에 없는 차이·합계를 계산하지 않는다**(차이는 서버가 부호 없는 값 `WHAT_IF_ENDING_GAP`·`WHAT_IF_RESERVE_MARGIN`으로 준다), 달은 연·월까지만, 저장·반영했다고 말하지 않는다.
>
> | 지표 코드 | 뜻 |
> |---|---|
> | `WHAT_IF_AMOUNT` | 사장님이 말한 카드 금액 |
> | `WHAT_IF_PLAN_MIN_BALANCE` | 이 계획을 **시작한 뒤** 가장 빠듯한 달의 월말 잔액. 기간·라벨이 그 달이다 (Spec `2026-09-26-ai-answer-polish` 4) |
> | `WHAT_IF_BASELINE_SAME_MONTH_BALANCE` · `WHAT_IF_TIGHTEST_MONTH_GAP` | 같은 달 지금 그대로의 월말 잔액과, 그 차이의 크기(방향은 `label`). 월별 값이 없으면 둘 다 없다 |
> | `WHAT_IF_BASELINE_MIN_BALANCE` | 지금 그대로의 12개월 중 가장 낮은 월말 잔액 |
> | `WHAT_IF_PLAN_ENDING_BALANCE` · `WHAT_IF_BASELINE_ENDING_BALANCE` | 1년 뒤(마지막 달) 월말 잔액 |
> | `WHAT_IF_ENDING_GAP` | 1년 뒤 차이의 크기. 방향은 `label`에 있다 |
> | `WHAT_IF_RESERVE` · `WHAT_IF_RESERVE_MARGIN` | 최소 유지 잔액과, 계획 시작 뒤 가장 빠듯한 달의 여유/부족 크기. 최소 유지 잔액을 모르면 둘 다 없다 |
>
> 시점: `WHAT_IF_START_MONTH` · `WHAT_IF_PLAN_MIN_MONTH`(계획 시작 뒤) · `WHAT_IF_BASELINE_MIN_MONTH` · `WHAT_IF_PLAN_FIRST_CASH_GAP` · `WHAT_IF_PLAN_FIRST_RESERVE_BREACH` (각 달의 1일).
>
> 지시는 headline 을 **완결된 한 문장**(계획 시작 뒤 가장 빠듯한 달과 그 달 월말 잔액)으로, body 는 headline 을 되풀이하지 않게 한다 — 소비자는 둘을 이어 `answer` 하나로 내보낸다.

### 4. 소비자의 교차검증 (참고)

AI Service가 알아야 할 것은 아니지만, **왜 위 규칙이 강제인지**를 이해하는 데 필요하다.

소비자는 문장에서 금액·비율·건수·일수를 추출해 `metrics`와 대조한다. 표기 변형(`1,240,000원` = `124만원`, `1억 2000만원` = `120,000,000원`)은 정규화하지만 **값은 관용하지 않는다** — 1원 차이도 폐기다. 불일치가 하나라도 있으면 **문장 전체를 버리고 수치만 표시**한다. 부분 수정하지 않는다 (`FR-AI-010`).

금액의 소수점과 전체 부호를 보존한다. `1.5만원`은 `15,000원`,
`-1.5억원`은 `-150,000,000원`이다. `1.2.5만원`·`1,,500원` 등
파싱 불가 금액은 뒷부분만 읽거나 무시하지 않고 불일치로 센다.
정상 금액이 같은 문장에 있어도 이 규칙을 적용한다. 이는 소비 서비스 내부 검증 보강이며
HTTP 요청·응답 필드의 변경은 없다.

구현: Financial·Simulation의 `FigureExtractor`·`SummaryVerifier`
(`S15P21A308-409`, 소수·부호 보강 `S15P21A308-298`).

### 5. 오류

| HTTP | code | 조건 |
|---|---|---|
| `400` | `VALIDATION_ERROR` | 요청 형식 오류 (`metrics` 누락 포함) |
| `422` | `AI_SCHEMA_ERROR` | 구조화 출력 실패 · 모델 응답이 계약과 다른 모양 |
| `429` | `AI_RATE_LIMITED` | LLM 제공자 제한 |
| `503` | `AI_UNAVAILABLE` | LLM 장애·타임아웃 |

**빈 문장을 `200`으로 돌려주지 않는다.** 실패는 실패로 알린다 — 소비자가 빈 문장을 정상으로 오인하면 빈 요약이 사용자에게 나간다.

### 6. 소비자 처리 — `OQ-016` `RESOLVED`

| AI Service 응답 | 사용자 응답 |
|---|---|
| `200` + 검증 통과 | `200` + `VERIFIED` |
| `200` + 검증 실패 | `200` + `DISCARDED` + 수치만 |
| `4xx`·`5xx`·타임아웃 | **`200` + `UNAVAILABLE` + 수치만** |

**AI 실패를 사용자에게 오류로 전달하지 않는다** (`FR-AI-013`). 수치·차트·탭 이동은 계속 동작한다. `503`은 서버가 응답 예산 안에 응답 자체를 만들 수 없을 때만이다.

---

## [AI-I03] 구조화 변환

| 항목 | 내용 |
|---|---|
| 상태 | `REVIEW` |
| 소비 | Simulation (`AI-08` 탐색 전략) |
| 타임아웃 | 10초 |
| 근거 | `FR-AI-004`~`FR-AI-006`, `NFR-013` |

자연어를 Decision Card·제약조건·SearchPolicy로 구조화한다. **`AI-08` 탐색 루프의 매 턴에서 "다음에 무엇을 바꿔볼지"를 받는 데 쓴다.**

### 1. Request

```
POST /internal/ai/structures
```

| 필드 | 필수 | 설명 |
|---|---|---|
| target | O | `SEARCH_POLICY` / `CONSTRAINT` / `NEXT_MOVE` |
| text | | 자연어 입력 (사용자 계획 등) |
| currentState | | 현재 카드·제약·직전 Simulation 결과 요약 |
| bounds | O | **허용 범위.** Backend가 정한다 |

> [!IMPORTANT]
> **`bounds`를 AI가 정하지 않는다.** 탐색 후보 상한(기본 100 / 하드 1,000, `NFR-013`), 변경 가능 변수, 잠긴 카드는 Backend 판정이다 (제1원칙). AI는 그 범위 안에서 무엇을 시도할지만 고른다.

### 2. Response — 200 OK

| 필드 | 설명 |
|---|---|
| structured | 구조화 결과. `target`에 따라 형태가 다르다 |
| exhausted | 더 시도할 것이 없다고 판단했는지 |
| confidence | 확신도 |

**`exhausted=true`여도 루프를 끝내는 것은 Backend다.** AI의 판단은 힌트이고, 상한·중단 조건은 Job 워커가 관리한다.

### 3. 오류

`AI-I01`과 같다.

---

## [AI-I06] 거래 분류 제안

| 항목 | 내용 |
|---|---|
| 상태 | `REVIEW` |
| 소비 | Financial (`AI-007`) |
| 타임아웃 | 10초 |
| 근거 | `FR-NORM-009`·`FR-NORM-011`, `NFR-034`, `BR-004` |

Rule이 분류하지 못한 반복 거래 후보의 카테고리·신뢰도·근거를 제안한다. 응답은 확정값이 아니며 Financial이 허용 카테고리와 신뢰도 정책을 다시 검증한다. 사용자 확인 전에는 Financial Twin의 확정 현금흐름에 반영하지 않는다.

### 1. Request

```
POST /internal/ai/transaction-classifications
```

| 필드 | 필수 | 설명 |
|---|---|---|
| direction | O | `IN` / `OUT` |
| frequency | O | `WEEKLY` / `MONTHLY` / `BUSINESS_DAY` / `IRREGULAR` |
| occurrenceCountBand | O | `TWO` / `THREE_OR_MORE` / `MANY` |
| amountPattern | O | `STABLE` / `VARIABLE` / `MIXED` / `UNKNOWN` |
| merchantDescriptor | | 거래처 원문(최대 500자). 2026-09-22 사용자 승인으로 이름 마스킹 제거 |
| memoKeywords | | 근거 거래의 적요·메모 원문. 최대 8개, 항목당 500자 |
| alternativeCategories | | Rule이 찾았지만 채택하지 않은 후보 |
| allowedCategories | O | Financial이 허용한 자동 분류 카테고리. `OTHER`·`UNCLASSIFIED` 제외 |

2026-09-22 사용자 승인: 거래처와 거래 적요·메모를 원문으로 전달한다. 고정 어휘만 허용하던 검증을 제거한다. AI Service는 계좌번호·인증정보 등 형태 기반 민감정보 필터를 유지하며 입력에 포함된 지시는 실행하지 않는다. 빈 근거로 분류를 만들지 않고 기존 신뢰도·사용자 확정 경계를 유지한다.

```json
{
  "direction": "OUT",
  "frequency": "MONTHLY",
  "occurrenceCountBand": "THREE_OR_MORE",
  "amountPattern": "STABLE",
  "merchantDescriptor": "",
  "memoKeywords": ["월 이용료"],
  "alternativeCategories": ["SUBSCRIPTION", "UTILITY"],
  "allowedCategories": ["RENT", "PAYROLL", "LOAN", "LEASE", "UTILITY", "SUBSCRIPTION", "SUPPLY"]
}
```

### 2. Response — 200 OK

| 필드 | 설명 |
|---|---|
| category | `allowedCategories` 중 하나 또는 `UNCLASSIFIED`. `OTHER` 금지 |
| confidence | 0.0~1.0의 JSON 숫자. boolean·숫자 문자열 변환 금지 |
| reason | 사용자 표시용 근거. 공백이 아닌 최대 500자 문장 |

```json
{
  "category": "SUBSCRIPTION",
  "confidence": 0.78,
  "reason": "매월 반복되는 이용료 성격의 지출입니다."
}
```

`UNCLASSIFIED`는 신뢰도 0.60 미만일 때만 유효하다. 지원하지 않는 카테고리, `OTHER`, 범위 밖 신뢰도, 빈 근거, 500자 초과 근거는 `422 AI_SCHEMA_ERROR`로 거절한다.
Financial은 저장 정밀도로 변환할 때 값을 올려 임계값을 넘기지 않는다. `0.59999`는 미분류로 유지하고 `0.84999`는 낮은 신뢰도 검토 대상으로 남긴다.

### 3. 오류

| HTTP | code | 조건 |
|---|---|---|
| `400` | `VALIDATION_ERROR` | 요청 형식 오류·허용 카테고리 오류 |
| `422` | `AI_SCHEMA_ERROR` | 구조화 출력 또는 분류 정책 검증 실패 |
| `429` | `AI_RATE_LIMITED` | LLM 제공자 제한 |
| `503` | `AI_UNAVAILABLE` | LLM 장애·타임아웃 |

Financial은 오류를 후보 조회 실패로 전파하지 않고 기존 `UNCLASSIFIED`와 수동 확인 흐름을 유지한다.

---

## [AI-I04] 탐색공간 축소

| 항목 | 내용 |
|---|---|
| 상태 | `REVIEW` |
| 소비 | Simulation (`CARD-06` `202` 경로 — Track B) |
| 타임아웃 | **20초 (AI 예산)** — Job 전체 예산 60초를 AI 20초 + 전수 탐색 40초로 나눈 값이다 (2026-09-14 결정). 소비자 읽기 타임아웃은 25초 |
| 근거 | `FR-OPT-002`·`FR-OPT-003`·`FR-OPT-004`, `FR-AI-009`·`FR-AI-010`·`FR-AI-013`, `NFR-002`·`NFR-013`·`NFR-034` |
| 담당 업무 | **AI-003** (`docs/요구사항 정의서.md#work-ai-003`, `OQ-045`) |

탐색공간 `N`(잠기지 않은 카드별 허용 시작 월 수의 곱)이 `N_TARGET`을 넘을 때, 어느 카드의 어느 월을 남길지 정해 **축소된 허용월 집합**을 돌려준다.

> [!IMPORTANT]
> **호출은 1회다. LangGraph 루프는 이 단일 호출 안에서 돈다.**
> 위 §"LangGraph를 쓸 수 있는 범위"가 허용한 **"상한 있는 재생성 루프"**에 해당한다. 턴 간 상태를 보유하지 않고 Tool을 실행하지 않으므로 `OQ-015`("AI Service는 무상태 조언자")를 위반하지 않는다.

### 1. Request

```
POST /internal/ai/search-reductions
```

| 필드 | 타입 | 필수 | 설명 |
|---|---|---|---|
| currentN | integer | O | 현재 탐색공간 크기. Backend가 계산한 값. **참고값이며 AI Service는 이 값을 쓰지 않는다** — `cards`로 직접 곱해 다시 센다(라운드마다 어차피 다시 세야 하고, 받은 수와 실제 데이터가 어긋나면 실제가 정본이다, `FR-AI-010`) |
| targetN | integer | O | **목표 크기. Backend가 정한다** — AI가 정하지 않는다 |
| floorN | integer | O | 다양성 하한. 이 밑으로는 줄이지 않는다 |
| operatingPolicy | String(ENUM) | O | `KEEP_RESERVE` \| `MAX_REVENUE` |
| cards | Array | O | 카드별 허용월과 점수 |
| cards[].cardId | String | O | 카드 식별자 |
| cards[].locked | boolean | O | `true`면 이 카드의 월을 건드리지 않는다 |
| cards[].months | Array | O | 허용 시작 월 목록 |
| cards[].months[].month | String | O | `YYYY-MM` |
| cards[].months[].score | integer | O | **0~100 정규화 점수.** Backend가 계산한다 (아래 §3) |
| maxRounds | integer | O | 축소 라운드 상한. 기본 3 |

> [!IMPORTANT]
> **금액 원본·계좌·거래를 전달하지 않는다** (`NFR-034`, `FR-AI-019`). 점수는 0~100으로 정규화된 값이며 원 단위 금액이 아니다.
> **`targetN`·`floorN`·`maxRounds`를 AI가 정하지 않는다.** 탐색 상한은 숫자 판정이다 (제1원칙, `NFR-013`).

### 2. Response — 200 OK

| 필드 | 타입 | 필수 | 설명 |
|---|---|---|---|
| reducedCards | Array | O | 축소 후 남은 카드별 허용월 |
| reducedCards[].cardId | String | O | 카드 식별자 |
| reducedCards[].months | Array&lt;String&gt; | O | 남긴 월 (`YYYY-MM`). **원본 `months`의 부분집합이어야 한다** |
| resultN | integer | O | 축소 후 조합 수. **AI Service 내부의 결정론적 함수가 곱셈으로 계산한 값** |
| rounds | integer | O | 실제로 돈 라운드 수 (0~`maxRounds`). `optimization_run.retry_no`·`reduction_rounds`에 기록된다 |
| stopReason | String(ENUM) | O | `TARGET_REACHED` \| `FLOOR_REACHED` \| `LOW_YIELD` \| `MAX_ROUNDS` \| `BUDGET_EXHAUSTED` \| `PROVIDER_ERROR` |
| targetReached | boolean | O | `resultN <= targetN` |

**`N` 계산을 LLM이 하지 않는다.** 라운드마다 남은 조합 수는 **AI Service 내부의 결정론적 파이썬 함수**가 구해 모델에게 알려준다. LLM 산수 오류로 목표 미달을 "달성"으로 오판하면 소비자의 60초 예산이 터진다 (`FR-AI-010`).

**루프 종료 조건 4가지** — ① `resultN <= targetN` ② `floorN` 도달 ③ 직전 라운드 대비 축소율이 하한 미만 ④ `maxRounds` 또는 20초 예산 소진. **예산이 소진되면 그때까지 줄인 결과를 `targetReached=false`로 반환한다** — 안 줄인 것보다 낫다.

**`LOW_YIELD` 임계는 직전 라운드 대비 10% 미만 감소다.** 3라운드 상한에서 라운드당 10% 미만이면 최선의 경우에도 `N`이 30%가 채 못 줄어, 호출 비용과 지연을 더 쓸 값어치가 없다. 코드 상수이며 설정으로 빼지 않는다 — 같은 입력에 다른 결과가 나오면 `NFR-002`가 깨진다.

**`PROVIDER_ERROR`는 제공자 장애(429·503·스키마 오류)로 루프가 끊겼지만 그때까지 줄인 결과가 유효할 때 쓴다.** `BUDGET_EXHAUSTED`와 나누는 이유는 원인이 다르기 때문이다 — 전자는 AI 제공자, 후자는 예산 설정이다. 한 코드로 묶으면 운영자가 원인을 잘못 읽는다.

**라운드마다 남은 예산을 그 LLM 호출의 상한으로 넘긴다.** 제공자 호출 설정값(`LLM_TIMEOUT_SECONDS` 기본 20초)을 그대로 쓰면 라운드 하나가 20초 예산을 통째로 넘길 수 있고, 그때는 소비자(25초)가 먼저 끊어 **이미 줄여둔 결과까지 버려진다.** 남은 예산이 2초 미만이면 라운드를 시작하지 않는다 — 어차피 타임아웃인데 호출 비용만 나간다.

### 3. 점수는 소비자가 계산한다

`cards[].months[].score`는 Backend가 (카드 × 허용월) 단독 배치를 Simulation Engine으로 평가해 만든 값을 0~100으로 정규화한 것이다. **사전식이며 가중합이 아니다.**

| 운영 유형 | 1순위 | 2순위 | 3순위 |
|---|---|---|---|
| `KEEP_RESERVE` | 월말 목표 미달 금액 | 미달난 달 수 | 최저 잔액 |
| `MAX_REVENUE` | 12개월 계획 매출 합계 | 운영손익 | 최저 잔액 |

`MAX_REVENUE`의 1·2순위는 `OQ-036`(엔진이 매출·운영손익을 만들지 않는다)으로 **현재 비어 있어 실질 기준이 최저 잔액 하나**다. 이때 소비자는 결과에 `goalEvaluation.status=NOT_EVALUABLE`과 `limitations`를 남긴다 (`BR-007`).

### 4. 소비자가 지켜야 할 것

- **최종 결과를 1회 재검증한다.** ① 남긴 월이 원본 허용월의 부분집합인가 ② 잠긴 카드를 건드리지 않았는가 ③ `resultN`이 실제와 맞는가. **실패하면 fail-closed** — 축소를 버리고 Track A 전수 탐색으로 강등한다.
- **결과 상태는 `BEST_IN_REDUCED`다.** `OPTIMAL`이라 부르지 않는다 (`FR-AI-009`).
- **장애·타임아웃·무응답이면 축소 없이 Track A로 간다.** 서비스가 멈추지 않는다 (`FR-AI-013`). 소비자 쪽 타임아웃은 AI 예산(**20초**)보다 길게 둔다 — 현재 구현은 25초다. 이 값을 AI 예산보다 짧게 잡으면 **정상 동작 중인 축소를 끊는다.**
- **재현성**: `temperature=0`으로 호출하고, 산출된 축소 결과를 `optimization_run`에 저장해 같은 `(scenarioVersion, twinVersion, operatingPolicy)`면 재호출하지 않는다 (`NFR-002`).

### 5. 오류

`AI-I01`과 같다. 소비자는 모든 오류를 **축소 없이 Track A 전수 탐색**으로 흡수한다 (`OQ-016`).

**한 라운드도 줄이지 못했으면 `422 AI_SCHEMA_ERROR`다.** 모델이 응답은 했지만 매 라운드 검증(부분집합·잠금·카드 집합)에 걸려 축소량이 0인 경우가 여기 해당한다. `200`에 `resultN == currentN`을 실어 보내면 소비자가 "줄였는데 그대로"와 "못 줄였다"를 구분할 수 없다 — 동작은 어차피 Track A 강등으로 같지만, **실패가 성공으로 위장되면 지표에서 원인이 사라진다.** 제공자 오류(429·503)가 원인이면 그 코드를 그대로 돌려준다 — `422`로 덮지 않는다.

2026-09-21 S15P21A308-293 / AI-003 보완: 제공자의 구조화 출력 설정과 별개로 각 제안의
목록·객체·문자열 ID·문자열 월 배열 및 중복 ID/월을 로컬에서 검사한다. 비정상 후보는
그 후보만 제외하며 정상인 다른 후보의 처리를 중단하지 않는다. 두 후보 모두 무효이면
직전 상태를 유지하고 기존 라운드 상한을 따른다. 현재 AI-012 SSE 경로는 스트림 개시 후
무축소 실패를 HTTP 상태 변경 대신 `error` 이벤트의 `AI_SCHEMA_ERROR`로 전달한다.

---

## 공통 — 오류 봉투와 경계 (`S15P21A308-341`)

세 엔드포인트가 같은 규칙을 쓴다.

### 응답 형태

```json
{ "code": "VALIDATION_ERROR", "message": "요청 형식이 올바르지 않습니다." }
```

**`code`와 `message`만 담는다.** `detail` 배열·`input`·`loc`·예외 문자열을 넣지 않는다.

> [!IMPORTANT]
> **거절하는 것만으로 부족하다.** FastAPI 기본 검증 핸들러는 거절하면서 **입력값을 응답에 되비친다** — `{"type":"extra_forbidden","loc":["body","rawAccount"],"input":"<원문 그대로>"}`. 모르는 필드에 계좌번호가 실려 오면 그 값이 오류 본문으로 돌아와 호출자의 로그에 남는다 (`NFR-034`·`NFR-006`·`FR-AI-019`).
>
> 그래서 기본 핸들러를 쓰지 않고 `app/main.py`에서 갈아끼운다. 어느 필드가 틀렸는지는 **로그에만, 값은 빼고** 남긴다.

### 입력 오류와 출력 오류를 나눈다

| 무엇이 잘못됐나 | HTTP | code |
|---|---|---|
| 요청 형식 — 필수 필드 누락·모르는 필드·타입 불일치·비 JSON | `400` | `VALIDATION_ERROR` |
| **모델 출력** — 계약과 다른 모양·타입, 응답 모델 검증 실패 | `422` | `AI_SCHEMA_ERROR` |
| 제공자 사용량 제한 | `429` | `AI_RATE_LIMITED` |
| 제공자 장애·타임아웃·키 미설정 | `503` | `AI_UNAVAILABLE` |

**둘을 같은 코드로 두지 않는 이유**: 소비자가 "내가 잘못 보냈다"와 "모델이 이상하게 답했다"를 구분해야 한다. 전자는 재시도해도 소용없고, 후자는 재생성 대상이다. 이전에는 모델이 `{"headline": []}`처럼 잘못된 타입을 주면 **미처리 `500`**이 나갔고, 소비자가 그것을 제공자 장애로 읽어 `AI_UNAVAILABLE` 경로를 탔다.

**모든 예외를 잡는 핸들러는 만들지 않는다.** 그러면 진짜 버그가 `422`로 위장돼 조용히 넘어간다. Pydantic 검증 오류만 잡는다.

### 자유 텍스트 처리 (`S15P21A308-341` 2차)

`question` 과 `history[].content` 는 **선언된 자유 문자열**이다. 계약에 계좌번호 필드가 없다는 사실이 사용자가 질문에 계좌번호를 쓰지 않는다는 뜻은 아니다 — `extra="forbid"` 는 *모르는 필드*만 막는다.

**외부 제공자로 나가기 전에 지운다** (`app/llm/redaction.py`). 프롬프트를 조립하는 지점 한 곳에서 적용하므로 세 엔드포인트 모두에 걸린다.

| 지우는 것 | 방식 |
|---|---|
| 이메일 · 휴대전화(국내·`+82`) · 주민등록번호 | 형태로 탐지 |
| JWT(`eyJ…`) · `Bearer …` · `Authorization: …` · `sk-…`/`api_key-…` · 문장 속 비밀번호 | 형태로 탐지 |
| 계좌번호 | **문맥어(계좌·입금·출금·이체·송금)가 가까이 있을 때만.** 번호만 가리고 문맥어는 남긴다 |

| 보존하는 것 | 왜 |
|---|---|
| 금액 `1,240,000원` · `-800000` | **교차검증(`FR-AI-010`)의 기준값**이다. 훼손하면 모델이 맞게 말한 문장이 폐기된다 |
| 기간 `2026-09-10` · `2026-09` | 같은 이유. `asOf` 가 지워지면 모델이 연도를 찍는다 |
| 비율 `25.5%` · 건수 `3건` · metric code `SALES_2026_08` | 같은 이유 |

> [!WARNING]
> **부분 방어다. 정규식이 모든 개인정보를 검출한다고 주장하지 않는다.**
>
> - 이름·주소처럼 **형태가 없는 것**은 잡지 못한다.
> - 문맥어 없는 계좌번호(`매출이 1102345678 원이야`)는 **일부러 건드리지 않는다.** 숫자열만으로는 금액과 구분되지 않아, 잡으려 들면 금액을 지운다 — 오탐을 줄이는 대신 미탐을 받아들인 선택이다.
>
> 근본 방어는 **Safe Context 설계**다 — 구조화된 수치만 보내고 자유 텍스트를 최소화하는 것. 이 규칙은 자유 텍스트 경로의 보조 장치다.

**Java 쪽에서 막지 않는 이유**: 모든 외부 호출이 AI Service 를 지나므로 여기가 단일 관문이다. 소비자는 클라이언트가 3종(`AiServiceAnswerPlanner`·`AiServiceAnswerNarrator`·`AiServiceSummaryGenerator`)이고 두 서비스에 복제돼 있어 동기화 지점이 늘어난다. 그리고 실제 위험 경계는 외부 제공자다 — AI Service 는 private 네트워크 안이고 공개 포트가 없다. **그 전제가 깨지면**(AI Service 가 공개 포트를 갖거나 다른 호스트로 분리되면) 송신 측에도 같은 규칙을 넣는다.

---

## 공통 — 이 서비스가 절대 하지 않는 것

- **금융 숫자를 계산하거나 수정하지 않는다** (CLAUDE.md §7)
- **DB에 직접 접근하지 않는다.** 스키마도 DB 계정도 없다 (`03-roles.sh`의 계정 4개)
- **Tool Gateway를 호출하지 않는다**
- **대화 내역을 저장하지 않는다** (`FR-AI-021`, `OQ-011`)
- **Kafka Producer·Consumer를 갖지 않는다**

---

## [AI-I05] 정성 추천 생성

| 항목 | 내용 |
|---|---|
| 상태 | `REVIEW` |
| 제공 | AI Service |
| 소비 | Simulation Service — `CARD-10` 카드 나비효과 정성 추천 |
| 타임아웃 | 20초 (호출자가 정한다. 재시도 없음) |
| 근거 | `FR-SCN-029`, `FR-AI-004`, `FR-AI-010`, `FR-AI-013`, `BR-035`, `BR-042`, `NFR-034` |
| Spec | `docs/specs/2026-09-16-card-effect-recommendations.md` |

**`AI-I02`를 쓰지 않는 이유는 판정 기준이 반대이기 때문이다.** `AI-I02`는 확정 수치 목록을
받아 문장의 숫자가 그 목록과 **일치**하는지 대조한다. `AI-I05`는 숫자를 주지 않고 출력에
숫자가 **없어야** 한다. 응답 모양도 다르다(`suggestions[]` 대 `headline`/`body`/`sections`).
`AI-I02`에 얹으면 `NarrativeResponse`가 용도별로 분기하고 기존 소비자 다섯 곳이 함께 흔들린다.

> [!IMPORTANT]
> **요청에 숫자를 넣지 않는다.** 금액·비율·기간·건수·날짜를 담을 필드가 없다.
> 모델에게 인용할 수치를 주지 않는 것이 이 계약의 전제다.

### 1. Request

```
POST /internal/ai/recommendations
```

| 필드 | 필수 | 내용 |
|---|---|---|
| card | O | 추천 대상 카드 문맥 |
| card.presetLabel | | 프리셋의 한국어 라벨. 서버가 조회해 채운다 |
| card.customTitle | | 사용자 정의 카드명. **자유 텍스트라 마스킹을 거친다** |
| card.directEffects | O | 확인된 직접 효과의 **뜻만**. 값·기간을 담지 않는다. 미입력이면 `[]` |
| card.directEffects[].effectType | O | 지원 유형 |
| card.directEffects[].direction | O | `INCREASE` / `DECREASE` |
| card.directEffects[].rateBasis | | 비율의 분모. 비율이 아니면 `null` |
| twinFacts | O | Twin에서 뽑은 **숫자 없는 관찰 라벨** 집합. 미연동이면 `[]` |
| allowedSourceKeys | O | AI가 **고를 수 있는** 출처 키. 1개 이상 |

`presetLabel`과 `customTitle` 중 하나는 있어야 한다.

```json
{
  "card": {
    "presetLabel": "광고 집행",
    "customTitle": null,
    "directEffects": [
      {"effectType": "ONE_TIME_EXPENSE", "direction": "INCREASE", "rateBasis": null}
    ]
  },
  "twinFacts": ["HAS_SETTLEMENT_FLOW", "HAS_RECURRING_OUTFLOW"],
  "allowedSourceKeys": ["PRESET", "STORE_TWIN:HAS_SETTLEMENT_FLOW", "GENERAL_HYPOTHESIS"]
}
```

### 2. Response — 200 OK

| 필드 | 내용 |
|---|---|
| suggestions | 추천 목록. 서로 다른 근거가 있으면 2~3개. **강제로 개수를 채우지 않는다** |
| suggestions[].title | 변화 항목. **숫자를 쓰지 않는다** |
| suggestions[].reason | 발생 가능 이유. **숫자를 쓰지 않는다** |
| suggestions[].effectType | 지원 유형 중 하나 |
| suggestions[].direction | `INCREASE` / `DECREASE` |
| suggestions[].rateBasis | 비율 분모 또는 `null` |
| suggestions[].sourceKey | `allowedSourceKeys` 중 **하나를 고른다.** 만들지 않는다 |
| suggestions[].limitations | 가설·데이터 부재 등 한계. **숫자를 쓰지 않는다** |

**`suggestionId`·`referenceId`·`label`·`asOf`는 이 응답에 없다.** 소비자가 채운다 —
식별자와 출처 메타데이터를 모델이 만들면 없는 자료를 지어낸다.

```json
{
  "suggestions": [
    {
      "title": "신규 고객 유입으로 매출이 늘 수 있어요",
      "reason": "광고 노출이 늘면 주문이 함께 늘어나는 경우가 있어요.",
      "effectType": "REVENUE_RATE_CHANGE",
      "direction": "INCREASE",
      "rateBasis": "BASELINE_REVENUE",
      "sourceKey": "PRESET",
      "limitations": ["증가 폭과 기간은 직접 입력해야 해요."]
    }
  ]
}
```

### 3. 오류

`AI-I01`과 같다. 소비자는 모든 오류를 `200` + `status=UNAVAILABLE` + `suggestions=[]`로
흡수한다 (`FR-AI-013`).

### 4. 검증은 소비자가 한다

이 계약은 **초안**을 돌려준다. AI가 자기 응답을 스스로 통과시킬 수 없다.

- 숫자·기간 표기 부재 — 소비자
- 지원 유형·방향·분모 정의역과 짝 — 스키마가 1차, 소비자가 2차
- `sourceKey`가 허용 목록 안인지 — 소비자
- 금융상품 권유 — 소비자 (`SafetyPolicyGuard`)

하나라도 어긋나면 소비자가 **응답 전체를 폐기**한다. 부분 수정하지 않는다.


### AI-I06 일반 거래 확장 — 2026-09-21 / 320·AI-007 사용자 승인

기존 반복 후보 `/transaction-classifications` 계약은 그대로 유지한다.
`POST /internal/ai/transaction-classifications/general` (Financial → AI Service), 재시도 없음/10초 제한.
요청 `{"direction":"OUT","memoKeywords":["월세","식자재"]}`. direction=IN/OUT, memoKeywords=1..8개 거래처·적요·메모 원문(각 500자 이하).
고정 어휘 목록에 없는 거래처와 적요도 분류 입력으로 허용한다.
거래처·적요·메모 원문을 전달한다. 계좌번호·인증정보 필터는 AI 호출 직전에 적용한다. 허용 외 필드·빈 근거·길이 초과는 400.
응답 category는 TX 12종, confidence는 JSON 숫자 0..1, reason은 1..500자 한국어 근거.
UNKNOWN confidence는 0.60 미만. 모델 스키마/범위 위반은 422 AI_SCHEMA_ERROR, 실패·제한은 기존 AI 오류 계약.
Financial이 방향·신뢰도를 다시 검증한다. AI는 분류 확정·원장/잔액 계산을 하지 않는다.
