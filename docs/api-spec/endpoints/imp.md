# Import API

2026-09-25 시연 가게 불러오기 ([Spec](../../specs/2026-09-25-demo-connect-flow.md), HTTP `REVIEW` 유지):
`POST /businesses/{businessId}/stores/{storeId}/demo-seed/pos-import`와
`POST /businesses/{businessId}/stores/{storeId}/demo-seed/settlement-import`는 본문 없이 UUID
`Idempotency-Key`만 받는다. 시드 라우팅 사업장만 동작하고 그 밖은 `404 RESOURCE_NOT_FOUND`다.
서버가 운영자 스크립트와 같은 바이트(POS는 `generate_seed_200.pos_csv` 형식의 `pos-sales.csv`,
정산은 manifest sha256을 다시 대조한 `raw/settlements.json`)와 `TEST_FIXTURE` 출처로 IMP-01·IMP-02를
그대로 실행한다(`ABORT_ALL`). 응답은 IMP-02 접수(`{jobId,type,status}`)와 같고 `Location`은 JOB-01이다.
202는 신규, 200은 같은 키 재조회 또는 같은 파일이 이미 적용된 경우의 기존 Job이다. 정산은 은행 수집의
시드 근거가 아직 없으면 `409 SEED_SOURCE_NOT_COLLECTED` — 은행 수집 뒤 다시 부른다. 시드 파일이
manifest와 다르면 적재하지 않는다. IMP-01의 기존 오류 코드(수집 문서 부재 400)는 바꾸지 않는다.
화면이 두 버튼을 보일지는 `GET /businesses/{businessId}/stores/{storeId}/demo-seed`로 정한다 — 항상 200
`{"enabled":true,"seedVersion":"2.2.20260925"}` 또는 `{"enabled":false,"seedVersion":null}`. 라우팅 설정만 보며
제공자(실계좌 API)를 호출하지 않는다. 권한 확인·매장 매핑은 위 두 경로와 같다(다른 매장 404).

2026-09-23 자동 기본 예상 승인 범위의 합성 정산 확장(HTTP `REVIEW` 유지):
`importType=DELIVERY_SETTLEMENT`, `platform=SEED_DOCUMENTED_V1`, `.json` 파일은 신규 Seed의
`raw/settlements.json`과 같은 `{ "rows": [...] }` 원본을 받는다. 이 묶음에는 고객 카드·배달
채널이 포함된다. `TEST_FIXTURE` 출처와 버전/manifestHash는 필수이며, 앞서 같은 사업장·매장의
MOCK 은행 수집이 저장한 문서의 정산 원본 전체와 일치해야 한다. 태그만으로 자료를 인증하지 않는다.
요청한 36개월보다 제공 이력이 짧으면 소스는 `PARTIAL`로 남는다. 이 상태 자체는 자료의
완전성을 뜻하지 않는다. 알려진 합성 제공 기간의 실제 원본·정규화 행 집합과 소유 확인이
검증되어 수집 문서가 저장된 경우에만 그 문서를 사용할 수 있다. 누락·변조·실패한 수집을
완료로 취급하거나 `collection_end_at`을 전진시키지 않는다.
원본 불일치·다른 사업장/매장·수집 문서 부재·일반 USER_FILE은 `400 VALIDATION_ERROR`다.
기존 IMP-01/02/03, 권한·스토리지·Job/Outbox·멱등 계약을 그대로 사용한다. DS-02 유형을 늘리지 않는다.
정규화는 원본 참조와 기간·총액·공제·예정일을 보존한다. 실제 입금은 수집된 동일 버전의 은행
참조/계좌/통화/방향/금액/날짜가 모두 일치한 경우에만 기존 정산 판정기로 대사한다.
지연은 `DELAYED`, 입금 부재는 `UNMATCHED`로 남기며 가짜 `MATCHED`나 사용자 승인을 만들지 않는다.
이 형식의 성공 결과는 실제 생성한 `createdEvents`와 `cashFlowStatus=APPLIED`를 반환한다.
이는 예정 정산이 반영됐다는 의미이며 모든 입금의 대사 완료나 Twin 계산 성공을 뜻하지 않는다.
기존 쿠팡이츠 XLSX와 POS CSV의 `NOT_APPLIED` 동작은 유지한다.

