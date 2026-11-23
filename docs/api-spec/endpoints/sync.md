# 동기화 API

2026-09-22 Seed 2.0.0: 제공기간은 2024-09-01~2026-08-31이다. INITIAL 최대 36개월 요청과 실제 확보 24개월은 다르며 기간 밖을 완전 수집·정상 0건으로 표시하지 않는다. 은행은 제한된 history 슬라이스, 카드는 `SEED_RANGE_UNAVAILABLE` 실패 구간을 기록한다. 확보 자료가 있으면 SUCCEEDED + partial/소스 PARTIAL일 수 있다. 반복 수집은 안정 원본 ID로 중복 저장을 막는다. 카드 모드·버전·해시·lease는 저장 소스 기준으로 재검증하고 REAL 오류에서 MOCK으로 전환하지 않는다. Seed 부분 수집은 확보 건수가 있을 때 경고를 유지하고 다음 연결 단계로 진행할 수 있으며, 0건·FAILED를 완료로 취급하지 않는다.

> ID 접두사: `SYNC` · 등록 1건 · 기준 버전: v1.5

데이터 동기화 Job 접수 계약을 관리한다. 공통 인증·오류·날짜·금액 규칙은 [API 공통 규약](../common.md)을 따른다.

| ID | API 이름 | Method | Path | 상태 | 담당자 |
| --- | --- | --- | --- | --- | --- |
| `SYNC-01` | 동기화 실행 | `POST` | `/businesses/{businessId}/sync-jobs` | `REVIEW` | 김민서 |

## 상세 명세

> 상태: `REVIEW` · 담당자: 김민서 · Notion 상세 계약 이관본

## [SYNC-01] 동기화 실행

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Financial |
| 소유 스키마 | `financial` |
| 요구사항 | FR-DATA-002, FR-DATA-003, FR-DATA-011, FR-JOB-001, NFR-003 |
| 관련 이벤트 | 완료 시 Financial이 Twin 재생성 필요 여부를 판단 |

최초 연결 시 현재 잔액과 제공자가 지원하는 범위의 거래를 수집하되 과거 최대 36개월을 범위로 합니다. 확보하지 못한 기간은 임의 데이터로 채우지 않으며, 완료 후 `DS-01`에서 실제 수집 기간·거래 건수·부족 기간·분석 신뢰 수준을 확인할 수 있어야 합니다. 이후에는 마지막 성공 지점 이후의 신규 거래만 증분 수집하며 모든 동기화는 비동기 Job으로 처리합니다.

---

### 1. Request

