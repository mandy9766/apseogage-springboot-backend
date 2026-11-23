# 매장 API

> ID 접두사: `STORE` · 등록 5건 · 기준 버전: v1.5

매장 등록·선택·수정 계약을 관리한다. 공통 인증·오류·날짜·금액 규칙은 [API 공통 규약](../common.md)을 따른다.

| ID | API 이름 | Method | Path | 상태 | 담당자 |
| --- | --- | --- | --- | --- | --- |
| `STORE-01` | 매장 등록 | `POST` | `/businesses/{businessId}/stores` | `REVIEW` | 최주연 |
| `STORE-02` | 매장 목록 조회 | `GET` | `/businesses/{businessId}/stores` | `REVIEW` | 최주연 |
| `STORE-03` | 매장 상세 조회 | `GET` | `/businesses/{businessId}/stores/{storeId}` | `REVIEW` | 최주연 |
| `STORE-04` | 매장 정보 수정 | `PATCH` | `/businesses/{businessId}/stores/{storeId}` | `REVIEW` | 최주연 |
| `STORE-05` | 대표 매장 전환 | `POST` | `/businesses/{businessId}/stores/{storeId}/primary` | `REVIEW` | 최주연 |

## 상세 명세

### 2026-09-16 S15P21A308-333 / BE-002-3 후속 구현 범위

사용자는 STORE-01·02와 기존 온보딩 연결, 아래 설정 상속 및 실제 Financial 정보 합성을 승인했다.
팀 전체 계약 상태는 REVIEW를 유지한다. [Spec](../../specs/2026-09-16-store-onboarding-be002-3.md),
[내부 계약 STORE-I01·02 / FIN-I20](../internal/store-onboarding.md)을 함께 따른다.

- Auth는 매장 업종·최소 잔액을 복사 저장하고 항목별 상속 표시를 남긴다.
  BIZ-03 변경 시 상속 중인 항목만 함께 저장하며 과거 Twin Snapshot은 바꾸지 않는다.
- Gateway가 Auth의 검증된 매장과 Financial의 실제 연결 수·POS 상태·최신 매장 Twin 번호를 합성한다.
  Financial 장애는 503이며 0/false/null 성공으로 대신하지 않는다.
- 데이터 연결 수는 같은 사업장의 공용/해당 매장 CONNECTED·PARTIAL 소스다.
  공용 Twin은 매장 Twin으로 대체하지 않는다.
- 온보딩은 사업장과 매장 등록이 모두 완료돼야 다음 단계로 이동한다.
  사업장만 완료된 부분 실패는 해당 사업장에서 같은 키로 매장 등록을 재시도한다.
- STORE-03~05는 이번 구현 범위 밖이다. STORE-01의 기존 Location은 상세 자원 주소를 유지하지만
  그 주소의 상세 GET 구현 완료를 뜻하지 않는다.

> 상태: `REVIEW` · 담당자: 최주연 · Notion 상세 계약 이관본

## [STORE-01] 매장 등록

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Auth / Identity |
| 소유 스키마 | `core` |
| 요구사항 | FR-AUTH-004, FR-AUTH-005, 기획서 §77 |
| 관련 이벤트 | 없음 |
| 상태 | 333 후속 사용자 승인 구현 범위. Auth V5 적용 및 서비스별 검증은 검증 기록 참조 |

사업장에 매장을 등록한다. **온보딩 3단계**이며, 이 API 없이는 다음 단계로 갈 수 없다.

> **매장이 없으면 아무것도 못 만든다.**`financial_twin`, `scenario`, `simulation_job`, `pos_daily_sales` 4개 테이블의 `store_id`가 `NOT NULL`이다.
`business_id`는 권한 경계이고 `store_id`가 분석 단위다.
>

> **대표 매장은 사업장당 하나다.**`CREATE UNIQUE INDEX uq_store_primary_per_business ON core.store (business_id) WHERE is_primary;`
첫 매장은 자동으로 `isPrimary: true`가 된다. 두 번째부터는 `false`로 만들고 `STORE-05`로 전환한다.
>

---

### 1. Request

