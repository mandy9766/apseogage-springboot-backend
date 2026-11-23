# 사업장 API

> ID 접두사: `BIZ` · 등록 4건 · 기준 버전: v1.5

사업장 생성·조회·수정 계약을 관리한다. 공통 인증·오류·날짜·금액 규칙은 [API 공통 규약](../common.md)을 따른다.

| ID | API 이름 | Method | Path | 상태 | 담당자 |
| --- | --- | --- | --- | --- | --- |
| `BIZ-01` | 사업장 생성 | `POST` | `/businesses` | `READY` | 최주연 |
| `BIZ-02` | 사업장 조회 | `GET` | `/businesses/{businessId}` | `READY` | 최주연 |
| `BIZ-03` | 사업장 정보 수정 | `PATCH` | `/businesses/{businessId}` | `READY` | 최주연 |
| `BIZ-04` | 내 사업장 목록 조회 | `GET` | `/businesses` | `READY` | 최주연 |

## 상세 명세

> 상태: `REVIEW` · 담당자: 최주연 · Notion 상세 계약 이관본

## [BIZ-01] 사업장 생성

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Auth / Identity |
| 소유 스키마 | `core` |
| 요구사항 | FR-AUTH-004, FR-AUTH-005, FR-AUTH-006 |
| 관련 이벤트 | 없음 |

사업장명 · 업종 · 최소 유지 희망 잔액으로 사업장을 생성합니다. 사용자는 하나 이상의 사업장을 생성할 수 있으며 BIZ-04로 접근 가능한 사업장을 조회·선택합니다. 최초 생성은 대표 사업장으로, 이후 생성은 일반 사업장으로 저장하며 대표 사업장을 덮어쓰지 않습니다. 대표 지정과 회원 권한 생성은 같은 트랜잭션에서 처리합니다.

---

### 1. Request

```
POST /api/v1/businesses
```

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
| name | 사업장명 (1~50자) | String | O | `로컬카페 역삼점` |
| industry | 업종. `CAFE` \| `RESTAURANT` \| `BAKERY` \| `BAR` \| `OTHER` | String(ENUM) | O | `CAFE` |
| minimumReserveAmount | 최소 유지 희망 잔액(원, 0 이상) | number | O | 3000000 |
| openedOn | 개업일 | String | X | `2024-03-02` |