2026-09-18 사용자 승인 구현 확장(팀 HTTP `REVIEW` 유지): IMP-01의 선택 multipart 문자열
`provenance`는 JSON `{kind:USER_FILE|TEST_FIXTURE,datasetVersion?,manifestHash?}`다.
생략한 신규 업로드는 USER_FILE이며 실데이터 인증이 아니다. TEST_FIXTURE는 공백 아닌
100자 이하 datasetVersion과 소문자 64자리 hex manifestHash가 모두 필요하다.
다른 kind/잘못된 메타데이터는 400 VALIDATION_ERROR, 같은 파일의 출처 변경은
409 DUPLICATE_IMPORT다. 동일 POS 관측을 TEST_FIXTURE와 다른 출처/버전으로 중복 제출하는
경우도 409로 거절한다. 검증·결과 응답에 `provenance:{kind,datasetVersion,manifestHash}`를
추가하며 기존 메타데이터 없는 파일은 UNKNOWN으로 보존한다. CSV 열에는 출처·행 ID를 넣지 않는다.
동일 출처의 동일 행 재수입은 기존 중복 처리로 건수·매출을 늘리지 않는다.

> 2026-09-15 · S15P21A308-241 / BE-010: [공통 검증 Spec](../../specs/2026-09-15-import-validation-be010.md)에 따라
> 기존 경로를 `POS_STANDARD/POS_STANDARD` UTF-8 CSV까지 확장한다. 공개 POS 파일 유형은 DB의
> `POS_SALES`로 매핑한다. 열·행 오류, 부분 저장, 파일/일별 집계 중복을 검증한다.
> 아래 BE-009·007 메모는 해당 시점의 범위다. 최신 실행 증거는 CURRENT_STATE를 따른다.
> POS도 `createdEvents=0`, `cashFlowStatus=NOT_APPLIED`이며 CSV 영업일자의 기간을 반환한다.
> 외부 POS 연결·현금흐름/Twin 생성 완료를 뜻하지 않는다. HTTP 계약의 REVIEW는 유지한다.

> 2026-09-14 · S15P21A308-240 / BE-009: 사용자가 [날짜 없는 명세 저장·완료 계약](../../specs/2026-09-14-delivery-statement-storage-contract-be009.md)의 구현을 승인했다.
> 현재 구현은 **DELIVERY_SETTLEMENT / COUPANG_EATS의 이미지 기준 XLSX**다. 다른 importType/platform,
> CSV 및 다른 배달사 파일을 이 경로에서 처리하지 않으며 `400 UNSUPPORTED_FILE_TYPE`으로 거절한다.
> Financial [FIN-I11~15](../internal/delivery-import.md)와 Gateway 공개 IMP-01~03·IMPORT Job 경로를 구현했다.
> 실제 로컬 인증·S3·Kafka·Batch·DB 통합을 합성 파일로 검증했다. 팀 전체 READY 및 공유 환경 배포와는 구분한다.
> `SUCCEEDED`는 명세·원본 근거의 영속 저장이다. `createdEvents=0`, `cashFlowStatus=NOT_APPLIED`,
> 기간 null이며 입금 완료를 의미하지 않는다. 프론트 연결의 최신 검증은 CURRENT_STATE를 따른다.

> 2026-09-14 S15P21A308-239 / BE-008: FR-DATA-008은 POS·확인된 계좌 정산 입금에서 가정을 추정하고 사용자에게 확인하는 흐름으로 변경 승인됐다. 이 페이지의 파일 검증/Import 계약과 기존 어댑터는 유지한다. 가정 조회·결정은 [FIN-I08/09](../internal/settlement-assumptions.md)로 분리하며 IMP 요청에 추정값을 원본처럼 넣지 않는다. 공개 가정 확인 경로는 아직 REVIEW/미연결이다.

> ID 접두사: `IMP` · 등록 3건 · 기준 버전: v1.5

CSV·정산 파일 검증과 반영 계약을 관리한다. 공통 인증·오류·날짜·금액 규칙은 [API 공통 규약](../common.md)을 따른다.