```
POST /api/v1/businesses/{businessId}/stores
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
| `name` | 매장명 (1~50자) | String | O | `강남점` |
| `address` | 주소 | String | X | `서울특별시 강남구 테헤란로 123` |
| `openedAt` | 영업 시작일. 미래 날짜면 `status`가 `PREPARING` | String | X | `2024-03-02` |
| `industry` | 업종. 생략하면 사업장 업종을 상속 | String(ENUM) `CAFE` / `RESTAURANT` / `BAKERY` / `BAR` / `OTHER` | X | `CAFE` |
| `minimumReserveAmount` | 이 매장의 최소 유지 희망 잔액(원, 0 이상). 생략하면 사업장 값을 상속 | number | X | `3000000` |

```json
{
  "name": "강남점",
  "address": "서울특별시 강남구 테헤란로 123",
  "openedAt": "2024-03-02",
  "industry": "CAFE",
  "minimumReserveAmount": 3000000
}
```

> `minimumReserveAmount`를 매장에 두는 이유: Cash Gap·안전마진 계산이 매장 단위 Twin에서 이뤄진다 (BR-007). 매장마다 규모가 달라 사업장 하나의 값으로는 판정할 수 없다.
>

---

### 2. Response — 201 Created

#### Header

| key | 설명 | 예시 |
| --- | --- | --- |
| `Location` | 생성된 리소스 조회 URL | `/api/v1/businesses/biz_01JAV8.../...` |
| `X-Request-Id` | 요청 추적 ID | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

**201 Created**

**Header**

| key | 설명 | 예시 |
| --- | --- | --- |
| `Location` | 생성된 매장 조회 URL | `/api/v1/businesses/biz_01JAV8.../stores/str_01JAV8...` |
| `X-Request-Id` | 요청 추적 ID | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

**Body**

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `storeId` | 매장 ID | String | O | `str_01JAV8Q3M7XKPZ9WY2RTBCDEG` |
| `businessId` | 소속 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |
| `name` | 매장명 | String | O | `강남점` |
| `address` | 주소 | String | X | `서울특별시 강남구 테헤란로 123` |
| `status` | 매장 상태. `PREPARING` / `ACTIVE` / `CLOSED` | String(ENUM) | O | `ACTIVE` |
| `isPrimary` | 대표 매장 여부. 첫 매장은 항상 `true` | boolean | O | `true` |
| `industry` | 적용된 업종 | String(ENUM) | O | `CAFE` |
| `minimumReserveAmount` | 적용된 최소 유지 잔액(원) | number | O | `3000000` |
| `inheritedFields` | 사업장에서 상속받은 필드명 목록 | Array | O | `["industry"]` |
| `openedAt` | 영업 시작일 | String | X | `2024-03-02` |
| `twinVersion` | 최신 Twin 버전. 미생성이면 `null` | number | X | `null` |
| `dataSourceCount` | 연결된 데이터 소스 수 | number | O | `0` |
| `createdAt` | 생성 시각 | String | O | `2026-09-05T10:23:11+09:00` |

```json
{
  "storeId": "str_01JAV8Q3M7XKPZ9WY2RTBCDEG",
  "businessId": "biz_01JAV8Q3M7XKPZ9WY2RTBCDEF",
  "name": "강남점",
  "address": "서울특별시 강남구 테헤란로 123",
  "status": "ACTIVE",
  "isPrimary": true,
  "industry": "CAFE",
  "minimumReserveAmount": 3000000,
  "inheritedFields": ["industry"],
  "openedAt": "2024-03-02",
  "twinVersion": null,
  "dataSourceCount": 0,
  "createdAt": "2026-09-05T10:23:11+09:00"
}
```

> `inheritedFields`를 내리는 이유: 사용자가 값을 직접 넣었는지, 사업장에서 상속됐는지 화면에서 구분해야 한다. 상속된 값은 사업장 설정을 바꾸면 함께 바뀐다는 안내가 필요하다.
>

---

### 3. Response — 200 OK (중복 요청)

동일 `Idempotency-Key`로 다시 요청하면 **새 자원을 만들지 않고 기존 것을 반환**한다 ([API 공통 규약](../common.md#9-비동기-처리-202--job-폴링)).

Body 구조는 `201 Created`과 같다. 상태 값만 조회 시점의 실제 상태다.

---

### 4. Status

| 코드 | 상황 | code |
| --- | --- | --- |
| `201` | 생성 성공 | — |
| `200` | 동일 `Idempotency-Key` 재요청. 기존 매장 반환 | — |
| `404` | 사업장이 없거나 타 사용자 사업장 | `RESOURCE_NOT_FOUND` |
| `409` | MVP 1매장 제한 초과 | `STORE_LIMIT_EXCEEDED` |
| `422` | `openedAt`이 사업장 개업일보다 이전 | `VALIDATION_ERROR` |

타 사용자 사업장에 `403`이 아니라 `404`를 주는 이유는 `403`을 반환하면 해당 사업장이 존재한다는 사실이 노출되기 때문이다 (규약 §4).

#### **에러 응답 예시**

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 409,
  "code": "STORE_LIMIT_EXCEEDED",
  "message": "6주 MVP에서는 매장을 하나만 등록할 수 있습니다.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 404,
  "code": "RESOURCE_NOT_FOUND",
  "message": "사업장이 없거나 타 사용자 사업장 |",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 5. 이후 흐름

```
POST /businesses/{bizId}/stores
→ 201 { storeId }

