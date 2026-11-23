# Financial Twin API

2026-09-23 사용자 승인 후속: TWIN-02/03/05는 자동 추정 입력을 사용자 승인 `assumptions`와
분리한 `estimatedAssumptions`·`estimationProvenance`로 제공한다. 자동 생성은 TWIN-04 승인
저장을 호출하거나 확인자를 만들지 않는다. 같은 Twin의 계산 성공과 readiness가 실행 조건이며,
근거가 부족하면 기존 부분 결과/확인 경로를 유지한다. 원본 주간 정산·카드 청구 규칙은 단순
고정 지연일로 왕복 변환하지 않는다. 선택 편집에서 직접 조건으로 전환할 때 지급 조건을 새로
확인한다. 상세는 [기본 예상 계약](../baseline-completion.md),
[승인 설계](../../specs/2026-09-23-auto-baseline-demo-design.md)를 따른다. REVIEW 상태 유지.

2026-09-18 사용자 승인: TWIN-05 `forecastBasis.dataProvenance`와 `forecastBasis.heldCardEvidence`를
당시 동결 결과에서 반환한다. TWIN-04의 카드 근거 연결 선택 필드는
[출처·카드 지급 확장](../baseline-completion.md#출처와-보유-카드-근거--2026-09-18)을 따른다.
과거 결과에 현재 Import/카드 상태를 live join하지 않으며 기존 버전의 미기록 출처는 UNKNOWN이다.
공개 카드 이력의 내부 revision PK를 입력받지 않는다. 팀 공통 HTTP REVIEW는 유지한다.

2026-09-17 승인 확장: [기본 예상 완성 계약](../baseline-completion.md#공개-gateway-저장조회재시도-task-4)을
TWIN-04와 TWIN-02/03/05 결과 합성, TWIN-08 재시도의 현재 구현 계약으로 적용한다.
아래 예전 가정 필드 예시는 지급/정산이 빠진 REVIEW 예시이며 신규 저장 body가 아니다.
새 저장은 전체 baselineAssumptions가 필수이고 actor/reserve는 서버가 검증한다. 자동 실행은 비활성이다.

2026-09-16 BE-020 후속 승인: [최초 분석·부분 기본 예상 공개 연결 계약](../twin-public-partial.md)을
적용한다. TWIN-01의 영속 Job/재시도와 TWIN-02·03·05의 부분 응답을 기존 화면에 연결하는 범위다.
아래 완전 결과 예시는 계산 준비가 끝난 경우의 목표 모양이며 미확인 비용·현금·위험값을 채우는 근거가 아니다.
전체 READY·완전 현금 예상·자동 실행 활성화는 승인 범위에 포함하지 않는다.

2026-09-08 v6 반영: [카드·배치·결과 연결 규칙](../prototype-v6.md)의 OperatingPolicy·GoalEvaluation과 [CardEffect](../card-effect.md)를 따른다. API 상태는 REVIEW이며 코드/저장소 반영 완료를 뜻하지 않는다.

기본 예상·원가 가정·예측 검증·결과 해상도는 [계산 API 보완안](../financial-calculation.md)을 함께 적용 검토한다. TWIN-02·03의 원가 구성 조회와 TWIN-04의 승인/버전 필드, TWIN-05의 손익·현금 구분은 REVIEW 보완 대상이며 기존 예시는 전체 보완 필드를 포함하지 않는다.

2026-09-16 BE-020의 [승인 설계](../../specs/2026-09-16-baseline-forecast-be020.md)는
버전별 기본 예상 저장과 FIN-I01 입력 연결을 다룬다. 내부 예상 제공과 공개 TWIN-05 완료는 별개다.
TWIN-05의 `engineVersion`·위험 지표·최소 유지 잔액은 같은 Twin의 Simulation 결과 및 Auth 설정을
기존 계약에 따라 연결해야 하며, Financial이 임의 위험값이나 결과 ID를 만들지 않는다.
최초 분석의 공개 운반 경로와 자동 Initial Sync 트리거도 별도 연결 조건이다.
실제 구현·검증 범위는 [BE-020 검증 기록](../../reviews/2026-09-16-baseline-forecast-verification.md)을 확인한다.
내부 소비자는 준비된 12개월 입력의 잔여 현금과 매출·운영비 분모를 연결하지만, 현재 실제 원천의
현금 완전성은 입증되지 않아 `INCOMPLETE`다. 계산 fixture 통과를 공개 TWIN-05나 실데이터 연동 완료로
해석하지 않는다. 자동 재평가 수신은 별도 명시적 opt-in 없이는 비활성이며 일반 Job 수신과 구분한다.
공개 API 상태와 명세 책임자는 이 작업으로 변경하지 않는다.

> ID 접두사: `TWIN` · 등록 8건 · 기준 버전: v1.5

Twin·기본 예상·장기 가정 계약을 관리한다. 공통 인증·오류·날짜·금액 규칙은 [API 공통 규약](../common.md)을 따른다.

| ID | API 이름 | Method | Path | 상태 | 담당자 |
| --- | --- | --- | --- | --- | --- |
| `TWIN-01` | Financial Twin 생성·재생성 | `POST` | `/businesses/{businessId}/stores/{storeId}/twins` | `REVIEW` | 김민서 |
| `TWIN-02` | 최신 Twin 조회 | `GET` | `/businesses/{businessId}/stores/{storeId}/twins/current` | `REVIEW` | 김민서 |
| `TWIN-03` | 특정 버전 Twin 조회 | `GET` | `/businesses/{businessId}/stores/{storeId}/twins/{twinVersion}` | `REVIEW` | 김민서 |
| `TWIN-04` | 장기 가정 확인·수정 | `PUT` | `/businesses/{businessId}/stores/{storeId}/twins/current/assumptions` | `REVIEW` | 김민서 |
| `TWIN-05` | 기준 미래 조회 | `GET` | `/businesses/{businessId}/stores/{storeId}/baseline` | `REVIEW` | 김민서 |
| `TWIN-06` | 장기 매출 자료 입력 (Stretch) | `POST` | `/businesses/{businessId}/stores/{storeId}/long-term-records` | `REVIEW` | 김민서 |
| `TWIN-07` | 동결 월별 현금 근거 조회 | `GET` | `/businesses/{businessId}/stores/{storeId}/twins/{twinVersion}/months/{month}` | `REVIEW` | 김민서 |
| `TWIN-08` | 동결 기본 예상 계산 재시도 | `POST` | `/businesses/{businessId}/stores/{storeId}/baseline/retry` | `REVIEW` | 김민서 |

## 상세 명세

2026-09-16 S15P21A308-267 / BE-019: Financial 내부 버전 생성의 멱등성·변경 입력 감지·
과거 Snapshot 보존을 구현했다. [내부 계약](../internal/financial.md#be-019-버전-생성보존-구현--2026-09-16)과
[Spec](../../specs/2026-09-16-twin-version-management-be019.md)을 참조한다.
이전 BE-019 완료 시점에는 Gateway 공개 Twin 경로가 없었다. 이번 BE-020 후속 연결은 위 보완 계약의
TWIN-01~03·05를 대상으로 했다. 2026-09-17 승인 확장에는 TWIN-04 가정 저장과 TWIN-08 계산 재시도가 포함된다.
내부 201 응답을 공개 202 Job 응답으로 위장하지 않는다. 계약 REVIEW와 실제 검증/배포 상태는 별도로 관리한다.

> 상태: `REVIEW` · 담당자: 김민서 · Notion 상세 계약 이관본

## [TWIN-01] Financial Twin 생성·재생성

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Financial |
| 소유 스키마 | `financial` |
| 요구사항 | FR-TWIN-001, FR-TWIN-003, FR-TWIN-004 |
| 관련 이벤트 | 완료 시 `FINANCIAL_TWIN_UPDATED` 발행 |
| 상태 | ⚠️ **구현 전 스키마·인프라 작업 필요** |

확인 거래 · 반복 패턴 · 예정 정산 · 예정 지출로 Twin을 생성합니다. 덮어쓰지 않고 새 버전을 만들어 과거 Simulation 입력을 보존합니다.

---

### 1. Request

```
POST /api/v1/businesses/{businessId}/stores/{storeId}/twins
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
| reason | 생성 사유. `INITIAL` \| `USER_CONFIRMATION` \| `NEW_DATA` \| `CLASSIFICATION_CHANGED` | String(ENUM) | O | `USER_CONFIRMATION` |
| baseDate | 기준 시점. 기본은 오늘 | String | X | `2026-09-05` |

```json
{
	"reason": "USER_CONFIRMATION",
	"baseDate": "2026-09-05"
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
| jobId | Job ID | String | O | `job_01JF1` |
| type | 작업 유형. `TWIN_BUILD` | String(ENUM) | O | `TWIN_BUILD` |
| status | Job 상태. `QUEUED` | String(ENUM) | O | `QUEUED` |

```json
{
  "jobId": "job_01JF1",
  "type": "TWIN_BUILD",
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
| 409 | `TWIN_BUILD_ALREADY_RUNNING` |
| 후보 확인 | 미확인 반복 후보는 접수를 막지 않고 확정 현금흐름에서 제외한다. |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 409,
  "code": "TWIN_BUILD_ALREADY_RUNNING",
  "message": "이미 데이터를 준비하고 있습니다.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 5. 이후 흐름

```
POST /stores/{storeId}/twins
→ 202 { jobId }
   Location: .../jobs/{jobId}

GET .../jobs/{jobId}
→ 200 { status: "RUNNING", progress }
← 2초 간격

GET .../jobs/{jobId}
→ 200 { status: "SUCCEEDED", resultRef }

GET /jobs/{jobId}
→ [JOB-01] Job 상태 조회

GET /stores/{storeId}/twins/current
→ [TWIN-02] 최신 Twin 조회

GET /stores/{storeId}/baseline
→ [TWIN-05] 기준 미래 조회
```

권한이 확인된 영속 접수 Job이 아직 실행되지 않았으면 `QUEUED`를 반환한다. 영속 접수 기록이 없는 ID나 접근할 수 없는 Job은 `404`로 처리한다 (FR-JOB-004, [API 공통 규약](../common.md#9-비동기-처리-202--job-폴링)).

---

### 6. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| `businessId`는 권한 경계, `storeId`는 분석 단위다. 둘 다 검증한다 | 기획서 §77 |
| 동일 `Idempotency-Key` 재요청은 새 자원을 만들지 않는다 | [API 공통 규약](../common.md#9-비동기-처리-202--job-폴링) |
| 이벤트 발행은 Outbox를 거친다. `KafkaTemplate`을 직접 부르지 않는다 | NFR-020 |
| 실행 중 데이터가 갱신돼도 시작 시점 버전으로 완료한다 | [API 공통 규약](../common.md#11-구현-시-반드시-지킬-것) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 7. 최초 분석 저장 경로 — 2026-09-16 결정

Financial 전용 `twin_build_job`을 사용한다. 기존 `sync_job`은 소스별 형제 작업·수집 범위·lease에
결합돼 있어 nullable 변경 두 줄만으로 안전하게 확장할 수 없다. `simulation` 스키마에 쓰지 않는다.
Job과 Outbox를 commit한 뒤 202를 반환하며, 중복·복구·실패 재시도는 같은 생성 키를 사용한다.
실제 단계와 상태만 공개하고 전체 단위 수를 모르는 진행률은 null이다. 임의 시간별 백분율은 만들지 않는다.
상세 요청·복원·부분 응답은 [공개 연결 계약](../twin-public-partial.md)을 따른다.

---

### 8. 검증 항목

- [ ]  접수 성공 → `202`
- [ ]  이미 데이터를 준비하고 있습니다. → `409` `TWIN_BUILD_ALREADY_RUNNING`
- [ ] 미확인 반복 후보가 있어도 분석을 접수하며 자동 확정하지 않는다.
- [ ]  `Location` 헤더가 있는가
- [ ]  동일 `Idempotency-Key` 재요청 → 자원이 1개
- [ ]  다른 사업장의 `storeId` → `404` (`403` 아님)
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

---

> 상태: `REVIEW` · 담당자: 김민서 · Notion 상세 계약 이관본

## [TWIN-02] 최신 Twin 조회

### 2026-09-22 · 481 / BE-020 진단 집계 소비 보완

사용자가 481 계약 기준 프론트 연결을 승인했다. 원격 481 `745fcaa8`의
`TwinResponses.Diagnostic`에 맞춘 추가 필드이며, 엔드포인트 전체의 REVIEW 상태는 변경하지 않는다.
2026-09-22 분석 오류 후속에서 해당 Financial·Gateway 구현을 재사용했다. 실제 배포 연동 완료와 구분한다.
기존 분석에 두 필드가 없으면 같은 버전의 고정 `input_snapshot`에서만 읽기 시 보완한다.
기준 시점·완료 월·기존 유입/유출 평균이 일치해야 하며, 저장된 분석이나 현재 거래를 변경하지 않는다.
고정 근거가 누락되거나 일치하지 않으면 미확인 상태를 유지한다. Gateway는 순차 배포 중 이전 응답의 필드 누락을 허용한다.

| diagnostic 필드 | 의미 |
| --- | --- |
| monthlyAverageNetCashFlow | 완료된 비교 월의 순현금흐름 평균, 원 정수 또는 null. 두 반올림된 평균을 프론트에서 빼지 않는다. |
| monthlyAverageCashOutByCategory | `{category, monthlyAverage, transactionCount}` 배열 또는 null. 월평균 유출과 같은 완료 월 집합, 서버 정렬 유지. |

필드 누락은 구버전의 집계 미제공이다. 신규 분석에서 null은 계산할 완료 월 없음이다.
과거 분석의 고정 근거를 복구할 수 없는 경우에도 null일 수 있으므로 집계 근거 미확인과 구분해야 한다.
빈 배열과 월평균 유출 0원이 함께 오면 실제 관측 지출 없음이다. UNKNOWN도 표시한다.
비중의 분모는 monthlyAverageCashOut이며 반올림된 분류별 금액을 더해 총액을 대체하지 않는다.
가장 큰 지출의 유입 대비 비중은 monthlyAverageCashIn이 양수일 때만 표시한다.
유입은 매출과 동일하지 않으므로 '관측 유입의 …%'라고 안내한다.
별도 선택 월 비용 집계에는 이 월평균을 재사용하지 않는다.

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Financial |
| 소유 스키마 | `financial` |
| 요구사항 | FR-TWIN-002, FR-TWIN-003, FR-TWIN-008, FR-TWIN-011 |
| 관련 이벤트 | 없음 |

현재 현금 · 반복 수입/지출 · 예정 수입/지출 · 정산 패턴 · 장기 가정을 출처와 함께 반환합니다. 3개월 미만 자료에서는 확정 표현을 쓰지 않습니다.

---

### 1. Request

```
GET /api/v1/businesses/{businessId}/stores/{storeId}/twins/current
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

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| twinVersion | Twin 버전 | number | O | 18 |
| baseDate | 기준 시점 | String | O | `2026-09-05` |
| createdAt | 생성 시각 | String | O | `2026-09-05T10:50:00+09:00` |
| currentCash | 현재 현금(원) | number | O | 10430000 |
| dataRange.from / to / months | 사용 데이터 범위 | String / number | O | `2025-09-01` / 12 |
| confidence.level | 신뢰 수준. `HIGH` \| `MEDIUM` \| `LOW` | String(ENUM) | O | `HIGH` |
| confidence.reason | 신뢰 수준 근거 | String | O | `12개월 계좌·POS 자료 확보` |
| confidence.insufficientAreas | 자료 부족 영역 | Array | O | `[]` |
| recurringOutflows | 반복 지출 패턴 | Array | O | `[{}]` |
| recurringInflows | 반복 수입 패턴 | Array | O | `[{}]` |
| ...[].patternId | 패턴 ID | String | O | `rp_01JC9` |
| ...[].label | 표시 명칭 | String | O | `임대료` |
| ...[].category | 분류. RecurringCategory | String(ENUM) | O | `RENT` |
| ...[].amount | 금액(원) | number | O | 2500000 |
| ...[].source | 값의 출처. `USER_INPUT` \| `FINANCIAL_DATA` \| `AI_INTERPRETED` \| `POLICY` | String(ENUM) | O | `USER_INPUT` |
| ...[].nextExpectedAt | 기준일 **다음** 첫 발생일. 규칙은 REC-01 과 같은 FR-NORM-004(`NextOccurrence`): `MONTHLY` 는 expected_day, `WEEKLY` 는 last_occurred_on + 7k, `BUSINESS_DAY` 는 다음 평일. 주기가 요구하는 입력이 없거나(V41 이전 버전의 WEEKLY) 종료된 패턴은 null. 조회 안내용이며 계산 입력이 아님 | String(date) \| null | O | `2026-09-25` |
| scheduledCashflows | 예정 수입·지출 | Array | O | `[{}]` |
| ...[].scheduledCashflowId | 항목 ID. 단건 `cfe_…`, 월간 회차 `cfe_…:YYYY-MM-DD` | String | O | `cfe_01JB6` |
| ...[].direction | 유입·유출. `IN` \| `OUT` | String(ENUM) | O | `OUT` |
| ...[].category | 분류. 정산 예정은 항상 `UNKNOWN` (BR-004) | String(ENUM) | O | `MATERIAL_COST` |
| ...[].amount | 금액(원) | number \| null | O | 1200000 |
| ...[].expectedAt | 예정 시각 | String | O | `2026-09-10T00:00:00+09:00` |
| ...[].source | 출처. 정산 예정 `POS`, 사용자 예정 `USER` | String | O | `USER` |
| ...[].reconciliationStatus | 정산 상태. `MATCHED` \| `DELAYED` \| `AMOUNT_MISMATCH` \| `PENDING` \| `UNMATCHED` \| `UNKNOWN` | String(ENUM) | O | `UNMATCHED` |
| ...[].displayName | 동결된 거래처 표시명. 사용자 예정의 `counterparty`. 없으면 null | String \| null | O | `○○커피로스터스` |
| ...[].description | 동결된 원본 설명. 사용자 예정은 등록 시 설명, 정산 예정은 `정산 예정 CARD 2026-09-23` 형식. V37 이전 버전은 null | String \| null | O | `9월 원두 발주대금` |
| ...[].paymentChannel | 정산 예정의 결제 채널. `CARD` \| `DELIVERY` \| `EASY_PAY`. 사용자 예정·V40 이전 버전은 null. 화면이 "카드/배달/간편결제 매출 정산" 을 구분하는 데 쓴다 | String(ENUM) \| null | O | `CARD` |
| upcomingEstimatedCashflows | 엔진(자동 기본 예상 또는 승인 예상)이 아는 **기준일 다음 날부터 30일 안의 주요 예정 항목**. 동결된 `futureCash` 에서 날짜순으로 고른다. **표시 전용** — 계산 입력이 아니며 가정 확인의 대체 선택 대상도 아니다. 일별 준비(`readiness.daily`)가 거짓이거나 예상이 없으면 `[]` | Array | O | `[{}]` |
| ...[].date | 예정일(서울) | String(date) | O | `2026-10-20` |
| ...[].direction | 유입·유출. `IN` \| `OUT` | String(ENUM) | O | `OUT` |
| ...[].amount | 엔진 금액(원, 양의 정수). 같은 날·같은 대출 회차의 원금+이자만 한 줄로 합산 | number | O | 1125000 |
| ...[].kind | `LOAN_REPAYMENT`(OUT) \| `CARD_BILL`(OUT, 청구 전 주기 포함) \| `TAX`(OUT) \| `SCHEDULED_EXPENSE`(OUT, 근거 문서 예정 지출) \| `SETTLEMENT`(IN). 매일·매주 추정 매출과 계좌 구매는 넣지 않는다 | String(ENUM) | O | `LOAN_REPAYMENT` |
| ...[].label | 서버가 정한 표시 이름. `대출 상환` · `카드대금` · `세금 납부` · `예정 지출` · `카드·배달 정산 입금` | String | O | `대출 상환` |
| settlementPattern.cardLagDays | 카드 정산 시차(일) | number | O | 2 |
| settlementPattern.deliveryLagDays | 배달 정산 시차(일) | number | O | 3 |
| settlementPattern.averageFeeRate | 평균 수수료율 | number | O | 0.022 |
| assumptions.revenueTrend | 매출 추세 가정. `GROWTH` \| `FLAT` \| `DECLINE` | Object | O | `{}` |
| assumptions.materialCostRate | 재료비율 가정 | Object | O | `{}` |
| assumptions.seasonality | 계절성 가정 | Array | O | `[{}]` |
| versions | 재현성 버전 묶음 | Object | O | `{}` |
| sourceWatermark | 수집 기준 시각 | String | O | `2026-09-04T23:59:59+09:00` |

2026-09-19 S15P21A308-250: 새 Twin의 사용자 예정도 동일 배열에 포함한다. 단건 식별자는
`cfe_`, 월간 회차는 `cfe_:YYYY-MM-DD`이며 가정 확인의 기존 지급 대체 선택에 그대로 사용한다.
`source=USER`, `reconciliationStatus=UNMATCHED`는 사용자 예정의 아직 실적으로 확정되지 않은
상태다. 당일 날짜는 아직 예정인 현금으로 포함한다. 과거 Twin은 변경하지 않는다.

2026-09-23 S15P21A308-492: 예정 항목에 `displayName`·`description`, 반복 패턴에 `label`(동결된
거래처 정규화명)·`nextExpectedAt` 을 추가했다. 넷 모두 화면 표기용이며 `BaselineInput.scheduledCash()`
계산 입력에는 들어가지 않는다. `description` 은 V37 마이그레이션 이후 생성된 Twin 버전에만 있고
이전 버전은 null 로 남는다(backfill 없음). `nextExpectedAt` 은 처음에 월 주기·당일 포함으로 따로 계산했으나, 2026-09-24 에 REC-01 과 같은
규칙(`NextOccurrence` · FR-NORM-004, 기준일 다음부터, 월·주·영업일)으로 통일했다. 주 단위 계산에 쓰는
`last_occurred_on` 을 패턴 스냅숏에 함께 동결한다(V41). 이전 버전의 주 단위 패턴은 null 이다.

2026-09-24 S15P21A308-492: 정산 예정 행에 `paymentChannel` 을 추가했다. Twin 생성 때
`settlement_expectation.payment_channel` 을 복사(V40)하며 사용자 예정과 이전 버전은 null 이다.

2026-09-26 S15P21A308-493: `upcomingEstimatedCashflows` 를 추가했다 (FR-TWIN-020 · FR-TWIN-011).
엔진은 대출 상환·카드대금·보험료·세금·정산 입금을 항목별 `futureCash` 로 이미 알고 30일 그래프(일별 합계)에
반영하지만 항목 목록은 공개 응답에 없었다. 공개 ID 가 없는 항목이라 `cfe_` 계약인 `scheduledCashflows` 와 섞지 않는
별도 배열이다. 동결 스냅샷에서 읽으므로 같은 Twin 버전은 같은 목록이다. 근거 문서의 예정 지출 제목은 스냅샷에
없어 `예정 지출` 로, 세금 고지는 종류가 없어 `세금 납부` 로 표시한다. Gateway 는 날짜·방향·kind 허용 목록·양의 안전
정수 금액을 검증하고, 이 필드가 없는 이전 Financial 응답은 `[]` 로 전달한다.

```json
{
  "twinVersion": 18,
  "baseDate": "2026-09-05",
  "createdAt": "2026-09-05T10:50:00+09:00",
  "currentCash": 10430000,
  "dataRange": { "from": "2025-09-01", "to": "2026-09-04", "months": 12 },
  "confidence": { "level": "HIGH", "reason": "12개월 계좌·POS 자료 확보", "insufficientAreas": [] },
  "recurringOutflows": [
    { "patternId": "rp_01JC9", "label": "임대료", "category": "RENT", "amount": 2500000,
      "frequency": { "type": "MONTHLY", "dayOfMonth": 5 }, "source": "USER_INPUT", "nextExpectedAt": "2026-10-05" }
  ],
  "recurringInflows": [
    { "patternId": "rp_01JD8", "label": "카드 정산", "category": "CARD_SETTLEMENT", "averageAmount": 1467000,
      "frequency": { "type": "BUSINESS_DAY" }, "source": "FINANCIAL_DATA", "nextExpectedAt": null }
  ],
  "scheduledCashflows": [
    { "scheduledCashflowId": "cfe_01JB6", "direction": "OUT", "category": "MATERIAL_COST", "amount": 1200000,
      "expectedAt": "2026-09-10T00:00:00+09:00", "source": "USER", "reconciliationStatus": "UNMATCHED",
      "displayName": "○○커피로스터스", "description": "9월 원두 발주대금", "paymentChannel": null }
  ],
  "upcomingEstimatedCashflows": [
    { "date": "2026-09-08", "direction": "IN", "amount": 1170000, "kind": "SETTLEMENT", "label": "카드·배달 정산 입금" },
    { "date": "2026-09-20", "direction": "OUT", "amount": 1125000, "kind": "LOAN_REPAYMENT", "label": "대출 상환" }
  ],
  "settlementPattern": { "cardLagDays": 2, "deliveryLagDays": 3, "averageFeeRate": 0.022 },
  "assumptions": {
    "revenueTrend": { "type": "FLAT", "monthlyGrowthRate": 0.0, "source": "SYSTEM_ESTIMATED", "userConfirmed": false },
    "materialCostRate": { "value": 0.213, "source": "FINANCIAL_DATA", "userConfirmed": false },
    "seasonality": [{ "month": 1, "revenueRate": -0.2, "source": "USER_INPUT" }]
  },
  "versions": { "classificationVersion": "v3", "patternVersion": "v2", "forecastVersion": "v1", "schemaVersion": "v1" },
  "sourceWatermark": "2026-09-04T23:59:59+09:00"
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 조회 성공 · `ETag` 헤더 포함 |
| 404 | `TWIN_NOT_FOUND` · 아직 생성 전 |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 404,
  "code": "TWIN_NOT_FOUND",
  "message": "아직 데이터가 준비되지 않았습니다.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
GET /stores/{storeId}/twins/current
→ 200

GET /stores/{storeId}/dashboard
→ [DASH-01] 대시보드 조회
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
| 데이터 3개월 미만이면 확정 표현을 쓰지 않고 신뢰 수준을 함께 내린다 | FR-TWIN-008 |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  조회 성공 · `ETag` 헤더 포함 → `200`
- [ ]  아직 생성 전 → `404` `TWIN_NOT_FOUND`
- [ ]  다른 사업장의 `storeId` → `404` (`403` 아님)
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가
- [ ]  금액이 Integer인가, 시각에 offset이 있는가

---

> 상태: `REVIEW` · 담당자: 김민서 · Notion 상세 계약 이관본

## [TWIN-03] 특정 버전 Twin 조회

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Financial |
| 소유 스키마 | `financial` |
| 요구사항 | FR-TWIN-003, FR-TWIN-004 |
| 관련 이벤트 | 없음 |

과거 Simulation이 사용한 Twin 버전을 조회합니다. 결과 재현·비교에 사용합니다.

---

### 1. Request

```
GET /api/v1/businesses/{businessId}/stores/{storeId}/twins/{twinVersion}
```

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `businessId` | 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |
| `storeId` | 매장 ID | String | O | `str_01JAV8Q3M7XKPZ9WY2RTBCDEG` |
| `twinVersion` | Twin 버전 번호 | String | O | `18` |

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
| twinVersion | Twin 버전 | number | O | 18 |
| baseDate | 기준 시점 | String | O | `2026-09-05` |
| createdAt | 생성 시각 | String | O | `2026-09-05T10:50:00+09:00` |
| currentCash | 현재 현금(원) | number | O | 10430000 |
| dataRange.from / to / months | 사용 데이터 범위 | String / number | O | `2025-09-01` / 12 |
| confidence.level | 신뢰 수준. `HIGH` \| `MEDIUM` \| `LOW` | String(ENUM) | O | `HIGH` |
| confidence.reason | 신뢰 수준 근거 | String | O | `12개월 계좌·POS 자료 확보` |
| recurringOutflows | 반복 지출 패턴 | Array | O | `[{}]` |
| recurringInflows | 반복 수입 패턴 | Array | O | `[{}]` |
| scheduledCashflows | 예정 수입·지출 | Array | O | `[{}]` |
| upcomingEstimatedCashflows | 그 버전에 동결된 30일 주요 예정 항목. 형식·규칙은 TWIN-02 와 같다 (표시 전용) | Array | O | `[]` |
| settlementPattern.cardLagDays | 카드 정산 시차(일) | number | O | 2 |
| settlementPattern.deliveryLagDays | 배달 정산 시차(일) | number | O | 3 |
| assumptions.revenueTrend | 매출 추세 가정 | Object | O | `{}` |
| assumptions.materialCostRate | 재료비율 가정 | Object | O | `{}` |
| versions | 재현성 버전 묶음 | Object | O | `{}` |
| sourceWatermark | 수집 기준 시각 | String | O | `2026-09-04T23:59:59+09:00` |

```json
{
  "twinVersion": 17,
  "baseDate": "2026-08-28",
  "createdAt": "2026-08-28T09:10:00+09:00",
  "currentCash": 9880000,
  "dataRange": { "from": "2025-08-01", "to": "2026-08-27", "months": 12 },
  "confidence": { "level": "HIGH", "reason": "12개월 계좌·POS 자료 확보", "insufficientAreas": [] },
  "recurringOutflows": [
    { "patternId": "rp_01JC9", "label": "임대료", "category": "RENT", "amount": 2500000,
      "frequency": { "type": "MONTHLY", "dayOfMonth": 5 }, "source": "USER_INPUT" }
  ],
  "recurringInflows": [
    { "patternId": "rp_01JD8", "label": "카드 정산", "category": "CARD_SETTLEMENT", "averageAmount": 1440000,
      "frequency": { "type": "BUSINESS_DAY" }, "source": "FINANCIAL_DATA" }
  ],
  "scheduledCashflows": [],
  "upcomingEstimatedCashflows": [],
  "settlementPattern": { "cardLagDays": 2, "deliveryLagDays": 3, "averageFeeRate": 0.022 },
  "assumptions": {
    "revenueTrend": { "type": "FLAT", "monthlyGrowthRate": 0.0, "source": "SYSTEM_ESTIMATED", "userConfirmed": false },
    "materialCostRate": { "value": 0.213, "source": "FINANCIAL_DATA", "userConfirmed": false }
  },
  "versions": { "classificationVersion": "v3", "patternVersion": "v2", "forecastVersion": "v1", "schemaVersion": "v1" },
  "sourceWatermark": "2026-08-27T23:59:59+09:00"
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 조회 성공 |
| 404 | `TWIN_VERSION_NOT_FOUND` |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 404,
  "code": "TWIN_VERSION_NOT_FOUND",
  "message": "해당 버전을 찾을 수 없습니다.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
GET /stores/{storeId}/twins/{twinVersion}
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
| 데이터 3개월 미만이면 확정 표현을 쓰지 않고 신뢰 수준을 함께 내린다 | FR-TWIN-008 |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  조회 성공 → `200`
- [ ]  해당 버전을 찾을 수 없습니다. → `404` `TWIN_VERSION_NOT_FOUND`
- [ ]  다른 사업장의 `storeId` → `404` (`403` 아님)
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

---

> 상태: `REVIEW` · 담당자: 김민서 · Notion 상세 계약 이관본

## [TWIN-04] 장기 가정 확인·수정

현재 승인 wire는 [기본 예상 완성 계약](../baseline-completion.md)을 따른다. 아래 legacy alias는
선택적 일치 검증에만 쓰며 baselineAssumptions 없이 보내면422 ASSUMPTION_NOT_CONFIRMED다.
`200`은 새 Twin/가정/Outbox 원자 저장 성공이며 계산 완료가 아니다.

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Financial |
| 소유 스키마 | `financial` |
| 요구사항 | FR-TWIN-009, FR-TWIN-012, BR-009 |
| 관련 이벤트 | 새 Twin과 `FINANCIAL_TWIN_UPDATED` Outbox 원자 저장. 월별 준비가 된 명시적 캡처는 선택 `baselineCalculation={userId,requestId,inputVersion:2}`를 포함하며 비동기 기본 예상 계산을 요청한다. 저장 성공은 계산 완료가 아니다. |

장기 매출 · 원가 가정을 확인하고 수정합니다. 승인한 가정으로만 재실행되며, `userConfirmed`가 false인 값은 계산에 사용하지 않습니다.

---

### 1. Request

```
PUT /api/v1/businesses/{businessId}/stores/{storeId}/twins/current/assumptions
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
| `If-Match` | 낙관적 락. 조회 ETag의 양의 버전 숫자 (따옴표 제외) | String | O | `7` |
| `Idempotency-Key` | 동일 저장 재요청 식별 UUID | String | O | `4e2b8c1a-7f3d-4b21-9c8e-1a2b3c4d5e6f` |
| `Content-Type` | 요청 본문 형식 | String | O | `application/json` |
| `X-Request-Id` | 요청 추적 ID. 없으면 서버 생성 | String | X | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| baselineAssumptions | 전체 승인 세트. [필드 및 검증](../baseline-completion.md#승인-입력-세트) | Object | O | 승인 세트 |
| revenueTrend.type | 선택적 매출 추세 alias. `GROWTH` \| `FLAT` \| `DECLINE` | String(ENUM) | X | `FLAT` |
| revenueTrend.monthlyGrowthRate | 월 성장률 | number | △ (`GROWTH`/`DECLINE`일 때 O) | 0.02 |
| materialCostRate | 재료비율. 0.0~1.0 | number | X | 0.22 |
| seasonality | 월별 계절성 | Array | X | `[{}]` |
| seasonality[].month | 월. 1~12 | number | △ (seasonality 전달 시 O) | 1 |
| seasonality[].revenueRate | 매출 변화율 | number | △ (seasonality 전달 시 O) | -0.2 |
| userConfirmed | 승인 여부. true여야 계산 사용 | boolean | O | true |

```json
{
  "revenueTrend": { "type": "FLAT", "monthlyGrowthRate": 0.0 },
  "materialCostRate": 0.22,
  "seasonality": [{ "month": 1, "revenueRate": -0.2 }, { "month": 2, "revenueRate": -0.15 }],
  "userConfirmed": true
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
| twinVersion | 새로 생성된 Twin 버전 | number | O | 19 |
| assumptions | 저장한 baselineAssumptions 전체 승인 세트 (아래 타입 표기 참조) | Object | O | [승인 세트](../baseline-completion.md#승인-입력-세트) |
| rerunRequired | 재실행 필요 여부 | boolean | O | true |
| affectedScenarioIds | 영향 계획을 열거하지 않음. 영향 없음이 아님 | null | O | null |
| calculation | 저장 당시 PENDING 또는 NOT_REQUESTED와 retryable=false | Object | O | `{status:"PENDING",retryable:false}` |
| readiness | monthly/daily/limitations 입력 준비 상태 | Object | O | [완성 계약](../baseline-completion.md) |

```text
{ twinVersion:19, assumptions:ApprovedBaselineAssumptions,
  rerunRequired:true, affectedScenarioIds:null,
  calculation:{status:PENDING|NOT_REQUESTED,retryable:false},
  readiness:{monthly:boolean,daily:boolean,limitations:string[]} }
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 수정 성공 |
| 400 | `VALIDATION_ERROR` · 비율 범위 초과 |
| 409 | `VERSION_CONFLICT` 또는 같은 키·다른 요청의 `IDEMPOTENCY_KEY_REUSED` |
| 422 | `ASSUMPTION_NOT_CONFIRMED` · 미승인 또는 baselineAssumptions 누락 |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 400,
  "code": "VALIDATION_ERROR",
  "message": "비율 범위 초과",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
PUT /stores/{storeId}/twins/current/assumptions
→ 200
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| `businessId`는 권한 경계, `storeId`는 분석 단위다. 둘 다 검증한다 | 기획서 §77 |
| `If-Match` 불일치는 `409 VERSION_CONFLICT`. 조용히 덮어쓰지 않는다 | [API 공통 규약](../common.md#3-공통-요청-헤더) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  수정 성공 → `200`
- [ ]  비율 범위 초과 → `400` `VALIDATION_ERROR`
- [ ]  오류 조건 → `409` `VERSION_CONFLICT`
- [ ]  `userConfirmed=false`로 계산 요청 → `422` `ASSUMPTION_NOT_CONFIRMED`
- [ ]  다른 사업장의 `storeId` → `404` (`403` 아님)
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

---

> 상태: `REVIEW` · 담당자: 김민서 · Notion 상세 계약 이관본

## [TWIN-05] 기준 미래 조회

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Financial |
| 소유 스키마 | `financial` |
| 요구사항 | FR-TWIN-005, FR-TWIN-006, FR-TWIN-007, FR-TWIN-008, FR-TWIN-012, FR-TWIN-014 · FR-SIM-003 ~ 010, FR-SIM-018 · FR-RES-017 ~ 019 · BR-005 ~ 008, BR-027, BR-028, BR-030 |
| 관련 이벤트 | 없음 |

새 계획 카드를 적용하지 않고 현재 운영·확정 일정·승인 가정을 유지하는 기본 예상을 반환한다. 월별 결과는 기준월 포함 12개월이며 30일 일별 진단은 겹치는 별도 조회 구간이다. 모든 시나리오는 같은 기준 시점·초기 잔액·Twin 버전의 기본 예상과 비교한다. 월별 화면은 include=monthly로 조회할 수 있고 30일 차트 표시를 강제하지 않는다.

> **월별 전망의 소유 — Financial (2026-09-15, S15P21A308-258 / BE-018, `OQ-031` RESOLVED).**
> `monthly[]`의 전망 숫자는 Financial이 만들어 `FIN-I01` Snapshot으로 넘긴다. Simulation은
> 그 위에서 카드 효과와 위험만 판정한다 — `TWIN-05`와 `SIM-02`가 같은 달을 각자 계산하면
> 두 화면의 값이 어긋나 NFR-002와 충돌하기 때문이다.
>
> **현재 낼 수 있는 것은 `monthToDate`(기준월 실제 누적)뿐이다.** `monthly[].revenue` 12칸은
> 앞으로의 12개월이라 실적이 아니라 전망이고, 전망 규칙(추세·계절성)은 FR-TWIN-012 ·
> **BE-020** 업무다. 그 전까지는 0이나 추정으로 채우지 않고 사유를 `limitations`에 적는다.

`monthly`의 12칸은 `baseMonth`부터의 **캘린더 월**이며 일별 30일 뒤에 이어 붙이지 않는다. `baseMonth`는 `baseDate`가 속한 연월이고 `baseDate=2026-09-05`이면 `2026-09~2027-08`이다. 기준월 칸은 `currentMonthBasis.actualThrough` 이전의 당월 실제 누적과 그 이후 잔여 예상의 합이며 같은 흐름을 두 번 세지 않는다. 각 칸의 `endingBalance`는 다음 칸의 시작 잔액이 되고, 반복 흐름은 `dayOfMonth`·`invalidDayPolicy`·효력 구간으로 12개월에 전개한다. `dailyRisk`와 `monthlyRisk`는 해상도가 다른 별도 지표이므로 합치거나 서로 덮어쓰지 않는다.

---

### 1. Request

```
GET /api/v1/businesses/{businessId}/stores/{storeId}/baseline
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

`/api/v1/businesses/biz_01JAV8/stores/str_01JAV8/baseline?twinVersion=18&include=daily,monthly`

| key | 설명 | 타입 | 기본값 | 필수 | 예시 |
| --- | --- | --- | --- | --- | --- |
| twinVersion | 기준 Twin 버전 | number | 최신 확정 | X | 18 |
| include | 포함 구간. `daily` \| `monthly` | String | 둘 다 | X | `daily,monthly` |

---

### 2. Response — 200 OK

#### Header

| key | 설명 | 예시 |
| --- | --- | --- |
| `X-Request-Id` | 요청 추적 ID | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| baselineId | 기준 미래 ID | String | O | `bsl_01JF9` |
| twinVersion | 기준 Twin 버전 | number | O | 18 |
| baseDate | 계산 기준일 | String | O | `2026-09-05` |
| baseMonth | 12개월 월별 결과의 첫 달. `baseDate`가 속한 연월 | String | O | `2026-09` |
| engineVersion | 계산 엔진 버전 | String | O | `sim-1.2.0` |
| minimumReserveAmount | 계산 접수 시 서버가 확인해 고정한 최소 유지 잔액(원) | number | O | 3000000 |
| summary.endingBalance | 12개월 기간 말 예상 잔액(원) | number | O | 8120000 |
| dailyRisk | 30일 일별 위험 지표. SIM-03의 기본 예상 결과와 같은 구조 | Object | O | `{}` |
| dailyRisk.riskBasis | `from=baseDate`, `to=baseDate+29일`, `resolution=DAILY`, `limitations` | Object | O | `{}` |
| dailyRisk.firstCashGapAt / firstReserveBreachAt | 일별 Cash Gap·최소 유지 잔액 위반 최초일. 미발생 시 null | String / String | X | `null / 2026-09-24` |
| dailyRisk.minimumBalance / minimumBalanceAt | 30일 최저 종료 잔액과 가장 이른 발생일 | number / String | O | `2410000 / 2026-09-25` |
| dailyRisk.maximumShortfall | `max(0, -minimumBalance)` | number | O | 0 |
| dailyRisk.minimumReserveMargin | `minimumBalance - minimumReserveAmount` | number | O | -590000 |
| dailyRisk.cashGapRecoveryAt / reserveRecoveryAt | 0원 이상·최소 유지 잔액 이상 회복일. 미발생·미회복 시 각각 null | String / String | X | `null / 2026-09-29` |
| monthlyRisk | 12개월 월말 위험·월별 보유 목표 지표. 일별 위험과 합치지 않음 | Object | O | `{}` |
| monthlyRisk.riskBasis | `from=baseMonth`, 12개월 `to`, `resolution=MONTHLY`, `limitations` | Object | O | `{}` |
| monthlyRisk.minimumMonthEndBalance / minimumMonthEndBalanceMonth | 최저 월말 잔액과 월 | number / String | O | `4200000 / 2027-01` |
| monthlyRisk.firstCashGapMonth / firstReserveBreachMonth | 월말 잔액이 0원 미만·`minimumReserveAmount` 미만인 가장 이른 월. 미발생 시 null | String / String | X | `null / 2027-01` |
| monthlyRisk.reserveBreachMonthCount | 최소 유지 잔액 미만 월 수 | number | O | 1 |
| monthlyRisk.maximumMonthEndShortfall | `max(0, -minimumMonthEndBalance)` | number | O | 0 |
| monthlyRisk.minimumGoalMargin | `min(월말 잔액 - 해당 월 목표)`. **기본 예상은 OperatingPolicy가 없어 월별 목표가 없으므로 null이다.** 0원으로 채우지 않는다 | number\|null | X | `null` |
| monthlyRisk.cashGapRecoveryMonth / reserveRecoveryMonth | 0원 이상·최소 유지 잔액 이상 회복 월. 미발생·미회복 시 각각 null | String / String | X | `null / 2027-02` |
| currentMonthBasis | 기준월 칸의 실제 누적과 잔여 예상 분리. month, monthStartBalance, actualThrough, actualCashIn/Out, expectedCashIn/Out | Object | O | 아래 예시 |
| daily | 기준일부터 30일 일별 진단. include에 daily가 있을 때 반환 | Array | 조건부 | `[{}]` |
| daily[].date | 날짜 | String | O | `2026-09-05` |
| daily[].startingBalance | 시작 잔액(원) | number | O | 10430000 |
| daily[].cashIn | 유입(원) | number | O | 1467000 |
| daily[].cashOut | 유출(원) | number | O | 2500000 |
| daily[].endingBalance | 종료 잔액(원) | number | O | 9397000 |
| daily[].confidence | 신뢰 수준. `HIGH` \| `MEDIUM` \| `LOW` | String(ENUM) | O | `HIGH` |
| costComponents | 비용 분모 구성 목록. componentId, label, includedInOperatingExpenseBasis | array | O | 아래 예시 |
| baselineOperatingExpenseMonthly | 월별 비용 분모. month, amount, componentIds, excludedComponentIds, dataStatus | array | O | 12개월; 미확정 amount=null/INCOMPLETE |
| monthly | 기준월 포함 12개월. include에 monthly가 있을 때 반환 | Array | 조건부 | `[{}]` |
| monthly[].month | 연월. baseDate=2026-09-05이면 2026-09부터 | String | O | `2026-09` |
| monthly[].revenue | 예상 매출(원) | number | O | 21500000 |
| monthly[].cost | 발생 기준 예상 비용(원). 현금 유출과 구분하며 세부 구성은 계산 보완 계약 참조 | number | O | 19800000 |
| monthly[].cashIn | 정산 일정 반영 현금 유입(원) | number | O | 21500000 |
| monthly[].cashOut | 지급 일정 반영 현금 유출(원) | number | O | 19800000 |
| monthly[].netCashFlow | cashIn-cashOut. revenue-cost로 대체하지 않음 | number | O | 1700000 |
| monthly[].endingBalance | 월말 잔액(원). 다음 칸의 시작 잔액과 같다 | number | O | 9820000 |
| monthly[].confidence | 해당 월의 신뢰 수준. `HIGH` \| `MEDIUM` \| `LOW`. 자료가 부족한 월을 확정값으로 표시하지 않는다 | String(ENUM) | O | `MEDIUM` |
| monthly[].assumptions | 적용 가정 | Array | O | `["매출 추세 FLAT"]` |
| notice | 예상과 관측값·계산 한계 안내 | String | O | `기준월 포함 12개월의 가정 기반 시뮬레이션입니다.` |

```json
{
  "baselineId": "bsl_01JF9",
  "twinVersion": 18,
  "baseDate": "2026-09-05",
  "baseMonth": "2026-09",
  "engineVersion": "sim-1.2.0",
  "minimumReserveAmount": 3000000,
  "summary": {
    "endingBalance": 8120000
  },
  "dailyRisk": {
    "riskBasis": { "from": "2026-09-05", "to": "2026-10-04", "resolution": "DAILY", "limitations": [] },
    "firstCashGapAt": null,
    "firstReserveBreachAt": "2026-09-24",
    "minimumBalance": 2410000,
    "minimumBalanceAt": "2026-09-25",
    "maximumShortfall": 0,
    "minimumReserveMargin": -590000,
    "cashGapRecoveryAt": null,
    "reserveRecoveryAt": "2026-09-29"
  },
  "monthlyRisk": {
    "riskBasis": { "from": "2026-09", "to": "2027-08", "resolution": "MONTHLY", "limitations": ["월말 자료만으로 월중 위험을 판정하지 않습니다."] },
    "minimumMonthEndBalance": 4200000,
    "minimumMonthEndBalanceMonth": "2027-01",
    "firstCashGapMonth": null,
    "firstReserveBreachMonth": "2027-01",
    "reserveBreachMonthCount": 1,
    "maximumMonthEndShortfall": 0,
    "minimumGoalMargin": null,
    "cashGapRecoveryMonth": null,
    "reserveRecoveryMonth": "2027-02"
  },
  "currentMonthBasis": {
    "month": "2026-09",
    "monthStartBalance": 8120000,
    "actualThrough": "2026-09-04T23:59:59+09:00",
    "actualCashIn": 2600000,
    "actualCashOut": 1900000,
    "expectedCashIn": 18900000,
    "expectedCashOut": 17900000
  },
  "daily": [
    {
      "date": "2026-09-05",
      "startingBalance": 10430000,
      "cashIn": 1467000,
      "cashOut": 2500000,
      "endingBalance": 9397000,
      "confidence": "HIGH"
    }
  ],
  "monthly": [
    {
      "month": "2026-09",
      "revenue": 21500000,
      "cost": 19800000,
      "cashIn": 21500000,
      "cashOut": 19800000,
      "netCashFlow": 1700000,
      "endingBalance": 9820000,
      "confidence": "MEDIUM",
      "assumptions": [
        "매출 추세 FLAT",
        "재료비율 22%"
      ]
    }
  ],
  "notice": "기준월 포함 12개월의 가정 기반 시뮬레이션입니다. 기준월은 실제 누적과 잔여 예상을 결합하며 예측 정확도를 보장하지 않습니다.",
  "costComponents": [
    {
      "componentId": "cost_operating_confirmed",
      "label": "확인된 반복 운영비",
      "includedInOperatingExpenseBasis": true
    }
  ],
  "baselineOperatingExpenseMonthly": [
    {
      "month": "2026-09",
      "amount": 19800000,
      "componentIds": [
        "cost_operating_confirmed"
      ],
      "excludedComponentIds": [],
      "dataStatus": "AVAILABLE"
    }
  ]
}
```

> `dailyRisk.firstCashGapAt`은 null인데 `dailyRisk.firstReserveBreachAt`만 있는 경우가 자주 발생합니다. 잔액이 양수인데 "Cash Gap"으로 표시하면 안 됩니다.
>

예시는 일별/월별/비용 분모 배열의 첫 항목만 발췌했다. 여기서는 cost 전체가 확인된 반복 운영비여서 비용 분모와 같지만, 실제로는 포함/제외 구성 항목을 합산한다. baselineOperatingExpenseMonthly.amount를 은행 출금 합계나 카드 적용 후 비용으로 대체하지 않는다. 실제 daily는 `baseDate`부터 30개, monthly는 2026-09~2027-08의 12개다. `dailyRisk`와 `monthlyRisk`는 서로 다른 평가 범위이며 일별 `minimumReserveMargin`을 월별 목표 `minimumGoalMargin`으로 표시하지 않는다. 예시의 revenue와 cashIn, cost와 cashOut이 같은 것은 같은 기간 발생·정산을 가정했기 때문이며 일반 등식이 아니다. 기준월 실제 누적은 월초 잔액에, 잔여 예상은 기준 시점 잔액에 연결하여 이중 합산하지 않는다.

`baseDate`와 `baseMonth`는 계산에 실제 사용한 기준값이다. 조회 시각이나 서버 현재 시각으로 바꾸지 않는다. Seed·MOCK에서도 호출자가 선택하지 않은 기준월 정책을 이 API가 새로 정하지 않으며, 생성된 Baseline Snapshot의 기준값을 그대로 반환한다.

위험 지표의 해상도·평가 구간, 판정 불가와 미발생은 [보완 계약](../financial-calculation.md#5-위험-지표의-해상도)을 따른다. 원장이 없는 해상도는 `limitations`와 가용 상태로 표시하고 월말 값으로 월중 최저 잔액이나 정확한 부족일을 만들어내지 않는다.

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 조회 성공 |
| 404 | `BASELINE_NOT_READY` · Twin 미생성 |
| 422 | `INSUFFICIENT_DATA_PERIOD` · 데이터가 전혀 없는 경우만. 3개월 미만이면 결과를 생성하고 `confidence: LOW`로 표시 |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 404,
  "code": "BASELINE_NOT_READY",
  "message": "기준 미래가 아직 준비되지 않았습니다.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
GET /stores/{storeId}/baseline
→ 200
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 금액은 원 단위 Integer. 실수형으로 내리지 않는다 | FR-NORM-003, [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| `businessId`는 권한 경계, `storeId`는 분석 단위다. 둘 다 검증한다 | 기획서 §77 |
| 타 사업장 자원은 `403`이 아니라 `404`로 처리한다 | [API 공통 규약](../common.md#2-인증--권한) |
| Cash Gap(잔액 < 0)과 Reserve Breach(최소 유지 잔액 미만)를 분리해 내린다 | [API 공통 규약](../common.md#11-구현-시-반드시-지킬-것) |
| 30일 `minimumReserveMargin`과 월별 목표 `minimumGoalMargin`을 `safetyMargin` 하나로 합치지 않는다 | FR-SIM-009, BR-007~008 |
| 데이터 3개월 미만이면 확정 표현을 쓰지 않고 신뢰 수준을 함께 내린다 | FR-TWIN-008 |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  조회 성공 → `200`
- [ ]  Twin 미생성 → `404` `BASELINE_NOT_READY`
- [ ]  데이터가 전혀 없는 경우만. 3개월 미만이면 결과를 생성하고 `confidence: LOW`로 표시 → `422` `INSUFFICIENT_DATA_PERIOD`
- [ ]  다른 사업장의 `storeId` → `404` (`403` 아님)
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가
- [ ]  금액이 Integer인가, 시각에 offset이 있는가
- [ ]  `daily`의 각 행이 `startingBalance + cashIn - cashOut = endingBalance`를 만족하고 다음 행의 시작 잔액으로 이어지는가
- [ ]  `monthly`가 `baseMonth`부터 연속된 12개이며, 기준월 실제 누적과 잔여 예상을 중복 합산하지 않는가
- [ ]  같은 `twinVersion`·`baseDate`·`engineVersion`의 반복 조회 결과와 SIM-02 `baselineMonthly`가 원 단위까지 일치하는가
- [ ]  `dailyRisk`가 `baseDate`부터 30개 일별 행으로 독립 검증되고 SIM-03 기본 예상의 같은 기준과 원 단위까지 일치하는가
- [ ]  Cash Gap·Reserve Breach·최저 잔액·두 회복 시점이 원래 계산 해상도를 유지하고 월말 값으로 덮어쓰이지 않는가
- [ ]  일별 `minimumReserveMargin`과 월별 `minimumGoalMargin`이 이름·평가 범위·계산식으로 분리되는가

---

> 상태: `REVIEW` · 담당자: 김민서 · Notion 상세 계약 이관본

## [TWIN-06] 장기 매출 자료 입력 (Stretch)

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Financial |
| 소유 스키마 | `financial` |
| 요구사항 | FR-DATA-018 (Stretch), FR-TWIN-012 (Stretch) |
| 관련 이벤트 | 없음 |

3~5년 연도별 매출 또는 부가가치세 신고 자료를 보조 입력으로 등록합니다. 장기 추세를 가정에 반영하기 위한 것이며, 입력하지 않아도 핵심 흐름은 차단되지 않습니다.

---

### 1. Request

```
POST /api/v1/businesses/{businessId}/stores/{storeId}/long-term-records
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
| recordType | 자료 종류. `ANNUAL_REVENUE` \| `VAT_RETURN` | String(ENUM) | O | `ANNUAL_REVENUE` |
| records | 연도별 자료 목록 (최대 5건) | Array | O | `[{}]` |
| records[].year | 연도. 2019~2026 | number | O | 2024 |
| records[].revenue | 연 매출(원) | number | O | 248000000 |
| records[].source | 자료 출처. `USER_INPUT` \| `VAT_DOCUMENT` | String(ENUM) | X | `VAT_DOCUMENT` |

```json
{
  "recordType": "ANNUAL_REVENUE",
  "records": [
    { "year": 2024, "revenue": 248000000, "source": "VAT_DOCUMENT" },
    { "year": 2025, "revenue": 263000000, "source": "VAT_DOCUMENT" }
  ]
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
| storeId | 대상 매장 | String | O | `str_01JAV8Q3M7XKPZ9WY2RTBCDEG` |
| recordType | 자료 종류. `ANNUAL_REVENUE` \| `VAT_RETURN` | String(ENUM) | O | `ANNUAL_REVENUE` |
| savedCount | 저장된 연도 수 | number | O | 2 |
| derivedTrend.type | 자료에서 도출한 추세. `GROWTH` \| `FLAT` \| `DECLINE` | String(ENUM) | O | `GROWTH` |
| derivedTrend.monthlyGrowthRate | 월 환산 성장률 | number | O | 0.005 |
| derivedTrend.userConfirmed | 사용자 승인 여부. `false`면 계산에 쓰지 않음 | boolean | O | false |
| appliedFrom | 반영 시점. `NEXT_TWIN_BUILD` | String(ENUM) | O | `NEXT_TWIN_BUILD` |

```json
{
  "storeId": "str_01JAV8Q3M7XKPZ9WY2RTBCDEG",
  "recordType": "ANNUAL_REVENUE",
  "savedCount": 2,
  "derivedTrend": { "type": "GROWTH", "monthlyGrowthRate": 0.005, "userConfirmed": false },
  "appliedFrom": "NEXT_TWIN_BUILD"
}
```

> 도출한 추세는 `userConfirmed: false` 상태로 저장된다. `TWIN-04`에서 사용자가 승인해야 계산에 쓰인다 (BR-009).
>

---

### 3. Response — 200 OK (중복 요청)

동일 `Idempotency-Key`로 다시 요청하면 **새 자원을 만들지 않고 기존 것을 반환**한다 ([API 공통 규약](../common.md#9-비동기-처리-202--job-폴링)).

Body 구조는 `201 Created`과 같다. 상태 값만 조회 시점의 실제 상태다.

---

### 4. Status

| status | response content |
| --- | --- |
| 201 | 저장 성공 |
| 400 | `VALIDATION_ERROR` · 연도 중복, 매출 음수 |
| 404 | `RESOURCE_NOT_FOUND` · 매장이 없거나 타 사업장 매장 |
| 422 | `INSUFFICIENT_DATA_PERIOD` · 2개 연도 미만이면 추세를 도출하지 않음 |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 400,
  "code": "VALIDATION_ERROR",
  "message": "연도 중복, 매출 음수",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 5. 이후 흐름

```
POST /stores/{storeId}/long-term-records
→ 201
```

---

### 6. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| `businessId`는 권한 경계, `storeId`는 분석 단위다. 둘 다 검증한다 | 기획서 §77 |
| 타 사업장 자원은 `403`이 아니라 `404`로 처리한다 | [API 공통 규약](../common.md#2-인증--권한) |
| 동일 `Idempotency-Key` 재요청은 새 자원을 만들지 않는다 | [API 공통 규약](../common.md#9-비동기-처리-202--job-폴링) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 7. 검증 항목

- [ ]  저장 성공 → `201`
- [ ]  연도 중복, 매출 음수 → `400` `VALIDATION_ERROR`
- [ ]  매장이 없거나 타 사업장 매장 → `404` `RESOURCE_NOT_FOUND`
- [ ]  2개 연도 미만이면 추세를 도출하지 않음 → `422` `INSUFFICIENT_DATA_PERIOD`
- [ ]  `Location` 헤더가 있는가
- [ ]  동일 `Idempotency-Key` 재요청 → 자원이 1개
- [ ]  다른 사업장의 `storeId` → `404` (`403` 아님)
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

## v6 나비효과 분모 제공

TWIN 기본 예상/조회 응답의 `costComponents`와 월별 운영비 집계는 나비효과 rateBasis를 해결하는 기준이다. `baselineOperatingExpenseMonthly[{month,amount,componentIds,excludedComponentIds,dataStatus}]`를 제공하고 dataStatus는 AVAILABLE/INCOMPLETE이다. 운영비 구성에서 장비·대출 원금·세금 납부·이체·신규 카드 비용은 제외한다. 기준을 모르면 amount=null/INCOMPLETE이며 0으로 대체하지 않는다. 12개월의 기본 예상 매출은 보유 목표와 매출 효과의 분모다. 비용 구성·버전은 [계산 계약](../financial-calculation.md)과 [v6 제품 기준](../../PROTOTYPE_V6_ALIGNMENT.md)을 따른다.

## [TWIN-07] 동결 월별 현금 근거 조회

| 항목 | 내용 |
| --- | --- |
| Method / Path | `GET /businesses/{businessId}/stores/{storeId}/twins/{twinVersion}/months/{month}` (`/api/v1` 아래) |
| 인증·범위 | 기존 Gateway 사용자 인증과 사업장·매장 권한. Financial FIN-I29로 신뢰 헤더 전달 |
| 요구사항 | FR-TWIN-004·008·016·022, NFR-006·007, BR-001 |
| 상태 | `REVIEW` — 2026-09-17 사용자 승인 범위에서 구현, 팀 READY 승격 아님 |

`twinVersion`은 양의 공개 Twin 버전 번호, `month`는 `YYYY-MM`이다.
`direction=ALL|IN|OUT`(기본 ALL), `page`는 1부터(기본 1), `size`는 1~100(기본 20)이다.
잘못된 값은 400 VALIDATION_ERROR, 다른 범위 또는 없는 버전은 404 TWIN_VERSION_NOT_FOUND다.
응답은 `Cache-Control: no-store`의 읽기 전용 200이고 본문은 다음과 같다.

```json
{
  "twinVersion": 18, "month": "2026-09", "asOf": "2026-09-16T00:00:00Z",
  "dataStatus": "INCOMPLETE",
  "summary": {"cashIn": 3000, "cashOut": 1000, "netCashFlow": 2000, "transactionCount": 2},
  "page": 1, "size": 20, "totalElements": 2, "totalPages": 1,
  "items": [
    {"id": "cfe_01JAV8Q3M7XKPZ9WY2RTBCDEFG", "date": "2026-09-15", "direction": "IN", "amount": 3000, "category": "OTHER", "displayName": "김철수"},
    {"id": null, "date": "2026-09-14", "direction": "OUT", "amount": 1000, "category": "RENT", "displayName": null}
  ]
}
```

summary는 선택 월 전체이고 방향 필터는 `totalElements`와 `items`에만 적용된다. `id`와
`displayName`은 새 버전에서 캡처한 공개 ID/원래 거래처명이다. 본인 사업장 권한 검증 후 제공한다.
이전에 마스킹한 이름은 그대로 보존하고, 구버전의 필드 누락 또는 원천 누락은 `null`이다.
기존 분석에 없는 원명을 현재 원장으로 대체하지 않으며 원명 표시는 새 분석부터 적용한다.
현재 TX-01을 다시 조회하여 과거 거래·표시명을 보충하거나 내부 PK를 노출하지 않는다.
`INCOMPLETE`와 0건은 해당 월 자료가 완전하다는 보증이 아니다. 읽기 전용 근거 화면에서
분류 수정·현재 거래 링크를 제공하지 않는다. 합계·원천 cutoff·정렬은 [FIN-I29](../internal/twin-public.md#fin-i29-동결-월별-상세-2026-09-17-구현-팀-review-유지)를 따른다.

## [TWIN-08] 동결 기본 예상 계산 재시도

`POST /api/v1/businesses/{businessId}/stores/{storeId}/baseline/retry`

인증과 사업장/매장 권한이 필수이며 body는 `{ "twinVersion": 18 }`만 허용한다.
Gateway가 검증한 내부 scope와 버전을 SIM-I07에 보내고, 응답 scope/version을 검증한 뒤
`200 { "status": "PENDING", "retryable": false }`처럼 현재 계산 상태만 반환한다.
최소 유지 잔액은 최초 승인 캡처를 사용하며 클라이언트나 재시도 시점 Auth 값으로 바꾸지 않는다.
반환 상태는 NOT_REQUESTED/PENDING/RUNNING/SUCCEEDED/FAILED이고 새 계산 성공을 보장하지 않는다.

400은 body/정수/추가 필드 검증 실패, 401은 미인증, 404는 권한 없는 scope,
409 TWIN_NOT_READY는 없는·불완전한 입력 또는 동결 불일치, 503은 하류 일시 장애다.
FAILED만 재큐잉하며 이미 PENDING/RUNNING/SUCCEEDED면 저장된 현재 상태를 반환한다.
호출 후 요청 당시 scope와 버전으로 TWIN-05를 조회한다. 조회는 no-store이며 GET으로 재시도하지 않는다.
지연·폴링 중단·과거 결과와 현재 설정의 구분은 [공개 완성 계약](../baseline-completion.md#공개-gateway-저장조회재시도-task-4)을 따른다.


2026-09-22 사용자 승인: TWIN_BUILD worker는 명시적 분석 요청에서 반복 후보 탐지와 일반 거래 분류를 수행한 뒤 분석 버전을 생성한다. 수집 Job은 AI 처리를 실행하지 않는다. 미확인 후보만으로 접수/재시도를 차단하지 않는다.
