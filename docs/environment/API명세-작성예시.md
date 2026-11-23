# API 명세 작성 예시 — [TWIN-01]

> **이 문서는 "명세를 이 정도로 써 달라"는 예시입니다.**
> 내용(Twin 생성 API)보다 **형식과 빠진 것 없이 채우는 방식**을 봐 주세요.
>
> 규약은 `docs/environment/API-공통규약.md` 입니다. 여기 있는 내용은 명세마다 반복하지 않습니다.

---

## 0. 명세에 반드시 있어야 하는 것

명세를 받은 사람이 **되묻지 않고 구현할 수 있어야** 합니다.

| 항목 | 없으면 생기는 일 |
|---|---|
| **HTTP Method + URL** | 어디로 요청하는지 모른다 |
| **Path Parameter** | `{businessId}` 가 어디서 오는지 모른다 |
| **필수 헤더** | `Idempotency-Key` 를 빠뜨려 중복 실행된다 |
| **Request 표** | 필수/선택을 몰라 프론트가 다 보낸다 |
| **Response 표** | 프론트가 `null` 처리를 못 한다 |
| **응답 헤더** | `Location` 을 안 줘서 클라이언트가 URL 을 조립한다 |
| **Status 표** | 어떤 오류가 나는지 몰라 화면을 못 만든다 |
| **에러 코드** | 프론트가 분기할 값을 모른다 |

**"나중에 채우면 되지"가 안 되는 이유:** 프론트는 명세를 보고 화면을 만듭니다.
빠진 항목만큼 **추측으로 만들고, 그 추측이 틀리면 다시 만듭니다.**

---

# [TWIN-01] Financial Twin 생성 · 재생성

확인된 거래 · 반복 패턴 · 예정 정산 · 예정 지출로 **매장의 Financial Twin 을 만듭니다.**
이미 Twin 이 있으면 **새 버전**을 만듭니다 (과거 버전은 보존).

**요구사항** — FR-TWIN-001, FR-TWIN-003, FR-TWIN-004, FR-TWIN-008
**관련 이벤트** — 완료 시 `FINANCIAL_TWIN_UPDATED` 발행

> **Twin 은 매장 단위입니다** (기획서 §77). `financial_twin` 에 `UNIQUE(store_id)` 가 걸려 있습니다.
> 사업장에 매장이 여러 개면 각 매장이 자기 Twin 을 가집니다.

---

## Request

```
POST /api/v1/businesses/{businessId}/stores/{storeId}/twins
```

### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
|---|---|---|---|---|
| `businessId` | 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |
| `storeId` | 매장 ID | String | O | `str_01JAV8Q3M7XKPZ9WY2RTBCDEG` |

### Header

| key | 설명 | 타입 | 필수 | 예시 |
|---|---|---|---|---|
| `Authorization` | 액세스 토큰 | String | O | `Bearer eyJhbGciOi...` |
| `Idempotency-Key` | 중복 실행 방지 | String(UUID) | **O** | `4e2b8c1a-...` |

> **`Idempotency-Key` 가 필수인 이유:** 비동기 생성 POST 입니다 (규약 §3).
> 없으면 사용자가 버튼을 두 번 눌렀을 때 Twin 이 두 번 만들어지고,
> 어느 버전이 맞는지 알 수 없게 됩니다.

### Body

| key | 설명 | 타입 | 필수 | 예시 |
|---|---|---|---|---|
| `reason` | 생성 사유. `INITIAL` \| `USER_CONFIRMATION` \| `NEW_DATA` \| `CLASSIFICATION_CHANGED` | String(ENUM) | O | `USER_CONFIRMATION` |
| `baseDate` | 기준 시점. 생략하면 서버의 오늘(KST) | String | X | `2026-09-05` |

```json
{
  "reason": "USER_CONFIRMATION",
  "baseDate": "2026-09-05"
}
```

> **`reason` 은 `FINANCIAL_TWIN_UPDATED` 이벤트의 `changeReason` 과 같은 값 집합입니다.**
> 한쪽만 값을 추가하면 Consumer 가 모르는 값을 받습니다 (`docs/event-contract.md`).

---

## Response — 202 Accepted