POST /businesses/{bizId}/stores/{storeId}/pos-connection-sessions   [POS-05]
  Body { serviceCode }
→ 201 { sessionId, providerBusiness, snapshotVersion }

GET  /businesses/{bizId}/stores/{storeId}/pos-connection-sessions/{sessionId}     [POS-06]
→ 200 { providerBusiness, snapshotVersion }

POST /businesses/{bizId}/stores/{storeId}/pos-connection-sessions/{sessionId}/confirm   [POS-08]
→ 201 { dataSourceId }
또는
POST /businesses/{bizId}/bank-account-verifications          [DS-07]
→ POST /businesses/{bizId}/bank-account-verifications/{verificationId}/verify   [DS-08]

POST /businesses/{bizId}/data-sources                          [DS-02]
→ 201 { dataSourceId }

POST /businesses/{bizId}/sync-jobs                             [SYNC-01]
→ 202 { jobId }

POST /businesses/{bizId}/stores/{storeId}/twins                [TWIN-01]
→ 202 { jobId }
```

매장 등록 직후에는 데이터 소스가 하나도 없으므로 `TWIN-01`을 바로 호출하면 `422 NO_DATA_SOURCE_CONNECTED`가 난다. 화면은 데이터 연결을 먼저 유도해야 한다.

---

### 6. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 첫 매장은 `isPrimary = true`로 강제한다. 클라이언트 값을 신뢰하지 않는다 | 부분 UNIQUE 인덱스 |
| `minimumReserveAmount`는 원 단위 정수 | FR-NORM-003 |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `str_` + ULID | 규약 §6 |
| `openedAt`이 미래면 `status = PREPARING`으로 저장한다 | §13 상태 전이 |
| 사업장 상속 값은 매장에 **복사 저장**하고 상속 중인 항목만 BIZ-03 변경을 따른다. 과거 Twin은 보존한다 | FR-AUTH-006, 2026-09-16 사용자 승인 |

---

### 7. 저장 구조와 적용 경계

Auth `V5__add_store_onboarding.sql`이 `industry`, `minimum_reserve_amount`,
`inherits_industry`, `inherits_minimum_reserve`와 `core.store_idempotency`를 추가한다.
기존 매장은 사업장 현재값으로 초기화하고 상속 표시를 남긴다. 과거 Twin 데이터는 변경하지 않는다.

공개 ID와 대표 매장 부분 UNIQUE `store_one_primary_uq`는 기존 Auth V1에 이미 있다.
같은 인덱스를 다시 만들지 않는다. 생성 한도는 사업장 행 잠금으로 직렬화해 기존 데이터는 보존한다.
공유 환경의 V5 적용·배포 여부는 로컬 테스트 완료와 별도로 확인한다.

---

### 8. 검증 항목

- [ ]  첫 매장 등록 → `isPrimary = true`
- [ ]  두 번째 매장 등록 → `409 STORE_LIMIT_EXCEEDED`
- [ ]  동일 `Idempotency-Key` 재요청 → `200`, 매장이 1개
- [ ]  타 사용자 `businessId` → `404` (`403` 아님)
- [ ]  `industry` 생략 → 사업장 값 상속, `inheritedFields`에 표시
- [ ]  `openedAt`을 미래로 → `status = PREPARING`
- [ ]  `Location` 헤더에 매장 조회 URL이 있는가
- [ ]  응답에 내부 PK(BIGINT)가 없는가

---

> 상태: `REVIEW` · 담당자: 최주연 · Notion 상세 계약 이관본

## [STORE-02] 매장 목록 조회

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Auth / Identity |
| 소유 스키마 | `core` |
| 요구사항 | FR-AUTH-005, SCR-16 |
| 관련 이벤트 | 없음 |

사업장의 매장 목록을 반환한다. 마이페이지 매장 관리와 **매장 전환 UX**에 쓴다.

---

### 1. Request

```
GET /api/v1/businesses/{businessId}/stores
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