```
POST /api/v1/businesses/{businessId}/sync-jobs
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
| syncType | 수집 방식. `INITIAL` \| `INCREMENTAL` | String(ENUM) | O | `INITIAL` |
| dataSourceIds | 대상 소스. 미지정 시 전체 | Array | X | `["ds_01JB1"]` |

```json
{
  "syncType": "INITIAL",
  "dataSourceIds": ["ds_01JB1", "ds_01JB2"]
}
```

`INITIAL`의 범위는 수집 기준일 이전 최대 3년(36개월)이다. 실제 제공 기간이 더 짧으면 가능한 범위만 수집하고 부족 기간을 `DS-01`에 보고한다. 호출자가 목표 범위를 줄이는 파라미터는 제공하지 않는다. 기준일·윤일·분할 요청·빈 거래와 누락 구분은 [연결·수집 기준](../connection-flow-review.md#1-수집과-표시-범위)을 따른다. 대시보드 표시 기간과 Seed 기간은 확대하지 않는다.

---

### 2. Response — 202 Accepted

#### Header

| key | 설명 | 예시 |
| --- | --- | --- |
| `Location` | Job 상태 조회 URL | `/api/v1/businesses/biz_01JAV8.../...` |
| `X-Request-Id` | 요청 추적 ID | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

> **2026-09-18 BE-004 업데이트:** 2026-09-14에는 내부 경로만 구현되어 있었으나 이제 Gateway가 접수와 수집 상태 조회를 공개한다. Financial의 `/internal/sync-jobs/{jobId}` Location을 Gateway가 `/api/v1/businesses/{businessId}/sync-jobs/{jobId}`로 다시 구성한다. 이 수집 전용 GET은 일반 `/jobs/{jobId}`의 JOB-01과 별도 계약이다.

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| jobId | Job ID | String | O | `job_01JB3` |
| requestId | 요청 추적 ID | String | O | `9f1c3a5e-2b41-...` |
| type | 작업 유형. `INITIAL_SYNC` \| `INCREMENTAL_SYNC` | String(ENUM) | O | `INITIAL_SYNC` |
| status | Job 상태. `QUEUED` | String(ENUM) | O | `QUEUED` |
| acceptedAt | 접수 시각 | String | O | `2026-09-05T10:26:00+09:00` |

```json
{
  "jobId": "job_01JB3",
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11",
  "type": "INITIAL_SYNC",
  "status": "QUEUED",
  "acceptedAt": "2026-09-05T10:26:00+09:00"
}
```

---

### 3. Response — 200 OK (중복 요청)

동일 `Idempotency-Key`로 다시 요청하면 **새 자원을 만들지 않고 기존 것을 반환**한다 ([API 공통 규약](../common.md#9-비동기-처리-202--job-폴링)).

Body 구조는 `202 Accepted`과 같다. 상태 값만 조회 시점의 실제 상태다.

### 3.1 거래 데이터 멱등성

`Idempotency-Key`는 **같은 Job 접수의 중복**만 막는다. 다른 키로 재시도하거나 별도 증분 Job에서 같은 외부 거래가 다시 내려오는 경우에는 아래 데이터 멱등 규칙을 별도로 적용한다.

| 제공자 데이터 | 중복 판정 키 | 저장 규칙 |
| --- | --- | --- |
| 안정적인 외부 거래 ID 제공 | `businessId + dataSourceId + providerTransactionId` | 동일 키를 upsert하고 새 거래 건수를 늘리지 않는다. 취소·정정 필드는 최신 제공자 버전으로 갱신한다. |
| 외부 거래 ID 미제공 | `businessId + dataSourceId + transactionFingerprint` | 계좌·승인 식별자, 발생 시각, 입출금 방향, 원 단위 금액, 정규화 적요, 제공자 순번으로 결정적 fingerprint를 만들고 같은 키를 upsert한다. |
| `adapterMode=MOCK` Seed | `businessId + dataSourceId + seedVersion + sourceType + sourceRecordId` | 같은 Seed 버전을 전체 또는 일부 재적재해도 기존 원본을 upsert하고 거래·POS·정산 건수와 월 합계를 늘리지 않는다. |

`providerTransactionId`와 fingerprint는 제공자·소스 범위를 벗어나 전역 비교하지 않는다. 원본 payload hash와 최초·최종 수집 시각을 감사 정보로 남기되 계좌번호·Token 원문은 포함하지 않는다. 재수집 결과가 동일하면 거래 건수·월 합계·Twin 입력 합계가 변하지 않아야 한다.

---

### 4. Status

| status | response content |
| --- | --- |
| 202 | 접수 성공 · `Location` 헤더 포함 |
| 200 | 동일 `Idempotency-Key` 재요청 → 기존 Job 반환 |
| 400 | `VALIDATION_ERROR` · `syncType` 오류 |
| 409 | `SYNC_ALREADY_RUNNING` · 진행 중인 동기화 존재 |
| 409 | `IDEMPOTENCY_KEY_REUSED` · 같은 `Idempotency-Key` 로 **다른 내용**을 보냄 (§3 참고) |
| 422 | `NO_CONNECTED_DATA_SOURCE` · 연결된 소스 없음 |
| 429 | `RATE_LIMITED` |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 400,
  "code": "VALIDATION_ERROR",
  "message": "`syncType` 오류",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4.1 복수 소스 요청의 상태 집계

`dataSourceIds` 에 여러 소스를 넣으면 **소스마다 Job 행이 하나씩** 생긴다
(`sync_job.data_source_id` 가 단일 값이다). 응답 `jobId` 는 그중 **대표 하나**이고,
내부 식별자 오름차순 첫 행이라 같은 `Idempotency-Key` 재요청에서 변하지 않는다.

응답 `status` 는 형제 전체를 합친 값이다. **우선순위는 위에서부터다.**

| 조건 | `status` |
| --- | --- |
| 전부 `QUEUED` | `QUEUED` |
| 하나라도 `QUEUED` 또는 `RUNNING` | `RUNNING` |
| (전부 종료) 하나라도 `FAILED` | `FAILED` |
| (전부 종료) 하나라도 `CANCELLED` | `CANCELLED` |
| 전부 `SUCCEEDED` | `SUCCEEDED` |

**진행 중이 실패보다 우선한다.** 형제 하나가 이미 실패했어도 다른 형제가 돌고 있으면
`RUNNING` 이다 — 여기서 `FAILED` 를 내면 클라이언트가 종료로 보고 폴링을 멈추는데
그 사이 남은 형제가 계속 수집을 이어간다.

이 값은 **조회 시점 계산**이며 어느 Job 행에도 저장되지 않는다. 저장하면 형제가 상태를
바꿀 때마다 대표 행을 함께 갱신해야 하고, 그 갱신이 실패하는 순간 두 정본이 생긴다.

### 4.2 수집 대상에서 제외되는 소스

접수는 아래 소스를 **대상에서 조용히 뺀다.**

| 조건 | 이유 |
| --- | --- |
| `connectionStatus = DISCONNECTED` | 사용자가 `DS-05` 로 끊은 소스를 수집이 되살리지 않는다 |
| `syncType = INCREMENTAL` 인데 이전 수집 지점이 없음 | 증분은 마지막 성공 지점 이후를 가져온다. 그 지점이 없을 때 최대 36개월을 대신 가져오면 요청하지 않은 최초 수집이 도는 셈이다 |

**전부 제외되면 `422 NO_CONNECTED_DATA_SOURCE` 다.** 문제는 일부만 제외될 때다 —
`202` 가 나가고 남은 소스만 수집되는데 현재 응답 본문에는 빠진 소스를 알릴 자리가 없다.
`DS-01` 의 `collectedTo` 를 소스별로 비교해야 알 수 있다.
응답에 제외 목록을 더할지는 미결이다 (open-issues `OI-046`).

---

### 5. 이후 흐름

```
POST /sync-jobs
→ 202 { jobId }
   Location: .../jobs/{jobId}