Twin 생성은 **동기 처리하지 않습니다.** 거래를 모두 훑어 30일 일별 + 12개월 월별을 계산하므로
초 단위가 걸립니다. HTTP 커넥션을 붙잡고 있으면 동시 사용자가 늘 때 Edge 스레드가 먼저 고갈됩니다.

### Header

| key | 설명 | 예시 |
|---|---|---|
| `Location` | Job 상태 조회 URL | `/api/v1/businesses/biz_01JAV8.../jobs/job_01JF1...` |
| `X-Request-Id` | 요청 추적 ID | `9f1c3a5e-2b41-...` |

### Body

| key | 설명 | 타입 | 필수 | 예시 |
|---|---|---|---|---|
| `jobId` | Job ID | String | O | `job_01JF1M7XKPZ9WY2RTBCDEFGH` |
| `type` | 작업 유형 | String(ENUM) | O | `TWIN_BUILD` |
| `status` | Job 상태 | String(ENUM) | O | `QUEUED` |
| `storeId` | 대상 매장 | String | O | `str_01JAV8...` |
| `baseDate` | **실제로 사용한** 기준 시점 | String | O | `2026-09-05` |
| `requestedAt` | 접수 시각 | String | O | `2026-09-05T10:23:11+09:00` |

```json
{
  "jobId": "job_01JF1M7XKPZ9WY2RTBCDEFGH",
  "type": "TWIN_BUILD",
  "status": "QUEUED",
  "storeId": "str_01JAV8Q3M7XKPZ9WY2RTBCDEG",
  "baseDate": "2026-09-05",
  "requestedAt": "2026-09-05T10:23:11+09:00"
}
```

> **`baseDate` 를 응답에 포함하는 이유:** 요청에서 생략하면 서버가 "오늘"로 정합니다.
> 그 값을 안 돌려주면 **자정을 넘겨 요청한 경우 어느 날짜로 계산됐는지 알 수 없습니다.**
> 같은 입력이 같은 결과를 내야 하는데(NFR-001), 무엇이 입력이었는지 모르면 재현이 안 됩니다.

> **`statusUrl` 을 Body 에 넣지 않습니다.** `Location` 헤더가 그 역할입니다 (규약 §3).
> 같은 정보를 두 곳에 두면 언젠가 어긋납니다.

---

## Response — 200 OK (중복 요청)

동일 `Idempotency-Key` 로 다시 요청하면 **새 Job 을 만들지 않고 기존 Job 을 반환**합니다 (규약 §9).

Body 는 202 와 동일합니다. `status` 만 그때의 실제 상태입니다.

```json
{
  "jobId": "job_01JF1M7XKPZ9WY2RTBCDEFGH",
  "type": "TWIN_BUILD",
  "status": "RUNNING",
  "storeId": "str_01JAV8Q3M7XKPZ9WY2RTBCDEG",
  "baseDate": "2026-09-05",
  "requestedAt": "2026-09-05T10:23:11+09:00"
}
```

---

## Status

| 코드 | 상황 | code |
|---|---|---|
| `202` | 접수 성공 | — |
| `200` | 동일 `Idempotency-Key` 재요청 | — |
| `404` | 매장이 없거나 **타 사업장 매장** | `RESOURCE_NOT_FOUND` |
| `409` | 이 매장의 Twin 생성이 이미 진행 중 | `TWIN_BUILD_ALREADY_RUNNING` |
| `422` | 데이터 소스가 하나도 연결되지 않음 | `NO_DATA_SOURCE_CONNECTED` |

> **공통 에러(규약 §8.2)는 여기 반복하지 않습니다.**
> `400 VALIDATION_ERROR`, `401 ACCESS_TOKEN_EXPIRED`, `429 RATE_LIMITED` 등은 모든 API 공통입니다.

> **타 사업장 매장에 403 이 아니라 404 를 주는 이유:** 403 은 "그건 있는데 권한이 없다"는 뜻입니다.
> **존재 여부 자체가 정보**입니다 (규약 §2).

### 새로 추가한 에러 코드

이 API 때문에 새로 만든 코드입니다. **`ErrorCode` enum 에 등록해야 합니다.**

```
TWIN_BUILD_ALREADY_RUNNING   409   "이미 데이터를 준비하고 있습니다."
NO_DATA_SOURCE_CONNECTED     422   "계좌나 POS 를 먼저 연결해 주세요."
```