#### Query Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `status` | 상태 필터 (콤마 다중). `PREPARING` / `ACTIVE` / `CLOSED`. 생략하면 `CLOSED` 제외 전체 | String(ENUM) | X | `ACTIVE` |

**Header**

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `Authorization` | 액세스 토큰 | String | O | `Bearer eyJhbGciOi...` |

---

### 2. Response — 200 OK

#### Header

| key | 설명 | 예시 |
| --- | --- | --- |
| `X-Request-Id` | 요청 추적 ID | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

**200 OK**

**Body**

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `stores` | 매장 목록. 대표 매장이 항상 첫 번째 | Array | O | `[{}]` |
| `stores[].storeId` | 매장 ID | String | O | `str_01JAV8Q3M7XKPZ9WY2RTBCDEG` |
| `stores[].name` | 매장명 | String | O | `강남점` |
| `stores[].status` | 매장 상태 | String(ENUM) | O | `ACTIVE` |
| `stores[].isPrimary` | 대표 매장 여부 | boolean | O | `true` |
| `stores[].address` | 주소 | String | X | `서울특별시 강남구 테헤란로 123` |
| `stores[].twinVersion` | 최신 Twin 버전. 미생성이면 `null` | number | X | `8` |
| `stores[].dataSourceCount` | 연결된 데이터 소스 수 | number | O | `2` |
| `stores[].posLinked` | POS 연결 완료 여부 | boolean | O | `true` |
| `stores[].onboardingComplete` | 데이터 연결 + Twin 생성 완료 여부 | boolean | O | `true` |
| `primaryStoreId` | 대표 매장 ID. 매장이 없으면 `null` | String | X | `str_01JAV8Q3M7XKPZ9WY2RTBCDEG` |
| `storeLimit` | MVP 매장 상한 | number | O | `1` |

```json
{
  "stores": [
    {
      "storeId": "str_01JAV8Q3M7XKPZ9WY2RTBCDEG",
      "name": "강남점",
      "status": "ACTIVE",
      "isPrimary": true,
      "address": "서울특별시 강남구 테헤란로 123",
      "twinVersion": 8,
      "dataSourceCount": 2,
      "posLinked": true,
      "onboardingComplete": true
    }
  ],
  "primaryStoreId": "str_01JAV8Q3M7XKPZ9WY2RTBCDEG",
  "storeLimit": 1
}
```

> `page`로 감싸지 않는 이유: MVP 상한이 1개이고 멀티매장으로 확장해도 수십 개 수준이다. 페이지네이션이 필요해지면 그때 `content`/`page` 구조로 바꾼다 (규약 §8).
>

> `onboardingComplete`를 서버가 계산해 내리는 이유: 클라이언트가 `dataSourceCount > 0 && twinVersion != null`을 직접 판단하면 온보딩 조건이 바뀔 때 프론트도 함께 고쳐야 한다.
>

---

### 3. Status

