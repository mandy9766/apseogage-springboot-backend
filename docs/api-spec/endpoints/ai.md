# AI·설명 API

> ID 접두사: `AI` · 등록 15건 · 기준 버전: v1.5

AI 설명, AI CFO, 근거 기반 질의응답 계약을 관리한다. 공통 인증·오류·날짜·금액 규칙은 [API 공통 규약](../common.md)을 따른다.

| ID | API 이름 | Method | Path | 상태 | 담당자 |
| --- | --- | --- | --- | --- | --- |
| `AI-01` | 자연어 → 카드 구조화 | `POST` | `/businesses/{businessId}/ai/decision-drafts` | `DEPRECATED` | 박상은 |
| `AI-02` | 구조화 결과 조회 | `GET` | `/businesses/{businessId}/ai/decision-drafts/{draftId}` | `DEPRECATED` | 박상은 |
| `AI-03` | 확인 질문 응답 | `POST` | `/businesses/{businessId}/ai/decision-drafts/{draftId}/answers` | `DEPRECATED` | 박상은 |
| `AI-04` | 구조화 결과 승인 | `POST` | `/businesses/{businessId}/ai/decision-drafts/{draftId}/approve` | `DEPRECATED` | 박상은 |
| `AI-05` | 구조화 결과 취소 | `DELETE` | `/businesses/{businessId}/ai/decision-drafts/{draftId}` | `DEPRECATED` | 박상은 |
| `AI-06` | 시뮬레이션 결과 설명 | `GET` | `/businesses/{businessId}/stores/{storeId}/simulation-results/{resultId}/explanation` | `REVIEW` | 고대영 |
| `AI-07` | 이상변화 상세 설명 | `GET` | `/businesses/{businessId}/alerts/{alertId}/explanation` | `REVIEW` | 고대영 |
| `AI-08` | AI CFO Agent 실행 | `POST` | `/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}/ai-cfo/runs` | `REVIEW` | 최태선 |
| `AI-09` | AI CFO Agent 결과 조회 | `GET` | `/businesses/{businessId}/stores/{storeId}/ai-cfo/runs/{runId}` | `REVIEW` | 최태선 |
| `AI-10` | AI 질의 대화 생성 | `POST` | `/businesses/{businessId}/stores/{storeId}/ai/conversations` | `DEPRECATED` | 고대영 |
| `AI-11` | AI 질문 전송 | `POST` | `/businesses/{businessId}/stores/{storeId}/ai/questions` | `REVIEW` | 고대영 |
| `AI-12` | AI 대화 상세·메시지 조회 | `GET` | `/businesses/{businessId}/stores/{storeId}/ai/conversations/{conversationId}` | `DEPRECATED` | 고대영 |
| `AI-13` | AI 대화 목록 조회 | `GET` | `/businesses/{businessId}/stores/{storeId}/ai/conversations` | `DEPRECATED` | 고대영 |
| `AI-14` | AI 질의 가능 범위 조회 | `GET` | `/businesses/{businessId}/stores/{storeId}/ai/context` | `REVIEW` | 고대영 |
| `AI-15` | 내 가게 진단 요약 리포트 | `GET` | `/businesses/{businessId}/stores/{storeId}/diagnostics/summary` | `REVIEW` | 고대영 |

## 상세 명세

> [!WARNING]
> 상태: `DEPRECATED` · 담당자: 박상은
> v1.5에서는 자연어 카드 구조화 또는 역산 흐름을 구현하지 않는다. 신규 호출을 금지하고 카드 직접 입력 또는 Engine 기반 개선안 탐색을 사용한다.

## [AI-01] 자연어 → 카드 구조화

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | AI |
| 소유 스키마 | 없음 (financial · simulation 읽기 전용) |
| 요구사항 | 없음 — v1.5에서 폐기된 자연어 카드 생성 계약의 이력만 보존 |
| 관련 이벤트 | 없음 |

사용자의 자연어 계획을 Decision Card와 제약조건으로 변환합니다. 정보가 부족하면 임의 값을 만들지 않고 필요한 필드만 질문합니다. 승인 전까지 시나리오에 반영되지 않습니다.

---

### 1. Request

```
POST /api/v1/businesses/{businessId}/ai/decision-drafts
```

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `businessId` | 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |

#### Header

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `Authorization` | 액세스 토큰 | String | O | `Bearer eyJhbGciOi...` |
| `Idempotency-Key` | 중복 실행 방지 | String(UUID) | O | `4e2b8c1a-7f3d-4b21-9c8e-1a2b3c4d5e6f` |
| `Content-Type` | 요청 본문 형식 | String | O | `application/json` |
| `X-Request-Id` | 요청 추적 ID. 없으면 서버 생성 | String | X | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| utterance | 자연어 입력 (1~500자) | String | O | `10월에는 직원 한 명을 꼭 채용하고...` |
| scenarioId | 편집 중 시나리오. 지정 시 기존 카드 문맥 반영 | String | X | `scn_01JG2` |
| mode | 처리 방식. `CREATE_CARDS` \| `EDIT_CARDS` | String(ENUM) | X | `CREATE_CARDS` |

```json
{
  "utterance": "10월에는 직원 한 명을 꼭 채용하고 머신은 올해 안에 사고 싶어. 대출은 받고 싶지 않아.",
  "scenarioId": "scn_01JG2",
  "mode": "CREATE_CARDS"
}
```

### 2. Response — 200 OK

#### Header

| key | 설명 | 예시 |
| --- | --- | --- |
| `X-Request-Id` | 요청 추적 ID | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| draftId | 구조화 결과 ID (24시간 유효) | String | O | `drf_01JJ1` |
| status | 승인 가능 여부. `NEEDS_CONFIRMATION` \| `READY_TO_APPROVE` | String(ENUM) | O | `NEEDS_CONFIRMATION` |
| cards | 생성된 카드 초안 | Array | O | `[{}]` |
| cards[].tempCardId | 임시 카드 ID | String | O | `tmp_1` |
| cards[].kind | 카드 종류. `DECISION` \| `SHOCK` | String(ENUM) | O | `DECISION` |
| cards[].actionType | 카드 유형. DecisionActionType \| ShockActionType | String(ENUM) | O | `HIRE_STAFF` |
| cards[].title | 표시명 | String | O | `직원 1명 채용` |
| cards[].fields | 추출된 값 | Object | O | `{}` |
| cards[].missingFields | 누락 필수값 | Array | O | `["monthlySalary"]` |
| cards[].source | 값의 출처. `AI_INTERPRETED` | String(ENUM) | O | `AI_INTERPRETED` |
| cards[].evidenceSpan | 원문 근거 구간. 출처 없는 값 생성 방지 | String | O | `10월에는 직원 한 명을 꼭 채용` |
| searchPolicy.hardConstraints | 고정 조건 | Array | O | `[{}]` |
| searchPolicy.searchableVariables | 탐색 변수와 허용값 | Array | O | `[{}]` |
| searchPolicy.excludedOptions | 배제 수단 | Array | O | `[{ "type": "NEW_LOAN" }]` |
| questions | 확인 질문. 이미 확인된 값은 다시 묻지 않음 | Array | O | `[{}]` |
| questions[].questionId | 질문 ID | String | O | `q1` |
| questions[].field | 대상 필드 | String | O | `monthlySalary` |
| questions[].label | 질문 문구 | String | O | `채용할 직원의 월 급여는 얼마인가요?` |
| questions[].inputType | 입력 형식. `AMOUNT` \| `DATE` \| `NUMBER` \| `TEXT` \| `SELECT` | String(ENUM) | O | `AMOUNT` |
| schemaVersion | 승인된 Schema 버전 | String | O | `decision-card-v1` |