GET .../jobs/{jobId}
→ 200 { status: "RUNNING", progress }
← 2초 간격

GET .../jobs/{jobId}
→ 200 { status: "SUCCEEDED", resultRef }

GET /jobs/{jobId}
→ [JOB-01] Job 상태 조회

GET /stores/{storeId}/recurring-candidates
→ [REC-01] 반복 거래 후보 조회
```

권한이 확인된 영속 접수 Job이 아직 실행되지 않았으면 `QUEUED`를 반환한다. 영속 접수 기록이 없는 ID나 접근할 수 없는 Job은 `404`로 처리한다 (FR-JOB-004, [API 공통 규약](../common.md#9-비동기-처리-202--job-폴링)).

---

### 6. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 시각은 offset 포함(`+09:00`). 없으면 클라이언트가 자기 타임존으로 해석한다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 동일 `Idempotency-Key` 재요청은 새 자원을 만들지 않는다 | [API 공통 규약](../common.md#9-비동기-처리-202--job-폴링) |
| 다른 Job에서 같은 외부 거래가 재수집돼도 제공자 ID 또는 결정적 fingerprint 기준으로 upsert한다 | FR-DATA-003, FR-DATA-011, NFR-003 |
| MOCK DataSource는 `seedVersion + sourceType + sourceRecordId`를 결정론적으로 유지하고 REAL 이력과 섞지 않는다 | FR-DATA-021, FR-DATA-022, NFR-003 |
| 이벤트 발행은 Outbox를 거친다. `KafkaTemplate`을 직접 부르지 않는다 | NFR-020 |
| 실행 중 데이터가 갱신돼도 시작 시점 버전으로 완료한다 | [API 공통 규약](../common.md#11-구현-시-반드시-지킬-것) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 7. 검증 항목

- [ ]  접수 성공 · `Location` 헤더 포함 → `202`
- [ ]  동일 `Idempotency-Key` 재요청 → 기존 Job 반환 → `200`
- [ ]  `syncType` 오류 → `400` `VALIDATION_ERROR`
- [ ]  진행 중인 동기화 존재 → `409` `SYNC_ALREADY_RUNNING`
- [ ]  연결된 소스 없음 → `422` `NO_CONNECTED_DATA_SOURCE`
- [ ]  오류 조건 → `429` `RATE_LIMITED`
- [ ]  `Location` 헤더가 있는가
- [ ]  동일 `Idempotency-Key` 재요청 → 자원이 1개
- [ ]  서로 다른 `Idempotency-Key`로 같은 기간을 두 번 수집 → 거래 건수·월 합계·Twin 입력 합계 불변
- [ ]  같은 외부 거래가 다음 증분 Job에 다시 포함됨 → 기존 거래 upsert, 중복 행 없음
- [ ]  제공자가 취소·정정한 동일 거래를 재수집 → 새 행이 아니라 기존 행의 상태·정정 값 갱신
- [ ]  외부 거래 ID 미제공 Adapter → 동일 입력에서 같은 fingerprint가 생성됨
- [ ]  같은 MOCK Seed 버전을 두 번 적재 → 거래·POS·정산 건수와 월 합계 및 Twin 입력 합계 불변
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

## 수집 전용 상태 조회 — BE-004

`GET /api/v1/businesses/{businessId}/sync-jobs/{jobId}` → `GET /internal/sync-jobs/{jobId}`. Bearer 인증과 Auth 사업장 권한 판정 후 조회한다. 없는 Job과 타 사업장 Job은 `404 JOB_NOT_FOUND`다. 일반 JOB-01과 혼용하지 않는다.

응답은 `jobId`(대표), `requestedJobId`(조회한 형제), `type`, `status`, `partial`, `acceptedAt`, `completedAt`, `processedCount`, `sources`다. 각 source는 `dataSourceId`, `status`, `partial`, `processedCount`, `errorCode`, `retriable`을 포함한다. 제공자 원문 오류·자격증명은 공개하지 않는다.

202는 접수이며 수집 완료가 아니다. Worker는 Financial V27 사업장 바인딩과 사업장별 Redis 캐시로 자격증명을 복구한다. 바인딩 누락·불일치나 자격증명 장애에서 전역 계정으로 대체하지 않는다. 기존 REAL 소스는 새 소유 확인으로 credential_ref를 연결하기 전 수집할 수 없다. 로컬 스텁 검증과 실제 제공자/공유환경 검증을 구분한다.
# 2026-09-18 보유 카드 수집 (REVIEW)

HELD_CARD는 전용 Worker 경로로 승인 거래 최대31일·주별 청구 최대12개월씩 조회한다. 기존 Job/lease/접수 범위를 보존하며 증분도 최초 INITIAL 요청 시작일 이후를 다시 대조한다(새 기준일에서 최대36개월). 변경분만 같은 원본/revision에 저장하고 은행 정규화·현금 이벤트·자동 Twin 갱신을 실행하지 않는다. `HELD_CARD_FETCH` 단계의 실패 슬라이스와 부분 성공을 기록한다. 호출 성공은 관측 coverage 증명이 아니므로 소스 collection_start/end를 채우지 않는다. 최초 부분/성공 이후 증분 접수가 가능하며 전체 실패는 INITIAL 재요청으로 재시도한다. 연결 해제·바인딩 변경·lease 상실 이후의 응답은 쓰지 않는다. [HC 계약](held-card.md).