| 코드 | 상황 | code |
| --- | --- | --- |
| `200` | 조회 성공. 매장이 없으면 빈 배열 | — |
| `400` | `status`에 정의되지 않은 값 | `VALIDATION_ERROR` |
| `404` | 사업장이 없거나 타 사용자 사업장 | `RESOURCE_NOT_FOUND` |

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 400,
  "code": "VALIDATION_ERROR",
  "message": "`status`에 정의되지 않은 값 |",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
GET /stores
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

- [ ]  매장 0개 → `200`, `stores: []`, `primaryStoreId: null`
- [ ]  대표 매장이 목록 첫 번째로 오는가
- [ ]  `status=CLOSED` 미지정 시 폐업 매장이 제외되는가
- [ ]  타 사용자 `businessId` → `404`

---

> 상태: `REVIEW` · 담당자: 최주연 · Notion 상세 계약 이관본

## [STORE-03] 매장 상세 조회

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Auth / Identity |
| 소유 스키마 | `core` |
| 요구사항 | FR-AUTH-005 |
| 관련 이벤트 | 없음 |

매장 상세와 온보딩 진행 상태를 반환한다.

---

### 1. Request

```
GET /api/v1/businesses/{businessId}/stores/{storeId}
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

---

### 2. Response — 200 OK

#### Header

| key | 설명 | 예시 |
| --- | --- | --- |
| `ETag` | 리소스 버전. 수정 시 `If-Match`에 사용 | `"7"` |
| `X-Request-Id` | 요청 추적 ID | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

**200 OK**

**Header**

| key | 설명 | 예시 |
| --- | --- | --- |
| `ETag` | 매장 현재 버전. `STORE-04`의 `If-Match`에 사용 | `"3"` |

**Body**`STORE-01` 응답 구조에 아래가 추가된다.

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `version` | 낙관적 락 버전 | number | O | `3` |
| `onboarding.dataSourceConnected` | 데이터 소스 연결 여부 | boolean | O | `true` |
| `onboarding.posLinked` | POS 연결 완료 여부 | boolean | O | `true` |
| `onboarding.patternConfirmed` | 반복 거래 후보 확인 완료 여부 | boolean | O | `true` |
| `onboarding.twinBuilt` | Twin 생성 완료 여부 | boolean | O | `true` |
| `onboarding.nextStep` | 다음 단계. `CONNECT_DATA` / `CONFIRM_PATTERN` / `BUILD_TWIN` / `DONE` | String(ENUM) | O | `DONE` |
| `updatedAt` | 최근 수정 시각 | String | O | `2026-09-05T11:02:00+09:00` |

```json
{
  "storeId": "str_01JAV8Q3M7XKPZ9WY2RTBCDEG",
  "businessId": "biz_01JAV8Q3M7XKPZ9WY2RTBCDEF",
  "name": "강남점",
  "address": "서울특별시 강남구 테헤란로 123",
  "status": "ACTIVE",
  "isPrimary": true,
  "industry": "CAFE",
  "minimumReserveAmount": 3000000,
  "inheritedFields": [],
  "openedAt": "2024-03-02",
  "twinVersion": 8,
  "dataSourceCount": 2,
  "version": 3,
  "onboarding": {
    "dataSourceConnected": true,
    "posLinked": true,
    "patternConfirmed": true,
    "twinBuilt": true,
    "nextStep": "DONE"
  },
  "createdAt": "2026-09-05T10:23:11+09:00",
  "updatedAt": "2026-09-05T11:02:00+09:00"
}
```

---

### 3. Status

| 코드 | 상황 | code |
| --- | --- | --- |
| `200` | 조회 성공 | — |
| `404` | 매장이 없거나 타 사업장 매장 | `RESOURCE_NOT_FOUND` |

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 404,
  "code": "RESOURCE_NOT_FOUND",
  "message": "매장이 없거나 타 사업장 매장 |",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
GET /stores/{storeId}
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
| `If-Match` 불일치는 `409 VERSION_CONFLICT`. 조용히 덮어쓰지 않는다 | [API 공통 규약](../common.md#3-공통-요청-헤더) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  타 사업장 `storeId` → `404` (`403` 아님)
- [ ]  `ETag` 헤더가 있는가
- [ ]  데이터 소스 미연결 상태 → `nextStep = CONNECT_DATA`

---

> 상태: `REVIEW` · 담당자: 최주연 · Notion 상세 계약 이관본

## [STORE-04] 매장 정보 수정

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Auth / Identity |
| 소유 스키마 | `core` |
| 요구사항 | FR-AUTH-004, FR-AUTH-006 |
| 관련 이벤트 | 없음 |
| 상태 | ⚠️ **구현 전 스키마·인프라 작업 필요** |

매장명·주소·영업시작일·최소 유지 잔액·상태를 수정한다.

> **폐업은 이 API로 한다.** 별도 엔드포인트를 두지 않는다.
`status`를 `CLOSED`로 바꾸는 것이 폐업이며, 역방향 전이(`CLOSED → ACTIVE`)는 허용하지 않는다.
>

---

### 1. Request

```
PATCH /api/v1/businesses/{businessId}/stores/{storeId}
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
| `If-Match` | 낙관적 락. 조회 응답의 `ETag` 값 | String | O | `"7"` |
| `Content-Type` | 요청 본문 형식 | String | O | `application/json` |
| `X-Request-Id` | 요청 추적 ID. 없으면 서버 생성 | String | X | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

