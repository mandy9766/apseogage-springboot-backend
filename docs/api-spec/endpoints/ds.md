> 2026-09-21 S15P21A308-233 사용자 승인 결함 수정: DS-02·04는 연결 변경/소유 확인 소비와
> 최초 응답 receipt를 같은 Financial DB 트랜잭션에 저장한다. 같은 사업장·operation·키의
> 동일 요청은 Redis 장애에도 최초 마스킹 응답을 재생하며, 다른 본문·사용자·대상은
> `409 IDEMPOTENCY_KEY_REUSED`다. 새 요청의 Redis 선점 실패는 여전히 503이다.
> 기존 Redis-only 키는 본문 동일성 검증이 불가능하여 409로 거절한다. V33 배포는 별도다.
# 데이터 소스 API

2026-09-22 Seed 확장: `MOCK`/`seedVersion=2.0.0` 계좌는 DS-07·08에서 소유 확인한 계좌 하나만 해당 소스에 수집한다. 두 계좌를 각각 연결해도 서로의 잔액·거래를 복제하지 않는다. 기존 1.0.0/1.1.0 검증용 집합은 보존한다. 보유 카드의 MOCK 연결은 DS-02가 아니라 [HC-01~03](held-card.md)을 사용하며 카드 출처는 TEST_FIXTURE, 버전/Manifest 해시를 고정한다. 카드 수집만으로 잔액·현금흐름은 증가하지 않는다.

> ID 접두사: `DS` · 등록 8건 · 기준 버전: v1.5

계좌 등 데이터 소스 연결 계약을 관리한다. 공통 인증·오류·날짜·금액 규칙은 [API 공통 규약](../common.md)을 따른다.

2026-09-17 구현 기록: S15P21A308-437 / FE-022-1에서 DS-01·03·05의 인증된 공개 Gateway 경로와
마이페이지 목록·상세·자료 보존 해제를 연결했다. [Spec](../../specs/2026-09-17-mypage-datasource-read-gateway-fe022-1.md)을 따른다.
기존 Financial 서비스를 재사용하며 계약 REVIEW 상태는 유지한다. DS-02·04·06~08 및 SYNC 쓰기 경로의
완료를 의미하지 않았던 당시 기록이다. 실제 공급자 연결과 합성 자료를 사용한 로컬 HTTP 검증은 구분한다.

| ID | API 이름 | Method | Path | 상태 | 담당자 |
| --- | --- | --- | --- | --- | --- |
| `DS-01` | 데이터 소스 목록 조회 | `GET` | `/businesses/{businessId}/data-sources` | `REVIEW` | 김민서 |
| `DS-02` | 데이터 소스 연결 | `POST` | `/businesses/{businessId}/data-sources` | `REVIEW` | 김민서 |
| `DS-03` | 데이터 소스 상세 조회 | `GET` | `/businesses/{businessId}/data-sources/{dataSourceId}` | `REVIEW` | 김민서 |
| `DS-04` | 데이터 소스 재연결 | `POST` | `/businesses/{businessId}/data-sources/{dataSourceId}/reconnect` | `REVIEW` | 김민서 |
| `DS-05` | 데이터 소스 연결 해제 | `DELETE` | `/businesses/{businessId}/data-sources/{dataSourceId}` | `REVIEW` | 김민서 |
| `DS-06` | 연결 가능 계좌 목록 조회 | `GET` | `/businesses/{businessId}/bank-accounts` | `REVIEW` | 김민서 |
| `DS-07` | 계좌 소유 확인 시작 | `POST` | `/businesses/{businessId}/bank-account-verifications` | `REVIEW` | 김민서 |
| `DS-08` | 계좌 소유 확인 검증 | `POST` | `/businesses/{businessId}/bank-account-verifications/{verificationId}/verify` | `REVIEW` | 김민서 |

## 상세 명세

> 상태: `REVIEW` · 담당자: 김민서 · Notion 상세 계약 이관본

## [DS-01] 데이터 소스 목록 조회

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Financial |
| 소유 스키마 | `financial` |
| 요구사항 | FR-DATA-014, NFR-015 |
| 관련 이벤트 | 없음 |

계좌 · POS · 정산 소스의 연결 상태, 수집 기간, 건수, 마지막 성공 시각, 오류를 반환합니다. 일부 소스가 실패해도 200으로 응답하고 실패는 `error`로 표현합니다.

---

### 1. Request