```json
{
  "draftId": "drf_01JJ1",
  "status": "NEEDS_CONFIRMATION",
  "cards": [
    {
      "tempCardId": "tmp_1",
      "kind": "DECISION",
      "actionType": "HIRE_STAFF",
      "title": "직원 1명 채용",
      "fields": { "headcount": 1, "startAt": "2026-10-01" },
      "missingFields": ["monthlySalary"],
      "source": "AI_INTERPRETED",
      "evidenceSpan": "10월에는 직원 한 명을 꼭 채용"
    },
    {
      "tempCardId": "tmp_2",
      "kind": "DECISION",
      "actionType": "EQUIPMENT_PURCHASE",
      "title": "커피머신 구매",
      "fields": {},
      "missingFields": ["price", "startAt"],
      "source": "AI_INTERPRETED",
      "evidenceSpan": "머신은 올해 안에 사고 싶어"
    }
  ],
  "searchPolicy": {
    "hardConstraints": [
      { "type": "FIXED_CARD_DATE", "tempCardId": "tmp_1", "value": "2026-10-01", "evidenceSpan": "10월에는 ... 꼭" }
    ],
    "searchableVariables": [
      { "tempCardId": "tmp_2", "field": "startAt", "allowedValues": ["2026-10-01", "2026-11-01", "2026-12-01"] }
    ],
    "preferences": [],
    "excludedOptions": [{ "type": "NEW_LOAN", "evidenceSpan": "대출은 받고 싶지 않아" }]
  },
  "questions": [
    { "questionId": "q1", "tempCardId": "tmp_1", "field": "monthlySalary", "label": "채용할 직원의 월 급여는 얼마인가요?", "inputType": "AMOUNT", "required": true },
    { "questionId": "q2", "tempCardId": "tmp_2", "field": "price", "label": "커피머신 예상 구매가는 얼마인가요?", "inputType": "AMOUNT", "required": true }
  ],
  "schemaVersion": "decision-card-v1",
  "createdAt": "2026-09-05T11:30:00+09:00"
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 구조화 성공 |
| 400 | `VALIDATION_ERROR` · 빈 문자열, 500자 초과 |
| 422 | `AI_INTENT_NOT_RECOGNIZED` · 사업 계획으로 해석 불가. 직접 카드 추가 안내 |
| 502 | `AI_SCHEMA_ERROR` · Schema 검증 2회 실패 → 수동 편집 전환 |
| 503 | `AI_UNAVAILABLE` · AI 장애. 카드 직접 편집·Simulation 경로는 그대로 사용 가능 |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 400,
  "code": "VALIDATION_ERROR",
  "message": "빈 문자열, 500자 초과",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
POST /ai/decision-drafts
→ 200

POST /ai/decision-drafts/{draftId}/answers
→ [AI-03] 확인 질문 응답

POST /ai/decision-drafts/{draftId}/approve
→ [AI-04] 구조화 결과 승인
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 시각은 offset 포함(`+09:00`). 없으면 클라이언트가 자기 타임존으로 해석한다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 동일 `Idempotency-Key` 재요청은 새 자원을 만들지 않는다 | [API 공통 규약](../common.md#9-비동기-처리-202--job-폴링) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  구조화 성공 → `200`
- [ ]  빈 문자열, 500자 초과 → `400` `VALIDATION_ERROR`
- [ ]  사업 계획으로 해석 불가. 직접 카드 추가 안내 → `422` `AI_INTENT_NOT_RECOGNIZED`
- [ ]  Schema 검증 2회 실패 → 수동 편집 전환 → `502` `AI_SCHEMA_ERROR`
- [ ]  AI 장애. 카드 직접 편집·Simulation 경로는 그대로 사용 가능 → `503` `AI_UNAVAILABLE`
- [ ]  동일 `Idempotency-Key` 재요청 → 자원이 1개
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

---

> [!WARNING]
> 상태: `DEPRECATED` · 담당자: 박상은
> v1.5에서는 자연어 카드 구조화 또는 역산 흐름을 구현하지 않는다. 신규 호출을 금지하고 카드 직접 입력 또는 Engine 기반 개선안 탐색을 사용한다.

## [AI-02] 구조화 결과 조회

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | AI |
| 소유 스키마 | 없음 (financial · simulation 읽기 전용) |
| 요구사항 | 없음 — v1.5에서 폐기된 자연어 카드 생성 계약의 이력만 보존 |
| 관련 이벤트 | 없음 |

구조화 결과를 다시 조회합니다. 실행 전 사용자에게 카드 · 고정 · 탐색 · 선호 · 제외 조건을 보여주는 화면에 사용합니다.

---

### 1. Request

```
GET /api/v1/businesses/{businessId}/ai/decision-drafts/{draftId}
```

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `businessId` | 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |
| `draftId` | AI 구조화 결과 ID | String | O | `drf_01JJ1M7XKPZ9WY2RTBCDEF` |

#### Header

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `Authorization` | 액세스 토큰 | String | O | `Bearer eyJhbGciOi...` |
| `X-Request-Id` | 요청 추적 ID. 없으면 서버 생성 | String | X | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

---

### 2. Response — 200 OK

#### Header

| key | 설명 | 예시 |
| --- | --- | --- |
| `X-Request-Id` | 요청 추적 ID | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| draftId | 구조화 결과 ID | String | O | `drf_01JJ1` |
| status | 승인 가능 여부. `NEEDS_CONFIRMATION` \| `READY_TO_APPROVE` | String(ENUM) | O | `NEEDS_CONFIRMATION` |
| cards | 카드 초안 목록 | Array | O | `[{}]` |
| cards[].tempCardId | 임시 카드 ID | String | O | `tmp_1` |
| cards[].kind | 카드 종류. `DECISION` \| `SHOCK` | String(ENUM) | O | `DECISION` |
| cards[].fields | 추출된 값 | Object | O | `{}` |
| cards[].missingFields | 누락 필수값 | Array | O | `["monthlySalary"]` |
| cards[].evidenceSpan | 원문 근거 구간 | String | O | `10월에는 직원 한 명을 꼭 채용` |
| searchPolicy.hardConstraints | 고정 조건 | Array | O | `[{}]` |
| searchPolicy.searchableVariables | 탐색 변수와 허용값 | Array | O | `[{}]` |
| searchPolicy.excludedOptions | 배제 수단 | Array | O | `[{}]` |
| questions | 확인 질문 | Array | O | `[{}]` |
| questions[].label | 질문 문구 | String | O | `채용할 직원의 월 급여는 얼마인가요?` |
| questions[].inputType | 입력 형식. `AMOUNT` \| `DATE` \| `NUMBER` \| `TEXT` \| `SELECT` | String(ENUM) | O | `AMOUNT` |
| schemaVersion | 승인된 Schema 버전 | String | O | `decision-card-v1` |

```json
{
  "draftId": "drf_01JJ1",
  "status": "NEEDS_CONFIRMATION",
  "cards": [
    {
      "tempCardId": "tmp_1",
      "kind": "DECISION",
      "actionType": "HIRE_STAFF",
      "title": "직원 1명 채용",
      "fields": { "headcount": 1, "startAt": "2026-10-01" },
      "missingFields": ["monthlySalary"],
      "source": "AI_INTERPRETED",
      "evidenceSpan": "10월에는 직원 한 명을 꼭 채용"
    }
  ],
  "searchPolicy": {
    "hardConstraints": [{ "type": "FIXED_CARD_DATE", "tempCardId": "tmp_1", "value": "2026-10-01" }],
    "searchableVariables": [{ "tempCardId": "tmp_2", "field": "startAt", "allowedValues": ["2026-10-01", "2026-11-01", "2026-12-01"] }],
    "excludedOptions": [{ "type": "NEW_LOAN" }]
  },
  "questions": [
    { "questionId": "q1", "tempCardId": "tmp_1", "field": "monthlySalary", "label": "채용할 직원의 월 급여는 얼마인가요?", "inputType": "AMOUNT", "required": true }
  ],
  "schemaVersion": "decision-card-v1",
  "createdAt": "2026-09-05T11:30:00+09:00"
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 조회 성공 |
| 404 | `DRAFT_NOT_FOUND` · 만료(24시간) 또는 없음 |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 404,
  "code": "DRAFT_NOT_FOUND",
  "message": "입력 내용이 만료되었습니다. 다시 입력해 주세요.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
GET /ai/decision-drafts/{draftId}
→ 200
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 시각은 offset 포함(`+09:00`). 없으면 클라이언트가 자기 타임존으로 해석한다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 타 사업장 자원은 `403`이 아니라 `404`로 처리한다 | [API 공통 규약](../common.md#2-인증--권한) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  조회 성공 → `200`
- [ ]  만료(24시간) 또는 없음 → `404` `DRAFT_NOT_FOUND`
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

---

> [!WARNING]
> 상태: `DEPRECATED` · 담당자: 박상은
> v1.5에서는 자연어 카드 구조화 또는 역산 흐름을 구현하지 않는다. 신규 호출을 금지하고 카드 직접 입력 또는 Engine 기반 개선안 탐색을 사용한다.

## [AI-03] 확인 질문 응답

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | AI |
| 소유 스키마 | 없음 (financial · simulation 읽기 전용) |
| 요구사항 | 없음 — v1.5에서 폐기된 자연어 카드 생성 계약의 이력만 보존 |
| 관련 이벤트 | 없음 |

누락 필드에 대한 사용자 응답을 반영합니다. 남은 질문이 없으면 `status`가 `READY_TO_APPROVE`로 바뀝니다.

---

### 1. Request

```
POST /api/v1/businesses/{businessId}/ai/decision-drafts/{draftId}/answers
```

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `businessId` | 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |
| `draftId` | AI 구조화 결과 ID | String | O | `drf_01JJ1M7XKPZ9WY2RTBCDEF` |

#### Header

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `Authorization` | 액세스 토큰 | String | O | `Bearer eyJhbGciOi...` |
| `Content-Type` | 요청 본문 형식 | String | O | `application/json` |
| `X-Request-Id` | 요청 추적 ID. 없으면 서버 생성 | String | X | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| answers | 응답 목록 | Array | O | `[{}]` |
| answers[].questionId | AI-01의 질문 ID | String | O | `q1` |
| answers[].value | `inputType`에 맞는 값 | Any | O | 2600000 |

```json
{
	"answers": [
		{ "questionId": "q1", "value": 2600000 },
		{ "questionId": "q2", "value": 12000000 }
	]
}
```

---

### 2. Response — 200 OK

#### Header

| key | 설명 | 예시 |
| --- | --- | --- |
| `X-Request-Id` | 요청 추적 ID | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| draftId | 구조화 결과 ID | String | O | `drf_01JJ1` |
| status | 승인 가능 여부. `NEEDS_CONFIRMATION` \| `READY_TO_APPROVE` | String(ENUM) | O | `READY_TO_APPROVE` |
| cards | 값이 채워진 카드 목록 | Array | O | `[{}]` |
| questions | 남은 질문. 없으면 빈 배열 | Array | O | `[]` |

```json
{
  "draftId": "drf_01JJ1",
  "status": "READY_TO_APPROVE",
  "cards": [
    { "tempCardId": "tmp_1", "title": "직원 1명 채용", "fields": { "headcount": 1, "monthlySalary": 2600000, "startAt": "2026-10-01" }, "missingFields": [] }
  ],
  "questions": []
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 반영 성공 |
| 400 | `VALIDATION_ERROR` · `inputType`과 불일치 |
| 404 | `DRAFT_NOT_FOUND` |
| 409 | `DRAFT_ALREADY_APPROVED` |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 400,
  "code": "VALIDATION_ERROR",
  "message": "`inputType`과 불일치",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
POST /ai/decision-drafts/{draftId}/answers
→ 200
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 타 사업장 자원은 `403`이 아니라 `404`로 처리한다 | [API 공통 규약](../common.md#2-인증--권한) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  반영 성공 → `200`
- [ ]  `inputType`과 불일치 → `400` `VALIDATION_ERROR`
- [ ]  입력 내용이 만료되었습니다. 다시 입력해 주세요. → `404` `DRAFT_NOT_FOUND`
- [ ]  이미 반영된 내용입니다. → `409` `DRAFT_ALREADY_APPROVED`
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

---

> [!WARNING]
> 상태: `DEPRECATED` · 담당자: 박상은
> v1.5에서는 자연어 카드 구조화 또는 역산 흐름을 구현하지 않는다. 신규 호출을 금지하고 카드 직접 입력 또는 Engine 기반 개선안 탐색을 사용한다.

## [AI-04] 구조화 결과 승인

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | AI |
| 소유 스키마 | 없음 (financial · simulation 읽기 전용) |
| 요구사항 | 없음 — v1.5에서 폐기된 자연어 카드 생성 계약의 이력만 보존 |
| 관련 이벤트 | 없음 |

사용자가 승인하면 카드가 시나리오에 확정 반영됩니다. 승인 상태는 입력 Snapshot에 기록되며, **승인 전에는 Optimization·Simulation을 시작하지 않습니다.**

---

### 1. Request

```
POST /api/v1/businesses/{businessId}/ai/decision-drafts/{draftId}/approve
```

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `businessId` | 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |
| `draftId` | AI 구조화 결과 ID | String | O | `drf_01JJ1M7XKPZ9WY2RTBCDEF` |

#### Header

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `Authorization` | 액세스 토큰 | String | O | `Bearer eyJhbGciOi...` |
| `Idempotency-Key` | 중복 실행 방지 | String(UUID) | O | `4e2b8c1a-7f3d-4b21-9c8e-1a2b3c4d5e6f` |
| `Content-Type` | 요청 본문 형식 | String | O | `application/json` |
| `X-Request-Id` | 요청 추적 ID. 없으면 서버 생성 | String | X | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| scenarioId | 카드를 반영할 시나리오 | String | O | `scn_01JG2` |
| modifiedCards | 사용자가 화면에서 수정한 값 | Array | X | `[{}]` |
| modifiedCards[].tempCardId | 대상 임시 카드 | String | △ (modifiedCards 전달 시 O) | `tmp_2` |
| modifiedCards[].fields | 수정 값 | Object | △ (modifiedCards 전달 시 O) | `{ "price": 11500000 }` |
| unknownRevenueEffect.tempCardId | 매출 효과가 불확실한 카드 | String | △ | `tmp_3` |
| unknownRevenueEffect.revenueChangeRate | 사용자가 직접 입력한 영향 범위 | number | △ | 0.05 |

```json
{
  "scenarioId": "scn_01JG2",
  "modifiedCards": [{ "tempCardId": "tmp_2", "fields": { "price": 11500000 } }],
  "unknownRevenueEffect": { "tempCardId": "tmp_3", "revenueChangeRate": 0.05 }
}
```

---

### 2. Response — 201 Created

#### Header

| key | 설명 | 예시 |
| --- | --- | --- |
| `Location` | 생성된 리소스 조회 URL | `/api/v1/businesses/biz_01JAV8.../...` |
| `X-Request-Id` | 요청 추적 ID | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| scenarioId | 반영된 시나리오 ID | String | O | `scn_01JG2` |
| scenarioVersion | 증가된 시나리오 버전 | number | O | 7 |
| createdCardIds | 생성된 카드 ID 목록 | Array | O | `["card_01JJ5"]` |
| appliedSearchPolicy | 탐색 정책 반영 여부 | boolean | O | true |
| approvedAt | 승인 시각 | String | O | `2026-09-05T11:35:00+09:00` |
| approvalSnapshotId | 입력 Snapshot ID | String | O | `snp_01JJ7` |

```json
{
  "scenarioId": "scn_01JG2",
  "scenarioVersion": 7,
  "createdCardIds": ["card_01JJ5", "card_01JJ6"],
  "appliedSearchPolicy": true,
  "approvedAt": "2026-09-05T11:35:00+09:00",
  "approvalSnapshotId": "snp_01JJ7"
}
```

---

### 3. Response — 200 OK (중복 요청)

동일 `Idempotency-Key`로 다시 요청하면 **새 자원을 만들지 않고 기존 것을 반환**한다 ([API 공통 규약](../common.md#9-비동기-처리-202--job-폴링)).

Body 구조는 `201 Created`과 같다. 상태 값만 조회 시점의 실제 상태다.

---

### 4. Status

| status | response content |
| --- | --- |
| 201 | 승인·반영 성공 |
| 404 | `DRAFT_NOT_FOUND` |
| 409 | `DRAFT_ALREADY_APPROVED` |
| 422 | `UNANSWERED_QUESTION_EXISTS` · 미확인 값으로 승인 시도 |
| 422 | `UNKNOWN_REVENUE_EFFECT_REQUIRED` · 매출 효과 범위 미입력 |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 404,
  "code": "DRAFT_NOT_FOUND",
  "message": "입력 내용이 만료되었습니다. 다시 입력해 주세요.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 5. 이후 흐름

```
POST /ai/decision-drafts/{draftId}/approve
→ 201

POST /stores/{storeId}/scenarios/{scenarioId}/preview
→ [CARD-08] 편집기 미리보기

POST /stores/{storeId}/scenarios/{scenarioId}/simulations
→ [SIM-01] 시뮬레이션 실행
```

---

### 6. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 시각은 offset 포함(`+09:00`). 없으면 클라이언트가 자기 타임존으로 해석한다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 타 사업장 자원은 `403`이 아니라 `404`로 처리한다 | [API 공통 규약](../common.md#2-인증--권한) |
| 동일 `Idempotency-Key` 재요청은 새 자원을 만들지 않는다 | [API 공통 규약](../common.md#9-비동기-처리-202--job-폴링) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 7. 검증 항목

- [ ]  승인·반영 성공 → `201`
- [ ]  입력 내용이 만료되었습니다. 다시 입력해 주세요. → `404` `DRAFT_NOT_FOUND`
- [ ]  이미 반영된 내용입니다. → `409` `DRAFT_ALREADY_APPROVED`
- [ ]  미확인 값으로 승인 시도 → `422` `UNANSWERED_QUESTION_EXISTS`
- [ ]  매출 효과 범위 미입력 → `422` `UNKNOWN_REVENUE_EFFECT_REQUIRED`
- [ ]  `Location` 헤더가 있는가
- [ ]  동일 `Idempotency-Key` 재요청 → 자원이 1개
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

---

> [!WARNING]
> 상태: `DEPRECATED` · 담당자: 박상은
> v1.5에서는 자연어 카드 구조화 또는 역산 흐름을 구현하지 않는다. 신규 호출을 금지하고 카드 직접 입력 또는 Engine 기반 개선안 탐색을 사용한다.

## [AI-05] 구조화 결과 취소

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | AI |
| 소유 스키마 | 없음 (financial · simulation 읽기 전용) |
| 요구사항 | 없음 — v1.5에서 폐기된 자연어 카드 생성 계약의 이력만 보존 |
| 관련 이벤트 | 없음 |

구조화 결과를 폐기합니다. 시나리오에는 아무 변경도 반영되지 않습니다.

---

### 1. Request

```
DELETE /api/v1/businesses/{businessId}/ai/decision-drafts/{draftId}
```

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `businessId` | 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |
| `draftId` | AI 구조화 결과 ID | String | O | `drf_01JJ1M7XKPZ9WY2RTBCDEF` |

#### Header

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `Authorization` | 액세스 토큰 | String | O | `Bearer eyJhbGciOi...` |
| `X-Request-Id` | 요청 추적 ID. 없으면 서버 생성 | String | X | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

---

### 2. Response — 204 No Content

#### Header

| key | 설명 | 예시 |
| --- | --- | --- |
| `X-Request-Id` | 요청 추적 ID | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

본문 없음 (`204 No Content`)

---

### 3. Status

| status | response content |
| --- | --- |
| 204 | 취소 성공 |
| 404 | `DRAFT_NOT_FOUND` |
| 409 | `DRAFT_ALREADY_APPROVED` |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 404,
  "code": "DRAFT_NOT_FOUND",
  "message": "입력 내용이 만료되었습니다. 다시 입력해 주세요.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
DELETE /ai/decision-drafts/{draftId}
→ 204
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 타 사업장 자원은 `403`이 아니라 `404`로 처리한다 | [API 공통 규약](../common.md#2-인증--권한) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  취소 성공 → `204`
- [ ]  입력 내용이 만료되었습니다. 다시 입력해 주세요. → `404` `DRAFT_NOT_FOUND`
- [ ]  이미 반영된 내용입니다. → `409` `DRAFT_ALREADY_APPROVED`
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는

---

> 상태: `REVIEW` · 담당자: 고대영 · Notion 상세 계약 이관본

## [AI-06] 시뮬레이션 결과 설명

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | AI |
| 소유 스키마 | 없음 (financial · simulation 읽기 전용) |
| 요구사항 | FR-AI-005, FR-AI-008 ~ 010, FR-AI-014, NFR-005, FR-AI-010, FR-AI-011, FR-AI-012, FR-AI-015 |
| 관련 이벤트 | 없음 |

Scenario Engine이 만든 Safe Context만 사용해 결과를 설명합니다. 설명의 금액·날짜는 Engine 결과와 교차검증하며, 불일치하면 AI 응답을 폐기하고 Engine 값을 표시합니다.

---

### 1. Request

```
GET /api/v1/businesses/{businessId}/stores/{storeId}/simulation-results/{resultId}/explanation
```

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `businessId` | 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |
| `storeId` | 매장 ID | String | O | `str_01JAV8Q3M7XKPZ9WY2RTBCDEG` |
| `resultId` | 시뮬레이션 결과 ID | String | O | `res_01JG8M7XKPZ9WY2RTBCDEF` |

#### Header

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `Authorization` | 액세스 토큰 | String | O | `Bearer eyJhbGciOi...` |
| `X-Request-Id` | 요청 추적 ID. 없으면 서버 생성 | String | X | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

---

### 2. Response — 200 OK

#### Header

| key | 설명 | 예시 |
| --- | --- | --- |
| `X-Request-Id` | 요청 추적 ID | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| resultId | 결과 ID | String | O | `res_01JG8` |
| explanationStatus | 교차검증 결과. `VERIFIED` \| `DISCARDED` \| `UNAVAILABLE` | String(ENUM) | O | `VERIFIED` |
| when | 언제 문제가 생기는가 | String | X | `2027년 2월 25일 급여 지급 이후...` |
| howMuch | 얼마가 부족한가 | String | X | `최대 부족액은 840,000원...` |
| why | 왜 부족해졌는가 (Engine 계산값) | Array | O | `[{}]` |
| why[].cardId | 원인 카드. 가정이면 null | String | X | `card_01JJ5` |
| why[].label | 원인 명칭 | String | O | `신규 직원 인건비` |
| why[].impactAmount | 영향 금액(원) | number | O | -2800000 |
| why[].share | 기여 비율. 0.0~1.0 | number | O | 0.52 |
| whatIf | 무엇을 바꾸면 해결되는가 | String | X | `머신 구매를 12월로 미루면...` |
| basis.twinVersion | 사용 Twin 버전 | number | O | 18 |
| basis.scenarioVersion | 사용 시나리오 버전 | number | O | 7 |
| basis.engineVersion | 엔진 버전 | String | O | `sim-1.2.0` |
| basis.dataSyncedAt | 데이터 기준 시각 | String | O | `2026-09-05T09:00:00+09:00` |
| basis.assumptions | 적용 가정 | Array | O | `["매출 추세 FLAT"]` |
| verification.checkedFigures | 교차검증한 수치 개수 | number | O | 6 |
| verification.mismatchCount | 불일치 개수 | number | O | 0 |
| notice | 폐기 시 안내 문구 | String | X | `AI 설명이 계산 결과와 일치하지 않아 표시하지 않습니다.` |

**교차검증 통과**

```json
{
  "resultId": "res_01JG8",
  "explanationStatus": "VERIFIED",
  "when": "2027년 2월 25일 급여 지급 이후 예상 잔액이 처음으로 0원 아래로 내려갑니다.",
  "howMuch": "최대 부족액은 840,000원이며 3일간 이어집니다.",
  "why": [
    { "cardId": "card_01JJ5", "label": "신규 직원 인건비", "impactAmount": -2800000, "share": 0.52 },
    { "cardId": null, "label": "겨울 매출 감소 가정", "impactAmount": -1750000, "share": 0.33 }
  ],
  "whatIf": "머신 구매를 12월로 미루면 2월 최저 잔액이 0원 이상으로 회복됩니다.",
  "basis": {
    "twinVersion": 18,
    "scenarioVersion": 7,
    "engineVersion": "sim-1.2.0",
    "dataSyncedAt": "2026-09-05T09:00:00+09:00",
    "assumptions": ["매출 추세 FLAT", "1~2월 매출 -20%", "재료비율 22%"]
  },
  "verification": { "checkedFigures": 6, "mismatchCount": 0 },
  "generatedAt": "2026-09-05T11:40:00+09:00"
}
```

**교차검증 실패 (AI 응답 폐기, Engine 값만 제공)**

```json
{
  "resultId": "res_01JG8",
  "explanationStatus": "DISCARDED",
  "when": null,
  "howMuch": null,
  "whatIf": null,
  "why": [{ "cardId": "card_01JJ5", "label": "신규 직원 인건비", "impactAmount": -2800000, "share": 0.52 }],
  "verification": { "checkedFigures": 6, "mismatchCount": 2 },
  "notice": "AI 설명이 계산 결과와 일치하지 않아 표시하지 않습니다. 아래 계산값을 확인해 주세요."
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 설명 반환 (폐기·미제공 포함) |
| 404 | `RESULT_NOT_FOUND` |
| 409 | `EXPLANATION_NOT_AVAILABLE_FOR_PREVIEW` · Preview 결과는 설명 대상 아님 |
| 503 | `AI_UNAVAILABLE` |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 404,
  "code": "RESULT_NOT_FOUND",
  "message": "계산 결과를 찾을 수 없습니다.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
GET /stores/{storeId}/simulation-results/{resultId}/explanation
→ 200
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 금액은 원 단위 Integer. 실수형으로 내리지 않는다 | FR-NORM-003, [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 시각은 offset 포함(`+09:00`). 없으면 클라이언트가 자기 타임존으로 해석한다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| `businessId`는 권한 경계, `storeId`는 분석 단위다. 둘 다 검증한다 | 기획서 §77 |
| 타 사업장 자원은 `403`이 아니라 `404`로 처리한다 | [API 공통 규약](../common.md#2-인증--권한) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [x]  설명 반환 (폐기·미제공 포함) → `200`
- [x]  계산 결과를 찾을 수 없습니다. → `404` `RESULT_NOT_FOUND`
- [x]  Preview 결과는 설명 대상 아님 → `409` `EXPLANATION_NOT_AVAILABLE_FOR_PREVIEW`
- [ ]  ~~오류 조건 → `503` `AI_UNAVAILABLE`~~ — **이 경로에서 쓰지 않는다** (아래 정정 2)
- [x]  다른 사업장의 `storeId` → `404` (`403` 아님)
- [x]  응답에 내부 PK(BIGINT)가 없는가
- [x]  `X-Request-Id`가 응답 헤더에 있는가
- [x]  금액이 Integer인가, 시각에 offset이 있는가

---

### 7. 구현 시 확정한 것 (2026-09-10 · `S15P21A308-294`)

구현: `simulation-service` 의 `ai/explanation/**`.
Spec: [`docs/specs/2026-09-10-simulation-result-explanation.md`](../../specs/2026-09-10-simulation-result-explanation.md).

> **정정 1 — 필수 필드가 빈 값으로 나갈 수 있다.** (2026-09-10 작성 · **2026-09-16
> `S15P21A308-442` 로 갱신**)
>
> 원래 `why[]` 와 `basis.assumptions` 둘 다 생산자가 없었다. 세 가지 중 하나를 골라야
> 했고 — (A) 여기서 기여도를 계산한다, (B) AI 에게 추정하게 한다, (C) 비우고 사유를
> 표시한다 — **C 를 택했다.** A 는 계산 주체가 둘이 되어 같은 결과에 다른 값이 나오고,
> B 는 `FR-AI-010` 위반이며 대조할 기준이 없어 교차검증이 성립하지 않는다.
> `FR-SIM-022` 가 "미제공 근거와 미연동 액션은 원래 위치에 상태/사유를 표시한다"고
> 이미 정하고 있다.
>
> **`why[]` 는 해소됐다.** `BE-025-1`(`S15P21A308-441`)이 `SimulationJobWorker` 에
> 카드별 기여도(leave-one-out)를 배선해 `cause_contributions` 를 채운다. 읽는 자리를
> 미리 만들어 둔 대로 **코드 변경 없이** 응답에 나가고, 채워지면 "원인 분석은 아직
> 제공되지 않습니다" 안내도 사라진다.
>
> 다만 **비어 있는 경우가 남는다.** 카드가 없거나 카드 효과가 전부 unresolved 인
> 결과다 — `OQ-031`(baselineRevenue 조달 경로 부재)로 `SALES_RATE` · `COST_RATE` 효과는
> 아직 항상 unresolved 이므로, **비율형 효과만 있는 계획은 `why[]` 가 비고 안내가
> 남는다.** 이것은 미연동이 아니라 계산 근거 부재다.
>
> **`basis.assumptions` 는 여전히 비어 있고, 당분간 그대로 둔다.** 두 겹으로 막혀 있다.
>
> 1. 쓰는 쪽(`SimulationJobWorker`)은 `assumption_snapshot` 에 `{operatingPolicy}` 를
>    담고, 읽는 쪽은 `assumptions` 배열을 본다. 키가 다르다.
> 2. 더 근본적으로 **계약이 말하는 "적용 가정" 은 Twin 가정**("매출 추세 FLAT",
>    "재료비율 22%" 같은)이고, 그 값이 Financial 에서 Simulation 으로 전달되는 경로가
>    없다. 담당 업무도 아직 잡혀 있지 않다.
>
> **키만 맞추지 않는다.** `operatingPolicy` 를 `assumptions` 로 옮기면 운영 목표 정책을
> *사용자가 승인한 가정*으로 위장해 내보내게 된다. 표에 필수(`O`)로 적힌 필드가 빈
> 배열로 나가는 것보다, 근거 없는 값이 가정으로 표시되는 쪽이 나쁘다 (`BR-013` — AI 의
> 모든 금액·날짜는 Engine 또는 승인 입력으로 추적 가능해야 한다). 값을 지어내거나 0 으로
> 채우지 않는다.
>
> Twin 가정 전달 경로가 생기면 그때 연결한다. 미결 판단은 `OQ-032`.

> **정정 2 — AI 장애는 `503` 이 아니라 `200` + `UNAVAILABLE` 이다.** 위 Status 표의
> `503 AI_UNAVAILABLE` 과 내부 계약 [`AI-I02` §6](../internal/ai.md)(`OQ-016` `RESOLVED`)이
> 어긋난다. 후자는 AI Service 의 `4xx`·`5xx`·타임아웃을 **`200` + `UNAVAILABLE` + 수치만**
> 으로 흡수하라고 정한다.
>
> `FR-AI-013`("AI 장애 시에도 경로를 유지한다")에 비추면 후자가 맞다. 설명이 없다고
> 계산 결과까지 못 보게 할 이유가 없다. **이 경로는 `503` 을 반환하지 않는다.**
> Status 표의 `503` 행을 지울지는 `OQ-032` 에서 함께 결정한다.

> **정정 3 — `whatIf` 는 현재 항상 `null` 이다.** 개선안은 **다시 계산해야 알 수 있는
> 값**이다. 내부 계약이 "예측값을 만들지 않는다. 향후 전망은 `TWIN-05`·`SIM-*` 영역이다"
> 라고 명시하므로 AI 에게 시킬 수 없고, `simulation.simulation_suggestion` 에 쓰는 코드도
> 없다. 계약상 선택 필드(`X`)라 계약 위반은 아니다. 생산자가 정해지면 채운다.

> **참고 — 예시 ID 가 짧다.** 본문 예시 `res_01JG8M7XKPZ9WY2RTBCDEF` 는 ULID 부분이
> 22자다. 실제 규약은 **26자**(`PublicId`)이므로 이 값은 `400` 으로 거절된다.
> 예시를 그대로 테스트에 넣으면 전부 실패한다 — 실제로 겪었다.
> 올바른 형태: `res_01JAV8Q3M7XKPZ9WY2RTBCDEFG`.

---

> 상태: `구현됨` (2026-09-10, `S15P21A308-294` — `why`·`whatIf`·`assumptions` 는 §7 참고) · 담당자: 고대영 · Notion 상세 계약 이관본

## [AI-07] 이상변화 상세 설명

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | AI |
| 소유 스키마 | 없음 (financial · simulation 읽기 전용) |
| 요구사항 | FR-ALERT-006, SCR-15 |
| 관련 이벤트 | 없음 |

알림 상세 화면에서 사용자가 열 때만 호출합니다. 숫자 판정은 Backend가 하고 AI는 의미만 해석합니다.

---

### 1. Request

```
GET /api/v1/businesses/{businessId}/alerts/{alertId}/explanation
```

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `businessId` | 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |
| `alertId` | 알림 ID | String | O | `alt_01JK1M7XKPZ9WY2RTBCDEF` |

#### Header

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `Authorization` | 액세스 토큰 | String | O | `Bearer eyJhbGciOi...` |
| `X-Request-Id` | 요청 추적 ID. 없으면 서버 생성 | String | X | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

---

### 2. Response — 200 OK

#### Header

| key | 설명 | 예시 |
| --- | --- | --- |
| `X-Request-Id` | 요청 추적 ID | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| alertId | 알림 ID | String | O | `alt_01JK1` |
| explanationStatus | 교차검증 결과. `VERIFIED` \| `DISCARDED` \| `UNAVAILABLE` | String(ENUM) | O | `VERIFIED` |
| summary | 핵심 해석 | String | X | `최근 월요일 매출이 4주 평균보다 22.8% 낮습니다.` |
| context | 함께 발생한 변화 | Array | O | `["재료비 비중이 상승했습니다."]` |
| affectedScenarios | 영향받은 저장 시나리오 | Array | O | `[{}]` |
| affectedScenarios[].safetyMarginBefore | 변화 전 안전마진(원) | number | O | 3910000 |
| affectedScenarios[].safetyMarginAfter | 변화 후 안전마진(원) | number | O | 870000 |
| basis.detectorVersion | 탐지기 버전 | String | O | `sales-drop-v1` |
| basis.baselineWindow | 비교 기준 구간 | String | O | `최근 4주 동일 요일` |
| basis.twinVersion | 사용 Twin 버전 | number | O | 19 |

```json
{
  "alertId": "alt_01JK1",
  "explanationStatus": "VERIFIED",
  "summary": "최근 월요일 매출이 최근 4주 같은 요일 평균보다 22.8% 낮습니다.",
  "context": [
    "같은 기간 재료비 비중은 21.3%에서 27.7%로 상승했습니다.",
    "저장한 '10월 채용' 시나리오의 안전마진이 함께 감소했습니다."
  ],
  "affectedScenarios": [
    { "scenarioId": "scn_01JG2", "name": "10월 채용 + 12월 머신", "safetyMarginBefore": 3910000, "safetyMarginAfter": 870000 }
  ],
  "basis": { "detectorVersion": "sales-drop-v1", "baselineWindow": "최근 4주 동일 요일", "twinVersion": 19 }
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 설명 반환 |
| 404 | `ALERT_NOT_FOUND` |
| 503 | `AI_UNAVAILABLE` |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 404,
  "code": "ALERT_NOT_FOUND",
  "message": "알림을 찾을 수 없습니다.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
GET /alerts/{alertId}/explanation
→ 200
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 타 사업장 자원은 `403`이 아니라 `404`로 처리한다 | [API 공통 규약](../common.md#2-인증--권한) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  설명 반환 → `200`
- [ ]  알림을 찾을 수 없습니다. → `404` `ALERT_NOT_FOUND`
- [ ]  오류 조건 → `503` `AI_UNAVAILABLE`
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

{
"timestamp": "2026-09-05T10:23:11+09:00",
"status": 404,
"code": "ALERT_NOT_FOUND",
"message": "알림을 찾을 수 없습니다.",
"details": [],
"requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}

---

> 상태: `REVIEW` · 담당자: 최태선 · Notion 상세 계약 이관본

## [AI-08] AI CFO Agent 대안 탐색 실행

현재 Scenario의 카드 · 잠금 조건 · Search Policy · Simulation 결과를 기준으로
**AI CFO Agent가 실행 가능한 대안을 탐색하는 작업을 시작합니다.**

AI CFO는 금융 금액을 직접 계산하지 않습니다.

변경 가능한 변수를 선택하고 Optimization / Simulation Tool을 호출하며,
조건을 만족하지 못하면 허용된 범위 안에서 탐색 전략을 변경해 다시 Tool을 호출합니다.

실행 가능한 후보가 있으면 서로 다른 Trade-off를 가진 Rescue Plan을 최대 3개 구성합니다.

**요구사항** — FR-AI-004 ~ FR-AI-015, FR-OPT-001 ~ FR-OPT-011, FR-JOB-001 ~ FR-JOB-007

**관련 이벤트** — 직접 발행 없음

> AI CFO Agent의 Tool Calling은 내부 REST를 사용합니다.
>
>
> Agent가 호출한 Optimization · Simulation은 각각 기존 비동기 Job / Event 규약을 따릅니다.
>
> AI가 잔액 · 이자 · Cash Gap을 직접 계산하거나 수정해서는 안 됩니다.
> 금융 숫자의 최종 기준은 Simulation Engine입니다.
>

---

### Request

POST /api/v1/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}/ai-cfo/runs

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| businessId | 사업장 ID | String | O | biz_01JAV8Q3M7XKPZ9WY2RTBCDEF |
| storeId | 매장 ID | String | O | str_01JAV8Q3M7XKPZ9WY2RTBCDEG |
| scenarioId | 대안을 탐색할 Scenario ID | String | O | scn_01JG2M7XKPZ9WY2RTBCDEFGH |

#### Header

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| Authorization | 액세스 토큰 | String | O | Bearer eyJhbGciOi... |
| Idempotency-Key | 동일 Agent 중복 실행 방지 | String(UUID) | **O** | 4e2b8c1a-7f3d-4b21-9c8e-1a2b3c4d5e6f |
| X-Request-Id | 전체 Agent · Tool 호출 추적 ID. 없으면 서버 생성 | String(UUID) | X | 9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11 |

> **Idempotency-Key가 필수인 이유:**
>
>
> AI CFO 탐색은 비동기 Job입니다.
>
> 사용자가 [이 미래 살리기] 버튼을 여러 번 눌러도 동일 요청이면
> 새로운 Agent Job을 생성하지 않습니다.
>

#### Body

없음.

현재 Scenario에 저장된 다음 정보를 입력 Snapshot으로 사용합니다.

- Decision Card
- Card Lock
- Hard Constraint
- Search Variable
- Preference
- Scenario Version
- Financial Twin Version
- 기존 Simulation Result

> 사용자 의도와 실행 조건은 카드 편집기에서 사용자가 직접 입력하고 Scenario에 저장합니다.
>
>
> AI-08에서 같은 정보를 다시 Body로 받지 않습니다.
>
> 같은 정보의 출처가 여러 개가 되면 Scenario와 AI 요청 Body가 서로 달라질 수 있습니다.
>
> `AI-01~04`는 `DEPRECATED`이며 AI-08의 선행 조건이 아닙니다.
>

---

### 처리 흐름

현재 Scenario 조회
→ Scenario Version 고정
→ Financial Twin Version 고정
→ 기존 Simulation Result / Cash Gap 확인
→ LangGraph AI CFO Agent 시작
→ 변경 가능한 Search Variable 선택
→ Optimization Tool 호출
→ Simulation Tool 결과 평가
→ 조건 만족 여부 확인
→ 미충족 시 허용 범위 내 Search Policy 수정
→ Optimization / Simulation Tool 재호출
→ 실행 가능한 Rescue Plan 후보 구성
→ Job 완료

> LangGraph가 수행하는 것은 **탐색 순서와 Tool 호출 오케스트레이션**입니다.
>
>
> 실제 금융 계산은 Optimization / Simulation Engine이 수행합니다.
>

---

### Response — 202 Accepted

AI CFO 탐색은 동기 처리하지 않습니다.

Optimization과 Simulation을 여러 번 호출할 수 있으므로
HTTP 요청을 유지하지 않고 비동기 Job으로 처리합니다.

#### Header

| key | 설명 | 예시 |
| --- | --- | --- |
| Location | Job 상태 조회 URL | /api/v1/businesses/biz_01JAV8.../jobs/job_01JF1... |
| X-Request-Id | 요청 추적 ID | 9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11 |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| jobId | AI CFO Agent Job ID | String | O | job_01JF1M7XKPZ9WY2RTBCDEFGH |
| type | Job 유형 | String(ENUM) | O | AI_CFO |
| status | Job 상태 | String(ENUM) | O | QUEUED |
| storeId | 대상 매장 ID | String | O | str_01JAV8Q3M7XKPZ9WY2RTBCDEG |
| scenarioId | 탐색 대상 Scenario ID | String | O | scn_01JG2M7XKPZ9WY2RTBCDEFGH |
| scenarioVersion | 탐색 시작 시 고정한 Scenario Version | number(int64) | O | 7 |
| twinVersion | 탐색 시작 시 고정한 Financial Twin Version | number(int64) | O | 18 |
| requestedAt | 접수 시각 | String | O | 2026-09-05T11:50:00+09:00 |

```json
{
  "jobId": "job_01JF1M7XKPZ9WY2RTBCDEFGH",
  "type": "AI_CFO",
  "status": "QUEUED",
  "storeId": "str_01JAV8Q3M7XKPZ9WY2RTBCDEG",
  "scenarioId": "scn_01JG2M7XKPZ9WY2RTBCDEFGH",
  "scenarioVersion": 7,
  "twinVersion": 18,
  "requestedAt": "2026-09-05T11:50:00+09:00"
}
```

### 오류 계약

| status | code | 상황 |
| --- | --- | --- |
| `400` | `VALIDATION_ERROR` | 사업장·매장·시나리오 ID 형식 오류 |
| `401` | `UNAUTHORIZED` | 인증 실패 또는 Access Token 만료 |
| `404` | `RESOURCE_NOT_FOUND` | 사업장·매장·시나리오가 없거나 접근할 수 없음 |
| `409` | `TWIN_NOT_READY` | 계산에 사용할 Financial Twin이 아직 준비되지 않음 |
| `409` | `RESULT_NOT_READY` | 현재 Scenario 버전의 성공한 Simulation 결과가 없음 |
| `422` | `INCOMPLETE_CARD_EXISTS` | 필수값이 확정되지 않은 카드가 있음 |
| `422` | `SEARCH_SPACE_TOO_LARGE` | 허용된 탐색 조합 상한을 초과함 |
| `429` | `RATE_LIMITED` | 사용자·사업장 단위 Agent 실행 한도 초과 |
| `503` | `SERVICE_UNAVAILABLE` | Job 접수 인프라를 일시적으로 사용할 수 없음 |

### 검증 항목

- [ ] 같은 `Idempotency-Key` 재요청은 새 Agent Job을 만들지 않고 같은 `jobId`를 반환한다.
- [ ] 요청 시점의 `scenarioVersion`, `twinVersion`, 성공한 `simulationResultId`를 하나의 입력 Snapshot으로 고정한다.
- [ ] 잠근 카드·직접 선택 실행 월·Hard Constraint는 Agent가 변경하지 않는다.
- [ ] 탐색 횟수·후보 수·Tool 호출 시간을 Backend 정책으로 제한한다.
- [ ] 금융 금액·날짜·Cash Gap 판정은 Simulation·Optimization 결과만 참조한다.
- [ ] `202` 응답의 `Location`은 `JOB-01` 상태 조회 URL과 일치한다.

---

> 상태: `REVIEW` · 담당자: 최태선 · Notion 상세 계약 이관본

## [AI-09] AI CFO Agent 대안 탐색 결과 조회

카테고리: AI

Method: GET

URL: /businesses/{businessId}/stores/{storeId}/ai-cfo/runs/{jobId}

기타: FR-AI-004 ~ 010, FR-AI-014 ~ 015, FR-OPT-007 ~ 010

사용자: 유저

완료된 AI CFO Agent 탐색 결과를 조회합니다.

Agent가 어떤 변수를 변경 대상으로 선택했는지,

어떤 조건을 유지했는지,

어떤 Optimization 결과를 통해 Rescue Plan을 구성했는지를 반환합니다.

**금융 숫자를 AI 응답에 복제하지 않습니다.**

Cash Gap · 최저 잔액 · Safety Margin · 비용 · 날짜 등 정확한 계산값은

`simulationResultId` 및 `optimizationId`를 통해 Simulation / Optimization 결과 API에서 조회합니다.

**요구사항** — FR-AI-004 ~ FR-AI-010, FR-AI-014 ~ FR-AI-015, FR-OPT-007 ~ FR-OPT-010

**관련 이벤트** — 없음

---

### Request

```
GET /api/v1/businesses/{businessId}/stores/{storeId}/ai-cfo/runs/{jobId}
```

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| businessId | 사업장 ID | String | O | biz_01JAV8Q3M7XKPZ9WY2RTBCDEF |
| storeId | 매장 ID | String | O | str_01JAV8Q3M7XKPZ9WY2RTBCDEG |
| jobId | AI CFO Agent Job ID | String | O | job_01JF1M7XKPZ9WY2RTBCDEFGH |

#### Header

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| Authorization | 액세스 토큰 | String | O | Bearer eyJhbGciOi... |
| X-Request-Id | 요청 추적 ID. 없으면 서버 생성 | String(UUID) | X | 9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11 |

#### Body

없음.

---

### Response — 200 OK

#### Header

| key | 설명 | 예시 |
| --- | --- | --- |
| X-Request-Id | 요청 추적 ID | 9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11 |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| jobId | AI CFO Agent Job ID | String | O | job_01JF1M7XKPZ9WY2RTBCDEFGH |
| scenarioId | 탐색 대상 Scenario ID | String | O | scn_01JG2M7XKPZ9WY2RTBCDEFGH |
| scenarioVersion | 탐색에 사용한 Scenario Version | number(int64) | O | 7 |
| twinVersion | 탐색에 사용한 Financial Twin Version | number(int64) | O | 18 |
| feasible | 실행 가능한 대안 존재 여부 | boolean | O | true |
| selectedVariables | Agent가 변경 대상으로 선택한 변수 | Array | O | 아래 예시 |
| excludedVariables | 변경 대상에서 제외한 변수 | Array | O | 아래 예시 |
| optimizationIds | Agent가 수행한 Optimization 결과 ID 목록 | Array<String> | O | ["opt_01JK..."] |
| plans | 최종 Rescue Plan 참조 목록. 없으면 빈 배열 | Array | O | 아래 예시 |
| explanation | 사용자가 이해할 수 있는 결과 요약 | String | O | 직원 채용 조건은 유지하면서... |
| conflicts | feasible=false일 때 충돌한 제약. 없으면 빈 배열 | Array | O | [] |

#### selectedVariables

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| key | Search Variable 식별 키 | String | O | equipmentPurchaseDate |
| reason | 외부 공개 가능한 선택 사유 | String | O | 잠금되지 않은 변경 가능 변수 |

#### excludedVariables

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| key | 제외된 변수 식별 키 | String | O | employeeHiringDate |
| reason | 제외 사유 | String(ENUM) | O | USER_LOCKED |

#### plans

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| planId | Rescue Plan ID | String | O | pln_01JM2M7XKPZ9WY2RTBCDEFGH |
| perspective | Plan 관점 | String(ENUM) | O | STABILITY |
| optimizationId | 이 Plan을 만든 Optimization ID | String | O | opt_01JL9M7XKPZ9WY2RTBCDEFGH |
| simulationResultId | 정확한 금융 결과가 저장된 Simulation Result ID | String | O | res_01JN1M7XKPZ9WY2RTBCDEFGH |
| summary | 어떤 계획을 변경했는지 정성적 설명 | String | O | 장비 구매 조건을 조정해 현금 유출 시점을 분산한 대안입니다. |
| tradeOff | 이 대안의 Trade-off 설명 | String | O | 기존 일정 일부를 조정하는 대신 신규 차입을 사용하지 않습니다. |

#### conflicts

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| key | 충돌한 Constraint 식별 키 | String | O | employeeHiringDate |
| reason | 충돌 원인 | String | O | 잠금 조건을 유지하면 실행 가능한 후보가 없습니다. |

#### Response 예시

```json
{
  "jobId": "job_01JF1M7XKPZ9WY2RTBCDEFGH",
  "scenarioId": "scn_01JG2M7XKPZ9WY2RTBCDEFGH",
  "scenarioVersion": 7,
  "twinVersion": 18,
  "feasible": true,
  "selectedVariables": [
    {
      "key": "equipmentPurchaseDate",
      "reason": "잠금되지 않은 변경 가능 변수"
    },
    {
      "key": "equipmentPaymentType",
      "reason": "사용자가 변경을 허용한 조건"
    }
  ],
  "excludedVariables": [
    {
      "key": "employeeHiringDate",
      "reason": "USER_LOCKED"
    },
    {
      "key": "newLoan",
      "reason": "USER_DISALLOWED"
    }
  ],
  "optimizationIds": [
    "opt_01JL9M7XKPZ9WY2RTBCDEFGH",
    "opt_01JLAM7XKPZ9WY2RTBCDEFGH"
  ],
  "plans": [
    {
      "planId": "pln_01JM2M7XKPZ9WY2RTBCDEFGH",
      "perspective": "STABILITY",
      "optimizationId": "opt_01JLAM7XKPZ9WY2RTBCDEFGH",
      "simulationResultId": "res_01JN1M7XKPZ9WY2RTBCDEFGH",
      "summary": "장비 구매 조건을 조정해 현금 유출 시점을 분산한 대안입니다.",
      "tradeOff": "일정 일부를 조정하는 대신 신규 차입을 사용하지 않습니다."
    },
    {
      "planId": "pln_01JM3M7XKPZ9WY2RTBCDEFGH",
      "perspective": "SCHEDULE",
      "optimizationId": "opt_01JLAM7XKPZ9WY2RTBCDEFGH",
      "simulationResultId": "res_01JN2M7XKPZ9WY2RTBCDEFGH",
      "summary": "핵심 일정은 유지하고 변경 가능한 다른 계획의 조건을 조정한 대안입니다.",
      "tradeOff": "핵심 일정은 유지하지만 다른 계획의 변경 폭이 커질 수 있습니다."
    }
  ],
  "explanation": "현재 고정된 계획은 유지하면서 변경 가능한 조건을 조정한 실행 후보를 찾았습니다.",
  "conflicts": []
}
```

> AI-09에는 금액 · 잔액 · Cash Gap 금액 등의 필드를 넣지 않습니다.
>
>
> 정확한 금융 결과는 각 `simulationResultId`를 이용해 Simulation Result API에서 조회합니다.
>
> AI가 Engine 값을 복사해 별도 금융 데이터처럼 가지고 있으면 Engine 재계산 후 두 값이 서로 달라질 수 있습니다.
>

---

### Response — 200 OK (실행 가능한 대안 없음)

실행 가능한 Rescue Plan을 찾지 못한 것은 API 실패가 아닙니다.

정상적인 탐색 결과이므로 `200 OK`와 `feasible=false`를 반환합니다.

```json
{
  "jobId": "job_01JF1M7XKPZ9WY2RTBCDEFGH",
  "scenarioId": "scn_01JG2M7XKPZ9WY2RTBCDEFGH",
  "scenarioVersion": 7,
  "twinVersion": 18,
  "feasible": false,
  "selectedVariables": [],
  "excludedVariables": [
    {
      "key": "employeeHiringDate",
      "reason": "USER_LOCKED"
    },
    {
      "key": "newLoan",
      "reason": "USER_DISALLOWED"
    }
  ],
  "optimizationIds": [
    "opt_01JL9M7XKPZ9WY2RTBCDEFGH"
  ],
  "plans": [],
  "explanation": "현재 잠금 조건과 제한을 모두 유지하면서 실행 가능한 대안을 찾지 못했습니다.",
  "conflicts": [
    {
      "key": "searchConstraints",
      "reason": "현재 고정 조건을 함께 만족하는 유효 후보가 없습니다."
    }
  ]
}
```

> `feasible=false`를 422로 반환하지 않습니다.
>
>
> 입력 오류가 아니라 Optimization을 정상 수행한 결과 실행 가능한 후보가 없다는 뜻입니다.
>
> Agent가 사용자의 Constraint를 임의로 풀어서 가짜 Plan을 만들면 안 됩니다.
>

---

### Status

| 코드 | 상황 | code |
| --- | --- | --- |
| 200 | 결과 조회 성공. feasible=false 포함 | — |
| 404 | Job · 매장 · Scenario가 없거나 타 사업장/타 매장 자원 | RESOURCE_NOT_FOUND |
| 409 | Agent Job이 아직 성공 완료되지 않아 최종 결과가 없음 | AI_CFO_RESULT_NOT_AVAILABLE |

> Job의 현재 상태 자체는 AI-09에서 조회하지 않습니다.
>
>
> 진행 상태는 기존 JOB-01 `GET /businesses/{businessId}/jobs/{jobId}`에서 조회합니다.
>
> 같은 상태를 Job API와 AI API 두 곳에서 관리하지 않습니다.
>

---

### 새로 추가한 에러 코드

이 API 때문에 새로 추가되는 코드입니다.

`ErrorCode` enum에 등록해야 합니다.

```
AI_CFO_RESULT_NOT_AVAILABLE
409
"대안 탐색이 아직 완료되지 않았습니다."
```

> Job이 `QUEUED` 또는 `RUNNING`이면 JOB-01의 Location을 따라 상태 조회를 계속합니다.
>
>
> `FAILED` 또는 `CANCELLED`이면 JOB-01의 실패 사유를 표시하고 AI-09 결과를 만들지 않습니다.
>

---

### 새로 추가하는 Enum

#### Rescue Plan 관점

| 구분 | 값 |
| --- | --- |
| Rescue Plan 관점 | STABILITY / SCHEDULE / GROWTH |
- `STABILITY` — 현금 안정성 중심
- `SCHEDULE` — 기존 일정 유지 중심
- `GROWTH` — 사업 계획 및 성장 목표 유지 중심

#### 변수 제외 사유

| 값 | 의미 |
| --- | --- |
| USER_LOCKED | 사용자가 해당 Card 또는 조건을 잠금 |
| HARD_CONSTRAINT | Hard Constraint 때문에 변경 불가 |
| USER_DISALLOWED | 사용자가 해당 선택을 허용하지 않음 |
| NOT_SEARCHABLE | Search Variable로 허용되지 않은 값 |

> 화면 · API · DB가 동일한 문자열을 사용합니다.
>

---

### 이후 흐름

```
GET .../jobs/{jobId}
→ 200 {
    status: "SUCCEEDED",
    resultRef: "/api/v1/businesses/{businessId}/stores/{storeId}/ai-cfo/runs/{jobId}"
  }

GET .../ai-cfo/runs/{jobId}
→ 200 {
    feasible: true,
    plans: [
      {
        planId,
        simulationResultId
      }
    ]
  }

GET .../simulation-results/{simulationResultId}
→ 정확한 Cash Gap · 최저잔액 · Safety Margin · 날짜 조회
```

필요하면 Optimization 상세 API에서 Optimization 탐색 결과와 Constraint 검증 결과를 조회합니다.

---

### 구현 시 주의

| 주의사항 | 근거 |
| --- | --- |
| AI 결과에 금융 금액 필드를 별도로 저장하지 않는다. | BR-013, FR-AI-005 |
| 금액 · 날짜가 필요하면 Simulation Result를 참조한다. | FR-AI-005 |
| 하나의 Plan을 "최적"이라고 단정하지 않는다. | FR-AI-009 |
| 서로 다른 Trade-off의 Plan을 최대 3개 제공한다. | FR-AI-007, FR-OPT-008 |
| feasible=false도 정상 결과다. | FR-OPT-010, BR-014 |
| 사용 데이터의 scenarioVersion · twinVersion을 항상 노출한다. | FR-AI-014 |
| selectedVariables의 reason은 공개 가능한 업무 사유만 저장한다. | FR-AI-004, FR-AI-015 |
| LLM의 내부 Chain-of-Thought를 응답하거나 저장하지 않는다. | 구현 보안 원칙 |

---

### 검증 항목

- [ ] AI_CFO가 JOB-01·02에서 조회되고 성공한 resultRef가 해당 AI-09 결과를 가리킨다.
- [ ] Job 미완료·타 사업장·해 없음·AI 설명 장애를 구분한다.
- [ ] 수치·날짜는 후보 Engine 결과와 같고 잠긴 조건을 변경하지 않는다.

## [AI-10] AI 질의 대화 생성
> [!WARNING]
> 상태: `DEPRECATED` · 담당자: 고대영
> 챗봇 대화 내역을 서버에 저장하지 않기로 결정했다 (FR-AI-021, BR-044). 서버에 대화를 만들지 않는다. 질의 가능 범위는 `AI-14`, 질문은 `AI-11`을 사용한다.
> 대체 API: `AI-11` · 종료 일정: v1.5 구현 착수 시점부터 신규 호출 금지. 행은 이력 추적을 위해 남긴다.


| 항목 | 내용 |
| --- | --- |
| 상태 | `DEPRECATED` |
| 담당자 | 고대영 |
| 담당 서비스 | Simulation Service (AI Orchestrator 연동) |
| 요구사항 | FR-AI-016, FR-AI-017, FR-AI-018, FR-AI-019, FR-AI-020, FR-AI-021 · BR-044, BR-045 |
| 인증 | Bearer Access Token |

현재 사업장과 선택 저장 계획을 근거 범위로 고정한 조회·설명 전용 대화를 생성한다.

### 1. Request

`POST /api/v1/businesses/{businessId}/stores/{storeId}/ai/conversations`



| 필드 | 설명 | 타입 | 필수 |
| --- | --- | --- | --- |
| scenarioId | 질문의 기준으로 삼을 저장 계획 | string | X |
| allowExternalSources | 이 대화에서 외부 상권 데이터를 사용하도록 사용자가 명시적으로 허용했는지 여부. 기본값 `false` | boolean | X |

```json
{
  "scenarioId": "scn_01",
  "allowExternalSources": false
}
```

`allowExternalSources=true`는 대화 생성 화면의 별도 선택을 거쳐야 하며 이 대화에만 적용한다. 선택값은 생성 후 변경하지 않는다. 외부 자료를 새로 허용하거나 철회하려면 새 대화를 생성해 기존 답변의 출처 조건을 보존한다.

`capabilities[].reasonCode`는 `EXTERNAL_SOURCE_CONSENT_REQUIRED`, `CAPABILITY_NOT_INTEGRATED`, `NO_DATA_AVAILABLE`, `DATA_SOURCE_DISCONNECTED`, `DATA_STALE`, `EXTERNAL_PROVIDER_UNAVAILABLE` 중 하나를 사용한다. 동의 없음은 `DISABLED_BY_USER`, 오래된 자료는 `DEGRADED`, 미연동·자료 없음·연결 해제는 `UNAVAILABLE`로 표현한다. 제공자 장애가 일부 기능에만 영향을 주면 `DEGRADED`, 해당 기능 전체를 막으면 `UNAVAILABLE`로 표현한다.

### 2. Response — 201 Created

#### Header

| Header | 설명 |
| --- | --- |
| `Location` | `/api/v1/businesses/{businessId}/stores/{storeId}/ai/conversations/{conversationId}` |
| `X-Request-Id` | 요청 추적 ID |

#### Body

| 필드 | 설명 | 타입 |
| --- | --- | --- |
| conversationId | 대화 ID | string |
| businessId | 권한 사업장 범위 | string |
| storeId | 분석 매장 범위 | string |
| status | 대화 상태. `ACTIVE` | enum |
| title | 목록 표시용 제목. 첫 질문 전에는 `새 대화` | string |
| scenario | 고정한 저장 계획 ID·이름 Snapshot. 계획을 선택하지 않았으면 null | object |
| basis | Twin·Scenario 버전 | object |
| externalSources | 외부 자료 허용·가용 상태 | object |
| externalSources.allowed | 사용자가 이 대화에 외부 자료 사용을 허용했는지 | boolean |
| externalSources.consentStatus | `GRANTED` \| `NOT_GRANTED` | enum |
| externalSources.consentedAt | 허용 시각. 미허용이면 null | datetime |
| externalSources.availability | `AVAILABLE` \| `DEGRADED` \| `UNAVAILABLE` \| `DISABLED_BY_USER` | enum |
| capabilities | 화면이 노출할 수 있는 질의 기능과 현재 가용 상태 | array<object> |
| capabilities[].code | 공개 기능 코드. 내부 Tool 이름을 노출하지 않음 | string |
| capabilities[].sourceType | `STORE` \| `PLAN` \| `EXTERNAL` | enum |
| capabilities[].status | `AVAILABLE` \| `DEGRADED` \| `UNAVAILABLE` \| `DISABLED_BY_USER` | enum |
| capabilities[].reasonCode | 비가용 이유. 가용하면 null | string |
| capabilities[].asOf | 데이터 기준 시각. 알 수 없으면 null | datetime |
| createdAt | 생성 시각 | datetime |
| updatedAt | 마지막 메시지 시각. 질문 전에는 createdAt과 같음 | datetime |
| expiresAt | MVP 기본 마지막 활동 후 90일인 보존 만료 시각. 배포 설정 가능 | datetime |

```json
{
  "conversationId": "conv_01",
  "businessId": "biz_01",
  "storeId": "str_01",
  "status": "ACTIVE",
  "title": "새 대화",
  "scenario": {
    "scenarioId": "scn_01",
    "name": "겨울 확장 계획"
  },
  "basis": {
    "twinVersion": 14,
    "scenarioVersion": 5,
    "asOf": "2026-09-02T10:00:00+09:00",
    "stale": false
  },
  "externalSources": {
    "allowed": false,
    "consentStatus": "NOT_GRANTED",
    "consentedAt": null,
    "availability": "DISABLED_BY_USER"
  },
  "capabilities": [
    {
      "code": "STORE_FINANCIAL_READ",
      "sourceType": "STORE",
      "status": "AVAILABLE",
      "reasonCode": null,
      "asOf": "2026-09-02T10:00:00+09:00"
    },
    {
      "code": "PLAN_RESULT_READ",
      "sourceType": "PLAN",
      "status": "AVAILABLE",
      "reasonCode": null,
      "asOf": "2026-09-02T10:00:00+09:00"
    },
    {
      "code": "COMMERCIAL_AREA_READ",
      "sourceType": "EXTERNAL",
      "status": "DISABLED_BY_USER",
      "reasonCode": "EXTERNAL_SOURCE_CONSENT_REQUIRED",
      "asOf": null
    }
  ],
  "createdAt": "2026-09-02T10:00:00+09:00",
  "updatedAt": "2026-09-02T10:00:00+09:00",
  "expiresAt": "2026-12-01T10:00:00+09:00"
}
```

### 3. 오류 계약

| HTTP | code | 조건 |
| --- | --- | --- |
| 401 | UNAUTHORIZED | 인증 실패 또는 Access Token 만료 |
| 404 | RESOURCE_NOT_FOUND | 사업장·매장·대상 리소스가 없거나 접근할 수 없음 |
| 409 | TWIN_NOT_READY | 확정 Twin이 없어 질의 근거를 고정할 수 없음 |
| 409 | VERSION_CONFLICT | 저장 계획 또는 기준 버전 충돌 |

### 4. 프런트 처리

- 사용 중인 가게와 계획 이름을 대화 상단에 표시한다.
- 변경·송금 기능이 없음을 안내한다.
- 외부 자료 허용 선택은 대화 생성 전에 표시하고 기본값을 끈 상태로 둔다.
- `capabilities[].status=AVAILABLE`인 범위만 추천 질문으로 노출한다. 배달·SNS·경쟁업체·행사 기능은 실제 Adapter가 `AVAILABLE`로 반환하기 전까지 표시하지 않는다.

### 5. 백엔드·데이터 구현 메모

- Tool에 원문 계좌번호·인증정보를 제공하지 않는다.
- 대화 생성 시 기준 버전을 고정해 답변마다 추적한다.
- 대화와 메시지의 보존 기간은 MVP 기본 마지막 활동 후 90일이며 배포 설정으로 조정하고 `expiresAt`을 갱신한다. 정책은 `REVIEW` 합의에서 확정하며 새 대화 생성은 기존 대화를 삭제하지 않는다.
- 외부 자료 허용 여부와 capability 결과를 감사 로그에 남기되 내부 Tool 이름과 민감정보는 응답하지 않는다.

### 6. 검증 항목

- [ ] 다른 사업장 scenarioId를 404로 처리한다.
- [ ] capabilities에 쓰기 Tool이 포함되지 않고 비가용 기능이 추천 질문에 노출되지 않는다.
- [ ] `allowExternalSources=false`이면 외부 Tool을 호출하지 않는다.
- [ ] `Location`이 AI-12의 canonical 대화 조회 URL과 일치한다.


---

## [AI-11] AI 질문 전송

| 항목 | 내용 |
| --- | --- |
| 상태 | `REVIEW` |
| 담당자 | 고대영 |
| 담당 서비스 | Simulation Service (AI Orchestrator 연동) |
| 요구사항 | FR-AI-016, FR-AI-017, FR-AI-018, FR-AI-019, FR-AI-020, FR-AI-021 · BR-044, BR-045 |
| 인증 | Bearer Access Token |

가게 매출·비용·순현금흐름·정산·저장 계획에 대한 질문에 **동기로 답한다**. 답변의 금융 숫자는 조회 Tool 결과에서만 가져오고, 서버는 질문·답변을 저장하지 않는다 (FR-AI-021).

> [!IMPORTANT]
> **대화 상태가 서버에 없다.** 이전 대화 맥락이 필요하면 클라이언트가 `history`로 보낸다.
> 서버는 그것을 참고 텍스트로만 쓰고, **Tool 선택·권한·기준 버전은 요청 컨텍스트로 고정**한다.
> 그래서 `history`가 조작돼도 답변의 금액·날짜는 매번 Tool 결과로 재검증되어 잘못된 값이 나올 수 없다.

### 1. Request

`POST /api/v1/businesses/{businessId}/stores/{storeId}/ai/questions`

> [!NOTE]
> **내부 경로는 `POST /internal/stores/{storeId}/ai/questions`다.** 위 공개 경로는 Gateway 몫이고 그 라우팅 계층은 아직 없다. `businessId`를 내부 경로에 두지 않는다 — 범위는 헤더(`X-Business-Id`)가 정본이다 (`OQ-013`). 구현: `simulation-service`의 `ChatQuestionController`.

#### Header

| Header | 설명 | 타입 | 필수 |
| --- | --- | --- | --- |
| `Authorization` | Bearer Access Token | string | O |
| `X-Request-Id` | 요청 추적 ID. 없으면 서버 생성 | string | X |

`Idempotency-Key`를 쓰지 않는다. 서버 상태를 만들지 않으므로 중복 요청이 중복 레코드를 만들 수 없다.

#### Body

| 필드 | 설명 | 타입 | 필수 |
| --- | --- | --- | --- |
| content | 사용자 질문. 최대 1,000자 | string | O |
| scenarioId | 질문의 기준으로 삼을 저장 계획. 없으면 계획 근거 없이 답한다 | string | X |
| allowExternalSources | 이 질문에 외부 상권 자료 사용을 허용하는지. 기본값 `false` | boolean | X |
| expectedBasis | 사용자가 보고 있는 Twin·Scenario 버전 | object | **O** |
| expectedBasis.twinVersion | 화면이 근거로 삼은 Twin 버전 번호. `AI-14`의 `basis`에서 온다 | number | O |
| expectedBasis.scenarioVersion | 계획 버전. `scenarioId`가 없으면 생략한다 | number | X |
| history | 이전 대화 맥락. 최근 **10턴**·총 **4,000자** 이내로 클라이언트가 보낸다 | array&lt;object&gt; | X |
| history[].role | `USER` 또는 `ASSISTANT` | enum | O |
| history[].content | 해당 턴의 텍스트 | string | O |
| plan | 직전 답변의 가정 계산 계획 바구니(`collect.items` 값 그대로, 최대 5). 서버가 이번 가정 계산 호출과 합친다 — 바구니의 한 계획 값만 답하면 그 계획만 갱신하고 나머지는 유지, "같이·추가" 면 더한다. 금액·시작 달은 서버가 다시 사장님 말로 거른다 (Spec 2026-09-27-chat-plan-basket) | array&lt;object&gt; | X |
| plan[].presetId · title · amount · startMonth · durationMonths | 계획 원소. 모두 nullable | object | O |

```json
{
  "content": "이 계획에서 가장 위험한 달과 이유가 뭐야?",
  "scenarioId": "scn_01",
  "allowExternalSources": false,
  "expectedBasis": { "twinVersion": 14, "scenarioVersion": 5 },
  "history": [
    { "role": "USER", "content": "9월 매출 알려줘" },
    { "role": "ASSISTANT", "content": "9월 매출은 12,400,000원입니다." }
  ]
}
```

`allowExternalSources`는 **요청 단위**다. 대화 상태가 없으므로 대화 생성 시 고정하는 방식을 쓰지 않는다. 화면은 외부 자료 사용 여부를 질문마다 유지하거나 매번 물어볼 수 있고, 어느 쪽이든 서버는 이 요청의 값만 본다.

`history`가 상한을 넘으면 서버가 **오래된 턴부터 잘라내고** 요청을 거절하지 않는다. 맥락은 보조 정보이므로 잘려도 답변이 성립한다. 모르는 `role`도 그 턴만 버린다.

**`history`는 Tool 선택(`AI-I01`)에만 전달된다.** 문장 생성(`AI-I02`)에는 넘기지 않는다 — 이전 턴의 숫자가 재인용되면 그 숫자는 이번 요청의 `metrics`에 없어서 답변 전체가 폐기된다. 맥락은 "무엇을 조회할지"를 정하는 데만 필요하다.

> [!IMPORTANT]
> **`expectedBasis.twinVersion`은 필수다** (2026-09-09 결정, `OQ-020` `RESOLVED`). 없으면 `400`이다.
>
> **왜 선택이 아닌가.** Simulation은 `financial` 스키마를 읽을 수 없고(CLAUDE.md §6) `FIN-I01`이 미구현이라, **최신 Twin 버전을 스스로 확인할 방법이 없다.** 서버가 고정할 수 없는 값을 선택 필드로 두면 "안 주면 무엇을 기준으로 답하는가"에 답이 없다.
>
> **어디서 얻는가.** `AI-14`(질의 가능 범위)가 돌려준 `basis`를 그대로 넘긴다 — `AI-14` §5가 이미 그렇게 쓰도록 정의한다. 화면은 질문 전에 `AI-14`를 한 번 부른다.
>
> **틀린 값을 보내면.** 조회 후 `FIN-I02`가 보고한 버전이 이 값과 다르면 `409 VERSION_CONFLICT`다 — 사용자 화면이 오래된 것이므로 새로고침을 유도한다. 임의의 버전을 보내도 남의 데이터를 볼 수는 없다: 범위는 헤더가 정하고 버전은 조회 후 대조된다.

### 2. Response — 200 OK

#### Header

| Header | 설명 |
| --- | --- |
| `X-Request-Id` | 요청 추적 ID |

#### Body

| 필드 | 설명 | 타입 |
| --- | --- | --- |
| answer | 답변 본문. 검증 실패로 폐기되면 null | string |
| answerStatus | 교차검증 결과. `VERIFIED` / `DISCARDED` / `UNAVAILABLE`. 대화 답변은 항상 `VERIFIED`이고 `metrics`가 비어 있다 | enum |
| metrics | 답변 숫자 요약. 숫자가 없으면 빈 배열 | array&lt;object&gt; |
| metrics[].code / label | 안정적인 지표 코드와 표시 이름 | string |
| metrics[].value / unit | Tool에서 검증한 값과 `KRW` / `PERCENT` / `COUNT` / `DAYS` | number / enum |
| metrics[].period | 지표 기준 시작·종료일. 시점 지표는 같은 날짜 | object |
| metrics[].sourceIds | 값을 뒷받침하는 sources[].sourceId | array&lt;string&gt; |
| sources | STORE, PLAN, EXTERNAL 근거 | array&lt;object&gt; |
| sources[].sourceId / type / label | 응답 내 출처 ID, 유형, 표시 이름 | string / enum / string |
| sources[].reference | 내부 원본의 resourceType·referenceId·version. EXTERNAL이면 null | object |
| sources[].provider / dataset | 외부 제공 기관·자료명. EXTERNAL일 때 필수 | string |
| sources[].region / period | 기준 지역·기간. EXTERNAL일 때 필수 | object |
| sources[].updatedAt / retrievedAt | 원자료 갱신·조회 시각. EXTERNAL일 때 필수 | datetime |
| sources[].freshness | `CURRENT` / `STALE` | enum |
| sources[].navigation | `IN_APP` / `EXTERNAL` 원본 이동 kind·href·label | object |
| basis | 사용한 Twin·Scenario 버전과 기준 시각 | object |
| warnings | 일부 자료 없음·연결 해제·외부 장애 등 비치명 경고 | array&lt;object&gt; |
| warnings[].code | `NO_DATA_AVAILABLE` / `DATA_SOURCE_DISCONNECTED` / `DATA_STALE` / `EXTERNAL_PROVIDER_UNAVAILABLE` | enum |
| warnings[].message | 사용자에게 표시할 안전한 안내 | string |
| warnings[].capabilityCode | 영향을 받은 공개 기능 코드. 전체 답변이면 null | string |
| warnings[].retryable | 다시 시도할 수 있는지 | boolean |
| limitations | 해석 한계 | array&lt;string&gt; |
| followUpQuestions | 후속 질문 | array&lt;string&gt; |
| notice | 폐기 시 안내 문구. 정상이면 null | string |
| elapsedMs | 서버 처리 시간. 응답 예산 관측용 | number |
| chart | **선택.** 그래프. 가정 계산·상권 인사이트 답변이 아니면 null (아래 "말로 하는 시뮬레이션"·"상권 인사이트") | object \| null |
| chart.kind | `MONTHLY_BALANCE`(가정 계산) / `START_MONTH_COMPARISON`(시작 달 비교) / `AMOUNT_LIMIT`(한도 찾기) — Spec `2026-09-26-chat-explore-tools`. `AREA_RANKING`(동네 순위) / `AREA_TREND`(동네 vs 우리 가게 추세) / `AREA_EXPANSION`(2호점 비교) — Spec `2026-09-27-chat-agent-and-area-insights` | enum |
| chart.months | x축 라벨. 가정 계산은 `YYYY-MM` — 선 그래프(`MONTHLY_BALANCE`·`AMOUNT_LIMIT`)는 12개, `START_MONTH_COMPARISON`은 **계산한 시작 달**(12개 이하). `AREA_*`는 동 이름("역삼1동")·분기("2025년 1분기")·후보("마포구 서교동", 마지막 "우리 동네 역삼1동") | array&lt;string&gt; |
| chart.series[] | `{key, label, values}`. `key`는 `BASELINE`(지금 그대로) / `PLAN`(이 계획 — 계획 여럿이면 합친 잔액, 라벨 "계획 N개 함께") / `PLAN_MIN_BY_START`(시작 달별 가장 적은 월말 잔액) / `PLAN_AT_LIMIT`(찾은 한도 금액 적용) / `AREA_PER_STORE_SALES`(점포당 월평균 매출, 원) / `STORE_MONTHLY_SALES`(우리 가게 월평균 매출, 원) / `AREA_STORE_COUNT`(경쟁 점포 수, **개 — 원 아님**). `values`는 `months`와 같은 길이의 정수 | array&lt;object&gt; |
| chart.reserve | 최소 유지 잔액 선(원). 모르면 null. `AREA_*`는 항상 null | number \| null |
| chart.highlight | `months`에서 강조할 칸 인덱스(우리 동네). 없으면 null — 가정 계산·`AREA_TREND`는 null | number \| null |
| collect | **선택.** 가정 계산(`WHAT_IF_SIMULATE`·`WHAT_IF_BEST_START`·`WHAT_IF_LIMIT`) 턴에서 모은 조건 `{tool, title, presetId, amount, startMonth, durationMonths, missing, items}`. 되묻기·계산 완료 턴에만 있고 그 밖에는 null (아래 "대화로 조건 모으기") | object \| null |
| collect.items | 함께 모은 계획 전부 `[{title, presetId, amount, startMonth, durationMonths, missing}]`. 늘 1개 이상 — 계획 하나면 최상위와 같은 원소 하나. 최상위 필드는 **초점 계획**(빠진 게 있는 첫 계획, 없으면 마지막) — Spec `2026-09-27-chat-plan-basket` | array&lt;object&gt; |
| actions | **선택.** 답변 아래 버튼. 없으면 빈 배열 | array&lt;object&gt; |
| actions[].type / label | `OPEN_SIMULATION` / 버튼 문구 | enum / string |
| actions[].payload | 사장님이 말한 카드 초안 `{presetId, title, amount, startMonth, durationMonths, items}`. 모르는 값은 null. 최상위 필드는 첫 카드 | object |
| actions[].payload.items | 화면이 채울 카드 전부 `[{presetId, title, amount, startMonth, durationMonths}]`. 늘 1개 이상 — Spec `2026-09-27-chat-plan-basket` | array&lt;object&gt; |
| links | (선택) 답변 아래 이동 버튼. 근거에 계획 결과가 있으면 `{type:"RESULT", resultId, label:"결과 자세히 보기"}`. 경로는 화면이 만든다(`/scenarios/result?resultId=`). 없으면 빈 배열 — Spec `2026-09-26-ai-chat-demo-upgrade` C3 | array&lt;object&gt; |

```json
{
  "answer": "가장 적게 남는 달은 2027년 1월입니다.",
  "answerStatus": "VERIFIED",
  "metrics": [
    {
      "code": "MINIMUM_BALANCE",
      "label": "최저 잔액",
      "value": 1420000,
      "unit": "KRW",
      "period": { "from": "2027-01-01", "to": "2027-01-31" },
      "sourceIds": ["src_01"]
    }
  ],
  "sources": [
    {
      "sourceId": "src_01",
      "type": "PLAN",
      "label": "겨울 확장 계획 결과",
      "reference": { "resourceType": "SIMULATION_RESULT", "referenceId": "res_01", "version": 5 },
      "provider": null,
      "dataset": null,
      "region": null,
      "period": { "from": "2026-10-01", "to": "2027-09-30" },
      "updatedAt": "2026-09-02T10:00:00+09:00",
      "retrievedAt": "2026-09-02T10:05:03+09:00",
      "freshness": "CURRENT",
      "navigation": { "kind": "IN_APP", "href": "/stores/str_01/scenarios/scn_01/results/res_01", "label": "계획 결과 보기" }
    }
  ],
  "basis": { "twinVersion": 14, "scenarioVersion": 5, "asOf": "2026-09-02T10:00:00+09:00", "stale": false },
  "warnings": [],
  "limitations": ["향후 매출은 예측값입니다."],
  "followUpQuestions": ["광고 실행 월을 바꿔볼까요?"],
  "notice": null,
  "elapsedMs": 8120
}
```

**교차검증 실패 (AI 답변 폐기)**

```json
{
  "answer": null,
  "answerStatus": "DISCARDED",
  "metrics": [],
  "sources": [],
  "basis": { "twinVersion": 14, "scenarioVersion": 5, "asOf": "2026-09-02T10:00:00+09:00", "stale": false },
  "warnings": [],
  "limitations": [],
  "followUpQuestions": [],
  "notice": "답변이 계산 결과와 일치하지 않아 표시하지 않습니다. 계획 결과 화면에서 값을 확인해 주세요.",
  "elapsedMs": 11430
}
```

### 3. 응답 예산 — 60초 벽을 넘기지 않는다

동기 처리이므로 Nginx `proxy_read_timeout 60s` 안에서 끝나야 한다. **서버가 Nginx보다 먼저 끊는다** — 그래야 사용자가 `504` 대신 원인과 재시도 안내를 받는다.

| 단계 | 상한 |
| --- | --- |
| Tool 선택 (LLM 1차) | 8초 |
| Tool 조회 (병렬) | 5초 |
| 답변 생성 (LLM 2차, 자기검증 재생성 포함) | 25초 |
| 교차검증 | 2초 |
| **합계 예산** | **40초** |

**전체** 예산을 초과하면 `503 AI_UNAVAILABLE`에 `Retry-After`를 붙여 반환한다. 부분 결과를 억지로 만들지 않는다.

#### 대화 답변 — 근거 데이터를 쓰지 않는 답 (`S15P21A308-453`)

`AI-11`은 답변을 두 종류로 만든다.

| | **데이터 답변** | **대화 답변** |
| --- | --- | --- |
| 예 | "저번달 매출은?" | "안녕하세요", "뭘 도와줄 수 있어?" |
| `metrics`·`sources` | 조회 결과 | **빈 배열** |
| 검증 | 숫자가 `metrics`와 다르면 폐기 | **숫자·날짜가 하나라도 있으면 폐기** |
| `answerStatus` | `VERIFIED` / `DISCARDED` / `UNAVAILABLE` | `VERIFIED` |

**판정 방향이 반대다.** 대화 답변은 아무것도 조회하지 않았으므로 문장에 나타난 금액·날짜는 전부 지어낸 것이다. 그래서 숫자를 한 글자도 쓰지 않는 것이 이 종류의 정의이자 안전장치다 — 금액을 말할 수 없으면 금융 판단을 할 수 없다 (`CLAUDE.md` §7). 수치 없는 판단("안전합니다")도 같은 이유로 막는다.

> [!IMPORTANT]
> **데이터 답변의 "숫자 없는 문장은 통과시키지 않는다" 규칙은 그대로다.** 대화 답변은 그 규칙의 예외가 아니라 다른 종류의 답변이다. `VerificationResult.passed()`는 바뀌지 않았다.

**새 `answerStatus` 값을 만들지 않는다.** 화면이 하는 일이 같다 — 본문을 그리고 후속 질문을 보여 준다 (`OQ-016`이 두 API의 상태값을 일부러 통일한 것과 같은 이유). `metrics`가 비어 있다는 사실로 구분할 수 있다.

**"무엇을 도와줄 수 있는지"는 서버가 답한다.** 내용은 `capabilities[]`에서 나오고 LLM은 문장만 만든다. 모델에게 맡기면 없는 기능을 지어내고, 사장님은 그 말을 믿고 헛걸음한다. 쓸 수 있는 근거가 바뀌면 답도 따라 바뀐다.

**분류는 `AI-I01`이 한다.** 같은 호출에 필드 하나가 늘 뿐이라 추가 비용이 없다. **애매하면 데이터 답변으로 기울인다** — 손해가 비대칭이기 때문이다. 데이터로 잘못 분류하면 지금까지의 동작과 같지만, 반대로 잘못 가면 근거 없이 판단을 말하게 된다. `"이번 달 괜찮아?"`는 대화가 아니라 데이터다.

**LLM이 실패해도 답한다.** 같은 재료로 서버가 템플릿 문장을 만든다. 인사에 실패하는 챗봇은 고장 난 것으로 보인다.

다만 LLM 단계만 실패·초과하고 예산이 남아 있으면 `200` + `answerStatus=UNAVAILABLE`로 **조회한 수치는 돌려준다** (`OQ-016`). 수치는 이미 손에 있으므로 버릴 이유가 없다.

#### 말로 하는 시뮬레이션 — 가정 계산 (Spec `2026-09-26-ai-chat-demo-upgrade` §E)

"12월에 알바 한 명 더 뽑으면?"처럼 아직 하지 않은 계획을 물으면 내부 Tool `WHAT_IF_SIMULATE`(공개 기능 코드 `WHAT_IF_SIMULATION`)가 답한다.

| 단계 | 누가 | 무엇을 |
| --- | --- | --- |
| 카드 초안 | AI (`AI-I01` 파라미터) | 프리셋·제목·돈 흐름·금액·시작 달·기간으로 옮긴다. **말하지 않은 값은 넣지 않는다** |
| 대조 | Backend | 금액·시작 달·기간이 **사장님 말(이번 질문과 앞선 질문)에 그대로 있는지** 확인하고 없으면 지운다 (FR-SIM-014) |
| 계산 | Engine | 지금 Twin 하나로 "지금 그대로(카드 0장)"와 "이 계획" 12개월을 `CARD-08` 미리보기와 **같은 경로**로 계산한다. **아무 행도 저장하지 않는다** (FR-AI-020) |
| 문장 | AI (`AI-I02`) | 2~3문장. 모든 금액·달을 교차검증하고 어긋나면 문장만 버린다. **`chart`는 남는다** |

- **금액·시작 달을 모르면 되묻는다.** 서버가 만든 문장(`answerStatus=VERIFIED`, `metrics=[]`, `chart=null`)으로 빠진 항목만 묻는다. 금액을 짐작해 채우지 않는다. 백엔드 프리셋에는 기본 금액이 없으므로 "기본값 기준" 계산은 없다.
- 기간을 말하지 않은 반복 카드는 **12개월 범위 끝까지** 계속된다고 보고 계산하고 그 사실을 `limitations`에 적는다.
- 비율·일수로 계산하는 카드(가격 인상·정산 지연 등)는 챗봇에서 계산하지 않고 시뮬레이션 화면으로 안내한다. 시작 달이 기준 12개월 밖이면 계산 가능한 기간을 알려 준다. 확정 Twin이 없으면 "분석을 먼저 완료해 주세요".
- 최소 유지 잔액은 그 Twin 버전의 기준 미래(`TWIN-05`)가 고정한 값이다. 없으면 비교하지 않고 `limitations`에 적는다.
- `actions[OPEN_SIMULATION]`은 **화면 이동뿐이다.** 서버는 아무것도 만들지 않는다 — 사장님이 시뮬레이션에서 카드를 직접 넣고 저장한다.

```json
{
  "answer": "12월에 알바를 뽑아도 가장 빠듯한 2027년 3월 월말 잔액이 24,300,000원으로 최소 유지 잔액 5,000,000원보다 여유가 있어요. 1년 뒤엔 지금보다 9,000,000원 적게 남아요.",
  "answerStatus": "VERIFIED",
  "metrics": [
    { "code": "WHAT_IF_PLAN_MIN_BALANCE", "label": "이 계획을 시작한 뒤 가장 빠듯한 달(2027년 3월) 월말 잔액", "value": 24300000, "unit": "KRW",
      "period": { "from": "2027-03-01", "to": "2027-03-31" }, "sourceIds": ["src_1"], "cited": true },
    { "code": "WHAT_IF_ENDING_GAP", "label": "1년 뒤 지금 그대로보다 적게 남는 돈", "value": 9000000, "unit": "KRW",
      "period": { "from": "2026-09-01", "to": "2027-08-31" }, "sourceIds": ["src_1"], "cited": true }
  ],
  "sources": [
    { "sourceId": "src_1", "type": "STORE", "label": "지금 가게 흐름에 이 계획을 더한 가정 계산 (저장 안 함)",
      "reference": { "resourceType": "FINANCIAL_TWIN", "referenceId": null, "version": 14 } }
  ],
  "limitations": ["챗봇의 가정 계산은 저장되지 않습니다. 계획으로 남기려면 시뮬레이션에서 직접 추가해 저장해 주세요."],
  "chart": {
    "kind": "MONTHLY_BALANCE",
    "months": ["2026-09", "2026-10", "…", "2027-08"],
    "series": [
      { "key": "BASELINE", "label": "지금 그대로", "values": [31000000, 30800000, "…", 33300000] },
      { "key": "PLAN", "label": "이 계획", "values": [31000000, 30800000, "…", 24300000] }
    ],
    "reserve": 5000000
  },
  "actions": [
    { "type": "OPEN_SIMULATION", "label": "이 계획으로 시뮬레이션 열기",
      "payload": { "presetId": "hire-part-timer", "title": "알바 채용", "amount": 1200000, "startMonth": "2026-12", "durationMonths": 9 } }
  ]
}
```

#### 최적 시작 달·한도 찾기 (Spec `2026-09-26-chat-explore-tools` §A·§B)

엔진을 **여러 번** 돌려 답을 찾는 가정 질문이다. 내부 Tool 2개를 더했고 **공개 기능 코드는 기존 `WHAT_IF_SIMULATION`을 그대로 쓴다** (새 코드 없음 — `AI-14` `capabilities[]` 불변). 둘 다 저장하지 않고(FR-AI-020), 한 질문에 Twin Snapshot은 한 번만 읽으며, 각 계산은 위 가정 계산과 **같은 Engine 경로**다.

| 내부 Tool | 질문 예 | AI 초안 | 서버가 찾는 값 | `chart.kind` |
| --- | --- | --- | --- | --- |
| `WHAT_IF_BEST_START` | "인테리어 500만원, 언제 하는 게 제일 안전해?" | 무엇·금액·(기간) — 금액을 말하지 않았으면 되묻는다 | 시작 달 (계산 기간 12개월 각각) | `START_MONTH_COMPARISON` |
| `WHAT_IF_LIMIT` | "월 인건비 얼마까지 늘려도 괜찮아?" | 무엇·(시작 달)·(기간) — 무엇인지 모르면 되묻는다 | 금액 (1만원 단위 이진 탐색) | `AMOUNT_LIMIT` |

- **시작 달 비교**: 시작 달마다 **그 달부터 계산 기간 끝까지**의 가장 낮은 월말 잔액을 비교한다(시작 전 달은 계획과 무관). 지표 `BEST_START_*` — 가장 여유 있는/빠듯한 시작 달(`timepoints`)과 그 최저 잔액, 가장 여유 있는 달의 최소 유지 잔액 대비 여유, 최소 유지 잔액 미달 시작 달 수(`건`), 지금 그대로의 최저 잔액. 기간을 말했으면 그 기간이 계산 기간 안에 다 들어가는 시작 달만 비교한다(`months`가 12개보다 적을 수 있다). 기간을 말하지 않은 반복 카드는 시작 달마다 기간 끝까지로 보고 `limitations`에 밝힌다. 동점이면 이른 달. 문장은 **비교 결과로만** 말하고 한 달을 권하지 않는다(FR-AI-009). 버튼 초안의 `startMonth`는 가장 여유 있는 달이다.
- **한도 찾기**: 나가는 돈만 대상이다(들어오는 돈·줄어드는 비용은 한도가 없다고 안내). 기준은 최소 유지 잔액, 모르면 **0원**이며 `limitations`에 밝힌다. 시작 달을 말하지 않으면 계산 기간 첫 달부터, 기간을 말하지 않으면 기간 끝까지로 보고 밝힌다. Engine 호출 **16회**·탐색 **3초** 상한(Tool 대기 상한 5초 안) — 넘기면 확인한 범위(`LIMIT_MAX_AMOUNT` = 지켜짐을 확인한 금액, `LIMIT_UPPER_BOUND` = 모자람을 확인한 금액)만 말한다. 지표 `LIMIT_*` — 최대 금액, 그 금액일 때 최저 월말 잔액과 그 달, 1만원 더 쓰면 처음 모자라는 달(`timepoints`), 탐색 단위(`LIMIT_STEP`=10,000원). 지금 그대로도 기준보다 낮아지면 한도는 0원이고 버튼 초안 `amount`는 `null`이다.
- 교차검증은 위와 같다 — 어긋나면 문장만 버리고 `metrics`·`chart`·`actions`는 남는다.

```json
{
  "answer": "계산해 보니 2027년 2월에 시작할 때 가장 여유가 있어요(가장 낮은 월말 잔액 8,000,000원). 2026년 3월에 시작하면 가장 빠듯해요(0원).",
  "chart": {
    "kind": "START_MONTH_COMPARISON",
    "months": ["2026-03", "2026-04", "…", "2027-02"],
    "series": [{ "key": "PLAN_MIN_BY_START", "label": "시작 달별 가장 적은 월말 잔액", "values": [0, 1000000, "…", 8000000] }],
    "reserve": 500000
  },
  "actions": [{ "type": "OPEN_SIMULATION", "label": "이 계획으로 시뮬레이션 열기",
    "payload": { "presetId": null, "title": "인테리어", "amount": 2000000, "startMonth": "2027-02", "durationMonths": 1 } }]
}
```

```json
{
  "answer": "계산해 보니 매달 1,040,000원까지는 최소 유지 잔액을 지켜요. 그때 가장 빠듯한 2027년 2월 월말 잔액이 520,000원이에요. 10,000원만 더 쓰면 2027년 1월에 처음 모자라요.",
  "chart": {
    "kind": "AMOUNT_LIMIT",
    "months": ["2026-03", "…", "2027-02"],
    "series": [
      { "key": "BASELINE", "label": "지금 그대로", "values": [2000000, "…", 13000000] },
      { "key": "PLAN_AT_LIMIT", "label": "찾은 한도 금액으로", "values": [960000, "…", 520000] }
    ],
    "reserve": 500000
  },
  "actions": [{ "type": "OPEN_SIMULATION", "label": "이 계획으로 시뮬레이션 열기",
    "payload": { "presetId": null, "title": "인건비", "amount": 1040000, "startMonth": "2026-03", "durationMonths": 12 } }]
}
```

#### 대화로 조건 모으기 — `collect` (Spec `2026-09-27-chat-agent-and-area-insights`)

가정 계산 턴(되묻기 `NEEDS_INPUT`·계산 완료 `COMPUTED`)에는 지금까지 모은 조건을 `collect`로 싣는다. 화면의 "모은 조건" 카드가 이것으로 그려진다.

- 값은 **가드를 통과한(사장님이 말한) 값만**이다. 서버가 찾거나 가정한 값은 null — 한도 찾기의 금액, 최적 시작 달 찾기의 시작 달, 말하지 않아 가정한 시작 달·기간.
- `missing` ⊆ `WHAT`·`AMOUNT`·`START_MONTH` — 그 도구가 요구하는 것 중 빠진 것. 계산 완료면 빈 배열. 한도 찾기는 금액을, 시작 달 찾기는 시작 달을 요구하지 않으므로 그 값이 null 이어도 `missing`에 없다.
- 되묻기 문장은 서버가 만들고, 빠진 게 여러 개면 **한 번에 하나씩** `WHAT → AMOUNT → START_MONTH` 순서로 묻는다.
- 비율 카드·기간 밖·분석 미완료 등 그 밖의 안내 턴과 가정 계산이 아닌 답변은 `collect=null`.

```json
{
  "answer": "「알바 채용」 계획을 계산하려면 한 달에 드는 금액을 알려 주세요. 금액은 짐작해서 넣지 않아요. 예: '월 ○○만원이면?'",
  "answerStatus": "VERIFIED",
  "chart": null,
  "collect": { "tool": "WHAT_IF_SIMULATE", "title": "알바 채용", "presetId": "hire-part-timer",
    "amount": null, "startMonth": null, "durationMonths": null, "missing": ["AMOUNT", "START_MONTH"],
    "items": [{ "title": "알바 채용", "presetId": "hire-part-timer", "amount": null, "startMonth": null,
      "durationMonths": null, "missing": ["AMOUNT", "START_MONTH"] }] }
}
```

#### 계획 바구니 — 여러 계획을 함께 가정 계산 (Spec `2026-09-27-chat-plan-basket`)

"직원 채용 월 120만원, 12월부터" 뒤에 "아 장비 렌탈도 같이"라고 하면 두 계획을 **합쳐** 계산한다. 요청은 바뀌지 않는다 — 계획 목록은 AI 초안(`AI-I01` 파라미터 `items`, 최대 5개)이 대화에서 만들고, 서버가 원소마다 대조한다.

- **가드는 계획마다.** 금액·시작 달·기간은 사장님 말(이번 질문과 앞선 질문)에 있는 값만 남는다. 계획이 **여럿이면 빠진 값을 앞선 말에서 채우지 않고 되묻는다** — 어느 계획의 값인지 결정적으로 가릴 수 없다. 계획이 하나면 지금과 같다.
- **되묻기**: 빠진 게 있는 첫 계획의 첫 빠진 항목만 묻는다("「장비 렌탈」 계획을 계산하려면 한 달에 드는 금액을 알려 주세요…"). `collect` 최상위는 그 계획, `collect.items`는 전부(계획마다 `missing`).
- **계산**: 같은 Twin Snapshot에 카드 전부를 **한 번에** 얹는다(시뮬레이션 화면의 미리보기와 같은 경로). 기간 밖 시작 달의 1년 뒤 보정은 계획마다. 하나라도 계산할 수 없으면 전체를 계산하지 않는다.
- **응답**: `chart`의 `PLAN`은 전부를 합친 잔액이고 라벨은 "계획 N개 함께"(N≥2). 지표는 합친 결과 그대로이며, N≥2이면 `WHAT_IF_AMOUNT` 대신 계획마다 `WHAT_IF_ITEM_{n}_AMOUNT`(원, 라벨 "「제목」 한 달 금액"/"「제목」 금액")를 싣는다. `WHAT_IF_START_MONTH`·가장 빠듯한 달은 가장 먼저 시작하는 계획부터 본다. `limitations`에 계획별 기간 가정과 "시작 달 찾기·한도 찾기는 계획 하나씩만 계산해요"를 밝힌다.
- 비율·일수 카드가 섞이면 나머지만 계산하지 않고 비율 카드 안내로 돌아간다(부분 계산 금지). 6개 이상이면 앞 5개만 계산하고 `limitations`에 "한 번에 5개까지 계산해요…".
- `WHAT_IF_BEST_START`·`WHAT_IF_LIMIT`은 계획 하나 기준 그대로다. 바구니는 저장하지 않는다(FR-AI-021 — 대화가 사라지면 바구니도 사라진다).

```json
{
  "chart": { "kind": "MONTHLY_BALANCE", "months": ["2026-03", "…", "2027-02"],
    "series": [
      { "key": "BASELINE", "label": "지금 그대로", "values": [-100000, "…", -3400000] },
      { "key": "PLAN", "label": "계획 2개 함께", "values": [-100000, "…", -7900000] }
    ], "reserve": 500000, "highlight": null },
  "actions": [{ "type": "OPEN_SIMULATION", "label": "이 계획으로 시뮬레이션 열기",
    "payload": { "presetId": "hire-staff", "title": "직원 채용", "amount": 1200000, "startMonth": "2026-12", "durationMonths": 3,
      "items": [
        { "presetId": "hire-staff", "title": "직원 채용", "amount": 1200000, "startMonth": "2026-12", "durationMonths": 3 },
        { "presetId": null, "title": "장비 렌탈", "amount": 300000, "startMonth": "2026-12", "durationMonths": 3 }
      ] } }],
  "collect": { "tool": "WHAT_IF_SIMULATE", "title": "장비 렌탈", "presetId": null, "amount": 300000,
    "startMonth": "2026-12", "durationMonths": null, "missing": [],
    "items": [
      { "title": "직원 채용", "presetId": "hire-staff", "amount": 1200000, "startMonth": "2026-12", "durationMonths": null, "missing": [] },
      { "title": "장비 렌탈", "presetId": null, "amount": 300000, "startMonth": "2026-12", "durationMonths": null, "missing": [] }
    ] }
}
```

#### 상권 인사이트 — 순위·추세·2호점 (Spec `2026-09-27-chat-agent-and-area-insights`)

내부 Tool 3개를 더했고 **공개 기능 코드는 기존 `COMMERCIAL_AREA_READ`를 그대로 쓴다** (새 코드 없음). 기준 동·업종은 사업장 상권 프로필에서만 오고, 프로필·자료가 없으면 `warnings[NO_DATA_AVAILABLE]`이다. 점포당 월평균 매출 = 분기 총매출 ÷ 점포 수 ÷ 3 (원, 반올림). 점포 수가 0·없는 동은 뺀다. **순위·평균·중앙값·변화율·Top 5는 서버가 확정한다** — AI는 고르지 않는다.

| 내부 Tool | 질문 예 | `chart.kind` | 지표 |
| --- | --- | --- | --- |
| `COMMERCIAL_AREA_RANKING` | "강남구에서 우리 동네는 몇 등이야?" | `AREA_RANKING` — 같은 구·최신 분기 동, 점포당 월평균 내림차순, `highlight`=우리 동 | `AREA_RANK_POSITION`·`AREA_RANK_TOTAL`(건수) `AREA_RANK_OUR_PER_STORE`·`AREA_RANK_TOP_PER_STORE`·`AREA_RANK_GU_AVERAGE`(원, 구 동들의 단순 평균) |
| `COMMERCIAL_AREA_TREND` | "동네 한식 시장이랑 우리 가게 추세 비교해줘" | `AREA_TREND` — 최근 분기(최대 6) 중 동네·가게 값이 모두 있는 완결 분기 | `AREA_TREND_AREA_CHANGE`·`AREA_TREND_STORE_CHANGE`(%, 첫→마지막. 값은 크기, 방향은 라벨의 "늘어난/줄어든") `AREA_TREND_AREA_LAST`·`AREA_TREND_STORE_LAST`(원) `AREA_TREND_QUARTERS`(건수) |
| `COMMERCIAL_AREA_EXPANSION` | "2호점 내면 어디가 좋아?" | `AREA_EXPANSION` — 후보 최대 5곳 + 마지막 칸 우리 동네(`highlight`) | `AREA_EXPANSION_{1..5}_PER_STORE`(원) `AREA_EXPANSION_{1..5}_STORE_COUNT`(건수) `AREA_EXPANSION_OUR_PER_STORE`(원) `AREA_EXPANSION_MEDIAN_STORE_COUNT`(건수) |

- **추세의 우리 가게 값**은 `FIN-I02`를 12개월 이하 구간으로 나눠 부르고 합친다. 분기 월평균은 세 달 모두 POS 매출이 있으면 POS 기준, 아니면 입금 기준. 0원 달·진행 중인 달이 있는 분기는 쓰지 않는다. 완결 분기가 2개 미만이면 자료 없음. 우리 가게 값의 출처는 `STORE`(내 가게 금융 데이터)로 따로 가리킨다.
- **2호점 후보**: 서울 전체·같은 업종·최신 분기에서 우리 동 제외, 점포 수 3 이상, 점포 수가 그 업종 서울 동들의 중앙값(아래쪽 중앙값) 이하. 점포당 월평균 내림차순 Top 5. `limitations`에 "매출과 경쟁 점포 수만 본 순위예요. 임대료·유동인구는 반영하지 않았어요." — 추천이 아니라 비교다 (FR-AI-009).
- 출처(`sources[].region`)는 근거가 다루는 지역이다 — 순위는 구(`11680` 강남구), 2호점은 서울(`11` 서울특별시), 추세는 우리 동.

```json
{ "chart": { "kind": "AREA_RANKING", "months": ["역삼2동", "신사동", "역삼1동"],
    "series": [{ "key": "AREA_PER_STORE_SALES", "label": "점포당 월평균 매출", "values": [40000000, 30000000, 20000000] }],
    "reserve": null, "highlight": 2 } }
```

```json
{ "chart": { "kind": "AREA_TREND", "months": ["2025년 2분기", "2025년 3분기", "2025년 4분기", "2026년 1분기"],
    "series": [
      { "key": "AREA_PER_STORE_SALES", "label": "점포당 월평균 매출", "values": [11000000, 12000000, 13000000, 14000000] },
      { "key": "STORE_MONTHLY_SALES", "label": "우리 가게 월평균 매출", "values": [30000000, 32000000, 32000000, 33000000] }
    ], "reserve": null, "highlight": null } }
```

```json
{ "chart": { "kind": "AREA_EXPANSION", "months": ["성동구 성수1가1동", "마포구 합정동", "관악구 보라매동", "구로구 구로1동", "송파구 잠실2동", "우리 동네 역삼1동"],
    "series": [
      { "key": "AREA_PER_STORE_SALES", "label": "점포당 월평균 매출", "values": [50000000, 25000000, 18000000, 15000000, 12000000, 20000000] },
      { "key": "AREA_STORE_COUNT", "label": "경쟁 점포 수", "values": [3, 4, 4, 3, 4, 4] }
    ], "reserve": null, "highlight": 5 } }
```

### 4. 오류 계약

| HTTP | code | 조건 |
| --- | --- | --- |
| 400 | VALIDATION_ERROR | 형식·필수값·허용 범위 위반. **`expectedBasis.twinVersion` 누락 포함** |
| 401 | UNAUTHORIZED | 인증 실패 또는 Access Token 만료 |
| 404 | RESOURCE_NOT_FOUND | 사업장·매장·대상 리소스가 없거나 접근할 수 없음 |
| 409 | VERSION_CONFLICT | expectedBasis가 서버가 확인한 기준 버전과 다름 |
| 409 | TWIN_NOT_READY | 확정 Twin이 없어 질의 근거를 고정할 수 없음 |
| 422 | QUESTION_OUT_OF_SCOPE | 지원하지 않는 상태 변경·금융 실행 요청 |
| 422 | AI_CAPABILITY_UNAVAILABLE | 질문에 필요한 데이터가 **전부** 없거나 연결·허용되지 않음 |
| 429 | AI_RATE_LIMITED | AI 사용량 제한 |
| 503 | AI_UNAVAILABLE | **응답 예산(40초) 초과.** AI 장애는 여기 해당하지 않는다 — 아래 참조 |

`429`와 `503`은 `Retry-After` 헤더를 반환한다.

> [!IMPORTANT]
> **AI 장애는 `200` + `answerStatus=UNAVAILABLE` 이다** (2026-09-09 결정, `OQ-016` `RESOLVED`).
>
> `AI-15`와 같은 판정을 쓴다. **두 API 가 다르게 동작하면 프런트가 분기를 두 벌 만들어야 한다.**

| 상황 | 응답 |
| --- | --- |
| LLM 실패·타임아웃을 예산 안에서 감지 | `200` + `answerStatus=UNAVAILABLE` + 조회한 `metrics`·`sources` |
| 조회 Tool 일부 장애 | `200` + `answerStatus=UNAVAILABLE` 또는 `VERIFIED` + `warnings`. **나머지 근거로 답할 수 있으면 답한다** (FR-AI-017, FR-AI-018) |
| **전체 응답 예산 초과** | `503` + `Retry-After` |

`AI_RATE_LIMITED`(429)는 공통 `RATE_LIMITED`와 다르게 다룬다 — **AI 영역만 막고 수치·차트 조회는 계속된다** (FR-AI-013).

**`422`와 `warnings`의 경계**: 필요한 근거가 **하나라도** 있으면 `200`으로 답하고 나머지를 `warnings`에 남긴다. 하나도 없을 때만 `422`다.

### 5. 프런트 처리

- 요청 하나로 답변까지 받는다. 폴링·Job 조회가 없다.
- **질문 전에 "대화는 이 화면을 벗어나면 사라집니다"를 안내한다** (FR-AI-021).
- `새 대화`는 화면 상태 초기화이며 **서버를 호출하지 않는다**.
- 멀티턴이 필요하면 최근 10턴·4,000자 이내로 `history`를 보낸다.
- `answerStatus=DISCARDED`이면 `answer` 대신 `notice`를 표시하고 원본 근거 화면으로 안내한다.
- `metrics`는 API가 준 값·단위만 렌더링하며 본문에서 숫자를 다시 파싱하지 않는다.
- `basis.stale=true` 또는 `sources[].freshness=STALE`이면 오래된 데이터임을 표시한다.
- 사업장·매장을 전환하면 화면 대화를 초기화한다.

### 6. 백엔드·데이터 구현 메모

- **대화·메시지·Job 레코드를 만들지 않는다.** 서버 상태가 없다 (FR-AI-021, BR-044).
- `history`는 프롬프트의 참고 구간에만 넣는다. Tool 선택·권한·기준 버전은 요청 컨텍스트로 고정한다.
- 응답 숫자가 Tool 결과에 존재하지 않으면 답변 전체를 폐기한다. 부분 수정하지 않는다.
- `allowExternalSources=false`이거나 해당 capability가 비가용이면 외부 Tool을 호출하지 않는다.
- `navigation.href`는 Backend가 생성한 허용된 내부 경로 또는 외부 제공기관 URL만 반환하며 LLM이 임의 URL을 만들지 못하게 한다.
- 로그에 질문·답변 본문을 남기지 않는다. `requestId`·Tool·기준 버전·소요·성공 여부만 남긴다 (NFR-034).
- **nullable 필드를 생략하지 않는다.** 값이 없으면 키를 빼는 것이 아니라 `null`을 보낸다 — 위 예시의 `notice`·`provider`·`dataset`·`region`이 그것이다. 생성된 프런트 타입은 이 필드를 "항상 존재하며 null일 수 있음"으로 만들므로, 키가 빠지면 타입과 실제 응답이 어긋난다. Simulation은 `spring.jackson.default-property-inclusion=non_null`이지만 AI 공개 응답 DTO에는 `@JsonInclude(ALWAYS)`를 걸어 이 규칙을 지킨다 (`S15P21A308-446`).

### 7. 검증 항목

- [ ]  요청 하나로 답변이 반환되고 서버에 대화·메시지 레코드가 생기지 않는다.
- [ ]  같은 질문을 두 번 보내도 서버 상태가 증가하지 않는다.
- [ ]  `history`를 조작해도 답변의 금액·날짜가 Tool 결과와 일치한다.
- [ ]  `history`가 상한을 넘으면 오래된 턴이 잘리고 요청은 성공한다.
- [ ]  다른 사업장 데이터가 Tool 결과에 포함되지 않는다.
- [ ]  외부 Tool만 실패하면 내 가게 답변과 외부 자료 이용 불가 경고를 함께 반환한다.
- [ ]  필요한 근거가 전부 없으면 `422 AI_CAPABILITY_UNAVAILABLE`이다.
- [ ]  **AI 장애 시 `200` + `answerStatus=UNAVAILABLE`이며 `503`이 아니다** (OQ-016).
- [ ]  `UNAVAILABLE` 응답에도 조회에 성공한 `metrics`·`sources`가 담겨 있다.
- [ ]  전체 응답 예산 초과 시에만 `503 AI_UNAVAILABLE` + `Retry-After`이며 `504`가 아니다.
- [ ]  숫자 불일치 시 `answerStatus=DISCARDED`이고 `answer`가 null이다.
- [ ]  로그·응답에 원문 계좌번호가 없다.
- [ ]  응답의 `warnings[].capabilityCode`가 **공개 기능 코드**이고, 내부 Tool 목록·파라미터·개수를 드러내지 않는다.

> [!NOTE]
> **"내부 Tool 이름을 노출하지 않는다"의 정확한 뜻** (2026-09-10 정정).
>
> 응답에 나가는 것은 `CapabilityCode`(공개 기능 코드)이고 내부 `ToolCode`가 아니다. 다만 **두 열거형의 상수 이름이 일부 겹친다** — `STORE_FINANCIAL_READ`·`COMMERCIAL_AREA_READ`가 그렇다. 이름이 같다는 사실만으로 계약 위반은 아니다. 공개 코드는 내부 Tool 과 **1:1이 아니며**, 실제로 `PLAN_RESULT_READ` 하나가 내부 `SCENARIO_READ`·`SIMULATION_RESULT_READ` 두 개를 덮는다.
>
> 이 항목이 막으려는 것은 **내부 Tool 의 목록·개수·파라미터 이름이 사용자에게 드러나는 것**이다. 그것이 드러나면 프롬프트 인젝션이 무엇을 노려야 하는지 알게 된다. 상수 이름의 우연한 일치는 그 정보를 주지 않는다.
>
> 이전 문구("응답에 내부 Tool 이름이 없다")는 이 구분을 하지 않아, 구현이 계약을 위반한 것처럼 읽혔다. 공개 코드를 내부와 다른 이름으로 바꾸는 방법도 있으나 두 서비스에 복제된 열거형과 프런트 계약을 함께 바꿔야 해서 채택하지 않았다.


---

## [AI-12] AI 대화 상세·메시지 조회

> [!WARNING]
> 상태: `DEPRECATED` · 담당자: 고대영
> 챗봇 대화 내역을 서버에 저장하지 않기로 결정했다 (FR-AI-021, BR-044). 대화 내역을 서버에 저장하지 않으므로 조회할 대상이 없다. 답변은 `AI-11` 응답으로 즉시 받는다.
> 대체 API: `AI-11` · 종료 일정: v1.5 구현 착수 시점부터 신규 호출 금지. 행은 이력 추적을 위해 남긴다.


| 항목 | 내용 |
| --- | --- |
| 상태 | `DEPRECATED` |
| 담당자 | 고대영 |
| 담당 서비스 | Simulation Service (AI Orchestrator 연동) |
| 요구사항 | FR-AI-016, FR-AI-017, FR-AI-018, FR-AI-019, FR-AI-020, FR-AI-021 |
| 인증 | Bearer Access Token |

대화의 고정 Context와 사용자 질문, 준비 중·완료·실패한 AI 답변, 근거·출처·한계·후속 질문을 페이지 단위로 조회한다. AI-10의 `Location`이 가리키는 canonical 대화 조회 API다.

### 1. Request

`GET /api/v1/businesses/{businessId}/stores/{storeId}/ai/conversations/{conversationId}`

Query: `page`, `size`, `sort=createdAt,asc`.

요청 본문 없음.



### 2. Response — 200 OK

| 필드 | 설명 | 타입 |
| --- | --- | --- |
| conversation | 대화 Context·허용 범위·보존 정보 | object |
| conversation.conversationId | 대화 ID | string |
| conversation.status | `ACTIVE` | enum |
| conversation.title | 목록 표시용 제목 | string |
| conversation.scenario | 고정한 계획 ID·이름 Snapshot. 없으면 null | object |
| conversation.basis | 고정한 Twin·Scenario 버전, 기준 시각, 최신 대비 오래됨 여부 | object |
| conversation.externalSources | AI-10에서 고정한 외부 자료 허용·가용 상태 | object |
| conversation.capabilities | 공개 질의 기능별 현재 상태 | array<object> |
| conversation.createdAt / updatedAt / expiresAt | 생성·마지막 활동·보존 만료 시각 | datetime |
| content | 메시지 목록 | array |
| content[].messageId | 메시지 ID | string |
| content[].role | USER 또는 ASSISTANT | enum |
| content[].content | 질문 또는 답변. ASSISTANT 준비 중·실패 시 null | string |
| content[].replyToMessageId | ASSISTANT가 답하는 USER 메시지 ID | string |
| content[].createdAt / completedAt | 생성·완료 시각 | datetime |
| content[].generation | ASSISTANT 생성 Job 상태. USER 메시지는 null | object |
| content[].generation.jobId | `AI_ANSWER` Job ID | string |
| content[].generation.status | `QUEUED` \| `RUNNING` \| `SUCCEEDED` \| `FAILED` \| `CANCELLED` | enum |
| content[].generation.retryable | JOB-03 재시도 가능 여부 | boolean |
| content[].generation.error | 실패 code·message·hint. 정상이면 null | object |
| content[].metrics | 답변 숫자 요약. 숫자가 없으면 빈 배열 | array<object> |
| content[].metrics[].code / label | 안정적인 지표 코드와 표시 이름 | string |
| content[].metrics[].value / unit | Tool에서 검증한 값과 `KRW` \| `PERCENT` \| `COUNT` \| `DAYS` | number / enum |
| content[].metrics[].period | 지표 기준 시작·종료일. 시점 지표는 같은 날짜 | object |
| content[].metrics[].sourceIds | 값을 뒷받침하는 sources[].sourceId | array<string> |
| content[].sources | STORE, PLAN, EXTERNAL 근거 | array<object> |
| content[].sources[].sourceId / type / label | 메시지 내 출처 ID, 유형, 표시 이름 | string / enum / string |
| content[].sources[].reference | 내부 원본의 resourceType·referenceId·version. EXTERNAL이면 null | object |
| content[].sources[].provider / dataset | 외부 제공 기관·자료명. EXTERNAL일 때 필수 | string |
| content[].sources[].region | 기준 지역 code·name. EXTERNAL일 때 필수 | object |
| content[].sources[].period | 기준 기간 from·to. EXTERNAL일 때 필수 | object |
| content[].sources[].updatedAt / retrievedAt | 원자료 갱신·조회 시각. EXTERNAL일 때 필수 | datetime |
| content[].sources[].freshness | `CURRENT` \| `STALE` | enum |
| content[].sources[].navigation | `IN_APP` \| `EXTERNAL` 원본 이동 kind·href·label | object |
| content[].basis | Twin·Scenario 버전과 기준 시각 | object |
| content[].warnings | 일부 자료 없음·연결 해제·외부 장애 등 비치명 경고 | array<object> |
| content[].warnings[].code | `NO_DATA_AVAILABLE` \| `DATA_SOURCE_DISCONNECTED` \| `DATA_STALE` \| `EXTERNAL_PROVIDER_UNAVAILABLE` | enum |
| content[].warnings[].message | 사용자에게 표시할 안전한 안내 | string |
| content[].warnings[].capabilityCode | 영향을 받은 공개 기능 코드. 전체 답변이면 null | string |
| content[].warnings[].retryable | 같은 대화에서 다시 시도할 수 있는지 | boolean |
| content[].limitations | 해석 한계 | array<string> |
| content[].followUpQuestions | 후속 질문 | array<string> |
| page | 페이지 정보 | object |

```json
{
  "conversation": {
    "conversationId": "conv_01",
    "status": "ACTIVE",
    "title": "겨울 확장 계획의 위험한 달",
    "scenario": {
      "scenarioId": "scn_01",
      "name": "겨울 확장 계획"
    },
    "basis": {
      "twinVersion": 14,
      "scenarioVersion": 5,
      "asOf": "2026-09-02T10:00:00+09:00",
      "stale": false
    },
    "externalSources": {
      "allowed": false,
      "consentStatus": "NOT_GRANTED",
      "consentedAt": null,
      "availability": "DISABLED_BY_USER"
    },
    "capabilities": [
      {
        "code": "STORE_FINANCIAL_READ",
        "sourceType": "STORE",
        "status": "AVAILABLE",
        "reasonCode": null,
        "asOf": "2026-09-02T10:00:00+09:00"
      },
      {
        "code": "PLAN_RESULT_READ",
        "sourceType": "PLAN",
        "status": "AVAILABLE",
        "reasonCode": null,
        "asOf": "2026-09-02T10:00:00+09:00"
      }
    ],
    "createdAt": "2026-09-02T10:00:00+09:00",
    "updatedAt": "2026-09-02T10:05:08+09:00",
    "expiresAt": "2026-12-01T10:05:08+09:00"
  },
  "content": [
    {
      "messageId": "msg_01",
      "role": "USER",
      "content": "이 계획에서 가장 위험한 달과 이유가 뭐야?",
      "replyToMessageId": null,
      "createdAt": "2026-09-02T10:05:00+09:00",
      "completedAt": "2026-09-02T10:05:00+09:00",
      "generation": null,
      "metrics": [],
      "sources": [],
      "basis": {
        "twinVersion": 14,
        "scenarioVersion": 5,
        "asOf": "2026-09-02T10:00:00+09:00"
      },
      "warnings": [],
      "limitations": [],
      "followUpQuestions": []
    },
    {
      "messageId": "msg_02",
      "role": "ASSISTANT",
      "content": "가장 적게 남는 달은 2027년 1월입니다.",
      "replyToMessageId": "msg_01",
      "createdAt": "2026-09-02T10:05:00+09:00",
      "completedAt": "2026-09-02T10:05:08+09:00",
      "generation": {
        "jobId": "job_ai_01",
        "status": "SUCCEEDED",
        "retryable": false,
        "error": null
      },
      "metrics": [
        {
          "code": "MINIMUM_BALANCE",
          "label": "최저 잔액",
          "value": 1420000,
          "unit": "KRW",
          "period": {
            "from": "2027-01-01",
            "to": "2027-01-31"
          },
          "sourceIds": ["src_01"]
        }
      ],
      "sources": [
        {
          "sourceId": "src_01",
          "type": "PLAN",
          "label": "겨울 확장 계획 결과",
          "reference": {
            "resourceType": "SIMULATION_RESULT",
            "referenceId": "res_01",
            "version": 5
          },
          "provider": null,
          "dataset": null,
          "region": null,
          "period": {
            "from": "2026-10-01",
            "to": "2027-09-30"
          },
          "updatedAt": "2026-09-02T10:00:00+09:00",
          "retrievedAt": "2026-09-02T10:05:03+09:00",
          "freshness": "CURRENT",
          "navigation": {
            "kind": "IN_APP",
            "href": "/stores/str_01/scenarios/scn_01/results/res_01",
            "label": "계획 결과 보기"
          }
        }
      ],
      "basis": {
        "twinVersion": 14,
        "scenarioVersion": 5,
        "asOf": "2026-09-02T10:00:00+09:00"
      },
      "warnings": [],
      "limitations": [
        "향후 매출은 예측값입니다."
      ],
      "followUpQuestions": [
        "광고 실행 월을 바꿔볼까요?"
      ]
    }
  ],
  "page": {
    "number": 0,
    "size": 20,
    "totalElements": 2,
    "totalPages": 1
  }
}
```

### 3. 오류 계약

| HTTP | code | 조건 |
| --- | --- | --- |
| 401 | UNAUTHORIZED | 인증 실패 또는 Access Token 만료 |
| 404 | RESOURCE_NOT_FOUND | 사업장·매장·대상 리소스가 없거나 접근할 수 없음 |
| 410 | AI_CONVERSATION_EXPIRED | 마지막 활동 후 보존 기간이 지나 메시지를 조회할 수 없음 |

### 4. 프런트 처리

- 출처를 답변 가까이에 표시하고 외부 출처는 기관·지역·기간·갱신 시점과 원본 이동 링크를 함께 표시한다.
- `generation.status`로 준비 중·성공·실패를 복원한다. `FAILED`이면서 `retryable=true`이면 JOB-03 재시도를 제공하고, 재시도해도 같은 ASSISTANT placeholder를 사용한다.
- `basis.stale=true` 또는 `sources[].freshness=STALE`이면 오래된 데이터임을 표시하고 최신 기준은 새 대화에서 사용하도록 안내한다.
- `warnings`로 데이터 없음·연결 해제·외부 자료 장애를 답변과 구분해 표시한다.
- `metrics`는 API가 준 값·단위만 렌더링하며 본문에서 숫자를 다시 파싱하지 않는다.

### 5. 백엔드·데이터 구현 메모

- 민감정보 마스킹 후 저장·반환한다.
- 대화 기준 버전과 다른 최신 데이터를 조용히 섞지 않는다.
- `metrics[].value`는 Tool 결과와 검증된 표시용 Snapshot이며 별도의 금융 정본으로 사용하지 않는다. 각 값은 하나 이상의 `sourceIds`와 연결한다.
- `navigation.href`는 Backend가 생성한 허용된 내부 경로 또는 외부 제공기관 URL만 반환하며 LLM이 임의 URL을 만들지 못하게 한다.
- ASSISTANT placeholder는 AI-11에서 한 번만 만들고 JOB-03 재시도 시 새 메시지를 추가하지 않는다.

### 6. 검증 항목

- [ ] 모든 완료 ASSISTANT 메시지에 metrics·sources·basis·warnings·limitations·followUpQuestions가 존재한다.
- [ ] 모든 metric이 존재하는 sourceId를 참조하고 값·단위가 Tool 결과와 일치한다.
- [ ] 외부 출처에 제공 기관·자료명·지역·기간·갱신·조회 시각과 허용된 원본 링크가 있다.
- [ ] 새로고침 후 QUEUED·RUNNING·FAILED 상태와 재시도 가능 여부가 복원된다.
- [ ] 원문 계좌번호와 CI가 응답에 없다.

---

## [AI-13] AI 대화 목록 조회
> [!WARNING]
> 상태: `DEPRECATED` · 담당자: 고대영
> 챗봇 대화 내역을 서버에 저장하지 않기로 결정했다 (FR-AI-021, BR-044). 서버에 보존되는 대화가 없다. 대화 목록·복원 기능을 제공하지 않는다.
> 대체 API: `AI-11` · 종료 일정: v1.5 구현 착수 시점부터 신규 호출 금지. 행은 이력 추적을 위해 남긴다.


| 항목 | 내용 |
| --- | --- |
| 상태 | `DEPRECATED` |
| 담당자 | 고대영 |
| 담당 서비스 | Simulation Service (AI Orchestrator 연동) |
| 요구사항 | FR-AI-016, FR-AI-017, FR-AI-018, FR-AI-019, FR-AI-020, FR-AI-021 · BR-044 |
| 인증 | Bearer Access Token |

현재 사업장·매장의 보존 중인 AI 대화를 최근 활동 순으로 조회한다. 사용자는 목록에서 기존 대화를 다시 열고 AI-12로 메시지와 답변 Job 상태를 복원한다.

### 1. Request

`GET /api/v1/businesses/{businessId}/stores/{storeId}/ai/conversations`

Query: `page`, `size`, `sort=updatedAt,desc`.

요청 본문 없음.

### 2. Response — 200 OK

| 필드 | 설명 | 타입 |
| --- | --- | --- |
| content | 보존 중인 대화 목록 | array<object> |
| content[].conversationId | 대화 ID | string |
| content[].status | `ACTIVE` | enum |
| content[].title | 첫 질문을 바탕으로 생성한 안전한 제목. 질문 전에는 `새 대화` | string |
| content[].scenario | 계획 ID·이름 Snapshot. 없으면 null | object |
| content[].basis | Twin·Scenario 버전, 기준 시각, stale 여부 | object |
| content[].externalSources | 외부 자료 허용·가용 상태 | object |
| content[].messageCount | USER·ASSISTANT placeholder를 포함한 메시지 수 | number |
| content[].lastMessage | 마지막 메시지 ID·role·마스킹된 preview·createdAt | object |
| content[].activeAnswer | 진행·실패 중인 AI_ANSWER의 jobId·status·retryable. 없으면 null | object |
| content[].createdAt / updatedAt / expiresAt | 생성·마지막 활동·MVP 기본 보존 만료 시각 | datetime |
| page | 페이지 정보 | object |

```json
{
  "content": [
    {
      "conversationId": "conv_01",
      "status": "ACTIVE",
      "title": "겨울 확장 계획의 위험한 달",
      "scenario": {
        "scenarioId": "scn_01",
        "name": "겨울 확장 계획"
      },
      "basis": {
        "twinVersion": 14,
        "scenarioVersion": 5,
        "asOf": "2026-09-02T10:00:00+09:00",
        "stale": false
      },
      "externalSources": {
        "allowed": false,
        "consentStatus": "NOT_GRANTED",
        "consentedAt": null,
        "availability": "DISABLED_BY_USER"
      },
      "messageCount": 2,
      "lastMessage": {
        "messageId": "msg_02",
        "role": "ASSISTANT",
        "preview": "가장 적게 남는 달은 2027년 1월입니다.",
        "createdAt": "2026-09-02T10:05:00+09:00"
      },
      "activeAnswer": null,
      "createdAt": "2026-09-02T10:00:00+09:00",
      "updatedAt": "2026-09-02T10:05:08+09:00",
      "expiresAt": "2026-12-01T10:05:08+09:00"
    }
  ],
  "page": {
    "number": 0,
    "size": 20,
    "totalElements": 1,
    "totalPages": 1
  }
}
```

### 3. 오류 계약

| HTTP | code | 조건 |
| --- | --- | --- |
| 401 | UNAUTHORIZED | 인증 실패 또는 Access Token 만료 |
| 404 | RESOURCE_NOT_FOUND | 사업장·매장이 없거나 접근할 수 없음 |

만료된 대화는 목록에서 제외한다. 목록을 반복 조회해도 대화·메시지·Job을 새로 만들지 않는다.

### 4. 프런트 처리

- `updatedAt` 내림차순으로 대화 목록을 표시하고 선택 시 AI-12를 호출한다.
- 화면의 `새 대화`는 AI-10을 호출하며 기존 대화를 삭제하지 않는다. v1.5에는 대화 삭제 API가 없다.
- `activeAnswer`가 있으면 준비 중·실패 상태를 목록에도 표시한다.
- `expiresAt`은 MVP 기본 90일 보존 정책의 예상 만료 시각이며 배포 설정과 최종 합의에 따라 달라질 수 있음을 안내한다.

### 5. 백엔드·데이터 구현 메모

- 목록은 현재 userId·businessId·storeId가 모두 일치하는 대화만 반환한다.
- title·preview는 마스킹된 저장값만 사용하고 원문 계좌번호·인증정보를 포함하지 않는다.
- 보존 기간은 MVP 기본 마지막 활동 후 90일이며 배포 설정으로 조정할 수 있다. 계약은 `REVIEW` 상태에서 담당자 합의 후 확정한다.

### 6. 검증 항목

- [ ] 다른 사업장·매장 대화가 섞이지 않는다.
- [ ] 목록에서 대화를 다시 열면 같은 basis·메시지·Job 상태가 복원된다.
- [ ] 새 대화를 생성해도 이전 대화와 메시지가 사라지지 않는다.
- [ ] 목록 조회만으로 대화·메시지·Job 수가 증가하지 않는다.

---

## [AI-14] AI 질의 가능 범위 조회

| 항목 | 내용 |
| --- | --- |
| 상태 | `REVIEW` |
| 담당자 | 고대영 |
| 담당 서비스 | Simulation Service (AI Orchestrator 연동) |
| 요구사항 | FR-AI-016, FR-AI-017, FR-AI-018, FR-AI-020, FR-AI-021 · BR-044, BR-045 |
| 인증 | Bearer Access Token |

질문을 보내기 전에 **무엇을 물어볼 수 있는지**와 **어느 기준 시점인지**를 조회한다. 서버 상태를 만들지 않는 순수 조회다 — 대화를 생성하지 않는다 (FR-AI-021).

> [!NOTE]
> `AI-10`(대화 생성)을 대체한다. 화면이 추천 질문을 노출하려면 질문 *전에* 가용 범위를 알아야 하는데,
> 대화를 저장하지 않으므로 `POST`로 무언가를 만들 이유가 없다.

### 1. Request

`GET /api/v1/businesses/{businessId}/stores/{storeId}/ai/context`

Query: `scenarioId` (선택). 계획을 기준으로 물어볼 때 그 계획의 버전을 함께 받는다.

요청 본문 없음.

#### `scenarioId`를 주지 않으면 — 기준 계획 자동 선택 (`S15P21A308-451`)

서버가 그 사업장·매장의 **기준 계획**을 대신 고른다. 순서는 이렇다.

1. `ACTIVE` 계획. `scenario_one_active_uq`가 사업장마다 하나로 강제하므로 고를 여지가 없다 — 사용자가 "지금 가고 있는 계획"으로 설정한 바로 그것이다.
2. 없으면 가장 최근에 갱신된 `SAVED` 계획.
3. 그것도 없으면 `scenario`는 `null`이고 계획 근거 없이 답한다. **오류가 아니다** — 지정한 계획을 못 찾는 `404`와 구분한다.

`DRAFT`와 `ARCHIVED`는 고르지 않는다. 입력이 덜 찬 초안의 계산 결과를 근거로 삼을 수 없고, 사용자가 치워 둔 계획을 되살려 답할 이유도 없다.

> [!IMPORTANT]
> **왜 기본값을 두는가.** 시나리오 목록 공개 경로(`SCN-01`)가 없어 화면이 `scenarioId`를 구할 방법이 없었다. 그 결과 `PLAN_RESULT_READ`가 항상 `NO_DATA_AVAILABLE`이었고 계획 질문이 구조적으로 불가능했다.
>
> **화면은 고른 계획을 반드시 표시한다.** 응답의 `scenario.name`이 그 값이다. 어느 계획을 기준으로 답했는지 보이지 않으면 사용자가 다른 계획의 숫자를 자기 계획으로 읽는다. 자동 선택을 허용하는 조건이 이 표시다.
>
> `AI-11`은 이 기본값을 쓰지 않는다 — 화면이 `AI-14`가 돌려준 `scenario.scenarioId`를 그대로 실어 보낸다. 두 곳에서 각각 고르면 답변의 기준과 화면의 표시가 어긋날 수 있다.

### 2. Response — 200 OK

| 필드 | 설명 | 타입 |
| --- | --- | --- |
| retention | 대화 보관 정책. 항상 `SESSION_ONLY` | enum |
| retentionNotice | 화면이 질문 전에 표시할 안내 문구 | string |
| scenario | 기준으로 삼은 계획 ID·이름. `scenarioId`를 주지 않으면 서버가 고른 기준 계획이며, 고를 것이 없으면 null | object |
| basis | Twin·Scenario 버전, 기준 시각, 최신 대비 오래됨 여부 | object |
| basis.twinVersion / scenarioVersion | 확정 기준 버전 | number |
| basis.asOf | 데이터 기준 시각 | datetime |
| basis.stale | 이 기준이 최신 Twin 보다 오래됐는지. **아래 정의 참조** | boolean |
| capabilities | 화면이 노출할 수 있는 질의 기능과 현재 가용 상태 | array&lt;object&gt; |
| capabilities[].code | **공개** 기능 코드. 내부 Tool 목록·개수·파라미터를 드러내지 않음 | string |
| capabilities[].sourceType | `STORE` / `PLAN` / `EXTERNAL` | enum |
| capabilities[].status | `AVAILABLE` / `DEGRADED` / `UNAVAILABLE` / `DISABLED_BY_USER` | enum |
| capabilities[].reasonCode | 비가용 이유. 가용하면 null | string |
| capabilities[].asOf | 데이터 기준 시각. 알 수 없으면 null | datetime |
| suggestedQuestions | `AVAILABLE`인 기능만으로 만든 추천 질문 | array&lt;string&gt; |
| externalSourcesAvailable | 외부 상권 자료를 요청에서 허용할 수 있는 상태인지 | boolean |

#### `basis.stale`의 정의 ([`OQ-026`](../../open-questions.md))

`AI-14`는 **항상 최신 확정 Twin을 기준으로 고정**한다. 그래서 "최신 Twin보다 오래됐는지"를 글자 그대로 읽으면 이 값은 언제나 `false`이고, 아래 §4의 프런트 처리는 도달할 수 없는 분기가 된다.

의미가 성립하는 유일한 읽기는 **기준 전체(Twin + Scenario)가 최신 Twin보다 오래됐는가**다.

```
stale = (기준 계획이 있고) && (그 계획이 계산에 쓴 Twin 버전 < 최신 Twin 버전)
```

- 기준 계획은 호출자가 지정한 것이거나 서버가 자동 선택한 것이다 — 자동 선택된 계획도 오래될 수 있으므로 판정 대상에 똑같이 들어간다 (`S15P21A308-451`).
- 계획이 하나도 없으면 기준이 곧 최신이므로 항상 `false`다.
- 계획이 참조하는 Twin을 확인할 수 없으면(삭제 등) `false`다 — **모르는 것을 "오래됐다"로 기울이지 않는다.** 그러면 사용자가 멀쩡한 계획을 다시 계산한다.

`stale=true`는 "이 계획의 숫자가 오래된 자료로 계산됐다"는 뜻이며, 화면은 `RES-04` 재평가로 유도한다.

#### `capabilities[].reasonCode` 매핑

값은 `EXTERNAL_SOURCE_CONSENT_REQUIRED`, `CAPABILITY_NOT_INTEGRATED`, `NO_DATA_AVAILABLE`, `DATA_SOURCE_DISCONNECTED`, `DATA_STALE`, `EXTERNAL_PROVIDER_UNAVAILABLE` 여섯 개뿐이다. **늘리지 않는다** — 프런트가 모르는 코드를 받으면 안내 문구를 분기할 수 없다.

| 기능 | 조건 | status | reasonCode |
| --- | --- | --- | --- |
| `STORE_FINANCIAL_READ` | Financial 연동됨 | `AVAILABLE` | `null` |
| `STORE_FINANCIAL_READ` | Financial 미연동 | `UNAVAILABLE` | `CAPABILITY_NOT_INTEGRATED` |
| `PLAN_RESULT_READ` | 계획 지정 또는 기준 계획 자동 선택됨 | `AVAILABLE` | `null` |
| `PLAN_RESULT_READ` | 지정도 없고 고를 계획도 없음 | `UNAVAILABLE` | `NO_DATA_AVAILABLE` |
| `COMMERCIAL_AREA_READ` | Adapter 있음 + 사업장 상권 프로필·자료 있음 (**현재 상태**) | `UNAVAILABLE` | `EXTERNAL_SOURCE_CONSENT_REQUIRED` |
| `COMMERCIAL_AREA_READ` | Adapter 있음 + 프로필 없음 또는 그 행정동·업종 자료 미적재 | `UNAVAILABLE` | `NO_DATA_AVAILABLE` (`externalSourcesAvailable=false`) |
| `COMMERCIAL_AREA_READ` | Adapter 없음 | `UNAVAILABLE` | `CAPABILITY_NOT_INTEGRATED` |
| `WHAT_IF_SIMULATION` | 가정 계산 Tool 있음 (**현재 상태**, Spec 2026-09-26 §E) | `AVAILABLE` (`asOf` = 내 가게 기준 시각) | `null` |
| `WHAT_IF_SIMULATION` | Tool 없음 | `UNAVAILABLE` | `CAPABILITY_NOT_INTEGRATED` |
| `ALERT_READ` | Notification 연동됨 (`NOTIFICATION_INTERNAL_BASE_URL`) | `AVAILABLE` | `null` |
| `ALERT_READ` | Notification 미연동 | `UNAVAILABLE` | `CAPABILITY_NOT_INTEGRATED` |

> [!NOTE]
> `scenarioId` 미지정에 `NO_DATA_AVAILABLE`을 쓰는 것은 정확한 대응이 아니다. 여섯 값 중 "조회할 대상을 지정하지 않았다"에 해당하는 것이 없다. **가장 가까운 값을 쓰고 이 한계를 여기 적는다** (`OQ-026`).
>
> 외부 상권 Adapter는 `AI-010-2`(`S15P21A308-392`)에서 붙었다 — Spec `docs/specs/2026-09-16-commercial-area-external-source.md`. Tool 구현체가 항상 존재하므로 `COMMERCIAL_AREA_READ`의 `CAPABILITY_NOT_INTEGRATED`는 더 이상 정상 경로에서 나오지 않는다. **자료가 적재되지 않았거나 사업장의 기준 지역·업종이 설정되지 않은 상태는 `NO_DATA_AVAILABLE`이다** — 미연동과 구분한다. 사용자가 할 수 있는 행동이 다르기 때문이다(미연동은 기다려야 하고, 자료 없음은 기준을 설정하면 된다).
>
> **2026-09-26 (Spec `2026-09-26-ai-chat-demo-upgrade` D)** — `AI-14`는 이 사업장에 상권 자료가 실제로 있을 때만 `EXTERNAL_SOURCE_CONSENT_REQUIRED`(=`externalSourcesAvailable=true`)를 준다. 자료가 없으면 동의로 풀 수 없으므로 `NO_DATA_AVAILABLE`로 알리고 화면은 상권 탭에 "준비 중"을 표시한다. `ALERT_READ`(최근 알림, sourceType `STORE`)가 공개 기능 코드에 더해졌다 — 내부 Tool `ALERT_READ`가 Notification `NOTI-I01`(조회만)을 읽는다.
>
> `DATA_STALE`은 `AI-11`의 `warnings[]`에서 산출된다. 적재된 상권 자료의 기준 분기가 설정값(기본 3분기) 이상 오래되면 조회는 성공하되 경고와 `sources[].freshness=STALE`이 함께 나간다. 판정은 요청 문맥이 아니라 **조회 결과**로 하므로 `capabilities[].status`의 `DEGRADED`와는 경로가 다르다.
>
> `DISABLED_BY_USER`·`DATA_SOURCE_DISCONNECTED`·`EXTERNAL_PROVIDER_UNAVAILABLE`은 여전히 어떤 경로에서도 산출되지 않는다.

`capabilities[].asOf`: `STORE`는 기준 Twin의 `as_of_at`, `PLAN`은 기준 계획 버전의 생성 시각, `EXTERNAL`은 `null`(제공 기관이 정하므로 조회 전에는 알 수 없다, `BR-045`).

`externalSourcesAvailable`은 **"지금 쓰고 있는가"가 아니라 "허용할 수 있는가"**다. 동의가 없어서 비가용인 것은 화면에서 토글을 켜면 해결되므로 `true`이고, 연동 자체가 없으면 `false`다.

외부 자료는 대화 단위 동의가 아니라 **요청 단위**이므로, 여기서는 `externalSourcesAvailable`로 "허용할 수 있는지"만 알려준다. 실제 허용은 `AI-11`의 `allowExternalSources`로 전달한다.

```json
{
  "retention": "SESSION_ONLY",
  "retentionNotice": "대화는 이 화면을 벗어나면 사라집니다.",
  "scenario": { "scenarioId": "scn_01", "name": "겨울 확장 계획" },
  "basis": {
    "twinVersion": 14,
    "scenarioVersion": 5,
    "asOf": "2026-09-02T10:00:00+09:00",
    "stale": false
  },
  "capabilities": [
    {
      "code": "STORE_FINANCIAL_READ",
      "sourceType": "STORE",
      "status": "AVAILABLE",
      "reasonCode": null,
      "asOf": "2026-09-02T10:00:00+09:00"
    },
    {
      "code": "PLAN_RESULT_READ",
      "sourceType": "PLAN",
      "status": "AVAILABLE",
      "reasonCode": null,
      "asOf": "2026-09-02T10:00:00+09:00"
    },
    {
      "code": "COMMERCIAL_AREA_READ",
      "sourceType": "EXTERNAL",
      "status": "UNAVAILABLE",
      "reasonCode": "CAPABILITY_NOT_INTEGRATED",
      "asOf": null
    }
  ],
  "suggestedQuestions": [
    "이 계획에서 가장 위험한 달은 언제야?",
    "지난달 대비 재료비가 얼마나 늘었어?"
  ],
  "externalSourcesAvailable": false
}
```

### 3. 오류 계약

| HTTP | code | 조건 |
| --- | --- | --- |
| 401 | UNAUTHORIZED | 인증 실패 또는 Access Token 만료 |
| 404 | RESOURCE_NOT_FOUND | 사업장·매장·계획이 없거나 접근할 수 없음 |
| 409 | TWIN_NOT_READY | 확정 Twin이 없어 기준 시점을 고정할 수 없음 |
| 503 | AI_UNAVAILABLE | 기준 버전을 조회할 수 없음 (`FIN-I04` 미연동·타임아웃·5xx) |

> `403`을 쓰지 않는다. 다른 사업장의 `scenarioId`나 매장 불일치도 `404`다 — "그 자원은 있는데 권한이 없다"를 알려주면 존재 여부가 새어 나간다 ([공통규약 §7](../common.md)).

> **`409`를 빈 `200`으로 바꾸지 않는다.** 화면이 빈 `basis`를 받으면 그것을 `AI-11`의 `expectedBasis`로 넘기게 되고, 근거 없는 버전으로 답변이 만들어진다.

### 4. 프런트 처리

- 챗봇 화면 진입 시 한 번 호출하고, `retentionNotice`를 **질문 입력 전에** 표시한다.
- `capabilities[].status=AVAILABLE`인 범위만 `suggestedQuestions`로 노출한다. 배달·SNS·경쟁업체·행사 기능은 실제 Adapter가 `AVAILABLE`을 반환하기 전까지 표시하지 않는다.
- `externalSourcesAvailable=false`이면 외부 자료 허용 토글을 비활성화한다.
- `basis`를 `AI-11`의 `expectedBasis`로 그대로 전달한다.
- `basis.stale=true`이면 오래된 기준임을 표시하고 최신 기준으로 다시 조회할 수 있게 한다.
- 이 응답을 캐시해 두고 사업장·매장·계획이 바뀌면 다시 조회한다.

### 5. 백엔드·데이터 구현 메모

- **레코드를 만들지 않는다.** 조회 전용이며 반복 호출해도 서버 상태가 변하지 않는다.
- capability 상태는 Tool Registry 등록 여부와 데이터 소스 연결 상태로 계산한다. 내부 Tool 목록·파라미터는 응답하지 않는다.
- `suggestedQuestions`는 `AVAILABLE`인 기능만으로 구성한다. 비가용 기능을 유도하는 질문을 만들지 않는다. **LLM을 부르지 않는다** — 진입 화면이 문장 생성을 기다릴 이유가 없고, AI Service 장애가 진입을 막지 않는다.
- 기준 버전은 조회 시점의 확정 Twin·계획 버전이다. `AI-11`이 `expectedBasis`로 다시 확인한다.
- **기준 Twin 버전은 [`FIN-I04`](../internal/financial.md#fin-i04-twin-기준-버전-조회)에서 받는다.** Simulation은 `financial` 스키마를 읽을 수 없어 최신 버전을 스스로 알 수 없다 (`OQ-026`). 계획의 `base_twin_version_id`(내부 PK)를 함께 넘겨 버전 번호로 변환받고, 그 값으로 `stale`을 판정한다 (`OQ-014`).
- **`FIN-I04` 실패에 부분 성공이 없다.** `AI-11`은 조회 하나가 실패해도 나머지로 답하지만, 여기서 기준을 만들지 못하면 화면이 질문을 보낼 수 없다.

담당 서비스 내부 경로: `Simulation` → `GET /internal/stores/{storeId}/ai/context`. **Gateway 라우팅은 아직 없다** — `FIN-I03`·`AI-11`과 같은 상태다.

### 6. 검증 항목

- [x]  반복 조회해도 서버에 레코드가 생기지 않는다.
- [x]  `retention`이 항상 `SESSION_ONLY`이고 `retentionNotice`가 비어 있지 않다.
- [x]  비가용 기능이 `suggestedQuestions`에 노출되지 않는다.
- [x]  응답에 내부 Tool 목록·파라미터·내부 PK가 없다.
- [x]  다른 사업장·매장의 `scenarioId`는 `404`로 처리한다.
- [x]  확정 Twin이 없으면 `409 TWIN_NOT_READY`다.
- [x]  필수 문맥 헤더가 없으면 `401`이다 (fail-closed).
- [x]  경로와 `X-Store-Id`가 다르면 `404`다 (`403` 아님).
- [x]  `stale`이 계획 미지정·최신·낡음 세 경우에 각각 맞다.
- [x]  Financial 미연동·장애면 `503`이고, 빈 `basis`로 `200`을 주지 않는다.
- [x]  시각에 `+09:00` offset이 있다.

---

<a id="ai-15"></a>

## [AI-15] 내 가게 진단 요약 리포트

| 항목 | 내용 |
| --- | --- |
| 상태 | `REVIEW` |
| 담당자 | 고대영 |
| 담당 서비스 | Financial Service (AI Orchestrator 연동) |
| 요구사항 | FR-AI-022, FR-AI-010, FR-AI-013, FR-AI-014, FR-AI-019 · NFR-034 |
| 구현 업무 | [AI-009 · 응답 숫자 검증·Fallback](../../요구사항%20정의서.md#work-ai-009)의 진단 요약 적용 범위 |
| 관련 Jira | [S15P21A308-409 · 진단 요약 응답 조립·숫자 교차검증](https://ssafy.atlassian.net/browse/S15P21A308-409) — 기존 고대영 담당 업무. Controller·HTTP 연동 완료 또는 이 API의 READY 승인을 대신하지 않음 |
| 인증 | Bearer Access Token |

확정된 Financial Twin 수치를 근거로 이번 달 현금흐름 상황을 문장으로 요약한다. 프로토타입 `내 가게 진단`의 `[요약 리포트]` 탭이 소비한다.

> [!IMPORTANT]
> **숫자는 Twin, 문장만 AI다.** 요약의 모든 금액·비율·기간은 Twin 확정값과 교차검증하고,
> 하나라도 다르면 요약 전체를 폐기하고 수치만 표시한다 (FR-AI-010, FR-AI-022).
> AI 는 예측값을 만들지 않는다 — 향후 전망은 Baseline·Simulation 영역이다.

### 1. Request

`GET /api/v1/businesses/{businessId}/stores/{storeId}/diagnostics/summary`

Query: `month` (선택, `YYYY-MM`). 없으면 최신 확정 월을 쓴다.

Query: `period` (선택, `MONTH` / `YEAR`, 기본 `MONTH`) — 2026-09-26 추가 (`OQ-065`, Spec `2026-09-26-ai-chat-demo-upgrade` §B).

| period | 요약 범위 | 소비 화면 |
| --- | --- | --- |
| `MONTH` | `month` 의 한 달 (기존 동작) | `내 가게 진단` `[돈 흐름]` 탭, 선택한 달 아래 |
| `YEAR` | 최신 확정 Twin 의 분석 기간 12개월. `month` 는 무시한다 | `[요약 리포트]` 탭 "최근 1년 현금흐름 요약" 아래 |

`YEAR` 의 `metrics` 는 동결 진단(`TWIN-02` `diagnostic.analyzedMonths`)의 값을 옮긴 것이다 — 화면의 1년 합계와 같은 숫자다.
코드: `YEAR_CASH_IN` · `YEAR_CASH_OUT` · `YEAR_NET_CASH_FLOW`(모든 달에 현금 근거가 있을 때만) ·
`MONTHLY_AVERAGE_CASH_IN` · `MONTHLY_AVERAGE_CASH_OUT` · `MONTHLY_AVERAGE_NET_CASH_FLOW`(완결 월 창) ·
`BEST_CASH_IN_MONTH` · `WORST_CASH_IN_MONTH` · `BEST_NET_CASH_FLOW_MONTH` · `WORST_NET_CASH_FLOW_MONTH`
(자료가 온전한 달 2개 이상일 때, `period` 가 그 달) · `CURRENT_CASH_BALANCE`(잔액 근거가 온전할 때) · coverage 지표.
응답의 `month` 는 분석 기간의 마지막 달이다. 응답 필드는 `MONTH` 와 같다.

`MONTH` 는 동결 진단이 있으면 2026-09-26 부터 두 지표를 더 싣는다 (Spec `2026-09-26-ai-answer-polish` 5):
`MONTHLY_AVERAGE_NET_CASH_FLOW`(완결 월 창, `period` 가 그 창) ·
`NET_CASH_FLOW_VS_YEAR_AVERAGE`(그 달 순현금흐름과 월평균의 차이 **크기**. 방향 `더`/`덜` 과 진행 중인 달인지는 `label` 에 있다. 0 이면 싣지 않는다).
차이는 서버가 계산한다 — AI 는 인용만 한다. `SALES` 의 `label` 은 `가게 입금(통장 기준)` 이다 (코드는 그대로).

요청 본문 없음.

### 2. Response — 200 OK

#### Header

| Header | 설명 |
| --- | --- |
| `X-Request-Id` | 요청 추적 ID |

#### Body

| 필드 | 설명 | 타입 |
| --- | --- | --- |
| month | 요약 대상 월 `YYYY-MM` | string |
| summaryStatus | 교차검증 결과. `VERIFIED` / `DISCARDED` / `UNAVAILABLE` | enum |
| headline | 한 줄 요약. 폐기되면 null | string |
| body | 상황 설명 문단. 폐기되면 null | array&lt;string&gt; |
| metrics | 요약이 인용한 Twin 확정 수치 | array&lt;object&gt; |
| metrics[].code / label | 안정적인 지표 코드와 표시 이름 | string |
| metrics[].value / unit | Twin 확정값과 `KRW` / `PERCENT` / `COUNT` / `DAYS` | number / enum |
| metrics[].period | 지표 기준 시작·종료일 | object |
| basis | 근거 기준 | object |
| basis.twinVersion | 사용한 Twin 버전 | number |
| basis.asOf | 데이터 기준 시각 | datetime |
| basis.sourceSyncedAt | 원자료 마지막 동기화 시각 | datetime |
| basis.stale | 최신 Twin 보다 오래됐는지 | boolean |
| coverage | 요약이 다루지 못한 범위 | object |
| coverage.unclassifiedTransactionCount | 미분류 거래 수 | number |
| coverage.unmatchedSettlementCount | 미대사 정산 수 | number |
| limitations | 해석 한계 | array&lt;string&gt; |
| notice | 폐기·미제공 시 안내 문구. 정상이면 null | string |
| verification.checkedFigures | 교차검증한 수치 개수 | number |
| verification.mismatchCount | 불일치 개수 | number |

```json
{
  "month": "2026-08",
  "summaryStatus": "VERIFIED",
  "headline": "8월은 순현금흐름이 1,240,000원 늘었지만 재료비 비중이 4.2%p 올랐습니다.",
  "body": [
    "매출은 32,400,000원으로 7월보다 6.1% 늘었습니다.",
    "재료비 비중이 21.3%에서 25.5%로 올라 증가한 매출의 일부를 상쇄했습니다.",
    "현재 사용 가능한 현금은 8,700,000원입니다."
  ],
  "metrics": [
    {
      "code": "NET_CASH_FLOW",
      "label": "순현금흐름",
      "value": 1240000,
      "unit": "KRW",
      "period": { "from": "2026-08-01", "to": "2026-08-31" }
    },
    {
      "code": "MATERIAL_COST_RATIO",
      "label": "재료비 비중",
      "value": 25.5,
      "unit": "PERCENT",
      "period": { "from": "2026-08-01", "to": "2026-08-31" }
    }
  ],
  "basis": {
    "twinVersion": 18,
    "asOf": "2026-09-01T09:00:00+09:00",
    "sourceSyncedAt": "2026-09-01T08:55:00+09:00",
    "stale": false
  },
  "coverage": {
    "unclassifiedTransactionCount": 3,
    "unmatchedSettlementCount": 0
  },
  "limitations": [
    "미분류 거래 3건은 요약에 반영되지 않았습니다."
  ],
  "notice": null,
  "verification": { "checkedFigures": 5, "mismatchCount": 0 }
}
```

**교차검증 실패 (AI 요약 폐기, 수치만 제공)**

```json
{
  "month": "2026-08",
  "summaryStatus": "DISCARDED",
  "headline": null,
  "body": null,
  "metrics": [
    {
      "code": "NET_CASH_FLOW",
      "label": "순현금흐름",
      "value": 1240000,
      "unit": "KRW",
      "period": { "from": "2026-08-01", "to": "2026-08-31" }
    }
  ],
  "basis": {
    "twinVersion": 18,
    "asOf": "2026-09-01T09:00:00+09:00",
    "sourceSyncedAt": "2026-09-01T08:55:00+09:00",
    "stale": false
  },
  "coverage": { "unclassifiedTransactionCount": 3, "unmatchedSettlementCount": 0 },
  "limitations": [],
  "notice": "요약이 계산 결과와 일치하지 않아 표시하지 않습니다. 아래 수치를 확인해 주세요.",
  "verification": { "checkedFigures": 5, "mismatchCount": 2 }
}
```

### 3. 응답 예산

동기 처리이므로 Nginx `proxy_read_timeout 60s` 안에서 끝나야 한다. 서버가 먼저 끊는다.

| 단계 | 상한 |
| --- | --- |
| Twin 확정 수치 조회 | 3초 |
| 요약 생성 (LLM) | 20초 |
| 교차검증 | 2초 |
| **합계 예산** | **25초** |

`AI-11`(챗봇)보다 예산이 작다. Tool 선택 단계가 없고 조회 대상이 고정이기 때문이다.

### 4. 오류 계약

| HTTP | code | 조건 |
| --- | --- | --- |
| 400 | VALIDATION_ERROR | `month` 형식 위반 또는 미래 월, `period` 가 `MONTH`·`YEAR` 가 아님 |
| 401 | UNAUTHORIZED | 인증 실패 또는 Access Token 만료 |
| 404 | RESOURCE_NOT_FOUND | 사업장·매장이 없거나 접근할 수 없음 |
| 409 | TWIN_NOT_READY | 확정 Twin 이 없어 요약할 근거가 없음 |
| 429 | AI_RATE_LIMITED | AI 사용량 제한 |
| 503 | AI_UNAVAILABLE | **응답 예산(25초) 초과.** AI 장애는 여기 해당하지 않는다 — 아래 참조 |

`429`와 `503`은 `Retry-After` 헤더를 반환한다.

> [!IMPORTANT]
> **AI 장애는 `200` + `summaryStatus=UNAVAILABLE` 이다** (2026-09-09 결정, `OQ-016` `RESOLVED`).
>
> 이전 판(`503` 도 허용)에서 확정으로 바뀌었다.

| 상황 | 응답 | 이유 |
| --- | --- | --- |
| LLM 실패·타임아웃을 **예산 안에서 감지** | `200` + `summaryStatus=UNAVAILABLE` + `metrics`·`basis` | **수치는 이미 조회를 마쳤다.** 화면을 막을 이유가 없다 (FR-AI-013) |
| 확정 Twin 조회 실패 | `409` `TWIN_NOT_READY` | 돌려줄 근거 자체가 없다 |
| **전체 응답 예산 초과** | `503` + `Retry-After` | 상태를 알 수 없다. 클라이언트가 재시도해야 한다 |

`503`은 **서버가 예산 안에 응답 자체를 만들 수 없을 때만**이다. 정책 선택이 아니라 전송 층의 현실이다.

따라서 프런트는 **AI 장애를 오류 처리로 다루지 않는다** — `summaryStatus` 세 값 (`VERIFIED` / `DISCARDED` / `UNAVAILABLE`)을 모두 정상 응답 분기로 그린다.

### 5. 프런트 처리

- `내 가게 진단`의 `[요약 리포트]` 탭은 `period=YEAR`, `[돈 흐름]` 탭은 선택한 달로 `period=MONTH` 를 호출한다 (`OQ-065`).
- 두 탭은 이미 Twin 수치를 그리므로 `VERIFIED` 이고 `basis.twinVersion` 이 화면의 Twin 버전과 같을 때만 `headline` + `body` 를 덧붙이고,
  `DISCARDED`·`UNAVAILABLE`·오류면 아무것도 덧붙이지 않는다 (수치는 화면에 있다). 쿼리 키에 Twin 버전을 넣고 다시 조회하지 않는다.
- `summaryStatus=VERIFIED` 이면 `headline` + `body` 를 표시한다.
- `DISCARDED` · `UNAVAILABLE` 이면 `notice` 와 `metrics` 만 표시하고 **탭·차트·다른 탭 이동은 그대로 동작**해야 한다 (FR-AI-013).
- `metrics` 는 API 가 준 값·단위만 렌더링하며 본문에서 숫자를 다시 파싱하지 않는다.
- `basis.stale=true` 이면 오래된 기준임을 표시한다.
- `coverage` 값이 0 보다 크면 "미분류 거래가 남아 있습니다" 안내와 확인 화면 링크를 제공한다.

### 6. 백엔드·데이터 구현 메모

- 근거는 `financial` 스키마의 확정 Twin 값이다. Financial Service 가 소유하므로 직접 조회한다.
- **AI 에는 집계·마스킹된 Safe Context 만 전달한다** (FR-AI-019, NFR-034). 원문 거래·계좌번호·거래 상대방 실명을 넣지 않는다.
- 요약 문장의 금액·비율·기간을 추출해 `metrics` 와 대조한다. 하나라도 없거나 다르면 **요약 전체를 폐기**하고 부분 수정하지 않는다.
- 예측값을 요약에 넣지 않는다. 향후 전망은 `TWIN-05`(기준 미래)·`SIM-*` 영역이다.
- 같은 `month` + 같은 `twinVersion` 이면 요약이 바뀌지 않아야 한다. 캐시 여부는 구현 판단이며 계약에 노출하지 않는다.
  - 구현 (2026-09-26): Financial 이 `financial.diagnostics_summary_cache`(V42)에 (사업장, 매장, Twin 버전, `period`, `month`) 단위로
    `VERIFIED`·`DISCARDED` 응답을 저장한다. `UNAVAILABLE` 은 저장하지 않는다. 새 Twin 버전은 새 키라 새로 만들고, 쓸 때 이전 버전 행을 지운다.
    Redis 가 아닌 이유는 `NFR-019`(Redis 용도 제한)다. 캐시 장애는 미스로 처리한다.
- 로그에 요약 본문과 프롬프트를 남기지 않는다. `requestId`·`twinVersion`·검증 결과·소요만 남긴다.

### 7. 검증 항목

- [ ]  확정 Twin 이 있으면 `200` 과 `summaryStatus=VERIFIED` 를 반환한다.
- [ ]  요약의 모든 금액·비율이 `metrics` 값과 일치한다.
- [ ]  숫자 불일치 시 `summaryStatus=DISCARDED` 이고 `headline`·`body` 가 null 이며 `metrics` 는 남는다.
- [ ]  AI 장애 시에도 수치·차트·탭 이동이 동작한다 (FR-AI-013).
- [ ]  확정 Twin 이 없으면 `409 TWIN_NOT_READY` 다.
- [ ]  미래 월 요청은 `400` 이다.
- [ ]  다른 사업장·매장은 `404` 다 (`403` 아님).
- [ ]  응답·로그에 원문 계좌번호와 거래 상대방 실명이 없다.
- [ ]  **AI 장애 시 `200` + `summaryStatus=UNAVAILABLE` 이며 `503` 이 아니다** (OQ-016).
- [ ]  `UNAVAILABLE` 응답에도 `metrics` 와 `basis` 가 담겨 있다.
- [ ]  전체 응답 예산 초과 시에만 `503` + `Retry-After` 이며 `504` 가 아니다.
- [ ]  금액이 원 단위 정수이고 시각에 offset 이 있다.
