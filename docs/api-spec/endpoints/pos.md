# POS 연결 API

> ID 접두사: `POS` · 등록 8건 · 기준 버전: v1.5

Toss POS 서비스 코드 확인, 연결 후보 사업장 확인, 사용자 확정 계약을 관리한다. 공통 인증·오류·날짜·금액 규칙은 [API 공통 규약](../common.md)을 따른다.

> **2026-09-09 교정:** 공식 방향은 앞서가게가 안내하는 앱 서비스 코드를 사용자가 POS에 입력하는 것이다. 아래 POS-05의 역방향 `serviceCode` 입력·교환 예시는 폐기 대상 초안이며 구현 금지다. POS-05~08은 설치·사업장 소유 매칭 보완 전까지 `REVIEW` 차단 상태다. [연결 흐름 검토](../connection-flow-review.md)를 먼저 읽는다. `POS-01~04`는 계속 `DEPRECATED`이며 자동 복구하지 않는다.

| ID | API 이름 | Method | Path | 상태 | 담당자 |
| --- | --- | --- | --- | --- | --- |
| `POS-01` | POS 링크 코드 발급 | `POST` | `/businesses/{businessId}/stores/{storeId}/pos-link-sessions` | `DEPRECATED` | 김민서 |
| `POS-02` | POS 링크 세션 상태 조회 | `GET` | `/businesses/{businessId}/stores/{storeId}/pos-link-sessions/{sessionId}` | `DEPRECATED` | 김민서 |
| `POS-03` | POS 링크 세션 취소 | `POST` | `/businesses/{businessId}/stores/{storeId}/pos-link-sessions/{sessionId}/cancel` | `DEPRECATED` | 김민서 |
| `POS-04` | Toss 설치 Webhook 수신 | `POST` | `/webhooks/toss/app-installation` | `DEPRECATED` | 김민서 |
| `POS-05` | POS 서비스 코드 확인 | `POST` | `/businesses/{businessId}/stores/{storeId}/pos-connection-sessions` | `REVIEW` | 김민서 |
| `POS-06` | POS 연결 후보 조회 | `GET` | `/businesses/{businessId}/stores/{storeId}/pos-connection-sessions/{sessionId}` | `REVIEW` | 김민서 |
| `POS-07` | POS 연결 후보 취소 | `POST` | `/businesses/{businessId}/stores/{storeId}/pos-connection-sessions/{sessionId}/cancel` | `REVIEW` | 김민서 |
| `POS-08` | POS 연결 확정 | `POST` | `/businesses/{businessId}/stores/{storeId}/pos-connection-sessions/{sessionId}/confirm` | `REVIEW` | 김민서 |

## 상태 흐름

```text
앞서가게 앱 서비스 코드 안내 → 사용자가 Toss POS에 입력
  → 서버 설치 확인·사업장 소유 매칭 (공개 HTTP 계약 미확정, 실제 연결 차단)
  → POS-05 연결 시도·사업장 Snapshot 계약 재검토
  → AWAITING_CONFIRMATION
  → POS-06에서 연결 후보 사업장 확인
      ├─ POS-07 → CANCELLED
      └─ POS-08 사용자 확정 → COMPLETED
           ├─ NEW → DataSource 생성
           └─ RECONNECT → 기존 DataSource ID 유지·재활성화
  → 연결 결과 확인 후 NEW는 SYNC-01 Initial, RECONNECT는 Incremental Sync 시작
```

사업장명·사업자번호 마스킹값·대표자·연락처·주소·영업시간 중 제공 가능한 항목을 사용자가 확인하기 전에는 `DataSource`를 만들지 않는다.

## 상세 명세

> 상태: `DEPRECATED` · 담당자: 김민서 · 추적용 보존

## [POS-01] POS 링크 코드 발급

우리 서버가 코드를 발급하던 이전 내부 계약이며 추적용으로 보존한다. 실제 공식 앱 서비스 코드와 동일한 계약이 아니다. 신규 구현·호출하지 않는다. POS에 코드를 입력하는 공식 방향을 따르더라도 서버의 설치·소유 확인과 사용자 확정이 필요하며, 후속 계약은 위 교정 사항을 따른다.