최소 하나는 보내야 한다. 전부 생략하면 `400`이다.

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `name` | 매장명 (1~50자) | String | △ (최소 하나 필수) | `강남 2호점` |
| `address` | 주소 | String | △ (최소 하나 필수) | `서울특별시 강남구 테헤란로 456` |
| `openedAt` | 영업 시작일 | String | △ (최소 하나 필수) | `2024-03-02` |
| `minimumReserveAmount` | 최소 유지 희망 잔액(원, 0 이상) | number | △ (최소 하나 필수) | `4000000` |
| `status` | 매장 상태. `PREPARING → ACTIVE → CLOSED` 순방향만 | String(ENUM) | △ (최소 하나 필수) | `CLOSED` |
| `closeReason` | 폐업 사유 | String | △ (`status=CLOSED`일 때 O) | `임대차 계약 종료` |

```json
{  "minimumReserveAmount": 4000000}
```

---

### 2. Response — 200 OK

#### Header

| key | 설명 | 예시 |
| --- | --- | --- |
| `ETag` | 리소스 버전. 수정 시 `If-Match`에 사용 | `"7"` |
| `X-Request-Id` | 요청 추적 ID | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

**200 OK**

**Body**

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `storeId` | 매장 ID | String | O | `str_01JAV8Q3M7XKPZ9WY2RTBCDEG` |
| `name` | 매장명 | String | O | `강남점` |
| `status` | 매장 상태 | String(ENUM) | O | `ACTIVE` |
| `minimumReserveAmount` | 변경된 최소 유지 잔액(원) | number | O | `4000000` |
| `version` | 증가된 낙관적 락 버전 | number | O | `4` |
| `appliedFrom` | 반영 시점. `NEXT_SIMULATION` | String(ENUM) | O | `NEXT_SIMULATION` |
| `changedFields` | 실제 변경된 필드명 | Array | O | `["minimumReserveAmount"]` |
| `updatedAt` | 수정 시각 | String | O | `2026-09-05T11:02:00+09:00` |

```json
{
  "storeId": "str_01JAV8Q3M7XKPZ9WY2RTBCDEG",
  "name": "강남점",
  "status": "ACTIVE",
  "minimumReserveAmount": 4000000,
  "version": 4,
  "appliedFrom": "NEXT_SIMULATION",
  "changedFields": ["minimumReserveAmount"],
  "updatedAt": "2026-09-05T11:02:00+09:00"
}
```

> `minimumReserveAmount` 변경은 **과거 결과를 소급 변경하지 않는다.** 이후 실행되는 Simulation과 재평가부터 반영된다 (FR-AUTH-006). 그래서 `FINANCIAL_TWIN_UPDATED`를 발행하지 않는다 — 발행하면 저장된 시나리오가 자동 재평가되어 과거 판정이 바뀐다.
>