> 코드를 추가할 때는 **사용자에게 그대로 보여줄 수 있는 문구**로 씁니다.
> "TwinBuildJob 중복" 같은 내부 용어를 넣지 않습니다.

---

## 새로 추가하는 Enum

규약 §10 공통 Enum 에 **없던 값**입니다. 추가가 필요합니다.

| 구분 | 값 |
|---|---|
| Job 유형 | `TWIN_BUILD` \| `SIMULATION` \| `IMPORT` \| `SYNC` \| `BACKTEST` |
| Twin 생성 사유 | `INITIAL` \| `USER_CONFIRMATION` \| `NEW_DATA` \| `CLASSIFICATION_CHANGED` |

> **화면 · API · DB 가 같은 문자열을 씁니다.** 여기서 어긋나면 3계층을 동시에 고쳐야 합니다.
> DB 에도 `CHECK` 제약으로 같은 값이 들어갑니다.

---

## 이후 흐름

```
POST .../twins                    → 202 { jobId }
GET  .../jobs/{jobId}             → 200 { status: "RUNNING" }   ← 2초 간격
GET  .../jobs/{jobId}             → 200 { status: "SUCCEEDED", resultRef }
GET  .../stores/{storeId}/twins/latest → 200 Twin 상세
```

**레코드 생성 전 조회는 404 가 아니라 `QUEUED`** 를 반환합니다 (FR-JOB-004, 규약 §9).
Edge 가 202 를 돌려준 직후 Financial 이 아직 이벤트를 소비하지 않았을 수 있습니다.

완료되면 `FINANCIAL_TWIN_UPDATED` 이벤트가 발행되고, Scenario 가 `ACTIVE` 시나리오를 재평가합니다.

---

## 구현 시 주의

| | 근거 |
|---|---|
| **금액은 원 단위 정수**. `currentCashBalance` 를 `double` 로 내리지 않는다 | FR-NORM-003 |
| 응답에 **내부 PK(BIGINT)를 노출하지 않는다.** `public_id` 를 쓴다 | 규약 §5 |
| 데이터가 3개월 미만이면 **확정 표현을 쓰지 않는다.** `confidenceLevel` 을 함께 내린다 | FR-TWIN-008 |
| Twin 은 **버전이 있는 스냅샷**이다. 과거 버전을 덮어쓰지 않는다 | FR-TWIN-004 |
| 시각은 **offset 포함** (`+09:00`). 없으면 클라이언트가 자기 타임존으로 해석한다 | 규약 §5 |

---

# 부록 — 자주 빠뜨리는 것 체크리스트

명세를 다 쓴 뒤 아래를 확인해 주세요.

```
[ ] HTTP Method 와 전체 URL 을 적었는가
[ ] Path Parameter 표가 있는가
[ ] Idempotency-Key 가 필요한 API 인가 (생성·비동기 POST)
[ ] 필수 열이 하나인가 (O / X / △)   ← "옵션" 열을 따로 두지 않는다
[ ] Request · Response 예시 JSON 이 있는가
[ ] 202/201 이면 Location 헤더를 적었는가
[ ] Status 표가 있는가
[ ] 이 API 고유 에러 코드를 적었는가 (공통 에러는 반복하지 않는다)
[ ] 새로 만든 에러 코드·Enum 을 규약에 추가해야 한다고 표시했는가
[ ] 금액이 정수인가, 시각에 offset 이 있는가
[ ] 식별자가 public_id 형식(접두어+ULID)인가
[ ] 매장 단위 리소스에 storeId 가 있는가
```

마지막 항목이 특히 중요합니다. **새 ERD 에서 Twin · Scenario · SimulationJob 이 매장 단위가 됐습니다.**
그 전 기준으로 쓰인 명세는 `storeId` 가 빠져 있을 수 있습니다.

---

## 참고

| 문서 | 내용 |
|---|---|
| `docs/environment/API-공통규약.md` | 공통 규약. 명세마다 반복하지 않는 것들 |
| `docs/요구사항 정의서.md` | FR/NFR/BR 원문 |
| `docs/event-contract.md` | Kafka 이벤트 규약 |
| `docs/schema-ownership.md` | 테이블이 어느 서비스 소유인지 |