---

> 상태: `DEPRECATED` · 담당자: 김민서 · 추적용 보존

## [POS-02] POS 링크 세션 상태 조회

발급 코드와 Webhook 매칭 상태를 폴링하던 이전 계약이다. 신규 구현·호출하지 않으며 사업장 Snapshot 확인은 `POS-06`을 사용한다.

---

> 상태: `DEPRECATED` · 담당자: 김민서 · 추적용 보존

## [POS-03] POS 링크 세션 취소

발급 코드 세션을 취소하던 이전 계약이다. 신규 구현·호출하지 않으며 새 확인 세션 취소는 `POS-07`을 사용한다.

---

> 상태: `DEPRECATED` · 담당자: 김민서 · 추적용 보존

## [POS-04] Toss 설치 Webhook 수신

Webhook 매칭 즉시 연결을 완료하던 이전 계약이다. 사용자 확인 전에 DataSource를 생성할 수 있어 폐기했다. 신규 구현·외부 공개하지 않으며 명시적 확정은 `POS-08`을 사용한다.

---

> 상태: `REVIEW` · 담당자: 김민서 · Notion 상세 계약 이관본

## [POS-05] POS 서비스 코드 확인

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Financial |
| 소유 스키마 | `financial` |
| 요구사항 | FR-DATA-005, FR-DATA-014, FR-DATA-015, FR-DATA-016, FR-DATA-023, FR-DATA-025 |
| 관련 이벤트 | 없음 |

**아래 Request·Response·오류 예시는 이전 역방향 계약의 추적용 초안이다. 실제 구현·호출 금지.** 공식 앱 서비스 코드만으로 `merchantId`를 교환하거나 로그인 사용자의 소유를 증명할 수 있다고 가정하지 않는다. 설치 확인·소유 검증을 거친 사업장 Snapshot 확인 흐름으로 요청·응답을 함께 재설계한 후 승인한다. 그 전에는 `DataSource`와 Sync Job을 만들거나 기존 DataSource 상태를 변경하지 않는다.

실제 API 접근이 불가능한 환경에서는 같은 내부 계약의 `MOCK` Adapter를 사용한다. 응답의 `adapterMode`를 화면에 표시해 실제 데이터와 시연 데이터를 구분한다.

### 1. Request

```http
POST /api/v1/businesses/{businessId}/stores/{storeId}/pos-connection-sessions
```

| 구분 | key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- | --- |
| Path | `businessId` | 권한을 확인할 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |
| Path | `storeId` | POS를 연결할 매장 ID | String | O | `str_01JAV8Q3M7XKPZ9WY2RTBCDEG` |
| Header | `Authorization` | 액세스 토큰 | String | O | `Bearer eyJhbGciOi...` |
| Header | `Idempotency-Key` | 중복 세션 생성 방지 키 | String(UUID) | O | `4e2b8c1a-7f3d-4b21-9c8e-1a2b3c4d5e6f` |
| Header | `X-Request-Id` | 요청 추적 ID | String | X | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |
| Body | `serviceCode` | 이전 역방향 초안의 입력값. 사용 금지·대체 매칭 계약 미확정 | String | O | `A7K2M9` |
| Body | `reconnectDataSourceId` | 다시 연결할 기존 POS DataSource ID | String | X | `ds_01JB2M7XKPZ9WY2RTBCDEF` |

```json
{
  "serviceCode": "A7K2M9",
  "reconnectDataSourceId": null
}
```

재연결 화면에서 호출하면 `reconnectDataSourceId`를 보낸다. 이때 코드 검증에 사용한 Adapter와 기존 소스의 `adapterMode`가 같아야 한다. 생략했더라도 서비스 코드가 현재 사업장·매장의 `FAILED` 또는 `DISCONNECTED` POS 소스와 동일한 `adapterMode`·제공자 사업장으로 확인되면 서버는 중복 소스를 만들지 않고 `RECONNECT` 세션으로 묶는다. `CONNECTED` 소스와 일치하거나 `adapterMode`가 다르면 새 연결·재연결 모두 거절한다. Mock↔Real 전환은 과거 이력과 출처가 섞이지 않도록 기존 ID 재활성화가 아닌 별도 신규 연결·이관 절차로 처리한다.