```
GET /api/v1/businesses/{businessId}/data-sources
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
| sources | 데이터 소스 목록 | Array | O | `[{}]` |
| dataSourceId | 소스 ID | String | O | `ds_01JB1` |
| type | 소스 유형. `BANK_ACCOUNT` \| `POS` \| `CARD_SETTLEMENT` \| `DELIVERY_SETTLEMENT` \| `LOAN` | String(ENUM) | O | `BANK_ACCOUNT` |
| status | 연결 상태. `CONNECTING` \| `CONNECTED` \| `PARTIAL` \| `FAILED` \| `DISCONNECTED` | String(ENUM) | O | `CONNECTED` |
| adapterMode | 연동 방식. `REAL` \| `MOCK` \| `FILE` | String(ENUM) | O | `REAL` |
| seedVersion | 합성 Seed 버전. `adapterMode=MOCK`일 때 필수이며 REAL·FILE이면 null 또는 생략 | String | △ | `1.0.0` |
| displayName | 화면 표시명 | String | O | `신한은행 사업용 계좌` |
| accountNumberMasked | 마스킹 계좌번호. 원문은 미제공 | String | X | `110-***-****89` |
| currentBalance | 현재 잔액(원). 계좌만 | number | X | 10430000 |
| collectedFrom | 확보 데이터 시작일 | String | X | `2025-09-01` |
| collectedTo | 확보 데이터 종료일 | String | X | `2026-09-04` |
| collectionGaps | 최대 36개월 수집 범위 중 확보하지 못한 기간. 임의 데이터로 채우지 않음 | Array<Object> | O | `[]` |
| collectionGaps[].from | 부족 기간 시작일 | String | O | `2025-09-01` |
| collectionGaps[].to | 부족 기간 종료일 | String | O | `2025-10-31` |
| collectionGaps[].reason | 부족 사유. `PROVIDER_LIMIT` \| `CONNECTION_FAILED` \| `NO_SOURCE_DATA` | String(ENUM) | O | `PROVIDER_LIMIT` |
| transactionCount | 수집 건수 | number | O | 1842 |
| lastSucceededAt | 마지막 성공 시각 | String | X | `2026-09-05T09:00:00+09:00` |
| error | 실패 원인. 정상이면 null | Object | X | `{}` |
| error.code | 오류 코드 | String | O | `POS_UNAUTHORIZED` |
| error.message | 오류 메시지 | String | O | `POS 인증이 만료되었습니다.` |
| error.hint | 대체 경로 안내 | String | X | `재연결 또는 표준 파일 업로드로 진행할 수 있습니다.` |
| analysisReadiness.ready | 기준 미래 생성 가능 여부 | boolean | O | true |
| analysisReadiness.missing | 누락 데이터 안내 | Array | O | `["배달 정산 자료"]` |
| analysisReadiness.confidenceLevel | 분석 신뢰 수준. `HIGH` \| `MEDIUM` \| `LOW` | String(ENUM) | O | `MEDIUM` |
| analysisReadiness.reason | 신뢰 수준 근거 | String | O | `계좌 거래는 약 1년을 확보했고 그 이전 자료는 제공되지 않습니다. 배달 정산 자료도 없습니다.` |

2026-09-18 · S15P21A308-234 / BE-004: 기존 MOCK 소스의 `seedVersion`이 없거나 공백이면
DB 행은 보존하고 목록·분석 준비도에서 제외한다. 기존 계약 밖 소스 처리처럼
`analysisReadiness.missing`에 `표시할 수 없는 소스 N건`을 알리고 DS-03 상세는 404로 처리한다.
임의 버전이나 REAL로 바꾸지 않으며 한 소스의 불완전한 자료가 정상 목록 전체를 막지 않게 한다.

아래 예시는 수집 기준일 2026-09-05, 하한 2023-09-05인 최대 36개월 요청의 부분 확보 결과다. `collectionGaps`는 실제로 확인한 제공 제한·실패 구간이며 정상 무거래 날짜를 누락으로 판정하지 않는다. POS 설치·소유 매칭과 보유 카드 계약 차단은 [연결 기준](../connection-flow-review.md)을 따른다.

```json
{
  "sources": [
    {
      "dataSourceId": "ds_01JB1",
      "type": "BANK_ACCOUNT",
      "status": "CONNECTED",
      "adapterMode": "REAL",
      "displayName": "신한은행 사업용 계좌",
      "accountNumberMasked": "110-***-****89",
      "currentBalance": 10430000,
      "collectedFrom": "2025-09-01",
      "collectedTo": "2026-09-04",
      "collectionGaps": [
        { "from": "2023-09-05", "to": "2025-08-31", "reason": "PROVIDER_LIMIT" }
      ],
      "transactionCount": 1842,
      "lastSucceededAt": "2026-09-05T09:00:00+09:00",
      "error": null
    },
    {
      "dataSourceId": "ds_01JB2",
      "type": "POS",
      "status": "FAILED",
      "adapterMode": "REAL",
      "displayName": "Toss Place",
      "collectionGaps": [
        { "from": "2023-09-05", "to": "2025-08-31", "reason": "PROVIDER_LIMIT" },
        { "from": "2025-09-01", "to": "2026-09-04", "reason": "CONNECTION_FAILED" }
      ],
      "transactionCount": 12043,
      "lastSucceededAt": "2026-09-04T09:00:00+09:00",
      "error": {
        "code": "POS_UNAUTHORIZED",
        "message": "POS 인증이 만료되었습니다.",
        "hint": "재연결 또는 표준 파일 업로드로 진행할 수 있습니다."
      }
    }
  ],
  "analysisReadiness": {
    "ready": true,
    "missing": ["배달 정산 자료"],
    "confidenceLevel": "MEDIUM",
    "reason": "계좌 거래는 약 1년을 확보했고 그 이전 자료는 제공되지 않습니다. 배달 정산 자료도 없습니다."
  }
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 조회 성공 (일부 소스 실패 포함) |
| 404 | `BUSINESS_NOT_FOUND` |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 404,
  "code": "BUSINESS_NOT_FOUND",
  "message": "사업장을 찾을 수 없습니다.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
GET /data-sources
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
| 계좌번호는 마스킹. CI·Token·Secret은 응답과 로그 어디에도 남기지 않는다 | [API 공통 규약](../common.md#2-인증--권한) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  조회 성공 (일부 소스 실패 포함) → `200`
- [ ]  사업장을 찾을 수 없습니다. → `404` `BUSINESS_NOT_FOUND`
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

---

> 상태: `REVIEW` · 담당자: 김민서 · Notion 상세 계약 이관본

## [DS-02] 데이터 소스 연결

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Financial |
| 소유 스키마 | `financial` |
| 요구사항 | FR-DATA-001, FR-DATA-004, FR-DATA-015, FR-DATA-017, FR-DATA-024, FR-DATA-025 |
| 관련 이벤트 | 없음 |

사업용 계좌 또는 대출 데이터 소스를 연결합니다. 실제 API 접근이 불가한 소스는 동일 내부 계약의 `MOCK` Adapter를 사용하며 정규화 결과는 같습니다. POS는 사업장 정보 확인과 사용자 확정이 필요한 `POS-05~08`을 사용합니다. 이 API는 데이터 소스만 만들고 Initial Sync는 연결 결과 확인 후 `SYNC-01`로 별도 시작합니다.

---

### 1. Request

```
POST /api/v1/businesses/{businessId}/data-sources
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
| type | 소스 유형. `BANK_ACCOUNT` \| `LOAN` | String(ENUM) | O | `BANK_ACCOUNT` |
| adapterMode | 연동 방식. `REAL` \| `MOCK` | String(ENUM) | O | `REAL` |
| provider | 제공자. `SSAFY_FINANCE` \| `MOCK` | String | O | `SSAFY_FINANCE` |
| seedVersion | 기존 요청 DTO의 합성 Seed 버전. MOCK 연결에서 누락·빈 문자열·공백이면 `400 VALIDATION_ERROR`; REAL에서는 저장하지 않음 | String | △ (`MOCK`일 때 O) | `1.1.0` |
| ownershipVerificationId | `DS-08`에서 `VERIFIED`가 되었고 아직 만료·사용되지 않은 계좌 소유 확인 ID | String | △ (`BANK_ACCOUNT`일 때 O) | `av_01JT9K3M2Q8X` |
| authorizationCode | 대출 제공자 인가 코드. **비밀번호·API Key 원문 전달 금지** | String | △ (`LOAN`·`REAL`일 때 O) | `AC_9f2a...` |

> **POS 연결은 이 API로 우회하지 않는다.** `POS-05`에서 서비스 코드를 확인하고 `POS-06`으로 사업장 Snapshot을 보여준 뒤, 사용자가 `POS-08`로 확정해야 POS DataSource를 만든다.
>

> **계좌이체 API는 연결하지 않는다** — SSAFY 금융 API의 이체 기능은 테스트 거래 생성 범위로만 쓰고, 일반 사용자 화면과 AI Tool에 송금 권한을 주지 않는다 (FR-DATA-017).
>

```json
{
  "type": "BANK_ACCOUNT",
  "adapterMode": "REAL",
  "provider": "SSAFY_FINANCE",
  "ownershipVerificationId": "av_01JT9K3M2Q8X"
}
```

`BANK_ACCOUNT`는 `DS-08` 검증 성공 전 연결할 수 없다. 검증 ID에 묶인 계좌·사업장·사용자가 현재 요청과 모두 같고, 아직 만료·사용되지 않았는지 서버가 확인한다. DataSource 생성과 검증 ID의 일회 소비는 한 트랜잭션에서 처리해 동시 요청이 같은 검증 ID를 재사용하지 못하게 한다.

---

### 2. Response — 201 Created / 200 OK

#### Header

| key | 설명 | 예시 |
| --- | --- | --- |
| `Location` | 생성된 리소스 조회 URL | `/api/v1/businesses/biz_01JAV8.../...` |
| `X-Request-Id` | 요청 추적 ID | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| dataSourceId | 생성된 소스 ID | String | O | `ds_01JB1` |
| type | 소스 유형 | String(ENUM) | O | `BANK_ACCOUNT` |
| status | 연결 상태. 소유 확인이 끝난 신규 소스는 `CONNECTED` | String(ENUM) | O | `CONNECTED` |
| adapterMode | 연동 방식 | String(ENUM) | O | `REAL` |
| seedVersion | 연결된 합성 Seed 버전. `adapterMode=MOCK`일 때 필수이며 REAL이면 null 또는 생략 | String | △ | `1.0.0` |
| displayName | 화면 표시명 | String | O | `신한은행 사업용 계좌` |
| accountNumberMasked | 마스킹 계좌번호 | String | X | `110-***-****89` |
| nextAction | 다음 단계. 항상 `START_INITIAL_SYNC` | String(ENUM) | O | `START_INITIAL_SYNC` |
| createdAt | 연결 시각 | String | O | `2026-09-05T10:25:00+09:00` |

```json
{
  "dataSourceId": "ds_01JB1",
  "type": "BANK_ACCOUNT",
  "status": "CONNECTED",
  "adapterMode": "REAL",
  "displayName": "신한은행 사업용 계좌",
  "accountNumberMasked": "110-***-****89",
  "nextAction": "START_INITIAL_SYNC",
  "createdAt": "2026-09-05T10:25:00+09:00"
}
```

---

### 3. Response — 201 Created (동일 요청 재생)

동일 `Idempotency-Key`로 다시 요청하면 **새 자원을 만들지 않고 기존 것을 반환**한다 ([API 공통 규약](../common.md#9-비동기-처리-202--job-폴링)).

S15P21A308-233 결함 수정은 기존 Controller의 `201` 동작을 유지하며 최초 성공 결과를 재생한다. 마스킹 계좌번호·생성 시각도 최초 값이다. 현재 연결 상태는 `DS-03`으로 조회한다. 이 정렬은 공개 DTO를 추가하거나 REVIEW를 READY로 승격하지 않는다.

---

### 4. Status

| status | response content |
| --- | --- |
| 201 | 연결 성공 · `Location` 헤더 포함 |
| 409 | `IDEMPOTENCY_KEY_REUSED` · 같은 키의 다른 본문·사용자·대상 또는 비교 근거 없는 이전 Redis-only 키 |
| 503 | `SERVICE_UNAVAILABLE` · 신규 요청의 Redis 선점 불가. 완료 DB receipt 재생에는 Redis가 필요하지 않음 |
| 400 | `VALIDATION_ERROR` · 미지원 provider |
| 401 | `EXTERNAL_AUTH_FAILED` · 인가 코드 만료 |
| 409 | `BANK_ACCOUNT_VERIFICATION_ALREADY_USED` · 이미 연결에 사용한 검증 ID |
| 410 | `BANK_ACCOUNT_VERIFICATION_EXPIRED` · 소유 확인 만료 |
| 422 | `BANK_ACCOUNT_NOT_VERIFIED` · 소유 확인 미완료 |
| 409 | `DATA_SOURCE_ALREADY_CONNECTED` · 동일 유형·계좌 중복 연결 |
| 502 | `EXTERNAL_PROVIDER_UNAVAILABLE` · 외부 API 장애. 기존 데이터 유지, Mock·파일 경로 안내 |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 400,
  "code": "VALIDATION_ERROR",
  "message": "미지원 provider",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 5. 이후 흐름

```
POST /data-sources
→ 201

POST /sync-jobs
→ [SYNC-01] 동기화 실행
```

---

### 6. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 금액은 원 단위 Integer. 실수형으로 내리지 않는다 | FR-NORM-003, [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 시각은 offset 포함(`+09:00`). 없으면 클라이언트가 자기 타임존으로 해석한다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 동일 `Idempotency-Key` 재요청은 새 자원을 만들지 않는다 | [API 공통 규약](../common.md#9-비동기-처리-202--job-폴링) |
| 계좌번호는 마스킹. CI·Token·Secret은 응답과 로그 어디에도 남기지 않는다 | [API 공통 규약](../common.md#2-인증--권한) |
| 계좌 DataSource 생성과 소유 확인 ID의 일회 소비를 원자적으로 처리한다 | FR-DATA-024 · 데이터 정합성 |
| 이후 수집은 현재 사업장/provider binding과 같은 소스·계좌 fingerprint에 정상 소비된 REAL 소유 확인만 `financial_account.VERIFIED`/활성화 시각으로 반영한다. 신규 행과 기존 UNVERIFIED 행 모두 적용하며, 제공자 목록·MOCK·미확인/다른 계좌만으로 활성화하지 않는다. 소비 뒤 연결 시한 경과는 이미 소비한 소유 증거를 만료시키지 않는다 | FR-DATA-024 · SYNC-01 · 현재 현금 입력 경계 |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 7. 검증 항목

- [ ]  연결 성공 · `Location` 헤더 포함 → `201`
- [ ]  미지원 provider → `400` `VALIDATION_ERROR`
- [ ]  인가 코드 만료 → `401` `EXTERNAL_AUTH_FAILED`
- [ ]  계좌 소유 확인 전 연결 → `422 BANK_ACCOUNT_NOT_VERIFIED`, DataSource 생성 없음
- [ ]  만료·재사용된 검증 ID → `410` 또는 `409 BANK_ACCOUNT_VERIFICATION_ALREADY_USED`, DataSource 생성 없음
- [ ]  같은 검증 ID로 동시 연결 요청 → 하나만 DataSource 생성·ID 소비, 나머지는 동일 멱등 결과 또는 `409`
- [ ]  동일 유형·계좌 중복 연결 → `409` `DATA_SOURCE_ALREADY_CONNECTED`
- [ ]  외부 API 장애. 기존 데이터 유지, Mock·파일 경로 안내 → `502` `EXTERNAL_PROVIDER_UNAVAILABLE`
- [ ]  `Location` 헤더가 있는가
- [ ]  동일 `Idempotency-Key` 재요청 → 자원이 1개
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

---

> 상태: `REVIEW` · 담당자: 김민서 · Notion 상세 계약 이관본

## [DS-03] 데이터 소스 상세 조회

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Financial |
| 소유 스키마 | `financial` |
| 요구사항 | FR-DATA-014 |
| 관련 이벤트 | 없음 |

단일 소스의 연결 상태와 최근 동기화 이력을 조회합니다.

---

### 1. Request

```
GET /api/v1/businesses/{businessId}/data-sources/{dataSourceId}
```

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `businessId` | 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |
| `dataSourceId` | 데이터 소스 ID | String | O | `ds_01JB1M7XKPZ9WY2RTBCDEF` |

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

DS-01의 `sources[]` 단건 구조(`seedVersion` 포함)에 아래 필드가 추가됩니다.

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| recentSyncJobs | 최근 동기화 이력 (최대 5건) | Array | O | `[{}]` |
| recentSyncJobs[].jobId | Job ID | String | O | `job_01JB3` |
| recentSyncJobs[].type | 작업 유형. `INITIAL_SYNC` \| `INCREMENTAL_SYNC` | String(ENUM) | O | `INCREMENTAL_SYNC` |
| recentSyncJobs[].status | Job 상태. `SUCCEEDED` \| `FAILED` \| `RUNNING` | String(ENUM) | O | `SUCCEEDED` |
| recentSyncJobs[].processedCount | 처리 건수 | number | O | 24 |
| recentSyncJobs[].finishedAt | 종료 시각 | String | X | `2026-09-05T09:00:12+09:00` |

```json
{
  "dataSourceId": "ds_01JB1",
  "type": "BANK_ACCOUNT",
  "status": "CONNECTED",
  "adapterMode": "REAL",
  "displayName": "신한은행 사업용 계좌",
  "accountNumberMasked": "110-***-****89",
  "currentBalance": 10430000,
  "transactionCount": 1842,
  "lastSucceededAt": "2026-09-05T09:00:00+09:00",
  "error": null,
  "recentSyncJobs": [
    { "jobId": "job_01JB3", "type": "INCREMENTAL_SYNC", "status": "SUCCEEDED", "processedCount": 24, "finishedAt": "2026-09-05T09:00:12+09:00" }
  ]
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 조회 성공 |
| 404 | `DATA_SOURCE_NOT_FOUND` |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 404,
  "code": "DATA_SOURCE_NOT_FOUND",
  "message": "데이터 소스를 찾을 수 없습니다.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
GET /data-sources/{dataSourceId}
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
| 계좌번호는 마스킹. CI·Token·Secret은 응답과 로그 어디에도 남기지 않는다 | [API 공통 규약](../common.md#2-인증--권한) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  조회 성공 → `200`
- [ ]  데이터 소스를 찾을 수 없습니다. → `404` `DATA_SOURCE_NOT_FOUND`
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

---

> 상태: `REVIEW` · 담당자: 김민서 · Notion 상세 계약 이관본

## [DS-04] 데이터 소스 재연결

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Financial |
| 소유 스키마 | `financial` |
| 요구사항 | FR-DATA-016 |
| 관련 이벤트 | 없음 |

인증이 만료되거나 실패해 상태가 `FAILED` 또는 `DISCONNECTED`인 사업용 계좌·대출 소스를 다시 연결합니다. 기존 DataSource의 유형·provider·외부 계좌 또는 대출 식별자는 유지하고 새 자격 증명만 교체하며, 과거 거래와 수집 이력을 초기화하지 않습니다. POS는 이 API로 재연결하지 않고 `POS-05`에 기존 `dataSourceId`를 `reconnectDataSourceId`로 보내 사업장 Snapshot을 다시 확인한 뒤 `POS-08`로 확정합니다. 재연결 성공 후 증분 수집은 `SYNC-01`로 별도 시작합니다.

존재하지 않거나 타 사업장에 속한 `dataSourceId`와 소유 확인 ID는 존재 여부를 숨기기 위해 `404`로 처리합니다. 같은 사업장 범위라도 기존 소스가 재연결 가능한 상태가 아니거나 새 자격 증명이 다른 유형·provider·외부 계좌 또는 대출을 가리키면 `409 DATA_SOURCE_NOT_RECONNECTABLE`을 반환하고 기존 상태를 변경하지 않습니다.

---

### 1. Request

```
POST /api/v1/businesses/{businessId}/data-sources/{dataSourceId}/reconnect
```

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `businessId` | 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |
| `dataSourceId` | 데이터 소스 ID | String | O | `ds_01JB1M7XKPZ9WY2RTBCDEF` |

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
| ownershipVerificationId | `DS-08`에서 `VERIFIED`되었고 아직 만료·사용되지 않았으며 기존 소스와 같은 사용자·사업장·provider·계좌 fingerprint를 가진 소유 확인 ID | String | △ (계좌 재연결 시 O) | `av_01JT9K3M2Q8X` |
| authorizationCode | 교환 결과가 기존 소스와 같은 provider·외부 대출 식별자를 가리키는 새 인가 코드 | String | △ (대출·`REAL`일 때 O) | `AC_1a2b3c` |
| adapterMode | 기존 연동 방식 확인용. 생략하면 기존 값을 사용하며 다른 값으로 전환하려면 연결 해제 후 새 DataSource를 만든다 | String(ENUM) | X | `REAL` |

```json
{
	"ownershipVerificationId": "av_01JT9K3M2Q8X",
	"adapterMode": "REAL"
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
| dataSourceId | 소스 ID | String | O | `ds_01JB2` |
| type | 소스 유형. `BANK_ACCOUNT` \| `LOAN` | String(ENUM) | O | `BANK_ACCOUNT` |
| status | 연결 상태. 재인증 성공 시 `CONNECTED` | String(ENUM) | O | `CONNECTED` |
| adapterMode | 연동 방식. `REAL` \| `MOCK` | String(ENUM) | O | `REAL` |
| seedVersion | 재연결된 합성 Seed 버전. `adapterMode=MOCK`일 때 필수이며 기존 DataSource의 값과 같아야 함 | String | △ | `1.0.0` |
| displayName | 화면 표시명 | String | O | `신한은행 사업용 계좌` |
| accountNumberMasked | 마스킹 계좌번호. 계좌 소스만 | String | X | `110-***-****89` |
| nextAction | 다음 단계. 항상 `START_INCREMENTAL_SYNC` | String(ENUM) | O | `START_INCREMENTAL_SYNC` |
| reconnectedAt | 재연결 시각 | String | O | `2026-09-05T10:41:00+09:00` |

```json
{
  "dataSourceId": "ds_01JB2",
  "type": "BANK_ACCOUNT",
  "status": "CONNECTED",
  "adapterMode": "REAL",
  "displayName": "신한은행 사업용 계좌",
  "accountNumberMasked": "110-***-****89",
  "nextAction": "START_INCREMENTAL_SYNC",
  "reconnectedAt": "2026-09-05T10:41:00+09:00"
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 재연결 완료 |
| 409 | `IDEMPOTENCY_KEY_REUSED` · 같은 키의 다른 본문·사용자·대상 또는 비교 근거 없는 이전 Redis-only 키 |
| 503 | `SERVICE_UNAVAILABLE` · 신규 요청의 Redis 선점 불가. 완료 DB receipt 재생에는 Redis가 필요하지 않음 |
| 401 | `EXTERNAL_AUTH_FAILED` |
| 404 | `DATA_SOURCE_NOT_FOUND` · 소스 또는 소유 확인 ID가 없거나 타 사업장·사용자 자원 |
| 409 | `BANK_ACCOUNT_VERIFICATION_ALREADY_USED` · 소유 확인 ID 재사용 / `DATA_SOURCE_NOT_RECONNECTABLE` · 상태·유형·adapterMode·provider·외부 자원 불일치 / `POS_RECONNECT_REQUIRES_CONFIRMATION` · POS는 새 사업장 확인 흐름 필요 |
| 410 | `BANK_ACCOUNT_VERIFICATION_EXPIRED` |
| 422 | `BANK_ACCOUNT_NOT_VERIFIED` |
| 502 | `EXTERNAL_PROVIDER_UNAVAILABLE` |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 401,
  "code": "EXTERNAL_AUTH_FAILED",
  "message": "연동 인증이 만료되었습니다. 다시 연결해 주세요.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
POST /data-sources/{dataSourceId}/reconnect
→ 200
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 시각은 offset 포함(`+09:00`). 없으면 클라이언트가 자기 타임존으로 해석한다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 타 사업장 자원은 `403`이 아니라 `404`로 처리한다 | [API 공통 규약](../common.md#2-인증--권한) |
| 동일 `Idempotency-Key` 재요청은 새 자원을 만들지 않는다 | [API 공통 규약](../common.md#9-비동기-처리-202--job-폴링) |
| 계좌번호는 마스킹. CI·Token·Secret은 응답과 로그 어디에도 남기지 않는다 | [API 공통 규약](../common.md#2-인증--권한) |
| `FAILED`·`DISCONNECTED`만 재연결하고 기존 유형·provider·외부 자원 식별자를 바꾸지 않는다 | FR-DATA-016 · 데이터 정합성 |
| 계좌는 원문 대신 검증 기록의 결정적 계좌 fingerprint, 대출은 provider의 불변 외부 식별자로 동일 자원인지 확인한다 | NFR-008 · 데이터 정합성 |
| 계좌 DataSource 갱신과 소유 확인 ID의 일회 소비를 한 트랜잭션에서 처리한다 | FR-DATA-024 · 데이터 정합성 |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  재연결 완료 → `200`
- [ ]  연동 인증이 만료되었습니다. 다시 연결해 주세요. → `401` `EXTERNAL_AUTH_FAILED`
- [ ]  데이터 소스·소유 확인 ID가 없거나 타 사업장·사용자 자원 → `404` `DATA_SOURCE_NOT_FOUND`
- [ ]  POS 소스 재연결 시도 → `409 POS_RECONNECT_REQUIRES_CONFIRMATION`, `POS-05`의 `reconnectDataSourceId` 안내
- [ ]  계좌 소유 확인 전·만료 후 재연결 → `422` 또는 `410`, 상태 변경 없음
- [ ]  이미 연결에 사용한 계좌 소유 확인 ID → `409 BANK_ACCOUNT_VERIFICATION_ALREADY_USED`, 상태 변경 없음
- [ ]  같은 검증 ID로 동시 재연결 요청 → 하나만 DataSource 갱신·ID 소비, 나머지는 동일 멱등 결과 또는 `409`
- [ ]  기존 소스가 `CONNECTED`·`CONNECTING`·`PARTIAL` 상태 → `409 DATA_SOURCE_NOT_RECONNECTABLE`, 상태 변경 없음
- [ ]  새 계좌 확인 기록이 기존 소스와 다른 계좌·provider를 가리킴 → `409 DATA_SOURCE_NOT_RECONNECTABLE`, ID와 과거 이력 유지
- [ ]  새 대출 인가 결과가 기존 소스와 다른 외부 대출·provider를 가리킴 → `409 DATA_SOURCE_NOT_RECONNECTABLE`, ID와 과거 이력 유지
- [ ]  `adapterMode` 변경 시도 → `409 DATA_SOURCE_NOT_RECONNECTABLE`, 연결 해제 후 신규 연결 안내
- [ ]  `adapterMode=MOCK` 응답은 `seedVersion`을 포함하고 재연결 전후 값이 바뀌지 않음
- [ ]  연동 기관에 연결하지 못했습니다. 잠시 후 다시 시도해 주세요. → `502` `EXTERNAL_PROVIDER_UNAVAILABLE`
- [ ]  동일 `Idempotency-Key` 재요청 → 자원이 1개
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

---

> 상태: `REVIEW` · 담당자: 김민서 · Notion 상세 계약 이관본

## [DS-05] 데이터 소스 연결 해제

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Financial |
| 소유 스키마 | `financial` |
| 요구사항 | FR-DATA-016, NFR-031 |
| 관련 이벤트 | 없음 |

소스 연결을 해제합니다. 영향 범위와 데이터 보존 정책을 함께 안내합니다.

---

### 1. Request

```
DELETE /api/v1/businesses/{businessId}/data-sources/{dataSourceId}
```

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `businessId` | 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |
| `dataSourceId` | 데이터 소스 ID | String | O | `ds_01JB1M7XKPZ9WY2RTBCDEF` |

#### Header

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `Authorization` | 액세스 토큰 | String | O | `Bearer eyJhbGciOi...` |
| `X-Request-Id` | 요청 추적 ID. 없으면 서버 생성 | String | X | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Query Parameter

`/api/v1/businesses/biz_01JAV8/data-sources/ds_01JB2?keepData=true`

| key | 설명 | 타입 | 기본값 | 필수 | 예시 |
| --- | --- | --- | --- | --- | --- |
| keepData | 수집된 거래 보존 여부 | boolean | true | X | true |

---

### 2. Response — 200 OK

#### Header

| key | 설명 | 예시 |
| --- | --- | --- |
| `X-Request-Id` | 요청 추적 ID | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| dataSourceId | 소스 ID | String | O | `ds_01JB2` |
| status | 연결 상태. `DISCONNECTED` | String(ENUM) | O | `DISCONNECTED` |
| dataRetention.keptTransactions | 보존되는 거래 건수 | number | O | 12043 |
| dataRetention.affectedFeatures | 사용 불가해지는 기능 | Array | O | `["POS 매출 패턴"]` |
| dataRetention.policy | 보존 정책 안내 문구. 보존 기간은 미확정이며 특정 기간을 약속하지 않음 | String | O | `이미 수집한 거래는 그대로 보존되며 신규 수집만 중단됩니다.` |
| credentialRevoked | 저장된 연결정보 폐기 및 Access Token Cache 삭제 여부 | boolean | O | true |

```json
{
  "dataSourceId": "ds_01JB2",
  "status": "DISCONNECTED",
  "dataRetention": {
    "keptTransactions": 12043,
    "affectedFeatures": ["POS 매출 패턴", "정산 대사"],
    "policy": "이미 수집한 거래는 그대로 보존되며 신규 수집만 중단됩니다. 보존 기간은 별도 안내를 따릅니다."
  },
  "credentialRevoked": true
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 해제 성공 + 보존 정책 안내 |
| 404 | `DATA_SOURCE_NOT_FOUND` |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 404,
  "code": "DATA_SOURCE_NOT_FOUND",
  "message": "데이터 소스를 찾을 수 없습니다.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
DELETE /data-sources/{dataSourceId}
→ 200
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 타 사업장 자원은 `403`이 아니라 `404`로 처리한다 | [API 공통 규약](../common.md#2-인증--권한) |
| 계좌번호는 마스킹. CI·Token·Secret은 응답과 로그 어디에도 남기지 않는다 | [API 공통 규약](../common.md#2-인증--권한) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  해제 성공 + 보존 정책 안내 → `200`
- [ ]  데이터 소스를 찾을 수 없습니다. → `404` `DATA_SOURCE_NOT_FOUND`
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

---

> 상태: `REVIEW` · 담당자: 김민서 · Notion 상세 계약 이관본

## [DS-06] 연결 가능 계좌 목록 조회

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Financial |
| 소유 스키마 | `financial` |
| 요구사항 | FR-DATA-001 |
| 관련 이벤트 | 없음 |

제공자에서 조회 가능한 사업용 계좌 목록을 반환합니다. 사용자가 분석할 계좌를 선택하는 화면에 사용합니다.

---

### 1. Request

```
GET /api/v1/businesses/{businessId}/bank-accounts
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

`/api/v1/businesses/biz_01JAV8/bank-accounts?provider=SSAFY_FINANCE`

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| provider | 조회할 제공자. `SSAFY_FINANCE` \| `MOCK` | String | O | `SSAFY_FINANCE` |

---

### 2. Response — 200 OK

#### Header

| key | 설명 | 예시 |
| --- | --- | --- |
| `X-Request-Id` | 요청 추적 ID | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| accounts | 계좌 목록 | Array | O | `[{}]` |
| accountId | 계좌 식별자 (`DS-07` 소유 확인 시작에 전달) | String | O | `acc_882` |
| bankName | 은행명 | String | O | `신한은행` |
| accountNumberMasked | 마스킹 계좌번호 | String | O | `110-***-****89` |
| accountType | 계좌 종류. `CHECKING` \| `SAVINGS` | String(ENUM) | O | `CHECKING` |
| balance | 현재 잔액(원) | number | O | 10430000 |
| connected | 이미 연결된 계좌인지 | boolean | O | false |
| loanAccounts | 연결 가능 대출. 시드 라우팅 사업장만 채우고 그 밖은 빈 배열 (2026-09-25) | Array | O | `[]` |
| loanAccounts[].loanId | 제공자 대출 식별자 | String | O | `restaurant-loan` |
| loanAccounts[].productName | 상품명 | String | O | `KB국민은행 사업자 운전자금대출` |
| loanAccounts[].outstandingBalance | 잔액(원) | number | O | 22723762 |
| loanAccounts[].connected | 이 사업장에 끊기지 않은 LOAN 소스가 이미 있는지 | boolean | O | false |

```json
{
  "accounts": [
    {
      "accountId": "acc_882",
      "bankName": "신한은행",
      "accountNumberMasked": "110-***-****89",
      "accountType": "CHECKING",
      "balance": 10430000,
      "connected": false
    }
  ],
  "loanAccounts": []
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 조회 성공 |
| 400 | `VALIDATION_ERROR` · provider 누락 |
| 502 | `EXTERNAL_PROVIDER_UNAVAILABLE` |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 400,
  "code": "VALIDATION_ERROR",
  "message": "provider 누락",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
GET /bank-accounts
→ 200 { accountId }

POST /bank-account-verifications [DS-07]
→ POST /bank-account-verifications/{verificationId}/verify [DS-08]
→ POST /data-sources [DS-02]
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 금액은 원 단위 Integer. 실수형으로 내리지 않는다 | FR-NORM-003, [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 계좌번호는 마스킹. CI·Token·Secret은 응답과 로그 어디에도 남기지 않는다 | [API 공통 규약](../common.md#2-인증--권한) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  조회 성공 → `200`
- [ ]  provider 누락 → `400` `VALIDATION_ERROR`
- [ ]  연동 기관에 연결하지 못했습니다. 잠시 후 다시 시도해 주세요. → `502` `EXTERNAL_PROVIDER_UNAVAILABLE`
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가
- [ ]  금액이 Integer인가, 시각에 offset이 있는가

---

> 상태: `REVIEW` · 담당자: 김민서 · 요구사항 v1.5 보완 계약

## [DS-07] 계좌 소유 확인 시작

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Financial |
| 소유 스키마 | `financial` |
| 요구사항 | FR-DATA-001, FR-DATA-015, FR-DATA-024, FR-AI-019, NFR-006, NFR-008 |
| 관련 이벤트 | 없음 |

사업용 계좌를 활성화하기 전에 제공자가 지원하는 1원 인증 등 소유 확인 절차를 시작한다. 실제 연동이 불가능한 시연 환경은 같은 상태·오류 계약의 `MOCK` Adapter를 사용하고 화면에 시연 데이터임을 표시한다.

### 1. Request

```http
POST /api/v1/businesses/{businessId}/bank-account-verifications
```

| 구분 | key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- | --- |
| Path | `businessId` | 권한을 확인할 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |
| Header | `Authorization` | 액세스 토큰 | String | O | `Bearer eyJhbGciOi...` |
| Header | `Idempotency-Key` | 중복 인증 요청 방지 키 | String(UUID) | O | `4e2b8c1a-7f3d-4b21-9c8e-1a2b3c4d5e6f` |
| Body | `provider` | `SSAFY_FINANCE` \| `MOCK` | String(ENUM) | O | `SSAFY_FINANCE` |
| Body | `adapterMode` | `REAL` \| `MOCK`. 현재 계좌 경로에서 `FILE`은 지원하지 않음 | String(ENUM) | O | `REAL` |
| Body | `accountId` | `DS-06`에서 선택한 외부 계좌 식별자 | String | △ (목록에서 선택한 경우 O) | `acc_882` |
| Body | `bankCode` | 직접 입력 계좌의 금융기관 코드 | String | △ (`accountId`가 없을 때 O) | `088` |
| Body | `accountNumber` | 직접 입력 계좌번호 원문 | String | △ (`accountId`가 없을 때 O) | `110123456789` |
| Body | `accountHolderName` | 제공자가 요구할 때의 예금주명 | String | X | `박재명` |

```json
{
  "provider": "SSAFY_FINANCE",
  "accountId": "acc_882",
  "adapterMode": "REAL"
}
```

`accountId`와 직접 입력 필드는 동시에 보내지 않는다. 계좌 목록을 제공하지 않는 Adapter만 `bankCode + accountNumber` 직접 입력을 허용한다. 계좌번호 원문은 외부 확인 요청에 필요한 순간에만 사용한다. 애플리케이션 로그·오류 응답·분석 데이터에는 남기지 않고, 저장이 필요하면 승인된 암호화 정책과 최소 보유기간을 적용한다.

2026-09-18 실호출 대조: 현재 SSAFY/MOCK 구현은 목록에서 받은 `accountId`만 사용하며
직접 입력 경로는 미구현이다. `StartVerificationRequest`와 공개 Gateway는 `adapterMode`를
필수로 검증한다. 해당 필드가 빠진 기존 문서 예시로는 400이 반환되어 위 표·예시를 보완했다.
이는 직접 입력 경로의 승인·구현 완료나 계약 전체의 READY 전환을 뜻하지 않는다.

### 2. Response — 201 Created

#### Header

| key | 설명 | 예시 |
| --- | --- | --- |
| `Location` | 생성된 소유 확인 리소스의 canonical URI | `/api/v1/businesses/biz_01JAV8.../bank-account-verifications/av_01JT9...` |
| `X-Request-Id` | 요청 추적 ID | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

MVP에는 소유 확인 리소스의 별도 `GET`을 두지 않는다. 클라이언트는 Body의 `verificationId`를 보관하고 `Location`에 `/verify`를 붙인 `DS-08`로 인증값을 제출한다. 같은 사용자·사업장·provider·계좌에 만료되지 않은 `PENDING` 요청이 있으면 새 1원 인증을 만들지 않고 기존 리소스와 `Location`을 `200`으로 반환하므로 새로고침 후에도 같은 입력으로 절차를 복원할 수 있다. 타 사용자 요청의 존재는 반환하지 않는다.

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `verificationId` | 계좌 소유 확인 ID | String | O | `av_01JT9K3M2Q8X` |
| `status` | 항상 `PENDING` | String(ENUM) | O | `PENDING` |
| `verificationMethod` | `ONE_WON` \| `PROVIDER_AUTH` | String(ENUM) | O | `ONE_WON` |
| `bankName` | 금융기관 표시명 | String | O | `신한은행` |
| `accountNumberMasked` | 마스킹 계좌번호 | String | O | `110-***-****89` |
| `challengeHint` | 사용자가 다음에 할 일 | String | O | `거래내역에서 '앞서가게' 이름으로 입금된 1원을 찾아, 이름 뒤에 적힌 숫자 4자리를 입력해 주세요.` |
| `challengeCode` | 1원 입금 적요에서 읽은 인증값. 새로 보낸 경우에만 채워지고 복원·멱등 재요청이거나 아직 거래내역에 뜨지 않았으면 `null` | String(4자리 숫자) \| null | X | `4821` |
| `attemptsRemaining` | 남은 검증 횟수 | number | O | 5 |
| `expiresAt` | 검증 만료 시각 | String | O | `2026-09-07T16:20:00+09:00` |
| `createdAt` | 시작 시각 | String | O | `2026-09-07T16:10:00+09:00` |

```json
{
  "verificationId": "av_01JT9K3M2Q8X",
  "status": "PENDING",
  "verificationMethod": "ONE_WON",
  "bankName": "신한은행",
  "accountNumberMasked": "110-***-****89",
  "challengeHint": "거래내역에서 '앞서가게' 이름으로 입금된 1원을 찾아, 이름 뒤에 적힌 숫자 4자리를 입력해 주세요.",
  "challengeCode": "4821",
  "attemptsRemaining": 5,
  "expiresAt": "2026-09-07T16:20:00+09:00",
  "createdAt": "2026-09-07T16:10:00+09:00"
}
```

동일 멱등 요청 또는 같은 범위의 유효한 `PENDING` 요청은 새 확인 요청을 만들지 않고 기존 결과를 `200`으로 반환한다.

2026-09-21 `challengeCode` 추가 (S15P21A308-473). SSAFY `openAccountAuth` 응답에는 인증값이
없고, `checkAuthCode`(ACCOUNT_AUTH_02) 명세가 **"계좌거래내역조회에서 인증코드를 확인할 수
있습니다"** 라고 가리킨다. Financial이 1원을 보낸 직후 그 계좌의 거래내역에서 표시명으로
시작하는 1원 입금을 찾아 적요 마지막 4자리를 담는다. 조회가 실패하거나 입금이 아직
반영되지 않으면 `null`로 두고 **시작 자체는 성공시킨다** — 1원은 이미 나갔고, 사용자가
거래내역을 직접 보고 입력하는 원래 절차로 돌아가면 된다.

> **이 값이 채워지면 소유 확인은 형식이 된다.** 서버가 읽어 줄 수 있는 값은 "그 계좌를
> 가진 사람만 할 수 있는 일"이 아니다. 단계 존치 여부는 S15P21A308-471에서 정한다.
> 값은 로그·오류 응답에 남기지 않는다.

`challengeHint`의 자릿수는 제공자가 정한다. `SSAFY_FINANCE`는 **4자리**이며 거래내역에 `"{표시명} {코드}"` 형식으로 기록된다 ([capability-matrix §2.9.1](../../integration/capability-matrix.md), 2026-09-09 실호출로 확인). 이전 예시의 "3자리"는 오기였다 — 3자리로 안내하면 사용자가 4자리 중 3자리만 입력해 틀리고, 그 오입력이 시도 횟수를 소모한다. 표시명(1원 입금자명)을 문구에 포함한다. 별도 응답 필드가 없어 문구에 넣지 않으면 사용자가 거래내역에서 어느 입금인지 찾지 못한다.

### 3. Status·검증 기준

| status | 상황 | code |
| --- | --- | --- |
| `201` | 소유 확인 시작 | — |
| `200` | 동일 멱등 요청 또는 같은 사용자·사업장·provider·계좌의 유효한 `PENDING` 요청 반환 | — |
| `400` | 계좌 선택·계좌번호·은행 코드 형식 오류 또는 두 입력 방식 동시 사용 | `VALIDATION_ERROR` |
| `409` | 같은 계좌의 소유 확인이 이미 진행 중 (다른 멱등 키의 동시 요청) | `BANK_ACCOUNT_VERIFICATION_IN_PROGRESS` |
| `429` | 시작 요청 횟수 제한 | `RATE_LIMITED` |
| `502` | 외부 금융 제공자 장애 | `EXTERNAL_PROVIDER_UNAVAILABLE` |

- [ ] 응답과 로그에는 마스킹 계좌번호만 남긴다.
- [ ] `201` 응답은 생성된 확인 리소스 canonical URI를 `Location`에 반환한다.
- [ ] `DS-06`에서 받은 `accountId`가 현재 사용자·사업장·provider에 속하는지 확인한다.
- [ ] `accountId` 방식과 직접 입력 방식을 동시에 사용하면 `400`을 반환한다.
- [ ] 같은 멱등 요청과 동시 요청은 하나의 1원 인증만 실행하고 모든 성공 요청에 같은 `verificationId`를 반환한다.
- [ ] **서로 다른 멱등 키**로 같은 계좌를 동시에 시작하면 하나만 실행하고 나머지는 `409` `BANK_ACCOUNT_VERIFICATION_IN_PROGRESS`를 받는다. `openAccountAuth`는 실제 1원 입금을 만들고 되돌릴 수단이 없다.
- [ ] 같은 범위의 유효한 `PENDING` 요청을 다시 시작하면 `200`으로 복원한다.
- [ ] 타 사용자가 같은 계좌번호를 입력해도 기존 검증·연결 여부를 노출하지 않는다.
- [ ] `MOCK` Adapter는 실제 계좌로 오인할 수 없게 표시한다.

---

> 상태: `REVIEW` · 담당자: 김민서 · 요구사항 v1.5 보완 계약

## [DS-08] 계좌 소유 확인 검증

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Financial |
| 소유 스키마 | `financial` |
| 요구사항 | FR-DATA-001, FR-DATA-024, FR-AI-019, NFR-006, NFR-008 |
| 관련 이벤트 | 없음 |

사용자가 입력한 인증값을 검증해 계좌 소유 확인 상태를 `VERIFIED`로 바꾼다. 성공한 `verificationId`만 `DS-02` 신규 계좌 연결 또는 `DS-04` 기존 계좌 재연결에 사용할 수 있으며, 검증 성공만으로 DataSource를 만들거나 갱신하지 않는다.

### 1. Request

```http
POST /api/v1/businesses/{businessId}/bank-account-verifications/{verificationId}/verify
```

| 구분 | key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- | --- |
| Path | `businessId` | 권한을 확인할 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |
| Path | `verificationId` | DS-07에서 발급한 확인 ID | String | O | `av_01JT9K3M2Q8X` |
| Header | `Authorization` | 액세스 토큰 | String | O | `Bearer eyJhbGciOi...` |
| Body | `verificationCode` | 제공자가 요구한 인증값 | String | O | `308` |

```json
{
  "verificationCode": "308"
}
```

### 2. Response — 200 OK

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `verificationId` | 계좌 소유 확인 ID | String | O | `av_01JT9K3M2Q8X` |
| `status` | 성공 시 `VERIFIED` | String(ENUM) | O | `VERIFIED` |
| `bankName` | 금융기관 표시명 | String | O | `신한은행` |
| `accountNumberMasked` | 마스킹 계좌번호 | String | O | `110-***-****89` |
| `verifiedAt` | 검증 성공 시각 | String | O | `2026-09-07T16:13:00+09:00` |
| `usableUntil` | DS-02 신규 연결 또는 DS-04 재연결에 사용할 수 있는 기한 | String | O | `2026-09-07T16:23:00+09:00` |

```json
{
  "verificationId": "av_01JT9K3M2Q8X",
  "status": "VERIFIED",
  "bankName": "신한은행",
  "accountNumberMasked": "110-***-****89",
  "verifiedAt": "2026-09-07T16:13:00+09:00",
  "usableUntil": "2026-09-07T16:23:00+09:00"
}
```

이미 성공한 동일 검증의 재요청은 같은 결과를 반환하고 시도 횟수를 차감하지 않는다.

#### 재조회도 제공자 목록을 읽는다 (구현 제약)

서버는 **계좌번호 원문을 저장하지 않는다**(NFR-006). 그래서 검증값을 제출할 때도, 이미 성공한 검증을 재조회할 때도 제공자 계좌 목록을 다시 읽어 대상 계좌와 `bankName`을 찾는다. 목록 조회는 읽기 전용이라 1원 입금이 다시 발생하지는 않는다.

따라서 **검증에 성공한 뒤에도 재조회가 실패할 수 있다.** 세 경우를 서로 다른 `code`로 구분하므로 클라이언트가 안내를 나눠야 한다.

| 상황 | status · code | 사용자에게 안내할 것 |
| --- | --- | --- |
| 제공자 일시 장애 | `502` `EXTERNAL_PROVIDER_UNAVAILABLE` | 잠시 후 다시 시도 |
| 계좌가 해지됐거나 제공자 계정에서 빠짐 | `404` `BANK_ACCOUNT_NO_LONGER_AVAILABLE` | 계좌 확인을 처음부터 다시 (기다려도 해결되지 않음) |
| 확인 ID 자체가 없음·타 사업장 | `404` `RESOURCE_NOT_FOUND` | 잘못된 접근. 연결 화면으로 이동 |

배경과 대안 검토는 [open-issues OI-038](../../integration/open-issues.md)에 있다.

### 3. Status·검증 기준

| status | 상황 | code |
| --- | --- | --- |
| `200` | 검증 성공 또는 이미 성공한 검증 재조회 | — |
| `404` | 확인 ID가 없거나 타 사업장 요청 | `RESOURCE_NOT_FOUND` |
| `404` | 확인이 가리키는 계좌가 제공자 목록에서 사라짐 (해지·계정 제외) | `BANK_ACCOUNT_NO_LONGER_AVAILABLE` |
| `410` | 확인 또는 연결 사용 기한 만료 | `BANK_ACCOUNT_VERIFICATION_EXPIRED` |
| `422` | 인증값 불일치 | `BANK_ACCOUNT_VERIFICATION_FAILED` |
| `429` | 허용 시도 횟수 초과 | `BANK_ACCOUNT_VERIFICATION_ATTEMPTS_EXCEEDED` |
| `502` | 외부 금융 제공자 장애 | `EXTERNAL_PROVIDER_UNAVAILABLE` |

- [ ] 실패 시 남은 횟수만 알려주고 기대 인증값은 노출하지 않는다.
- [ ] 성공 전에는 DS-02가 계좌 DataSource를 생성하거나 DS-04가 기존 계좌 DataSource를 갱신하지 못한다.
- [ ] 검증 ID는 같은 `businessId`·사용자·계좌에만 사용하고 연결 후 재사용을 막는다.
- [ ] 만료·횟수 초과·성공 상태 전이를 원자적으로 처리한다.

## 2026-09-18 · S15P21A308-234 / BE-004 공개 연결

DS-02·04·06·07·08 및 SYNC-01의 공개 Gateway 경로를 추가했다. Auth 권한 결과의 숫자/공개 사업장 ID를 Financial에 전달하고 사용자 입력 내부 헤더는 사용하지 않는다. [승인 설계](../../specs/2026-09-18-business-provider-credentials-be004.md)에 따라 V27의 불변 바인딩으로 사업장별 제공자 계정을 복구하며 전역 자격증명 fallback은 금지한다. 기존 REAL 소스는 과거 자료를 보존하고 새 소유 확인·DS-04 재연결 전 수집을 차단한다. MOCK은 실제 금융망 계정 생성·1원 입금의 증거가 아니다. 이번 검증 범위는 로컬 스텁이며 계약 REVIEW·공유환경 배포·실제 제공자 검증은 별도다.
# 2026-09-18 보유 카드 연결 확장 (REVIEW)

`HELD_CARD`는 보유 카드 전용 소스다. 생성/재연결은 [HC-01~05](held-card.md)를 쓰며 DS-02/04 계좌 인증 경로를 재사용하지 않는다. DS-01/03 목록에 카드 이름과 상태를 표시하고 collectionFrom/To는 UNKNOWN 의미의 null로 유지한다. 은행 분석 준비도/확보 개월 수를 올리지 않는다. DS-05는 카드의 신규 수집만 중지하고 source_record 거래·청구와 revision을 보존한다. keptTransactions는 두 종류를 포함한 실제 source_record 보존 건수다. 같은 사업장의 은행 제공자 바인딩은 삭제하지 않는다.


### 시연 가게의 계좌 출처 선택 (2026-09-25)

DS-06은 운영자가 `DEMO_SEED_BUSINESS_IDS`로 지정한 인증된 사업장에만 시드 계좌를 반환할 수 있다. 실제 금융망 장애나 빈 목록을 이유로 시드로 전환하지 않는다. Gateway의 기존 사용자·사업장 접근 검사는 유지한다.

해당 응답은 `accounts` 외에 `provider: "MOCK"`, `adapterMode: "MOCK"`, `seedVersion`을 제공한다. 클라이언트는 이를 DS-07과 DS-02에 그대로 사용하며 시연 계좌임을 표시한다. 일반 사업장은 기존 응답·실제 제공자를 유지한다. 시드 버전 없이 MOCK 출처를 추측하지 않는다.

계좌 소유 확인, 수집 Job, 카드 수집 근거와 Twin 생성은 기존 계약을 사용한다. 시드 연결 설정 자체가 수집 성공이나 자동 예상 계산 완료를 뜻하지 않는다.

시드 라우팅 사업장(`DEMO_SEED_BUSINESS_IDS`·`DEMO_SEED_ROUTES`)의 DS-06 응답은 라우팅된 시드의 대출을 `loanAccounts`로 함께 내린다. 대출 연결은 기존 DS-02 `{type:LOAN, provider:MOCK, adapterMode:MOCK, seedVersion}`을 그대로 쓰며 `connected`로 중복 연결을 막는다 ([Spec](../../specs/2026-09-25-demo-connect-flow.md)).
