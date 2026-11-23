# 예정 현금흐름 API

> ID 접두사: `SCH` · 등록 4건 · 기준 버전: v1.5

> **2026-09-18 · S15P21A308-250 · DEPRECATED**: 사용자 승인으로 예정 수입·지출 계약을
> [TX-06~09](tx.md#tx-0609-예정-현금흐름-2026-09-16-s15p21a308-242--be-011)로 일원화한다.
> SCH-01→TX-06, SCH-02→TX-07, SCH-03→TX-08, SCH-04→TX-09로 대체하며 이날부터 신규 구현·호출을 중단한다.
> 이 파일의 나머지는 과거 이관 이력이며 구현 기준이 아니다. 별칭 라우트는 제공하지 않는다.
> 대체 계약은 `planned-cashflows`·`cfe_` 식별자·배열 목록·전체 교체 수정이며 아래 구형 필드를 섞지 않는다.

예정 수입·지출 관리 계약을 관리한다. 공통 인증·오류·날짜·금액 규칙은 [API 공통 규약](../common.md)을 따른다.

| ID | API 이름 | Method | Path | 상태 | 담당자 |
| --- | --- | --- | --- | --- | --- |
| `SCH-01` | 예정 수입·지출 목록 조회 | `GET` | `/businesses/{businessId}/stores/{storeId}/scheduled-cashflows` | `DEPRECATED` | 김민서 |
| `SCH-02` | 예정 수입·지출 등록 | `POST` | `/businesses/{businessId}/stores/{storeId}/scheduled-cashflows` | `DEPRECATED` | 김민서 |
| `SCH-03` | 예정 수입·지출 수정 | `PATCH` | `/businesses/{businessId}/stores/{storeId}/scheduled-cashflows/{scheduledCashflowId}` | `DEPRECATED` | 김민서 |
| `SCH-04` | 예정 수입·지출 삭제 | `DELETE` | `/businesses/{businessId}/stores/{storeId}/scheduled-cashflows/{scheduledCashflowId}` | `DEPRECATED` | 김민서 |

## 상세 명세

> 상태: `DEPRECATED` · 담당자: 김민서 · 아래는 Notion 상세 계약 이관 당시 이력

## [SCH-01] 예정 수입·지출 목록 조회

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Financial |
| 소유 스키마 | `financial` |
| 요구사항 | FR-DATA-012 |
| 관련 이벤트 | 없음 |

계좌에 아직 나타나지 않은 미래 확정 항목 목록을 조회합니다.

---

### 1. Request

```
GET /api/v1/businesses/{businessId}/stores/{storeId}/scheduled-cashflows
```

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `businessId` | 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |
| `storeId` | 매장 ID | String | O | `str_01JAV8Q3M7XKPZ9WY2RTBCDEG` |

#### Header

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `Authorization` | 액세스 토큰 | String | O | `Bearer eyJhbGciOi...` |
| `X-Request-Id` | 요청 추적 ID. 없으면 서버 생성 | String | X | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Query Parameter

`/api/v1/businesses/biz_01JAV8/stores/str_01JAV8/scheduled-cashflows?from=2026-09-01&to=2026-12-31&direction=OUT`

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| from | 조회 시작일 | String | X | `2026-09-01` |
| to | 조회 종료일 | String | X | `2026-12-31` |
| direction | 유입·유출 필터. `IN` \| `OUT` | String(ENUM) | X | `OUT` |
| page / size / sort | 공통 페이지 파라미터 | - | X | `expectedAt,asc` |

---

### 2. Response — 200 OK

#### Header

| key | 설명 | 예시 |
| --- | --- | --- |
| `X-Request-Id` | 요청 추적 ID | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| content | 예정 항목 목록 | Array | O | `[{}]` |
| scheduledCashflowId | 항목 ID | String | O | `sch_01JB6` |
| direction | 유입·유출. `IN` \| `OUT` | String(ENUM) | O | `OUT` |
| amount | 금액(원) | number | O | 1200000 |
| expectedAt | 예정일 | String | O | `2026-09-10` |
| category | 분류. `SALES` \| `MATERIAL_COST` \| `LABOR_COST` \| `FIXED_OPEX` \| `VARIABLE_OPEX` \| `FACILITY_EQUIPMENT` \| `FINANCE_COST` \| `TAX_ETC` | String(ENUM) | O | `MATERIAL_COST` |
| description | 설명 | String | O | `9월 원두 발주대금` |
| status | 현금흐름 상태. `PLANNED` | String(ENUM) | O | `PLANNED` |
| recurrence | 반복 규칙. 일회성이면 null | Object | X | `null` |
| counterparty | 거래처 | String | X | `○○커피로스터스` |
| page | 페이지 정보 | Object | O | `{}` |

```json
{
  "content": [
    {
      "scheduledCashflowId": "sch_01JB6",
      "direction": "OUT",
      "amount": 1200000,
      "expectedAt": "2026-09-10",
      "category": "MATERIAL_COST",
      "description": "9월 원두 발주대금",
      "status": "PLANNED",
      "recurrence": null,
      "counterparty": "○○커피로스터스"
    }
  ],
  "page": { "number": 0, "size": 20, "totalElements": 4, "totalPages": 1 }
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 조회 성공 |
| 400 | `INVALID_DATE_RANGE` · from > to |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 400,
  "code": "INVALID_DATE_RANGE",
  "message": "조회 기간을 확인해 주세요.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
GET /stores/{storeId}/scheduled-cashflows
→ 200
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 금액은 원 단위 Integer. 실수형으로 내리지 않는다 | FR-NORM-003, [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| `businessId`는 권한 경계, `storeId`는 분석 단위다. 둘 다 검증한다 | 기획서 §77 |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  조회 성공 → `200`
- [ ]  from > to → `400` `INVALID_DATE_RANGE`
- [ ]  다른 사업장의 `storeId` → `404` (`403` 아님)
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가
- [ ]  금액이 Integer인가, 시각에 offset이 있는가

---

> 상태: `DEPRECATED` · 담당자: 김민서 · 아래는 Notion 상세 계약 이관 당시 이력

## [SCH-02] 예정 수입·지출 등록

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Financial |
| 소유 스키마 | `financial` |
| 요구사항 | FR-DATA-012 |
| 관련 이벤트 | 없음 |

미지급 발주대금, 임대료 인상, 직원 입·퇴사, 장비 구매 예정 등 시스템이 알 수 없는 미래 항목을 등록합니다.

---

### 1. Request

```
POST /api/v1/businesses/{businessId}/stores/{storeId}/scheduled-cashflows
```

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `businessId` | 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |
| `storeId` | 매장 ID | String | O | `str_01JAV8Q3M7XKPZ9WY2RTBCDEG` |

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
| direction | 유입·유출. `IN` \| `OUT` | String(ENUM) | O | `OUT` |
| amount | 금액(원, 1 이상) | number | O | 1200000 |
| expectedAt | 예정일 | String | O | `2026-09-10` |
| category | 분류. `SALES` \| `MATERIAL_COST` \| `LABOR_COST` \| `FIXED_OPEX` \| `VARIABLE_OPEX` \| `FACILITY_EQUIPMENT` \| `FINANCE_COST` \| `TAX_ETC` | String(ENUM) | O | `MATERIAL_COST` |
| description | 설명 (1~100자) | String | O | `9월 원두 발주대금` |
| recurrence.frequency | 반복 주기. `MONTHLY` \| `WEEKLY` | String(ENUM) | △ (recurrence 전달 시 O) | `MONTHLY` |
| recurrence.dayOfMonth | 반복 일자. 1~31 | number | X | 10 |
| recurrence.until | 반복 종료일 | String | X | `2027-08-31` |
| counterparty | 거래처 | String | X | `○○커피로스터스` |

```json
{
  "direction": "OUT",
  "amount": 1200000,
  "expectedAt": "2026-09-10",
  "category": "MATERIAL_COST",
  "description": "9월 원두 발주대금",
  "recurrence": null,
  "counterparty": "○○커피로스터스"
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
| scheduledCashflowId | 생성된 항목 ID | String | O | `sch_01JB6` |
| direction | 유입·유출. `IN` \| `OUT` | String(ENUM) | O | `OUT` |
| amount | 금액(원) | number | O | 1200000 |
| expectedAt | 예정일 | String | O | `2026-09-10` |
| category | 분류. `SALES` \| `MATERIAL_COST` \| `LABOR_COST` \| `FIXED_OPEX` \| `VARIABLE_OPEX` \| `FACILITY_EQUIPMENT` \| `FINANCE_COST` \| `TAX_ETC` | String(ENUM) | O | `MATERIAL_COST` |
| description | 설명 | String | O | `9월 원두 발주대금` |
| status | 현금흐름 상태. `PLANNED` | String(ENUM) | O | `PLANNED` |
| recurrence | 반복 규칙. 일회성이면 null | Object | X | `null` |
| counterparty | 거래처. 미입력이면 null | String | X | `○○커피로스터스` |
| createdAt | 생성 시각 | String | O | `2026-09-05T10:40:00+09:00` |

```json
{
  "scheduledCashflowId": "sch_01JB6",
  "direction": "OUT",
  "amount": 1200000,
  "expectedAt": "2026-09-10",
  "category": "MATERIAL_COST",
  "description": "9월 원두 발주대금",
  "status": "PLANNED",
  "recurrence": null,
  "counterparty": "○○커피로스터스",
  "createdAt": "2026-09-05T10:40:00+09:00"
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
| 201 | 등록 성공 · `Location` 헤더 포함 |
| 400 | `VALIDATION_ERROR` · 금액 0 이하, 과거 날짜 |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 400,
  "code": "VALIDATION_ERROR",
  "message": "금액 0 이하, 과거 날짜",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 5. 이후 흐름

```
POST /stores/{storeId}/scheduled-cashflows
→ 201

POST /stores/{storeId}/twins
→ [TWIN-01] Financial Twin 생성·재생성
```

---

### 6. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 금액은 원 단위 Integer. 실수형으로 내리지 않는다 | FR-NORM-003, [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 시각은 offset 포함(`+09:00`). 없으면 클라이언트가 자기 타임존으로 해석한다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| `businessId`는 권한 경계, `storeId`는 분석 단위다. 둘 다 검증한다 | 기획서 §77 |
| 동일 `Idempotency-Key` 재요청은 새 자원을 만들지 않는다 | [API 공통 규약](../common.md#9-비동기-처리-202--job-폴링) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 7. 검증 항목

- [ ]  등록 성공 · `Location` 헤더 포함 → `201`
- [ ]  금액 0 이하, 과거 날짜 → `400` `VALIDATION_ERROR`
- [ ]  `Location` 헤더가 있는가
- [ ]  동일 `Idempotency-Key` 재요청 → 자원이 1개
- [ ]  다른 사업장의 `storeId` → `404` (`403` 아님)
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가
- [ ]  금액이 Integer인가, 시각에 offset이 있는가

---

> 상태: `DEPRECATED` · 담당자: 김민서 · 아래는 Notion 상세 계약 이관 당시 이력

## [SCH-03] 예정 수입·지출 수정

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Financial |
| 소유 스키마 | `financial` |
| 요구사항 | FR-DATA-012 |
| 관련 이벤트 | 없음 |

등록한 예정 항목의 금액 · 예정일 · 분류 · 설명을 수정합니다.

---

### 1. Request

```
PATCH /api/v1/businesses/{businessId}/stores/{storeId}/scheduled-cashflows/{scheduledCashflowId}
```

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `businessId` | 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |
| `storeId` | 매장 ID | String | O | `str_01JAV8Q3M7XKPZ9WY2RTBCDEG` |
| `scheduledCashflowId` | 예정 수입·지출 ID | String | O | `sch_01JB6M7XKPZ9WY2RTBCDEF` |

#### Header

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `Authorization` | 액세스 토큰 | String | O | `Bearer eyJhbGciOi...` |
| `Content-Type` | 요청 본문 형식 | String | O | `application/json` |
| `X-Request-Id` | 요청 추적 ID. 없으면 서버 생성 | String | X | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

SCH-02와 동일한 필드를 모두 선택값으로 전달합니다.

json

```json
{ "amount": 1350000, "expectedAt": "2026-09-12" }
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
| scheduledCashflowId | 항목 ID | String | O | `sch_01JB6` |
| amount | 변경된 금액(원) | number | O | 1350000 |
| expectedAt | 변경된 예정일 | String | O | `2026-09-12` |
| twinRebuildRequired | Twin 재생성 필요 여부 | boolean | O | true |
| updatedAt | 수정 시각 | String | O | `2026-09-05T10:45:00+09:00` |

```json
{
  "scheduledCashflowId": "sch_01JB6",
  "amount": 1350000,
  "expectedAt": "2026-09-12",
  "twinRebuildRequired": true,
  "updatedAt": "2026-09-05T10:45:00+09:00"
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 수정 성공 |
| 400 | `VALIDATION_ERROR` |
| 404 | `SCHEDULED_CASHFLOW_NOT_FOUND` |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 400,
  "code": "VALIDATION_ERROR",
  "message": "요청을 처리할 수 없습니다.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
PATCH /stores/{storeId}/scheduled-cashflows/{scheduledCashflowId}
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

- [ ]  수정 성공 → `200`
- [ ]  오류 조건 → `400` `VALIDATION_ERROR`
- [ ]  예정 항목을 찾을 수 없습니다. → `404` `SCHEDULED_CASHFLOW_NOT_FOUND`
- [ ]  다른 사업장의 `storeId` → `404` (`403` 아님)
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가
- [ ]  금액이 Integer인가, 시각에 offset이 있는가

---

> 상태: `DEPRECATED` · 담당자: 김민서 · 아래는 Notion 상세 계약 이관 당시 이력

## [SCH-04] 예정 수입·지출 삭제

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Financial |
| 소유 스키마 | `financial` |
| 요구사항 | FR-DATA-012 |
| 관련 이벤트 | 없음 |

등록한 예정 항목을 삭제합니다.

---

### 1. Request

```
DELETE /api/v1/businesses/{businessId}/stores/{storeId}/scheduled-cashflows/{scheduledCashflowId}
```

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `businessId` | 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |
| `storeId` | 매장 ID | String | O | `str_01JAV8Q3M7XKPZ9WY2RTBCDEG` |
| `scheduledCashflowId` | 예정 수입·지출 ID | String | O | `sch_01JB6M7XKPZ9WY2RTBCDEF` |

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
| 204 | 삭제 성공 |
| 404 | `SCHEDULED_CASHFLOW_NOT_FOUND` |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 404,
  "code": "SCHEDULED_CASHFLOW_NOT_FOUND",
  "message": "예정 항목을 찾을 수 없습니다.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
DELETE /stores/{storeId}/scheduled-cashflows/{scheduledCashflowId}
→ 204
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| `businessId`는 권한 경계, `storeId`는 분석 단위다. 둘 다 검증한다 | 기획서 §77 |
| 타 사업장 자원은 `403`이 아니라 `404`로 처리한다 | [API 공통 규약](../common.md#2-인증--권한) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  삭제 성공 → `204`
- [ ]  예정 항목을 찾을 수 없습니다. → `404` `SCHEDULED_CASHFLOW_NOT_FOUND`
- [ ]  다른 사업장의 `storeId` → `404` (`403` 아님)
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가