`serviceCode`는 Secret으로 취급한다. 원문을 애플리케이션·감사 로그와 오류 응답에 남기지 않고, 검증 후 마스킹값과 재사용 방지 fingerprint만 보존한다.

### 2. Response — 201 Created

| Header | 설명 | 예시 |
| --- | --- | --- |
| `Location` | 연결 후보 조회 URL | `/api/v1/businesses/biz_01JAV8.../stores/str_01JAV8.../pos-connection-sessions/pls_01JT7...` |
| `X-Request-Id` | 요청 추적 ID | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `sessionId` | 연결 확인 세션 ID | String | O | `pls_01JT7K3M2Q8XZWY2RTBCDEF` |
| `storeId` | 연결 대상 매장 ID | String | O | `str_01JAV8Q3M7XKPZ9WY2RTBCDEG` |
| `status` | 항상 `AWAITING_CONFIRMATION` | String(ENUM) | O | `AWAITING_CONFIRMATION` |
| `connectionMode` | `NEW` \| `RECONNECT` | String(ENUM) | O | `NEW` |
| `reconnectDataSourceId` | 재활성화할 기존 소스 ID. 신규 연결이면 `null` | String | X | `ds_01JB2M7XKPZ9WY2RTBCDEF` |
| `serviceCodeMasked` | 화면 재확인용 마스킹 코드 | String | O | `A7****` |
| `adapterMode` | 코드 검증에 사용한 `REAL` \| `MOCK`. 재연결이면 기존 DataSource와 동일해야 함 | String(ENUM) | O | `REAL` |
| `seedVersion` | 합성 POS Seed 버전. `adapterMode=MOCK`일 때 필수이며 REAL이면 null 또는 생략 | String | △ | `1.0.0` |
| `snapshotVersion` | 사용자가 확인할 Snapshot 버전 | String | O | `snp_01JT7M` |
| `providerBusiness.providerBusinessId` | 제공자 사업장 식별자 | String | O | `toss_mch_88213` |
| `providerBusiness.businessName` | 사업장명 | String | X | `앞서카페 강남점` |
| `providerBusiness.businessRegistrationNumberMasked` | 마스킹 사업자번호 | String | X | `123-**-67890` |
| `providerBusiness.representativeName` | 대표자명 | String | X | `박사장` |
| `providerBusiness.contactMasked` | 마스킹 연락처 | String | X | `010-****-5678` |
| `providerBusiness.address` | 주소 | String | X | `서울 강남구 테헤란로 123` |
| `providerBusiness.businessHours` | 제공된 영업시간 | Array<Object> | X | `[{"day":"MON","open":"09:00","close":"21:00"}]` |
| `providedFields` | 실제 제공된 정보 필드 | Array<String> | O | `["BUSINESS_NAME","ADDRESS"]` |
| `capabilities` | 수집 가능한 POS 데이터 | Array<String> | O | `["PAYMENT","CANCEL","REFUND","ORDER_COUNT"]` |
| `expiresAt` | 사용자 확인 만료 시각 | String | O | `2026-09-07T16:20:00+09:00` |
| `createdAt` | 세션 생성 시각 | String | O | `2026-09-07T16:10:00+09:00` |

```json
{
  "sessionId": "pls_01JT7K3M2Q8XZWY2RTBCDEF",
  "storeId": "str_01JAV8Q3M7XKPZ9WY2RTBCDEG",
  "status": "AWAITING_CONFIRMATION",
  "connectionMode": "NEW",
  "reconnectDataSourceId": null,
  "serviceCodeMasked": "A7****",
  "adapterMode": "REAL",
  "snapshotVersion": "snp_01JT7M",
  "providerBusiness": {
    "providerBusinessId": "toss_mch_88213",
    "businessName": "앞서카페 강남점",
    "businessRegistrationNumberMasked": "123-**-67890",
    "representativeName": "박사장",
    "contactMasked": "010-****-5678",
    "address": "서울 강남구 테헤란로 123",
    "businessHours": [{ "day": "MON", "open": "09:00", "close": "21:00" }]
  },
  "providedFields": ["BUSINESS_NAME", "BUSINESS_REGISTRATION_NUMBER", "REPRESENTATIVE_NAME", "CONTACT", "ADDRESS", "BUSINESS_HOURS"],
  "capabilities": ["PAYMENT", "CANCEL", "REFUND", "ORDER_COUNT"],
  "expiresAt": "2026-09-07T16:20:00+09:00",
  "createdAt": "2026-09-07T16:10:00+09:00"
}
```