```json
{
  "name": "로컬카페 역삼점",
  "industry": "CAFE",
  "minimumReserveAmount": 3000000,
  "openedOn": "2024-03-02"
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
| businessId | 사업장 ID | String | O | `biz_01JAV8` |
| name | 사업장명 | String | O | `로컬카페 역삼점` |
| industry | 업종. `CAFE` \| `RESTAURANT` \| `BAKERY` \| `BAR` \| `OTHER` | String(ENUM) | O | `CAFE` |
| minimumReserveAmount | 최소 유지 희망 잔액(원) | number | O | 3000000 |
| openedOn | 개업일 | String | X | `2024-03-02` |
| twinVersion | 최신 Twin 버전. 미생성이면 null | number | X | `null` |
| createdAt | 생성 시각 | String | O | `2026-09-05T10:23:11+09:00` |

```json
{
  "businessId": "biz_01JAV8",
  "name": "로컬카페 역삼점",
  "industry": "CAFE",
  "minimumReserveAmount": 3000000,
  "openedOn": "2024-03-02",
  "twinVersion": null,
  "createdAt": "2026-09-05T10:23:11+09:00"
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
| 201 | 생성 성공 · `Location: /api/v1/businesses/biz_01JAV8` |
| 400 | `VALIDATION_ERROR` · 필수값 누락 시 저장하지 않고 `details`에 누락 항목 표시 |
| 409 | `IDEMPOTENCY_KEY_REUSED` · 같은 키를 다른 생성 본문에 재사용 |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 400,
  "code": "VALIDATION_ERROR",
  "message": "필수값 누락 시 저장하지 않고 `details`에 누락 항목 표시",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 5. 이후 흐름

```
POST /businesses
→ 201

POST /stores
→ [STORE-01] 매장 등록
```

---

### 6. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 금액은 원 단위 Integer. 실수형으로 내리지 않는다 | FR-NORM-003, [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 시각은 offset 포함(`+09:00`). 없으면 클라이언트가 자기 타임존으로 해석한다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 동일 `Idempotency-Key` 재요청은 새 자원을 만들지 않는다 | [API 공통 규약](../common.md#9-비동기-처리-202--job-폴링) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 7. 검증 항목

- [ ]  생성 성공 · `Location: /api/v1/businesses/biz_01JAV8` → `201`
- [ ]  필수값 누락 시 저장하지 않고 `details`에 누락 항목 표시 → `400` `VALIDATION_ERROR`
- [ ]  같은 키를 다른 본문에 재사용 → `409` `IDEMPOTENCY_KEY_REUSED`
- [ ]  `Location` 헤더가 있는가
- [ ]  동일 `Idempotency-Key` 재요청 → 자원이 1개
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가
- [ ]  금액이 Integer인가, 시각에 offset이 있는가

---

> 상태: `REVIEW` · 담당자: 최주연 · Notion 상세 계약 이관본

## [BIZ-02] 사업장 조회

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Auth / Identity |
| 소유 스키마 | `core` |
| 요구사항 | FR-AUTH-004 |
| 관련 이벤트 | 없음 |

사업장 기본 정보를 조회합니다.

---

### 1. Request

```
GET /api/v1/businesses/{businessId}
```

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `businessId` | 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |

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
| businessId | 사업장 ID | String | O | `biz_01JAV8` |
| name | 사업장명 | String | O | `로컬카페 역삼점` |
| industry | 업종. `CAFE` \| `RESTAURANT` \| `BAKERY` \| `BAR` \| `OTHER` | String(ENUM) | O | `CAFE` |
| minimumReserveAmount | 최소 유지 희망 잔액(원) | number | O | 3000000 |
| openedOn | 개업일 | String | X | `2024-03-02` |
| twinVersion | 최신 Twin 버전. 미생성이면 null | number | X | `18` |
| createdAt | 생성 시각 | String | O | `2026-09-05T10:23:11+09:00` |

```json
{
  "businessId": "biz_01JAV8",
  "name": "로컬카페 역삼점",
  "industry": "CAFE",
  "minimumReserveAmount": 3000000,
  "openedOn": "2024-03-02",
  "twinVersion": 18,
  "createdAt": "2026-09-05T10:23:11+09:00"
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 조회 성공 |
| 404 | `RESOURCE_NOT_FOUND` · 없거나 타 사업장 (존재 노출 방지) |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 404,
  "code": "RESOURCE_NOT_FOUND",
  "message": "사업장을 찾을 수 없습니다.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
GET
→ 200
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 금액은 원 단위 Integer. 실수형으로 내리지 않는다 | FR-NORM-003, [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 시각은 offset 포함(`+09:00`). 없으면 클라이언트가 자기 타임존으로 해석한다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 타 사업장 자원은 `403`이 아니라 `404`로 처리한다 | [API 공통 규약](../common.md#2-인증--권한) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  조회 성공 → `200`
- [ ]  없거나 타 사업장 (존재 노출 방지) → `404` `RESOURCE_NOT_FOUND`
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가
- [ ]  금액이 Integer인가, 시각에 offset이 있는가

---

> 상태: `REVIEW` · 담당자: 최주연 · Notion 상세 계약 이관본

## [BIZ-03] 사업장 정보 수정

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Auth / Identity |
| 소유 스키마 | `core` |
| 요구사항 | FR-AUTH-006 |
| 관련 이벤트 | 없음 |

사업장명 · 업종 · 최소 유지 희망 잔액을 변경합니다. 변경값은 과거 결과를 바꾸지 않고 이후 실행되는 Simulation과 재평가부터 반영됩니다.

---

### 1. Request

```
PATCH /api/v1/businesses/{businessId}
```

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `businessId` | 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |

#### Header

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `Authorization` | 액세스 토큰 | String | O | `Bearer eyJhbGciOi...` |
| `If-Match` | 낙관적 락. 조회 응답의 `ETag` 값 | String | O | `"7"` |
| `Content-Type` | 요청 본문 형식 | String | O | `application/json` |
| `X-Request-Id` | 요청 추적 ID. 없으면 서버 생성 | String | X | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| name | 사업장명 | String | △ (셋 중 최소 하나 필수) | `로컬카페 역삼점` |
| industry | 업종. `CAFE` \| `RESTAURANT` \| `BAKERY` \| `BAR` \| `OTHER` | String(ENUM) | △ (셋 중 최소 하나 필수) | `CAFE` |
| minimumReserveAmount | 최소 유지 희망 잔액(원) | number | △ (셋 중 최소 하나 필수) | 4000000 |

```json
{ "minimumReserveAmount": 4000000 }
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
| businessId | 사업장 ID | String | O | `biz_01JAV8` |
| name | 사업장명 | String | O | `로컬카페 역삼점` |
| industry | 업종 | String(ENUM) | O | `CAFE` |
| minimumReserveAmount | 변경된 최소 유지 잔액(원) | number | O | 4000000 |
| appliedFrom | 반영 시점. `NEXT_SIMULATION` | String(ENUM) | O | `NEXT_SIMULATION` |
| updatedAt | 수정 시각 | String | O | `2026-09-05T11:02:00+09:00` |

```json
{
  "businessId": "biz_01JAV8",
  "name": "로컬카페 역삼점",
  "industry": "CAFE",
  "minimumReserveAmount": 4000000,
  "appliedFrom": "NEXT_SIMULATION",
  "updatedAt": "2026-09-05T11:02:00+09:00"
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 수정 성공 |
| 400 | `VALIDATION_ERROR` · 금액이 0 미만, 또는 변경 필드를 하나도 보내지 않음 |
| 404 | `RESOURCE_NOT_FOUND` |
| 409 | `VERSION_CONFLICT` · `If-Match` 불일치 |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 400,
  "code": "VALIDATION_ERROR",
  "message": "금액이 0 미만, 또는 변경 필드를 하나도 보내지 않음",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
PATCH
→ 200
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 금액은 원 단위 Integer. 실수형으로 내리지 않는다 | FR-NORM-003, [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 시각은 offset 포함(`+09:00`). 없으면 클라이언트가 자기 타임존으로 해석한다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 타 사업장 자원은 `403`이 아니라 `404`로 처리한다 | [API 공통 규약](../common.md#2-인증--권한) |
| `If-Match` 불일치는 `409 VERSION_CONFLICT`. 조용히 덮어쓰지 않는다 | [API 공통 규약](../common.md#3-공통-요청-헤더) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  수정 성공 → `200`
- [ ]  금액이 0 미만, 또는 변경 필드를 하나도 보내지 않음 → `400` `VALIDATION_ERROR`
- [ ]  사업장을 찾을 수 없습니다. → `404` `RESOURCE_NOT_FOUND`
- [ ]  `If-Match` 불일치 → `409` `VERSION_CONFLICT`
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가
- [ ]  금액이 Integer인가, 시각에 offset이 있는가


## [BIZ-04] 내 사업장 목록 조회

| 항목 | 내용 |
| --- | --- |
| 상태 | `REVIEW` |
| 담당자 | 최주연 |
| 요구사항 | FR-AUTH-004, FR-AUTH-005, NFR-007 |
| 인증 | Bearer Access Token |

### 1. Request

`GET /api/v1/businesses`

본문 없음. Query는 공통 `page=0`, `size=20`을 사용한다. 서버가 인증 사용자의 소유/활성 멤버십을 조회하며 userId를 요청받지 않는다.

### 2. Response — 200 OK

```json
{
  "content": [
    {"businessId": "biz_01", "name": "로컬카페", "role": "OWNER", "primaryStoreId": "str_01"}
  ],
  "page": {"number": 0, "size": 20, "totalElements": 1, "totalPages": 1, "hasNext": false}
}
```

| 필드 | 타입 | 설명 |
| --- | --- | --- |
| content[].businessId / name | string | 접근 가능한 사업장 공개 ID·명칭 |
| content[].role | string | 인증 사용자의 현재 멤버십 역할 |
| content[].primaryStoreId | string 또는 null | 대표 매장. 미등록이면 null |
| page | object | 공통 페이지 메타데이터 ([공통 규약 §4](../common.md)) |

> **2026-09-11 — 페이지 형식을 공통 규약 §4로 정정했다.** 이전 예시는 `page`·`size`·
> `totalElements`·`totalPages`를 최상위에 평평하게 두었는데, 규약 §4는 `page` 객체로
> 감싸고 `hasNext`를 포함한다. 이 문서 머리말이 "공통 규칙은 공통 규약을 따른다"고 적고
> 있고 Gateway의 `PageResponse`가 이미 §4로 구현돼 있어 규약 쪽으로 맞췄다.
> 근거는 [Spec](../../specs/2026-09-11-business-authz-and-permission-cache.md).

### 3. 오류 계약

| HTTP | code | 조건 |
| --- | --- | --- |
| 400 | VALIDATION_ERROR | page/size 범위 위반 |
| 401 | UNAUTHORIZED | 인증 실패 |

### 4. 검증 항목

- [ ] 사업장 두 개를 생성하면 두 항목이 반환되고 선택 후 모든 조회 경로의 businessId가 바뀐다.
- [ ] 탈퇴·권한 해제된 사업장과 타 사용자 사업장은 목록에 포함되지 않는다.
- [ ] 사업장이 없으면 빈 content와 0건 메타데이터를 반환한다.