> 2026-09-14 · S15P21A308-236 / BE-007: 표준 POS CSV의 내부 정규화·저장 단계를
> [236 Spec](../../specs/2026-09-14-pos-standard-import-be007.md)에 구현했다.
> 이는 아래 IMP 엔드포인트 구현/승인이 아니다. 업로드 원본 저장·import_file 등록·상태 전이와
> 정상 행 선택 처리는 BE-010 호출자 범위다. `Content-Type: application/json`과 Binary
> Request Part의 전송 방식 충돌을 해소하고 Gateway 공개 경로를 연결해야 프론트에서 사용할 수 있다.
> 아래 HTTP 계약은 REVIEW를 유지한다.

| ID | API 이름 | Method | Path | 상태 | 담당자 |
| --- | --- | --- | --- | --- | --- |
| `IMP-01` | 업로드 파일 사전 검증 | `POST` | `/businesses/{businessId}/stores/{storeId}/imports/validate` | `REVIEW` | 박재명 |
| `IMP-02` | 파일 Import 실행 | `POST` | `/businesses/{businessId}/stores/{storeId}/imports` | `REVIEW` | 박재명 |
| `IMP-03` | Import 결과 조회 | `GET` | `/businesses/{businessId}/stores/{storeId}/imports/{importId}` | `REVIEW` | 박재명 |

## 상세 명세

> 상태: `REVIEW` · 담당자: 박재명 · Notion 상세 계약 이관본

## [IMP-01] 업로드 파일 사전 검증

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Financial |
| 소유 스키마 | `financial` |
| 요구사항 | FR-DATA-010 |
| 관련 이벤트 | 없음 |

업로드 전 파일 유형 · 필수 열 · 행 값을 검증하고 오류 행과 사유, 정상 행 수를 반환합니다.
원본은 Private S3에, 검증 메타데이터는 Financial에 영속 보관한 뒤 검증 ID를 반환합니다.
이 단계에서는 명세 행·현금흐름 등 업무 데이터를 반영하지 않습니다. 입금일 부재는 BE-009 금액 행 오류가 아닙니다.

---

### 1. Request