### 3. Status

| status | 상황 | code |
| --- | --- | --- |
| `201` | 코드 확인 성공, 후보 생성 | — |
| `200` | 동일 멱등 요청의 기존 세션 반환 | — |
| `400` | 형식 오류 | `VALIDATION_ERROR` |
| `404` | 매장·재연결 대상이 없거나 타 사업장·매장 자원 | `RESOURCE_NOT_FOUND` |
| `409` | 이미 연결된 POS, 확인 중 세션, 재연결 불가 상태·대상 불일치 | `POS_ALREADY_CONNECTED` / `POS_LINK_SESSION_ALREADY_ACTIVE` / `DATA_SOURCE_NOT_RECONNECTABLE` |
| `422` | 코드 불일치·만료·사업장 정보 없음 | `POS_SERVICE_CODE_INVALID` / `POS_SERVICE_CODE_EXPIRED` / `POS_BUSINESS_INFO_UNAVAILABLE` |
| `502` | 제공자 확인 실패 | `EXTERNAL_PROVIDER_UNAVAILABLE` |

### 4. 검증 기준

- [ ] 사용자 확인 전에는 `DataSource`를 생성하지 않는다.
- [ ] `RECONNECT` 세션 생성만으로 기존 DataSource 상태·Credential을 변경하지 않는다.
- [ ] 동일 `adapterMode`·제공자 사업장의 실패·해제 소스를 발견하면 새 소스를 만들지 않고 기존 ID에 연결한다.
- [ ] `CONNECTED` 소스 또는 타 사업장·매장 소스를 재연결 대상으로 사용할 수 없다.
- [ ] 기존 DataSource와 다른 `adapterMode`로 재연결할 수 없고 Mock·Real 이력을 같은 ID에 섞지 않는다.
- [ ] 제공자가 반환하지 않은 값은 임의로 채우지 않는다.
- [ ] `REAL`과 `MOCK`이 같은 내부 Schema와 오류 체계를 사용한다.
- [ ] 서비스 코드 원문이 로그·DB·오류 응답에 남지 않는다.
- [ ] 동일 멱등 요청은 세션 하나만 만든다.

---

> 상태: `REVIEW` · 담당자: 김민서 · Notion 상세 계약 이관본

## [POS-06] POS 연결 후보 조회

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Financial |
| 소유 스키마 | `financial` |
| 요구사항 | FR-DATA-014, FR-DATA-023, FR-DATA-025 |
| 관련 이벤트 | 없음 |

페이지 재진입 후 사용자가 확인해야 할 사업장 Snapshot과 세션 상태를 조회한다. 원본 서비스 코드는 반환하지 않는다.

### 1. Request

```http
GET /api/v1/businesses/{businessId}/stores/{storeId}/pos-connection-sessions/{sessionId}
```

| 구분 | key | 설명 | 타입 | 필수 |
| --- | --- | --- | --- | --- |
| Path | `businessId` | 권한 경계 사업장 ID | String | O |
| Path | `storeId` | 연결 대상 매장 ID | String | O |
| Path | `sessionId` | 연결 확인 세션 ID | String | O |
| Header | `Authorization` | 액세스 토큰 | String | O |
| Header | `X-Request-Id` | 요청 추적 ID | String | X |

### 2. Response — 200 OK