---

### 3. Status

| 코드 | 상황 | code |
| --- | --- | --- |
| `200` | 수정 성공 | — |
| `400` | 변경 필드를 하나도 보내지 않음 | `VALIDATION_ERROR` |
| `404` | 매장이 없거나 타 사업장 매장 | `RESOURCE_NOT_FOUND` |
| `409` | `If-Match` 불일치 | `VERSION_CONFLICT` |
| `409` | 진행 중인 시나리오·Job이 있어 폐업 불가 | `STORE_HAS_ACTIVE_RESOURCES` |
| `422` | 역방향 상태 전이 (`CLOSED → ACTIVE`) | `STORE_STATUS_INVALID_TRANSITION` |

#### **에러 응답 예시**

```json
{
  "timestamp": "2026-09-05T11:02:00+09:00",
  "status": 409,
  "code": "STORE_HAS_ACTIVE_RESOURCES",
  "message": "진행 중인 시나리오가 있어 폐업 처리할 수 없습니다.",
  "details": [
    { "field": "activeScenarioId", "reason": "활성 시나리오 존재", "value": "scn_01JG2" }
  ],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 400,
  "code": "VALIDATION_ERROR",
  "message": "변경 필드를 하나도 보내지 않음 |",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
PATCH /stores/{storeId}
→ 200
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| `minimumReserveAmount` 변경이 과거 `simulation_result`를 소급 변경하지 않는다 | FR-AUTH-006 |
| 대표 매장 여부(`isPrimary`)는 이 API로 바꾸지 않는다. `STORE-05` 전용 | 부분 UNIQUE 인덱스 |
| `CLOSED → ACTIVE` 전이를 서버에서 막는다. 클라이언트 검증만 믿지 않는다 | §13 상태 전이 |
| 금액은 원 단위 정수 | FR-NORM-003 |

---

### 6. ⚠️ 구현 전 필요한 것

**1. 폐업 사유 컬럼이 없다**

`STORE`에 `status`는 있으나 폐업 시각과 사유를 저장할 컬럼이 없다.

sql

```sql
ALTER TABLE STORE ADD COLUMN close_reason VARCHAR(500) NULL;ALTER TABLE STORE ADD COLUMN closed_at TIMESTAMP NULL;
```

**2. `STORE.status` CHECK 제약**

주석에 `PREPARING / ACTIVE / CLOSED`가 있으나 제약이 없어 오타가 그대로 저장된다.

sql

```sql
ALTER TABLE STORE ADD CONSTRAINT ck_store_status    CHECK (status IN ('PREPARING', 'ACTIVE', 'CLOSED'));
```

---

### 7. 검증 항목

- [ ]  빈 Body → `400`
- [ ]  `If-Match` 없이 요청 → `400`, 값 불일치 → `409`
- [ ]  `CLOSED` → `ACTIVE` 시도 → `422 STORE_STATUS_INVALID_TRANSITION`
- [ ]  ACTIVE 시나리오 있는 상태에서 `CLOSED` → `409 STORE_HAS_ACTIVE_RESOURCES`
- [ ]  폐업 성공 후 SAVED 시나리오가 `ARCHIVED`로 바뀌는가
- [ ]  `minimumReserveAmount` 변경 후 기존 `simulation_result`가 그대로인가

---

> 상태: `REVIEW` · 담당자: 최주연 · Notion 상세 계약 이관본

## [STORE-05] 대표 매장 전환

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Auth / Identity |
| 소유 스키마 | `core` |
| 요구사항 | FR-AUTH-005, 기획서 §77 |
| 관련 이벤트 | 없음 |
| 상태 | ⚠️ **구현 전 스키마·인프라 작업 필요** |

지정한 매장을 대표 매장으로 전환한다. **기존 대표 매장은 자동으로 해제된다.**

> **한 트랜잭션에서 해제와 지정을 함께 처리해야 한다.**`CREATE UNIQUE INDEX uq_store_primary_per_business ON core.store (business_id) WHERE is_primary;`
부분 UNIQUE 인덱스가 걸려 있어, 기존 대표를 해제하지 않고 새로 지정하면 `409`가 아니라 **DB 제약 위반**으로 `500`이 난다.
>

---

### 1. Request

```
POST /api/v1/businesses/{businessId}/stores/{storeId}/primary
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

