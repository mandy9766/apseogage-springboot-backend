# 백테스트 API

예측 거리별 검증 범위·단순 기준 방법·표본 수는 [계산 API 보완 계약](../financial-calculation.md#7-백테스트-응답-보완)을 따른다. 9개월 학습→3개월 평가 결과는 12개월 전망 정확도나 실제 점포 전체의 성능을 입증하지 않는다.

> ID 접두사: `BT` · 등록 2건 · 기준 버전: v1.5

9개월 입력·3개월 검증 백테스트 계약을 관리한다. 공통 인증·오류·날짜·금액 규칙은 [API 공통 규약](../common.md)을 따른다.

| ID | API 이름 | Method | Path | 상태 | 담당자 |
| --- | --- | --- | --- | --- | --- |
| `BT-01` | 백테스트 실행 | `POST` | `/businesses/{businessId}/stores/{storeId}/backtests` | `REVIEW` | 최태선 |
| `BT-02` | 백테스트 결과 조회 | `GET` | `/businesses/{businessId}/stores/{storeId}/backtests/{backtestId}` | `REVIEW` | 최태선 |

## 상세 명세

> 상태: `REVIEW` · 담당자: 최태선 · Notion 상세 계약 이관본

## [BT-01] 백테스트 실행

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Simulation |
| 소유 스키마 | `simulation` |
| 요구사항 | FR-BT-004, FR-BT-007, FR-JOB-001, FR-JOB-003, FR-JOB-006, FR-JOB-007, NFR-001, NFR-004, NFR-020, BR-020, BR-023, BR-030 |
| 관련 이벤트 | `SIMULATION_JOB_REQUESTED` (`jobType=BACKTEST`) |

고정된 데이터 버전과 평가 기준 월을 사용해 직전 9개월로 이후 3개월을 예측하는 검증을 비동기 Job으로 접수합니다. 학습·검증 구간은 분리하고 실행 시점의 오늘 날짜를 기본값으로 사용하지 않습니다.

> **1차 구현 범위(QA-009)**: `datasetType=SEED`와 `evaluationBaseMonth=2026-06`만 지원하며 **내부 엔드포인트까지** 구현합니다. 아래 공개 경로는 Gateway 프록시 신설 전까지 서빙되지 않습니다 — SIM-02·SIM-03과 같은 상태입니다. `BUSINESS_HISTORY`는 과거 실적 공급자(BE-020)가 없어 제외하며 병합 후 재개합니다.

---

### 1. Request

```
POST /api/v1/businesses/{businessId}/stores/{storeId}/backtests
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

| key | 설명 | 타입 | 기본값 | 필수 | 예시 |
| --- | --- | --- | --- | --- | --- |
| datasetType | 데이터 유형. 실제 사업장 이력 `BUSINESS_HISTORY` \| 합성 Seed `SEED`. **1차 구현은 `SEED`만 지원하며 `BUSINESS_HISTORY`는 `400 VALIDATION_ERROR`** | String(ENUM) | 없음 | O | `SEED` |
| twinVersion | 평가에 사용할 고정 Financial Twin 버전 번호. 문자열이 아닌 **정수**다 (OQ-014 `RESOLVED` — FIN-I01·이벤트 계약과 같은 도메인) | Number | 없음 | O | `1` |
| seedVersion | 합성 Seed 버전. `datasetType=SEED`일 때 필수이며 실제 이력이면 null 또는 생략 | String | 없음 | △ | `1.0.0` |
| evaluationBaseMonth | 검증 구간의 첫 월. `YYYY-MM`. **1차 구현은 `2026-06` 고정** — Fixture가 12개월을 완주하는 유일한 후보다 | String | 없음 | O | `2026-06` |

```json
{
  "datasetType": "SEED",
  "twinVersion": 1,
  "seedVersion": "1.0.0",
  "evaluationBaseMonth": "2026-06"
}
```

MVP의 `trainMonths=9`, `testMonths=3`은 서버 계약으로 고정하며 Request 필드로 받지 않습니다. `evaluationBaseMonth=2026-06`이면 학습 구간은 `2025-09-01~2026-05-31`, 검증 구간은 `2026-06-01~2026-08-31`입니다. 미지원 필드나 다른 기간 조합은 `400 VALIDATION_ERROR`로 거부합니다.

---

### 2. Response — 202 Accepted

#### Header

| key | 설명 | 예시 |
| --- | --- | --- |
| `Location` | Job 상태 조회 URL | `/api/v1/businesses/biz_01JAV8Q3M7XKPZ9WY2RTBCDEF/jobs/job_01JS1` |
| `X-Request-Id` | 요청 추적 ID | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| jobId | Job ID | String | O | `job_01JS1` |
| type | 작업 유형. `BACKTEST` | String(ENUM) | O | `BACKTEST` |
| status | Job 상태. `QUEUED` | String(ENUM) | O | `QUEUED` |
| twinVersion | 접수 시 고정한 Twin 버전 번호. [Simulation Job 상세 계약](../simulation-job-contract.md)이 접수 응답 필수로 선언한다 | Number | O | `1` |
| acceptedAt | 영속 접수 완료 시각 | String | O | `2026-09-09T15:00:00+09:00` |
| reused | 기존 canonical Job 재사용 여부. 최초 접수는 false | boolean | O | false |

```json
{
  "jobId": "job_01JS1",
  "type": "BACKTEST",
  "status": "QUEUED",
  "twinVersion": 1,
  "acceptedAt": "2026-09-09T15:00:00+09:00",
  "reused": false
}
```

---

### 3. Response — 200 OK (중복 요청)

동일 `Idempotency-Key`·동일 본문은 새 자원을 만들지 않고 기존 canonical Job을 반환합니다. 같은 키·다른 본문은 `409 IDEMPOTENCY_KEY_REUSED`입니다. 키가 달라도 `(businessId, operationScope=BACKTEST, requestHash)`가 같은 `QUEUED`·`RUNNING` Job이면 기존 Job에 수렴합니다 ([Simulation Job 상세 계약](../simulation-job-contract.md#키가-다른-실행-중-중복-요청)).

Body 구조는 `202 Accepted`와 같고 `reused=true`이며, 상태 값은 조회 시점의 실제 상태입니다.

---

### 4. Status

| status | response content |
| --- | --- |
| 200 | 동일 요청 또는 실행 중 동일 요청 재사용 |
| 202 | 접수 성공 |
| 400 | `VALIDATION_ERROR` · `datasetType`, `evaluationBaseMonth`, 고정 기간 계약 또는 조건부 필드 오류. 1차 구현 범위 밖인 `BUSINESS_HISTORY`도 여기로 거부 |
| 404 | `RESOURCE_NOT_FOUND` · 사업장·매장·Twin·Seed 버전이 없거나 타 사업장 자원 |
| 409 | `IDEMPOTENCY_KEY_REUSED` · 같은 키에 다른 본문 |
| 422 | `INSUFFICIENT_DATA_PERIOD` · 12개월 미만. `details`에 보유 개월 수. **Job·Outbox를 만들지 않고 거부한다** |
| 503 | `SIMULATION_INTAKE_UNAVAILABLE` · Simulation 접수 commit을 확인하지 못함. 같은 키·본문으로 재요청 |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 422,
  "code": "INSUFFICIENT_DATA_PERIOD",
  "message": "분석에 필요한 데이터가 부족합니다.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 5. 이후 흐름

```
POST /stores/{storeId}/backtests
→ 202 { jobId }
   Location: .../jobs/{jobId}

GET .../jobs/{jobId}
→ 200 { status: "RUNNING", phase: "CALCULATING", unit: "PERIOD", processedCount: 1, totalCount: 3 }
← 2초 간격

GET .../jobs/{jobId}
→ 200 { status: "SUCCEEDED", resultRef }

GET /jobs/{jobId}
→ [JOB-01] Job 상태 조회

GET /stores/{storeId}/backtests/{backtestId}
→ [BT-02] 백테스트 결과 조회
```

권한이 확인된 영속 접수 Job이 아직 실행되지 않았으면 `QUEUED`를 반환한다. 영속 접수 기록이 없는 ID나 접근할 수 없는 Job은 `404`로 처리한다 (FR-JOB-004, [API 공통 규약](../common.md#9-비동기-처리-202--job-폴링)).

---

### 6. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| `businessId`는 권한 경계, `storeId`는 분석 단위다. 둘 다 검증한다 | 기획서 §77 |
| `operationScope=BACKTEST`는 서버가 `jobType`에서 결정한다. 클라이언트 값을 신뢰하지 않는다 | [Simulation Job 상세 계약](../simulation-job-contract.md) |
| 동일 요청과 키가 다른 실행 중 중복 요청은 하나의 영속 canonical Job으로 수렴한다 | FR-JOB-006, [Simulation Job 상세 계약](../simulation-job-contract.md) |
| 이벤트 발행은 Outbox를 거친다. `KafkaTemplate`을 직접 부르지 않는다 | NFR-020 |
| 실행 중 데이터가 갱신돼도 요청의 고정 `twinVersion`·`seedVersion`으로 완료한다 | NFR-001, NFR-004 |
| 학습 종료 이후 데이터가 Feature·모델 선택·가정에 유입되지 않게 한다 | FR-BT-004 |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 7. 검증 항목

- [ ]  접수 성공 → `202`
- [ ]  동일 키·동일 본문 및 키가 다른 실행 중 동일 본문 → 같은 `jobId`, `200`, `reused=true`
- [ ]  동일 키·다른 본문 → `409 IDEMPOTENCY_KEY_REUSED`, 새 Job 없음
- [ ]  12개월 미만. `details`에 보유 개월 수. Job·Outbox를 만들지 않고 거부 → `422` `INSUFFICIENT_DATA_PERIOD`
- [ ]  `datasetType=SEED`인데 `seedVersion` 누락 또는 REAL 이력에 `seedVersion` 지정 → `400 VALIDATION_ERROR`
- [ ]  `trainMonths`, `testMonths`, `baseDate` 전송 → `400 VALIDATION_ERROR`
- [ ]  접수 commit 미확인 → `503 SIMULATION_INTAKE_UNAVAILABLE`, 성공 Body 없음
- [ ]  `Location` 헤더가 있는가
- [ ]  동일 `Idempotency-Key` 재요청 → 자원이 1개
- [ ]  다른 사업장의 `storeId` → `404` (`403` 아님)
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

---

> 상태: `REVIEW` · 담당자: 최태선 · Notion 상세 계약 이관본

## [BT-02] 백테스트 결과 조회

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Simulation |
| 소유 스키마 | `simulation` |
| 요구사항 | FR-BT-004, FR-BT-005, FR-BT-006, FR-BT-007, FR-BT-008, NFR-001, NFR-004, BR-023, BR-030 |
| 관련 이벤트 | 없음 |

매출 · 비용 · 순현금흐름의 MAE · WAPE와 실제/예측 월별 그래프, 데이터 · 모델 버전을 반환합니다. 정확도를 고정 퍼센트로 과장하지 않고 데이터 범위 · 지표 · 한계를 함께 표시합니다.

> **1차 구현 범위(QA-009)**: `SUCCEEDED` 결과만 `200`으로 반환하며 그 외 상태는 JOB-01에서 확인합니다. 순현금흐름·종료 잔액 지표를 먼저 제공하고, **매출·비용 지표는 `null`과 구조화된 사유로 반환**합니다 — 예측값은 생산자가 없어서(`OQ-031`·`OQ-036` `OPEN`), 실제값은 집계 방식(분류 축)이 정해지지 않아서(`OQ-053` `OPEN`)이며 두 사유는 서로 다릅니다. 해당 OQ 해소 후 실제 값으로 채웁니다. BT-01과 마찬가지로 내부 엔드포인트까지 구현하며 공개 경로는 아직 서빙되지 않습니다.

---

### 1. Request

```
GET /api/v1/businesses/{businessId}/stores/{storeId}/backtests/{backtestId}
```

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `businessId` | 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |
| `storeId` | 매장 ID | String | O | `str_01JAV8Q3M7XKPZ9WY2RTBCDEG` |
| `backtestId` | 백테스트 ID | String | O | `bt_01JS9M7XKPZ9WY2RTBCDEF` |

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
| backtestId | 백테스트 ID | String | O | `bt_01JS9` |
| dataset.type | 데이터 유형. `BUSINESS_HISTORY` \| `SEED` | String(ENUM) | O | `SEED` |
| dataset.seedVersion | 합성 Seed 버전. `SEED`일 때 필수 | String | △ | `1.0.0` |
| dataset.twinVersion | 접수 시 고정한 Twin 버전 번호(`BR-020`, OQ-014 `RESOLVED` — 정수). **`datasetType=SEED`는 Twin을 읽지 않으므로 재현용 기록값이며 결과 계산에는 영향을 주지 않는다**(`limitations[]`에 `TWIN_NOT_USED`로 표시) | Number | O | `1` |
| trainPeriod.from / to | 학습 구간 | String | O | `2025-09-01` |
| testPeriod.from / to | 검증 구간 | String | O | `2026-06-01` |
| evaluationMethod.type | 평가 방식. 현재 값은 `HOLDOUT` 하나뿐이며 다른 값을 추가하려면 별도 결정이 필요하다 | String(ENUM) | O | `HOLDOUT` |
| evaluationMethod.trainMonths | 학습 개월 수. MVP는 9 | number | O | 9 |
| evaluationMethod.testMonths | 검증 개월 수. MVP는 3 | number | O | 3 |
| evaluationMethod.evaluationBaseMonth | 검증 첫 월 | String | O | `2026-06` |
| evaluationMethod.futureLeakageCutoff | 학습에 사용할 수 있는 마지막 일자 | String | O | `2026-05-31` |
| sampleCount | 월별 평가 표본 수 | number | O | 3 |
| evaluatedHorizons | 평가한 예측 거리(개월) | Array<number> | O | `[1,2,3]` |
| metrics.revenue.mae | 매출 MAE(원). 예측 부재(`OQ-031`) **및** 실제 집계 방식 미정(`OQ-053`) — MAE는 둘 다 있어야 계산되므로 둘 다 해소돼야 채워진다 | number | X | `null` |
| metrics.revenue.wape | 매출 WAPE. 사유는 위와 같다(`OQ-031`·`OQ-053`) | number | X | `null` |
| metrics.cost.mae | 비용 MAE(원). 예측 부재(`OQ-036`) **및** 실제 집계 방식 미정(`OQ-053`) | number | X | `null` |
| metrics.cost.wape | 비용 WAPE. 사유는 위와 같다(`OQ-036`·`OQ-053`) | number | X | `null` |
| metrics.netCashFlow.mae | 순현금흐름 MAE(원) | number | O | 1120000 |
| metrics.netCashFlow.wape | 순현금흐름 WAPE. 분모 0이면 null | number | X | `null` |
| metrics.*.wapeUnavailableReason | WAPE 계산 불가 사유. 계산 가능하면 null | Object | X | `{"code":"ZERO_ACTUAL_DENOMINATOR","message":"..."}` |
| metrics.endingBalance.mae | 종료 잔액 MAE(원) | number | O | 296667 |
| metricsByHorizon | 예측 거리별 `sampleCount`와 동일 Metric 구조 | Array | O | `[{}]` |
| benchmarks | 동일 실제값·기간으로 계산한 단순 기준 방법과 Metric | Array | O | `[{}]` |
| benchmarks[].role | 기준 방법 역할. `PRIMARY` \| `SECONDARY` | String(ENUM) | O | `PRIMARY` |
| benchmarks[].method | `RECENT_3_MONTH_SAME_WEEKDAY_AVERAGE` \| `PREVIOUS_MONTH_SAME_DAY` | String(ENUM) | O | `RECENT_3_MONTH_SAME_WEEKDAY_AVERAGE` |
| monthly | 월별 실제/예측 비교 | Array | O | `[{}]` |
| monthly[].month | 연월 | String | O | `2026-06` |
| monthly[].actualRevenue | 실제 매출(원). **집계 방식 미정으로 항상 `null`**(`OQ-053`) — 예측 부재(`OQ-031`)와 별개 사유다 | number\|null | X | `null` |
| monthly[].predictedRevenue | 예측 매출(원). 예측 생산자 부재로 **항상 `null`** (`OQ-031`) | number\|null | X | `null` |
| monthly[].actualCost | 실제 비용(원). **집계 방식 미정으로 항상 `null`**(`OQ-053`) — 예측 부재(`OQ-036`)와 별개 사유다 | number\|null | X | `null` |
| monthly[].predictedCost | 예측 비용(원). 예측 생산자 부재로 **항상 `null`** (`OQ-036`) | number\|null | X | `null` |
| monthly[].actualNetCashFlow | 실제 순현금흐름(원) | number | O | 7400000 |
| monthly[].predictedNetCashFlow | 예측 순현금흐름(원) | number | O | 7300000 |
| monthly[].actualEndingBalance | 실제 월말 잔액(원) | number | O | 9210000 |
| monthly[].predictedEndingBalance | 예측 월말 잔액(원) | number | O | 9740000 |
| monthly[].balanceDiff | `actualEndingBalance - predictedEndingBalance` | number | O | -530000 |
| versions.dataVersion | 실제 평가 데이터 버전. `datasetType=SEED`이면 `seedVersion`, 실제 이력이면 Twin 버전 번호를 문자열로 적는다 | String | O | `1.0.0` |
| versions.inputSchemaVersion | 입력 Schema 버전 | String | O | `1` |
| versions.featureVersion | Feature 버전 | String | O | `feat-1.1` |
| versions.modelVersion | 모델 버전 | String | O | `fc-1.0.0` |
| versions.simulationEngineVersion | 이 실행을 실제로 계산한 로직의 버전. `datasetType=SEED`는 `SimulationEngine`을 거치지 않아 백테스트 집계 로직 버전(`backtest-holdout-aggregation-v1`)이 들어가며, SIM-02 `basis.engineVersion`과 같은 값이 아니다 | String | O | `backtest-holdout-aggregation-v1` |
| versions.forecastRuleVersion | 예측 규칙 버전 | String | O | `forecast-1.0.0` |
| versions.benchmarkVersion | 기준 방법 구현 버전 | String | O | `benchmark-1.0.0` |
| versions.assumptionVersion | 가정 버전 | String | O | `asm-3` |
| limitations | 발표 자료에 함께 표시할 구조화된 한계 | Array<Object> | O | `[{"code":"SEED_DATASET","message":"..."}]` |

```json
{
  "backtestId": "bt_01JS9",
  "dataset": { "type": "SEED", "seedVersion": "1.0.0", "twinVersion": 1 },
  "trainPeriod": { "from": "2025-09-01", "to": "2026-05-31" },
  "testPeriod": { "from": "2026-06-01", "to": "2026-08-31" },
  "evaluationMethod": {
    "type": "HOLDOUT",
    "trainMonths": 9,
    "testMonths": 3,
    "evaluationBaseMonth": "2026-06",
    "futureLeakageCutoff": "2026-05-31"
  },
  "sampleCount": 3,
  "evaluatedHorizons": [1, 2, 3],
  "metrics": {
    "revenue": { "mae": 500000, "wape": 0.023659, "wapeUnavailableReason": null },
    "cost": { "mae": 300000, "wape": 0.021583, "wapeUnavailableReason": null },
    "netCashFlow": { "mae": 200000, "wape": 0.027650, "wapeUnavailableReason": null },
    "endingBalance": { "mae": 296667 }
  },
  "metricsByHorizon": [
    {
      "horizonMonths": 1,
      "sampleCount": 1,
      "metrics": {
        "revenue": { "mae": 600000, "wape": 0.028037, "wapeUnavailableReason": null },
        "cost": { "mae": 500000, "wape": 0.035714, "wapeUnavailableReason": null },
        "netCashFlow": { "mae": 100000, "wape": 0.013514, "wapeUnavailableReason": null },
        "endingBalance": { "mae": 530000 }
      }
    },
    {
      "horizonMonths": 2,
      "sampleCount": 1,
      "metrics": {
        "revenue": { "mae": 500000, "wape": 0.022727, "wapeUnavailableReason": null },
        "cost": { "mae": 100000, "wape": 0.007042, "wapeUnavailableReason": null },
        "netCashFlow": { "mae": 400000, "wape": 0.051282, "wapeUnavailableReason": null },
        "endingBalance": { "mae": 130000 }
      }
    },
    {
      "horizonMonths": 3,
      "sampleCount": 1,
      "metrics": {
        "revenue": { "mae": 400000, "wape": 0.020000, "wapeUnavailableReason": null },
        "cost": { "mae": 300000, "wape": 0.022222, "wapeUnavailableReason": null },
        "netCashFlow": { "mae": 100000, "wape": 0.015385, "wapeUnavailableReason": null },
        "endingBalance": { "mae": 230000 }
      }
    }
  ],
  "benchmarks": [
    {
      "role": "PRIMARY",
      "method": "RECENT_3_MONTH_SAME_WEEKDAY_AVERAGE",
      "metrics": {
        "revenue": { "mae": 720000, "wape": 0.034069, "wapeUnavailableReason": null },
        "cost": { "mae": 400000, "wape": 0.028777, "wapeUnavailableReason": null },
        "netCashFlow": { "mae": 500000, "wape": 0.069124, "wapeUnavailableReason": null },
        "endingBalance": { "mae": 600000 }
      }
    },
    {
      "role": "SECONDARY",
      "method": "PREVIOUS_MONTH_SAME_DAY",
      "metrics": {
        "revenue": { "mae": 910000, "wape": 0.043060, "wapeUnavailableReason": null },
        "cost": { "mae": 650000, "wape": 0.046763, "wapeUnavailableReason": null },
        "netCashFlow": { "mae": 700000, "wape": 0.096774, "wapeUnavailableReason": null },
        "endingBalance": { "mae": 850000 }
      }
    }
  ],
  "monthly": [
    {
      "month": "2026-06",
      "actualRevenue": null,
      "predictedRevenue": null,
      "actualCost": null,
      "predictedCost": null,
      "actualNetCashFlow": 7400000,
      "predictedNetCashFlow": 7300000,
      "actualEndingBalance": 9210000,
      "predictedEndingBalance": 9740000,
      "balanceDiff": -530000
    },
    {
      "month": "2026-07",
      "actualRevenue": null,
      "predictedRevenue": null,
      "actualCost": null,
      "predictedCost": null,
      "actualNetCashFlow": 7800000,
      "predictedNetCashFlow": 7400000,
      "actualEndingBalance": 17010000,
      "predictedEndingBalance": 17140000,
      "balanceDiff": -130000
    },
    {
      "month": "2026-08",
      "actualRevenue": null,
      "predictedRevenue": null,
      "actualCost": null,
      "predictedCost": null,
      "actualNetCashFlow": 6500000,
      "predictedNetCashFlow": 6600000,
      "actualEndingBalance": 23510000,
      "predictedEndingBalance": 23740000,
      "balanceDiff": -230000
    }
  ],
  "versions": {
    "dataVersion": "1.0.0",
    "inputSchemaVersion": "1",
    "featureVersion": "feat-1.1",
    "modelVersion": "fc-1.0.0",
    "simulationEngineVersion": "engine-1.0.0",
    "forecastRuleVersion": "forecast-1.0.0",
    "benchmarkVersion": "benchmark-1.0.0",
    "assumptionVersion": "asm-3"
  },
  "limitations": [
    { "code": "SEED_DATASET", "message": "비식별 합성 Seed 결과이며 실제 점포 성능이 아닙니다." },
    { "code": "THREE_MONTH_HOLDOUT", "message": "3개월 검증으로 12개월 전망 정확도를 입증하지 않습니다." }
  ]
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | `SUCCEEDED` 결과 조회 성공 |
| 404 | `BACKTEST_NOT_FOUND` |
| 409 | `BACKTEST_NOT_COMPLETED` · Job이 `QUEUED`, `RUNNING`, `FAILED`, `CANCELLED`. 상태·실패 원인은 JOB-01에서 조회 |

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 404,
  "code": "BACKTEST_NOT_FOUND",
  "message": "검증 결과를 찾을 수 없습니다.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
GET /stores/{storeId}/backtests/{backtestId}
→ 200
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 금액은 원 단위 Integer. 실수형으로 내리지 않는다 | FR-NORM-003, [API 공통 규약](../common.md#5-데이터-표기-규약) |
| MAE는 최종 단계에서 원 단위 `HALF_UP`, WAPE는 소수점 6자리로 계산한다 | FR-BT-005 |
| `balanceDiff`는 실제 종료 잔액에서 예측 종료 잔액을 뺀다 | FR-BT-006 |
| BT-02는 완료 상태를 섞어 반환하지 않고 성공 결과만 제공한다. 진행·실패는 JOB-01을 사용한다 | FR-JOB-004 |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| `businessId`는 권한 경계, `storeId`는 분석 단위다. 둘 다 검증한다 | 기획서 §77 |
| 타 사업장 자원은 `403`이 아니라 `404`로 처리한다 | [API 공통 규약](../common.md#2-인증--권한) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  조회 성공 → `200`
- [ ]  검증 결과를 찾을 수 없습니다. → `404` `BACKTEST_NOT_FOUND`
- [ ]  성공하지 않은 Job의 결과 조회 → `409` `BACKTEST_NOT_COMPLETED`, JOB-01 안내
- [ ]  다른 사업장의 `storeId` → `404` (`403` 아님)
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가
- [ ]  금액이 Integer인가, 시각에 offset이 있는가
- [ ]  월별 실제/예측 매출·비용·순현금흐름·종료 잔액과 `balanceDiff` 부호가 일치하는가
- [ ]  평가 방식·표본 수·예측 거리·두 기준 방법·전체 버전·구조화된 한계가 있는가