Body는 POS-05의 세션·Snapshot·`connectionMode`·`reconnectDataSourceId`·`seedVersion` 필드와 다음 상태 필드를 반환한다.

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `status` | `AWAITING_CONFIRMATION` \| `COMPLETED` \| `EXPIRED` \| `CANCELLED` | String(ENUM) | O | `AWAITING_CONFIRMATION` |
| `dataSourceId` | 확정 후 생성된 소스 ID | String | X | `ds_01JB2M7XKPZ9WY2RTBCDEF` |
| `completedAt` | 연결 확정 시각 | String | X | `2026-09-07T16:14:00+09:00` |
| `cancelledAt` | 취소 시각 | String | X | `2026-09-07T16:13:00+09:00` |

```json
{
  "sessionId": "pls_01JT7K3M2Q8XZWY2RTBCDEF",
  "storeId": "str_01JAV8Q3M7XKPZ9WY2RTBCDEG",
  "status": "AWAITING_CONFIRMATION",
  "connectionMode": "NEW",
  "reconnectDataSourceId": null,
  "serviceCodeMasked": "A7****",
  "adapterMode": "REAL",
  "snapshotVersion": "snp_01JT7M",
  "providerBusiness": {
    "providerBusinessId": "toss_mch_88213",
    "businessName": "앞서카페 강남점",
    "address": "서울 강남구 테헤란로 123"
  },
  "providedFields": ["BUSINESS_NAME", "ADDRESS"],
  "capabilities": ["PAYMENT", "CANCEL", "REFUND", "ORDER_COUNT"],
  "dataSourceId": null,
  "expiresAt": "2026-09-07T16:20:00+09:00",
  "createdAt": "2026-09-07T16:10:00+09:00",
  "completedAt": null,
  "cancelledAt": null
}
```

만료 시각이 지났고 확인 대기라면 조회 시 `EXPIRED`로 전환해 반환한다.

### 3. Status·검증 기준

| status | 상황 | code |
| --- | --- | --- |
| `200` | 조회 성공. 만료·취소 상태 포함 | — |
| `404` | 세션이 없거나 타 사업장·매장 세션 | `RESOURCE_NOT_FOUND` |

- [ ] 확인 화면에 Snapshot과 `providedFields`를 표시한다.
- [ ] `COMPLETED`이면 `dataSourceId`가 있고 확인 전에는 없다.
- [ ] 타 사업장 세션은 존재 여부를 감추기 위해 `404`로 처리한다.

---

> 상태: `REVIEW` · 담당자: 김민서 · Notion 상세 계약 이관본

## [POS-07] POS 연결 후보 취소

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Financial |
| 소유 스키마 | `financial` |
| 요구사항 | FR-DATA-016, FR-DATA-023 |
| 관련 이벤트 | 없음 |

조회된 사업장이 연결 대상이 아니거나 사용자가 중단할 때 확인 세션을 취소한다.

### 1. Request

```http
POST /api/v1/businesses/{businessId}/stores/{storeId}/pos-connection-sessions/{sessionId}/cancel
```

Path에는 `businessId`, `storeId`, `sessionId`가 필요하고 `Authorization`과 선택적 `X-Request-Id` Header를 사용한다.

### 2. Response — 200 OK

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `sessionId` | 취소한 세션 ID | String | O | `pls_01JT7K3M2Q8XZWY2RTBCDEF` |
| `status` | 항상 `CANCELLED` | String(ENUM) | O | `CANCELLED` |
| `cancelledAt` | 취소 시각 | String | O | `2026-09-07T16:13:00+09:00` |

```json
{
  "sessionId": "pls_01JT7K3M2Q8XZWY2RTBCDEF",
  "status": "CANCELLED",
  "cancelledAt": "2026-09-07T16:13:00+09:00"
}
```

### 3. Status·검증 기준

| status | 상황 | code |
| --- | --- | --- |
| `200` | 취소 성공 또는 이미 취소됨 | — |
| `404` | 세션이 없거나 타 사업장·매장 세션 | `RESOURCE_NOT_FOUND` |
| `409` | 이미 연결 확정됨 | `POS_LINK_SESSION_ALREADY_COMPLETED` |
| `410` | 확인 기한 만료 | `POS_LINK_SESSION_EXPIRED` |

- [ ] `AWAITING_CONFIRMATION`만 취소하고 재취소는 멱등하게 `200`을 반환한다.
- [ ] 취소와 확정의 동시 요청은 하나만 반영한다.
- [ ] 취소만으로 이미 존재하는 다른 데이터 소스를 삭제하지 않는다.