```
POST /api/v1/businesses/{businessId}/stores/{storeId}/imports/validate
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
| `Content-Type` | 파일과 메타데이터 전송 형식. 브라우저 FormData가 boundary를 설정 | String | O | `multipart/form-data; boundary=...` |
| `X-Request-Id` | 요청 추적 ID. 없으면 서버 생성 | String | X | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Request Part

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| file | 업로드 파일 (최대 20 MiB · 10,000행). `.xlsx` \| `.csv` | Binary | O | `카드정산_2026-08.xlsx` |
| importType | 파일 종류. `CARD_SETTLEMENT` \| `DELIVERY_SETTLEMENT` \| `POS_STANDARD` | String(ENUM) | O | `CARD_SETTLEMENT` |
| platform | 플랫폼. 현재 구현은 `COUPANG_EATS` \| `POS_STANDARD`. 기존 `SHINHAN_CARD`·`BAEMIN`은 미지원 | String | O | `COUPANG_EATS` |

BE-009 이미지 양식은 `importType=DELIVERY_SETTLEMENT`, `platform=COUPANG_EATS`다.
입금일/기간을 별도 필수 Part로 추가하지 않는다. format·S3 key·내부 scope·해시는 서버가 결정한다.
BE-010 표준 파일은 `importType=POS_STANDARD`, `platform=POS_STANDARD`, 확장자 `.csv`다.
UTF-8/BOM과 [표준 열](../../integration/capability-matrix.md#32-대체-경로--표준-pos-파일-접근-여부와-무관하게-필요)을 따른다.
공개 업로드의 매장코드는 비워 두며 선택한 매장의 권한 문맥을 사용한다. 비어 있지 않은
외부 코드는 소유 관계를 검증할 수 없으므로 행 오류다. 내부 숫자 매장 ID를 파일에 요구하지 않는다.
공개 CSV의 추가 자원 상한은 128열·셀 16,384자·헤더 65,536자이며 초과 시 `413 FILE_TOO_LARGE`다.

---

### 2. Response — 200 OK

#### Header

| key | 설명 | 예시 |
| --- | --- | --- |
| `X-Request-Id` | 요청 추적 ID | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| validationId | 검증 결과 ID (IMP-02에 전달) | String | O | `val_01JB4` |
| importType | 파일 종류 | String(ENUM) | O | `CARD_SETTLEMENT` |
| fileName | 원본 파일명 | String | O | `카드정산_2026-08.xlsx` |
| totalRows | 전체 행 수 | number | O | 312 |
| validRows | 정상 해석 행 수. 확인된 중복 후보를 포함 | number | O | 309 |
| errorRows | 오류가 있는 서로 다른 행 수. 메시지 수와 다를 수 있음 | number | O | 3 |
| columnCheck.missingColumns | 누락 필수 열 | Array | O | `[]` |
| columnCheck.unknownColumns | 정의되지 않은 열 | Array | O | `["비고"]` |
| errors | 오류 행 상세 | Array | O | `[{}]` |
| errors[].rowNumber | 행 번호 | number | O | 17 |
| errors[].column | 오류 열 | String | O | `정산예정일` |
| errors[].reason | 오류 사유 | String | O | `날짜 형식이 아닙니다.` |
| errors[].value | 원본 값 | String | X | `2026/13/01` |
| duplicateCheck.duplicatedRows | 이미 반영된 중복 행 수 | number | O | 12 |
| duplicateCheck.crossFileIdentityVerified | 파일 간 원본 거래 식별 근거 확인 여부. 이미지 양식은 false | boolean | O | false |
| expiresAt | 검증 결과 만료 시각 (1시간) | String | O | `2026-09-05T11:26:00+09:00` |

`validationId`는 사업장·매장·소스·원본 해시·파서 기준과 결합한 영속 검증이다.
원본 보관/DB 등록 실패에는 성공 ID를 반환하지 않는다. 원본 식별자가 없는 다른 파일과의
중복은 0건으로 확정해 표현하지 않으며 `duplicateCheck`에 `crossFileIdentityVerified: false`를
추가한다(REVIEW). 확인 가능한 범위에서만 `duplicatedRows`를 계산한다.
POS의 `duplicatedRows`는 정상 행 중 같은 매장·일자·결제수단에 이미 저장된 동일 집계 값의 수다.
소스가 달라도 비교하며 값이 다르면 오류 행이다. 거래 원본 ID를 확인한 것은 아니므로
`crossFileIdentityVerified=false`를 유지한다. Batch에서 다시 검사하므로 검증 시점과 완료 수는 달라질 수 있다.

```json
{
  "validationId": "val_01JB4",
  "importType": "CARD_SETTLEMENT",
  "fileName": "카드정산_2026-08.xlsx",
  "totalRows": 312,
  "validRows": 309,
  "errorRows": 3,
  "columnCheck": { "missingColumns": [], "unknownColumns": ["비고"] },
  "errors": [
    { "rowNumber": 17, "column": "정산예정일", "reason": "날짜 형식이 아닙니다.", "value": "2026/13/01" },
    { "rowNumber": 88, "column": "실정산액", "reason": "숫자가 아닙니다.", "value": "-" }
  ],
  "duplicateCheck": { "duplicatedRows": 12, "crossFileIdentityVerified": false, "policy": "확인된 중복 행은 반영되지 않습니다." },
  "expiresAt": "2026-09-05T11:26:00+09:00"
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 검증 완료 (오류 행 포함) |
| 400 | `UNSUPPORTED_FILE_TYPE` · 지원하지 않는 확장자·현재 미지원 importType/platform |
| 413 | `FILE_TOO_LARGE` · 20MB 초과 |
| 422 | `FILE_COLUMN_MISSING` · 필수 열 누락으로 처리 중단. `details`에 누락 열과 지원 양식 안내 |
| 422 | `IMPORT_NO_VALID_ROWS` · 양식은 읽을 수 있지만 데이터 행이 없음. BE-010에서 POS와 배달의 빈 데이터 검증을 명확히 구분 |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 400,
  "code": "UNSUPPORTED_FILE_TYPE",
  "message": "지원하지 않는 파일 형식입니다.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
POST /stores/{storeId}/imports/validate
→ 200

POST /stores/{storeId}/imports
→ [IMP-02] 파일 Import 실행
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 시각은 offset 포함(`+09:00`). 없으면 클라이언트가 자기 타임존으로 해석한다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| `businessId`는 권한 경계, `storeId`는 분석 단위다. 둘 다 검증한다 | 기획서 §77 |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  검증 완료 (오류 행 포함) → `200`
- [ ]  지원하지 않는 확장자 → `400` `UNSUPPORTED_FILE_TYPE`
- [ ]  20MB 초과 → `413` `FILE_TOO_LARGE`
- [ ]  필수 열 누락으로 처리 중단. `details`에 누락 열과 지원 양식 안내 → `422` `FILE_COLUMN_MISSING`
- [ ]  다른 사업장의 `storeId` → `404` (`403` 아님)
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

---

> 상태: `REVIEW` · 담당자: 박재명 · Notion 상세 계약 이관본

## [IMP-02] 파일 Import 실행

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Financial |
| 소유 스키마 | `financial` |
| 요구사항 | FR-DATA-008, FR-DATA-009, FR-DATA-011, NFR-003 |
| 관련 이벤트 | 완료 시 Financial이 Twin 재생성 필요 여부를 판단 |

검증을 통과한 파일의 정상 업무 행을 영속 저장합니다. BE-009은 별도 정산 명세 행에 저장하며
현금흐름을 자동 생성하지 않습니다. 동일 파일·식별이 확인된 동일 원본 거래는 중복 반영하지 않습니다.
서로 다른 파일의 원본 거래 식별이 미확인인 명세를 금융 합계에 자동 합산하지 않습니다.

---

### 1. Request

```
POST /api/v1/businesses/{businessId}/stores/{storeId}/imports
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
| validationId | IMP-01 검증 결과 ID | String | O | `val_01JB4` |
| errorRowPolicy | 오류 행 처리 방식. `SKIP_ERROR_ROWS` \| `ABORT_ALL` | String(ENUM) | O | `SKIP_ERROR_ROWS` |

```json
{
	"validationId": "val_01JB4",
	"errorRowPolicy": "SKIP_ERROR_ROWS"
}
```

---

### 2. Response — 202 Accepted

#### Header

| key | 설명 | 예시 |
| --- | --- | --- |
| `Location` | Job 상태 조회 URL | `/api/v1/businesses/biz_01JAV8.../...` |
| `X-Request-Id` | 요청 추적 ID | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| jobId | Job ID | String | O | `job_01JB5` |
| type | 작업 유형. `IMPORT` | String(ENUM) | O | `IMPORT` |
| status | Job 상태. `QUEUED` | String(ENUM) | O | `QUEUED` |

```json
{
  "jobId": "job_01JB5",
  "type": "IMPORT",
  "status": "QUEUED"
}
```

---

### 3. Response — 200 OK (중복 요청)

동일 `Idempotency-Key`로 다시 요청하면 **새 자원을 만들지 않고 기존 것을 반환**한다 ([API 공통 규약](../common.md#9-비동기-처리-202--job-폴링)).

Body 구조는 `202 Accepted`과 같다. 상태 값만 조회 시점의 실제 상태다.

---

### 4. Status

| status | response content |
| --- | --- |
| 202 | 접수 성공 |
| 404 | `VALIDATION_NOT_FOUND` · 검증 결과 만료(1시간) |
| 409 | `DUPLICATE_IMPORT` · 동일 파일 Hash 이미 반영 |
| 422 | `IMPORT_HAS_ERROR_ROWS` · `ABORT_ALL` 선택 시 오류 행 존재 |
| 409 | `IDEMPOTENCY_KEY_REUSED` · 같은 키의 요청 내용 불일치 (공통 코드 재사용) |
| 422 | `IMPORT_NO_VALID_ROWS` · 정상 행 0개 (Job 미생성) |

`SKIP_ERROR_ROWS`는 오류 행만 제외한다. 정상 행과 최종 Import/Job 결과는 원자 저장한다.
저장 중 인프라 실패는 rollback 후 FAILED이며 부분 성공으로 바꾸지 않는다.
검증 만료는 접수 시 판정하며, 만료 전에 접수한 Job의 실행에는 고정된 검증 결과를 사용한다.

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 404,
  "code": "VALIDATION_NOT_FOUND",
  "message": "검증 결과가 만료되었습니다. 파일을 다시 올려 주세요.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 5. 이후 흐름

```
POST /stores/{storeId}/imports
→ 202 { jobId }
   Location: .../jobs/{jobId}

GET .../jobs/{jobId}
→ 200 { status: "RUNNING", progress }
← 2초 간격

GET .../jobs/{jobId}
→ 200 { status: "SUCCEEDED", resultRef }

GET /jobs/{jobId}
→ [JOB-01] Job 상태 조회

GET /stores/{storeId}/imports/{importId}
→ [IMP-03] Import 결과 조회
```

권한이 확인된 영속 접수 Job이 아직 실행되지 않았으면 `QUEUED`를 반환한다. 영속 접수 기록이 없는 ID나 접근할 수 없는 Job은 `404`로 처리한다 (FR-JOB-004, [API 공통 규약](../common.md#9-비동기-처리-202--job-폴링)).

---

### 6. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| `businessId`는 권한 경계, `storeId`는 분석 단위다. 둘 다 검증한다 | 기획서 §77 |
| 타 사업장 자원은 `403`이 아니라 `404`로 처리한다 | [API 공통 규약](../common.md#2-인증--권한) |
| 동일 `Idempotency-Key` 재요청은 새 자원을 만들지 않는다 | [API 공통 규약](../common.md#9-비동기-처리-202--job-폴링) |
| 이벤트 발행은 Outbox를 거친다. `KafkaTemplate`을 직접 부르지 않는다 | NFR-020 |
| 실행 중 데이터가 갱신돼도 시작 시점 버전으로 완료한다 | [API 공통 규약](../common.md#11-구현-시-반드시-지킬-것) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 7. 검증 항목

- [ ]  접수 성공 → `202`
- [ ]  검증 결과 만료(1시간) → `404` `VALIDATION_NOT_FOUND`
- [ ]  동일 파일 Hash 이미 반영 → `409` `DUPLICATE_IMPORT`
- [ ]  선택 시 오류 행 존재 → `422` `IMPORT_HAS_ERROR_ROWS`
- [ ]  `Location` 헤더가 있는가
- [ ]  동일 `Idempotency-Key` 재요청 → 자원이 1개
- [ ]  다른 사업장의 `storeId` → `404` (`403` 아님)
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

---

> 상태: `REVIEW` · 담당자: 박재명 · Notion 상세 계약 이관본

## [IMP-03] Import 결과 조회

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Financial |
| 소유 스키마 | `financial` |
| 요구사항 | FR-DATA-010, FR-DATA-011 |
| 관련 이벤트 | 없음 |

저장한 업무 행 수, 건너뛴 행 수, 확인된 중복 행 수와 실제 생성된 현금흐름 수를 조회합니다.
Import 완료와 현금흐름 반영 여부를 구분합니다. BE-009의 날짜 없는 명세 저장은
`SUCCEEDED + NOT_APPLIED`이며 날짜가 확인될 때까지 RUNNING으로 남기지 않습니다.

---

### 1. Request

```
GET /api/v1/businesses/{businessId}/stores/{storeId}/imports/{importId}
```

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `businessId` | 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |
| `storeId` | 매장 ID | String | O | `str_01JAV8Q3M7XKPZ9WY2RTBCDEG` |
| `importId` | Import ID | String | O | `imp_01JB5M7XKPZ9WY2RTBCDEF` |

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
| importId | Import ID | String | O | `imp_01JB5` |
| importType | 파일 종류. `CARD_SETTLEMENT` \| `DELIVERY_SETTLEMENT` \| `POS_STANDARD` | String(ENUM) | O | `CARD_SETTLEMENT` |
| status | 처리 상태. `QUEUED` \| `RUNNING` \| `SUCCEEDED` \| `FAILED` | String(ENUM) | O | `SUCCEEDED` |
| appliedRows | 해당 Import에서 새로 영속 저장한 업무 행 수. BE-009은 정산 명세 행, BE-010 POS는 일별 집계 행 | number | O | 297 |
| skippedRows | 건너뛴 오류 행 수 | number | O | 3 |
| duplicatedRows | 중복으로 제외된 행 수 | number | O | 12 |
| createdEvents | 생성된 CashFlowEvent 수 | number | O | 297 |
| cashFlowStatus | 실제 현금흐름 반영 결과. `NOT_APPLIED` \| `PARTIALLY_APPLIED` \| `APPLIED`; BE-009 명세 저장은 `NOT_APPLIED` | String(ENUM) | O | `NOT_APPLIED` |
| periodFrom | 원본 매출 자료 시작일. 기간을 모르면 NULL; 입금일/업로드일로 대체하지 않음 | String 또는 null | O | null |
| periodTo | 원본 매출 자료 종료일. 기간을 모르면 NULL; 시작일과 함께 알려질 때만 값 반환 | String 또는 null | O | null |
| fileName | 원본 파일명 | String | O | `카드정산_2026-08.xlsx` |
| processedAt | 완료/실패 시각. QUEUED/RUNNING이면 NULL | String 또는 null | O | `2026-09-05T10:31:20+09:00` |
| warnings | 금액/계좌 원문을 포함하지 않는 안내. 해당 없으면 빈 배열 | Array | O | `[]` |
| warnings[].code | `CASH_FLOW_NOT_APPLIED` \| `SALES_PERIOD_UNKNOWN` \| `CROSS_FILE_IDENTITY_UNVERIFIED` | String | O | `CASH_FLOW_NOT_APPLIED` |
| warnings[].message | 사용자 안내 문구 | String | O | `파일은 저장했어요. 현금흐름에는 아직 반영하지 않았어요.` |

```json
{
  "importId": "imp_01JB5",
  "importType": "CARD_SETTLEMENT",
  "status": "SUCCEEDED",
  "appliedRows": 297,
  "skippedRows": 3,
  "duplicatedRows": 12,
  "createdEvents": 297,
  "cashFlowStatus": "APPLIED",
  "periodFrom": "2026-08-01",
  "periodTo": "2026-08-31",
  "fileName": "카드정산_2026-08.xlsx",
  "processedAt": "2026-09-05T10:31:20+09:00",
  "warnings": []
}
```

위 예시는 날짜가 있는 기존 카드 정산 경로다. 날짜 없는 쿠팡이츠 명세 저장 예시는
[권고 계약 §3](../../specs/2026-09-14-delivery-statement-storage-contract-be009.md#3-import-성공과-현금흐름-반영의-계약)을 따른다.
카드 예시는 아직 공개 구현을 뜻하지 않는다. 현재 구현된 POS CSV와 쿠팡이츠 XLSX는 모두
`createdEvents=0`, `cashFlowStatus=NOT_APPLIED`다. POS 기간은 저장 대상 CSV 영업일자에서 계산한다.
SUCCEEDED일 때 `totalRows=appliedRows+skippedRows+duplicatedRows`다. 진행 중 위 집계는 0으로
반환하며 진행률은 JOB-01로 조회한다. 완료 응답은 이후 입금 대사로 소급 변경하지 않는다.
저장 실패 rollback으로 FAILED가 되면 appliedRows/createdEvents는 0이며 성공 건수 등식은 적용하지 않는다.

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 조회 성공 |
| 404 | `IMPORT_NOT_FOUND` |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 404,
  "code": "IMPORT_NOT_FOUND",
  "message": "업로드 내역을 찾을 수 없습니다.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
GET /stores/{storeId}/imports/{importId}
→ 200
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 시각은 offset 포함(`+09:00`). 없으면 클라이언트가 자기 타임존으로 해석한다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| `businessId`는 권한 경계, `storeId`는 분석 단위다. 둘 다 검증한다 | 기획서 §77 |
| 타 사업장 자원은 `403`이 아니라 `404`로 처리한다 | [API 공통 규약](../common.md#2-인증--권한) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  조회 성공 → `200`
- [ ]  업로드 내역을 찾을 수 없습니다. → `404` `IMPORT_NOT_FOUND`
- [ ]  다른 사업장의 `storeId` → `404` (`403` 아님)
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가