---

### 2. Response — 200 OK

#### Header

| key | 설명 | 예시 |
| --- | --- | --- |
| `X-Request-Id` | 요청 추적 ID | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

**200 OK**

**Body**

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `storeId` | 새 대표 매장 ID | String | O | `str_01JAV8Q3M7XKPZ9WY2RTBCDEH` |
| `name` | 새 대표 매장명 | String | O | `역삼점` |
| `isPrimary` | 항상 `true` | boolean | O | `true` |
| `previousPrimary` | 해제된 이전 대표 매장. 없었으면 `null` | Object | X | `{}` |
| `previousPrimary.storeId` | 이전 대표 매장 ID | String | O | `str_01JAV8Q3M7XKPZ9WY2RTBCDEG` |
| `previousPrimary.name` | 이전 대표 매장명 | String | O | `강남점` |
| `previousPrimary.isPrimary` | 항상 `false` | boolean | O | `false` |
| `switchedAt` | 전환 시각 | String | O | `2026-09-05T12:00:00+09:00` |

```json
{
  "storeId": "str_01JAV8Q3M7XKPZ9WY2RTBCDEH",
  "name": "역삼점",
  "isPrimary": true,
  "previousPrimary": {
    "storeId": "str_01JAV8Q3M7XKPZ9WY2RTBCDEG",
    "name": "강남점",
    "isPrimary": false
  },
  "switchedAt": "2026-09-05T12:00:00+09:00"
}
```

> `previousPrimary`를 내리는 이유: 화면이 "강남점 → 역삼점으로 대표 매장이 변경되었습니다"를 표시하려면 이전 값을 알아야 한다. 클라이언트가 전환 전 상태를 캐시하고 있다고 가정하지 않는다.
>

---

### 3. Status

| 코드 | 상황 | code |
| --- | --- | --- |
| `200` | 전환 성공 | — |
| `404` | 매장이 없거나 타 사업장 매장 | `RESOURCE_NOT_FOUND` |
| `409` | 이미 대표 매장 | `STORE_ALREADY_PRIMARY` |
| `422` | 폐업(`CLOSED`) 매장을 대표로 지정 | `STORE_STATUS_INVALID_TRANSITION` |

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 404,
  "code": "RESOURCE_NOT_FOUND",
  "message": "매장이 없거나 타 사업장 매장 |",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
POST /stores/{storeId}/primary
→ 200
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| **해제 + 지정을 한 트랜잭션으로 처리한다** | 부분 UNIQUE 인덱스 위반 방지 |
| `UPDATE ... SET is_primary = false WHERE business_id = ? AND is_primary`를 먼저 실행한다 | 순서가 바뀌면 제약 위반 |
| `CLOSED` 매장은 대표가 될 수 없다 | 폐업 매장을 기본 진입점으로 두면 온보딩이 깨짐 |
| 대표 전환이 Twin·시나리오를 변경하지 않는다 | 대표 매장은 화면 진입점일 뿐 분석 단위가 아님 |

---

### 6. ⚠️ 구현 전 필요한 것

**1. 트랜잭션 격리 확인**

동시에 두 매장을 대표로 지정하는 요청이 들어오면 부분 UNIQUE 인덱스가 하나를 막는다. 이때 `500`이 아니라 `409 VERSION_CONFLICT`로 변환해 내려야 한다. `DataIntegrityViolationException` 핸들러 확인이 필요하다.

---

### 7. 검증 항목

- [ ]  매장 A가 대표인 상태에서 B로 전환 → A는 `false`, B는 `true`
- [ ]  이미 대표인 매장에 재요청 → `409 STORE_ALREADY_PRIMARY`
- [ ]  `CLOSED` 매장 지정 → `422`
- [ ]  동시 요청 2건 → 하나만 성공, 나머지는 `409` (`500` 아님)
- [ ]  전환 후에도 각 매장의 `twinVersion`이 그대로인가