---

> 상태: `REVIEW` · 담당자: 김민서 · Notion 상세 계약 이관본

## [POS-08] POS 연결 확정

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Financial |
| 소유 스키마 | `financial` |
| 요구사항 | FR-DATA-005, FR-DATA-006, FR-DATA-007, FR-DATA-011, FR-DATA-015, FR-DATA-016, FR-DATA-023, FR-DATA-025 |
| 관련 이벤트 | 없음. Initial Sync는 `SYNC-01`로 별도 요청 |

사용자가 표시된 사업장 정보를 확인한 뒤 연결을 확정한다. 요청한 `snapshotVersion`이 현재 세션과 같을 때만 `NEW` 세션은 POS DataSource를 생성하고, `RECONNECT` 세션은 기존 DataSource와 Snapshot의 `adapterMode`·provider 사업장이 모두 같을 때에만 기존 ID를 유지한 채 Credential과 연결 상태를 갱신한다.

### 1. Request

```http
POST /api/v1/businesses/{businessId}/stores/{storeId}/pos-connection-sessions/{sessionId}/confirm
```

| 구분 | key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- | --- |
| Path | `businessId` | 권한 경계 사업장 ID | String | O | `biz_01JAV8...` |
| Path | `storeId` | 연결 대상 매장 ID | String | O | `str_01JAV8...` |
| Path | `sessionId` | 확정할 세션 ID | String | O | `pls_01JT7...` |
| Header | `Authorization` | 액세스 토큰 | String | O | `Bearer eyJhbGciOi...` |
| Header | `Idempotency-Key` | DataSource 중복 생성 방지 키 | String(UUID) | O | `4e2b8c1a-7f3d-4b21-9c8e-1a2b3c4d5e6f` |
| Body | `snapshotVersion` | 사용자가 확인한 Snapshot 버전 | String | O | `snp_01JT7M` |
| Body | `confirmed` | 명시적 확인. `true`만 허용 | boolean | O | true |

```json
{
  "snapshotVersion": "snp_01JT7M",
  "confirmed": true
}
```

### 2. Response — 201 Created / 200 OK

| Header | 설명 | 예시 |
| --- | --- | --- |
| `Location` | 신규 생성 시 DataSource 조회 URL | `/api/v1/businesses/biz_01JAV8.../data-sources/ds_01JB2...` |
| `X-Request-Id` | 요청 추적 ID | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `sessionId` | 확정된 세션 ID | String | O | `pls_01JT7K3M2Q8XZWY2RTBCDEF` |
| `status` | 항상 `COMPLETED` | String(ENUM) | O | `COMPLETED` |
| `dataSourceId` | 생성한 POS 데이터 소스 ID | String | O | `ds_01JB2M7XKPZ9WY2RTBCDEF` |
| `dataSourceAction` | `CREATED` \| `RECONNECTED` | String(ENUM) | O | `CREATED` |
| `adapterMode` | `REAL` \| `MOCK` | String(ENUM) | O | `REAL` |
| `seedVersion` | 확정한 합성 POS Seed 버전. `adapterMode=MOCK`일 때 필수이며 REAL이면 null 또는 생략 | String | △ | `1.0.0` |
| `displayName` | 확인한 POS 사업장명. 제공되지 않으면 `null` | String | X | `앞서카페 강남점` |
| `capabilities` | 수집 가능한 데이터 항목 | Array<String> | O | `["PAYMENT","CANCEL","REFUND","ORDER_COUNT"]` |
| `completedAt` | 연결 확정 시각 | String | O | `2026-09-07T16:14:00+09:00` |
| `nextAction` | 신규 `START_INITIAL_SYNC` \| 재연결 `START_INCREMENTAL_SYNC` | String(ENUM) | O | `START_INITIAL_SYNC` |

```json
{
  "sessionId": "pls_01JT7K3M2Q8XZWY2RTBCDEF",
  "status": "COMPLETED",
  "dataSourceId": "ds_01JB2M7XKPZ9WY2RTBCDEF",
  "dataSourceAction": "CREATED",
  "adapterMode": "REAL",
  "displayName": "앞서카페 강남점",
  "capabilities": ["PAYMENT", "CANCEL", "REFUND", "ORDER_COUNT"],
  "completedAt": "2026-09-07T16:14:00+09:00",
  "nextAction": "START_INITIAL_SYNC"
}
```

재연결 성공 예시는 다음과 같다.

```json
{
  "sessionId": "pls_01JT8R4N3P9Y",
  "status": "COMPLETED",
  "dataSourceId": "ds_01JB2M7XKPZ9WY2RTBCDEF",
  "dataSourceAction": "RECONNECTED",
  "adapterMode": "REAL",
  "displayName": "앞서카페 강남점",
  "capabilities": ["PAYMENT", "CANCEL", "REFUND", "ORDER_COUNT"],
  "completedAt": "2026-09-07T17:02:00+09:00",
  "nextAction": "START_INCREMENTAL_SYNC"
}
```

신규 연결은 `201`과 `Location`을 반환한다. 재연결은 기존 `dataSourceId`를 유지하고 `dataSourceAction: RECONNECTED`, `nextAction: START_INCREMENTAL_SYNC`와 함께 `200`을 반환한다. 같은 멱등 키 또는 완료된 동일 세션의 재요청도 새 DataSource를 만들지 않고 기존 결과를 `200`으로 반환한다.

### 3. Status

| status | 상황 | code |
| --- | --- | --- |
| `201` | 사용자 확인 후 신규 DataSource 생성 | — |
| `200` | 기존 DataSource 재연결 또는 동일 확정 요청 재시도 | — |
| `400` | `confirmed`가 `true`가 아니거나 Body 오류 | `VALIDATION_ERROR` |
| `404` | 세션이 없거나 타 사업장·매장 세션 | `RESOURCE_NOT_FOUND` |
| `409` | Snapshot 변경, 동일 POS 활성 연결, 재연결 대상 상태·adapterMode·제공자 불일치 | `POS_BUSINESS_SNAPSHOT_CHANGED` / `POS_ALREADY_CONNECTED` / `DATA_SOURCE_NOT_RECONNECTABLE` |
| `410` | 세션 만료 또는 취소 | `POS_LINK_SESSION_EXPIRED` / `POS_LINK_SESSION_CANCELLED` |

### 4. 이후 흐름·검증 기준

```text
POS-08 → COMPLETED + dataSourceId + dataSourceAction
  → 연결 완료 화면에서 POS·마스킹 계좌·수집 목표 범위 확인
  → NEW이면 SYNC-01 INITIAL, RECONNECT이면 SYNC-01 INCREMENTAL
  → DS-01에서 실제 수집 기간·건수·부족 기간·신뢰 수준 확인
```

- [ ] 확인 대기 중이고 만료되지 않은 세션만 확정한다.
- [ ] 사용자가 확인한 `snapshotVersion`이 다르면 새 정보를 보여주고 재확인을 받는다.
- [ ] 확정과 취소가 경합해도 DataSource가 중복 생성되지 않는다.
- [ ] `RECONNECT` 확정은 기존 `dataSourceId`를 유지하고 새 DataSource를 생성하지 않는다.
- [ ] 재연결 대상은 현재 사업장·매장, POS 유형, `FAILED` 또는 `DISCONNECTED`, 동일 `adapterMode`·제공자 사업장 조건을 모두 만족한다.
- [ ] Mock↔Real 전환은 기존 ID를 재활성화하지 않으며 별도 신규 DataSource와 명시적 이관 정책 없이는 과거 이력을 합치지 않는다.
- [ ] 재연결 완료 전 과거 거래·수집 이력은 삭제하거나 초기화하지 않는다.
- [ ] POS 원본에 없는 상품명·수량은 ‘미제공’으로 보존한다.
- [ ] 연결 확정만으로 Initial Sync를 몰래 시작하지 않는다.
- [ ] `MOCK`이면 시연 데이터임을 숨기지 않는다.
- [ ] `MOCK`이면 POS-05·06·08과 생성 또는 재연결된 DataSource의 `seedVersion`이 모두 같다.
