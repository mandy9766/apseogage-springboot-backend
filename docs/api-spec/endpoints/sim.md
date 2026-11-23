# 시뮬레이션 API

SIM-01의 내부 접수는 `POST /internal/simulation-jobs`이며, 접수 확인 불가 오류는 `503 SIMULATION_INTAKE_UNAVAILABLE`다. [승인된 상세 계약](../simulation-job-contract.md)을 따른다.

> 최종 UI의 세션 배치 메모/undo·redo는 서버 시나리오·최종 결과 저장과 다르다. [저장 경계](../prototype-v6.md#7-최종-오프라인-ui-추가-계약)를 적용한다. 메모 삭제는 RES-03 호출이 아니며 성공한 최종 결과만 RES-01/02로 저장·활성화한다.

2026-09-08 v6 반영: [카드·배치·결과 연결 규칙](../prototype-v6.md)의 OperatingPolicy·GoalEvaluation과 [CardEffect](../card-effect.md)를 따른다. API 상태는 REVIEW이며 코드/저장소 반영 완료를 뜻하지 않는다.

기본 예상·매출 원인별 비용·공헌이익·현금흐름·위험 해상도는 [계산 API 보완안](../financial-calculation.md)을 함께 검토한다. 새 비용/효과/결과 필드는 REVIEW이며 기존 단순 예시만으로 최종 계약을 확정하지 않는다.

> ID 접두사: `SIM` · 등록 5건 · 기준 버전: v1.5

시뮬레이션 실행과 결과 조회 계약을 관리한다. 공통 인증·오류·날짜·금액 규칙은 [API 공통 규약](../common.md)을 따른다.

| ID | API 이름 | Method | Path | 상태 | 담당자 |
| --- | --- | --- | --- | --- | --- |
| `SIM-01` | 시뮬레이션 실행 | `POST` | `/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}/simulations` | `REVIEW` | 최태선 |
| `SIM-02` | 시뮬레이션 결과 리포트 조회 | `GET` | `/businesses/{businessId}/stores/{storeId}/simulation-results/{resultId}` | `REVIEW` | 최태선 |
| `SIM-03` | 일별 상세 조회 | `GET` | `/businesses/{businessId}/stores/{storeId}/simulation-results/{resultId}/daily` | `REVIEW` | 최태선 |
| `SIM-04` | 한계 역산 실행 | `POST` | `/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}/limit-analysis` | `DEPRECATED` | 최태선 |
| `SIM-05` | 한계 역산 결과 조회 | `GET` | `/businesses/{businessId}/stores/{storeId}/limit-analyses/{limitAnalysisId}` | `DEPRECATED` | 최태선 |

## v6 결과 확장

최종 결과 또는 현재 적용 결과 응답에 `operatingPolicy`와 `goalEvaluation`을 추가한다. [GoalEvaluation](../prototype-v6.md#3-goalevaluation)의 월별 targetBalance/shortfall·계획 매출·운영손익·목표 미달/현금 부족 상태를 같은 Result Snapshot에서 읽는다. `BASELINE`은 operatingPolicy=null이다. 기존 스칼라 reserveFloor만으로 월별 목표를 표현하지 않는다. 역사 결과의 단일 기준은 당시 정책 버전과 함께 유지한다.

## 상세 명세

> 상태: `REVIEW` · 담당자: 최태선 · Notion 상세 계약 이관본

## [SIM-01] 시뮬레이션 실행

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Simulation |
| 소유 스키마 | `simulation` |
| 요구사항 | FR-SIM-001 ~ 003, FR-JOB-001, FR-JOB-003, FR-JOB-004, FR-JOB-006, NFR-003, NFR-007, NFR-013, NFR-020, FR-SIM-002, FR-SIM-014, FR-SIM-015 |
| 관련 이벤트 | 접수 시 `SIMULATION_JOB_REQUESTED` 발행 |

Twin 버전 · 기준 시점 · 카드 · 가정 · 제약조건을 입력으로 최종 시뮬레이션을 실행합니다. Gateway가 인증·사업장 권한·요청을 검증한 뒤 Simulation의 내부 접수를 중계합니다. Simulation이 영속 Job·요청 해시·Outbox를 같은 DB 트랜잭션으로 commit하면 Gateway가 최초 `202`를 반환하고, 계산은 Kafka Consumer가 비동기로 실행합니다.

---

### 1. Request

```
POST /api/v1/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}/simulations
```

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `businessId` | 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |
| `storeId` | 매장 ID | String | O | `str_01JAV8Q3M7XKPZ9WY2RTBCDEG` |
| `scenarioId` | 시나리오 ID | String | O | `scn_01JG2M7XKPZ9WY2RTBCDEF` |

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
| scenarioVersion | 실행 대상 시나리오 버전. 이 버전으로 고정해 실행한다 | number | - | O | 7 |
| twinVersion | 기준 Twin 버전. 실행 중 Twin이 갱신돼도 이 버전으로 완료한다 | number | - | O | 18 |
| horizonMonths | 시뮬레이션 기간(월). 1~12 | number | 12 | X | 12 |
| includeCardIds | 계산 대상 카드. 미지정 시 활성 카드 전체 | Array | 전체 | X | `["card_01JJ5"]` |

```json
{ "scenarioVersion": 7, "twinVersion": 18, "horizonMonths": 12 }
```

> **2026-09-09 변경 — `scenarioVersion`·`twinVersion` 필수 승격.**
> 이전에는 `twinVersion`이 선택이고 미지정 시 서버가 "최신 확정"으로 해석했다.
> 그 해석은 Financial이 소유한 최신 Twin 버전 조회를 접수 경로에서 호출해야 하므로,
> **접수 가용성이 Financial 장애에 묶이고** 접수 트랜잭션 밖 외부 호출이 하나 더 생긴다.
> 두 값 모두 `202` 응답의 **필수 필드**이므로 접수 시점에 확정돼야 하고,
> 클라이언트는 대시보드·시나리오 화면에서 이미 두 값을 알고 있다.
> 그래서 클라이언트가 명시적으로 보내는 값으로 고정한다 (BR-020, FR-JOB-007).
> 두 값은 접수 요청 해시에 포함되어 같은 키·다른 버전을 `409 IDEMPOTENCY_KEY_REUSED`로 가른다.
> 영향: `FE-020`(Job 상태 UI)·프론트 SIM-01 호출부는 두 필드를 항상 실어야 한다.

> **2026-09-11 확인 — `minimumReserve`를 보낼 자리가 없다 (`OQ-040` `OPEN`).**
> Worker(`SimulationInput.parse`)는 접수 Snapshot의 `input.minimumReserve`를 읽고 **없으면 0원**으로
> 채우는데, 이 Body에도 `FIN-I01` 응답에도 그 필드가 없다. 그래서 프로덕션 경로에서 이 값은 항상
> 0원이고, **최소 유지 잔액 위반(`BR-006`)이 절대 발생하지 않는다** — `dailyRisk.firstReserveBreachAt`·
> `monthlyRisk.firstReserveBreachMonth`가 언제나 `null`이 되고 `minimumReserveMargin`이 최저 잔액과
> 같아진다. 승인된 출처는 `core.store.minimumReserveAmount`(STORE)인데 `core`는 Auth 소유라
> Simulation이 직접 읽을 수 없다. **이 각주는 필드를 추가한 것이 아니다** — 어느 경로로 값을
> 전달할지는 `docs/open-questions.md` `OQ-040`의 결정 사항이며, 결정 전까지 이 응답의 위험 지표를
> "위반 없음"으로 해석하지 않는다.

> **2026-09-11 확인 — `horizonMonths`는 월별 축 계산에 더 이상 반영되지 않는다 (`OQ-038` `OPEN`).**
> BE-023이 Worker를 `runDaily`/`runMonthly` 분리 호출로 옮기면서, 월별 축은 FR-SIM-003이 정한 대로
> 항상 기준월 포함 12개월 고정이다. 접수된 `horizonMonths` 값은 재현 메타데이터(`input_snapshot`)에
> 그대로 기록되지만 계산에 쓰인 값이라고 주장하지 않는다. 이 필드의 계약 자체를 재정의할지는
> `docs/open-questions.md` `OQ-038`의 결정 사항이다 — 이 각주는 그 결정을 대신하지 않는다.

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
| jobId | Job ID | String | O | `job_01JM1` |
| type | 작업 유형. `SIMULATION` | String(ENUM) | O | `SIMULATION` |
| status | Job 상태. `QUEUED` | String(ENUM) | O | `QUEUED` |
| scenarioVersion | 계산 대상 시나리오 버전 | number | O | 7 |
| twinVersion | 기준 Twin 버전 | number | O | 18 |
| acceptedAt | 접수 시각 | String | O | `2026-09-05T11:50:00+09:00` |

```json
{
  "jobId": "job_01JM1",
  "type": "SIMULATION",
  "status": "QUEUED",
  "scenarioVersion": 7,
  "twinVersion": 18,
  "acceptedAt": "2026-09-05T11:50:00+09:00"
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
| 202 | 접수 성공 · `Location` 헤더 포함 |
| 200 | 동일 `Idempotency-Key` 재요청 → 기존 Job 반환 |
| 409 | `IDEMPOTENCY_KEY_REUSED` · 같은 키를 다른 요청 본문에 재사용 |
| 409 | `TWIN_NOT_READY` · Twin 미생성·생성 중 |
| 409 | `SIMULATION_ALREADY_RUNNING` · 동일 시나리오 실행 중 |
| 422 | `INCOMPLETE_CARD_EXISTS` · `details`에 `cardId`와 누락 필드 |
| 422 | `INVALID_EXECUTION_MONTHS` · 실행 월 중복·형식 오류·허용 월 밖 배치 (BE-034, `details`에 `cardId`와 위반 필드) |
| 422 | `NO_ACTIVE_CARD` · 활성 카드 0개 |
| 429 | `RATE_LIMITED` · 사업장당 10 req/min 초과 |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 409,
  "code": "TWIN_NOT_READY",
  "message": "Twin 미생성·생성 중",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 5. 이후 흐름

```
POST /stores/{storeId}/scenarios/{scenarioId}/simulations
→ 202 { jobId }
   Location: .../jobs/{jobId}

GET .../jobs/{jobId}
→ 200 { status: "RUNNING", progress }
← 2초 간격

GET .../jobs/{jobId}
→ 200 { status: "SUCCEEDED", resultRef }

GET /jobs/{jobId}
→ [JOB-01] Job 상태 조회

GET /stores/{storeId}/simulation-results/{resultId}
→ [SIM-02] 시뮬레이션 결과 조회
```

권한이 확인된 영속 접수 Job이 아직 실행되지 않았으면 `QUEUED`를 반환한다. 영속 접수 기록이 없는 ID나 접근할 수 없는 Job은 `404`로 처리한다 (FR-JOB-004, [API 공통 규약](../common.md#9-비동기-처리-202--job-폴링)).

---

### 6. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 시각은 offset 포함(`+09:00`). 없으면 클라이언트가 자기 타임존으로 해석한다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| `businessId`는 권한 경계, `storeId`는 분석 단위다. 둘 다 검증한다 | 기획서 §77 |
| 동일 `Idempotency-Key` 재요청은 새 자원을 만들지 않는다 | [API 공통 규약](../common.md#9-비동기-처리-202--job-폴링) |
| Job·요청 해시·Outbox의 DB commit을 확인하기 전에는 `202`나 `jobId`를 반환하지 않는다 | FR-JOB-003, NFR-020 |
| Gateway는 Kafka를 직접 발행하지 않고 Simulation 내부 접수를 중계한다 | [Event Contract](../../event-contract.md#5-simulation-job-접수-경로-확정-계약) |
| 이벤트 발행은 Outbox를 거친다. `KafkaTemplate`을 직접 부르지 않는다 | NFR-020 |
| 실행 중 데이터가 갱신돼도 시작 시점 버전으로 완료한다 | [API 공통 규약](../common.md#11-구현-시-반드시-지킬-것) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 7. 검증 항목

- [ ]  접수 성공 · `Location` 헤더 포함 → `202`
- [ ]  동일 `Idempotency-Key` 재요청 → 기존 Job 반환 → `200`
- [ ]  동일 키·다른 본문 → `409` `IDEMPOTENCY_KEY_REUSED`, 새 Job 없음
- [ ]  DB rollback·접속 실패·commit timeout → `202`와 `jobId`를 반환하지 않음
- [ ]  DB commit 후 Kafka 장애 → 영속 Job·Outbox 유지, 발행 재시도
- [ ]  Redis 초기화 후 같은 요청 → DB의 동일 canonical `jobId` 반환
- [ ]  Twin 미생성·생성 중 → `409` `TWIN_NOT_READY`
- [ ]  동일 시나리오 실행 중 → `409` `SIMULATION_ALREADY_RUNNING`
- [ ]  `details`에 `cardId`와 누락 필드 → `422` `INCOMPLETE_CARD_EXISTS`
- [ ]  활성 카드 0개 → `422` `NO_ACTIVE_CARD`
- [ ]  사업장당 10 req/min 초과 → `429` `RATE_LIMITED`
- [ ]  `Location` 헤더가 있는가
- [ ]  동일 `Idempotency-Key` 재요청 → 자원이 1개
- [ ]  다른 사업장의 `storeId` → `404` (`403` 아님)
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

---

## [SIM-02] 시뮬레이션 결과 리포트 조회

> ### SIM-02가 12개월 배열·KPI의 정본이다 (2026-09-14 확정, OQ-046)
>
> `BE-044` 완료 기준이 "`SIM-02`·`DASH-01`·`SCN-01`의 KPI와 월별 배열이 같은 Result·Twin·Scenario·Engine 버전에서 일치한다"인데, 같은 값을 API마다 다른 이름으로 부르고 있었다. **이름은 `SIM-02`를 정본으로 삼고 나머지가 맞춘다.**
>
> | 개념 | 정본 (`SIM-02`) | 맞춰야 할 곳 |
> |---|---|---|
> | 전년도 실제 12개월 | `historicalActualMonthly` | `DASH-01` `historicalMonthly` |
> | 계획 12개월 | `scenarioMonthly` | `DASH-01` `forecastMonthly` |
> | 기본 예상 12개월 | `baselineMonthly` | `DASH-01` 없음 — `appliedResult.type=BASELINE`으로 대체 중 |
> | 출처·품질 | `dataBasis{actualRange{from,to},confidence,limitations}` | `DASH-01` `dataQuality{actualFrom,actualTo,confidence}` (`limitations` 누락) |
> | 위험 해상도 | `monthlyRisk.riskBasis{from,to,resolution,limitations}` | `DASH-01` `forecastSummary.riskResolution`+`limitations` (평평하고 `from`/`to` 없음) |
> | 결과 종류 | **`resultKind`** | `RES-06` `columns[].resultKind` (일치) · 옛 이름 `runType` 폐기 |
> | 최저 잔액 (월말 기준) | `monthlyRisk.minimumMonthEndBalance` | `SCN-01` `savedEvaluation.minimumBalance` — **해상도 미상, `OQ-035`가 폐기한 이름** |
> | 최저 잔액 (월중 기준) | `dailyRisk.minimumBalance` | — |
>
> **`DASH-01`·`SCN-01`은 박재명 팀장 소유다.** 이 표는 정렬 규약이며 실제 필드 변경은 각 소유자가 한다 — `BE-044`는 이 규약을 확정하는 데까지다.
>
> 버전 필드도 `SIM-02`의 `basis{baseDate, baseMonth, twinVersion, scenarioVersion, engineVersion}` 묶음을 정본 형태로 삼는다. 현재 래퍼 이름이 `basis`/`appliedResult`(DASH-01)/`source`(CARD-06)/없음(CARD-08)으로 4종이고, `baseMonth`·`engineVersion`이 `SCN-01`·`RES-05`·`RES-06`·`OPT-02`에 없어 동일 기준 검증이 불가능하다.


| 항목 | 내용 |
| --- | --- |
| 상태 | `REVIEW` |
| 담당자 | 최태선 |
| 담당 서비스 | Simulation — Scenario는 내부 도메인 |
| 요구사항 | FR-SIM-001 ~ 012, FR-SIM-014 ~ 020, FR-SIM-022, FR-SIM-023 · FR-RES-001, FR-RES-002, FR-RES-017, FR-RES-018, FR-RES-019 · FR-TWIN-005, FR-TWIN-007, FR-TWIN-014 · NFR-004, NFR-035 |
| 인증 | Bearer Access Token |

WHEN·HOW MUCH·WHY·WHAT IF 결과와 12개월 리포트에 필요한 모든 계산 데이터를 반환한다. LLM 설명이 없어도 화면을 구성할 수 있어야 한다.

기본 예상·계획의 손익 항목은 매출·변동비·공헌이익·추가 운영비로 구분하고 현금 배열과 별도로 제공하는 보완안을 사용한다. 비교 기준(`BASELINE` 또는 `DIRECT_ONLY`)을 붙이는 `effectImpacts`는 아직 응답 필드 표에 등록되지 않은 검토 중 항목이며, 등록 전까지 응답에 싣지 않는다. 구조와 필수성은 [공통 보완안](../financial-calculation.md#4-월별-결과와-비교-응답)에서 REVIEW하며, 원두 교체+판매량 골든 사례를 만족해야 한다.

### 1. Request

`GET /api/v1/businesses/{businessId}/stores/{storeId}/simulation-results/{resultId}`

> **2026-09-17 / 303 구현**: `SimulationResultGatewayController`가 이 공개 GET을 제공한다. 인증된 사업장·매장 ID를 내부 숫자로 변환한 뒤 `GET /internal/simulation-results/{resultId}?businessId=...&storeId=...`를 호출하며 공개 필드만 반환한다. 실제 resultId 화면에 연결했고 미제공 수치는 유지한다. REVIEW 상태와 실제 서버 검증 여부는 [303 Spec](../../specs/2026-09-17-result-public-read-fe014.md)을 따른다.



요청 본문 없음.



### 2. Response — 200 OK

| 필드 | 설명 | 타입 |
| --- | --- | --- |
| scenarioId | 저장 결과의 실제 원본 시나리오 공개 ID. 현재 초안을 추정하지 않고 계산 시 참조한 scenario_version에서 조회하며 RES-01 저장 대상에 사용한다. | string |
| resultId/resultKind | 결과 ID와 결과 종류. 값 도메인은 `FINAL` \| `REEVALUATED` \| `PREVIEW` \| `BACKTEST` 4개이며(CLAUDE.md §14), **이 조회 경로로는 `FINAL`·`REEVALUATED`만 도달한다** — `PREVIEW`는 저장하지 않고(OQ-046) `BACKTEST`는 BT-02로 조회한다. **`resultKind`가 정식 이름이다** (2026-09-14 OQ-046 — 옛 이름 `runType`은 DB `simulation_run.run_type`(`BASELINE`/`SCENARIO`/…)과 값 도메인이 달라 혼동을 일으켰다. 이 필드가 담는 값은 `simulation_run.result_type`이다) | string/enum |
| basis | 기준일·기준월·Twin·Scenario·Engine 버전. 하위 키는 `baseDate`·`baseMonth`·`twinVersion`·`scenarioVersion`·`engineVersion` 5개이며 SIM-03·DASH-01·TWIN-05와 대조하는 기준이다 | object |
| verdict | 안전·주의·위험 판정과 근거. 하위 키는 `level`(`SAFE` \| `WARNING` \| `CRITICAL`)·`reason` 2개다 | object |
| summary | 연간/월평균 순현금흐름·음수 월 수·기간 말 잔액 등 12개월 요약. 하위 키는 `annualNetCashFlow`·`averageMonthlyNetCashFlow`·`negativeNetCashFlowMonthCount`·`endingBalance` 4개다. **위험 지표(최저 잔액·시점·Cash Gap·최소 유지 잔액 위반·목표 마진)는 담지 않는다** — 해상도별로 `dailyRisk`·`monthlyRisk`를 쓴다 | object |
| dailyRisk | SIM-03과 동일한 30일 일별 위험 지표와 `riskBasis` | object |
| monthlyRisk | 기준월 포함 12개월의 월말 위험·월별 목표 지표와 `riskBasis`. 최초 위반 월과 월별 최대 부족액을 포함하고 `minimumGoalMargin`은 월별 목표가 없으면 null | object |
| currentMonthBasis | 기준월 칸의 실제 누적과 잔여 예상 분리. `monthly` 첫 칸이 이 둘의 합임을 확인하는 근거 | object |
| historicalActualMonthly | 기준월의 전년도 같은 월부터 12개월 실제값. 배열에는 실제 관측이 없는 월도 null/품질 표시로 유지 | array |
| scenarioMonthly | 향후 12개월 계획 결과 | array |
| baselineMonthly | 동일 축 기본 예상 | array |
| operatingPolicy | v6 OperatingPolicy Snapshot, 기본 예상은 null | object/null |
| goalEvaluation | v6 GoalEvaluation의 월별 목표·미달·성과·해상도. 운영 유형이 없는 `BASELINE`은 null이며 0으로 채우지 않는다 | object/null |
| comparisonMetrics | 기본 예상 대비 추가 금융비용·신규 부채·일정 지연·계획 변경량. 기본 예상은 null. `changedCardCount`는 **실제로 흐름이 전개된 카드 수**다 — 효과가 전부 unresolved인 카드는 세지 않는다. 나머지 세 값(`additionalFinanceCost`·`newDebt`·`scheduleDelayDays`)은 대출·일정 모델이 아직 없어 **상시 0이며 이는 값 부재를 뜻한다**(계약 위반이 아니다). 재개 조건은 FR-SIM-020 대출 3요소 구현이다 | object/null |
| causeContributions | 카드·요인별 영향. 항목은 `cardId`(가정 원인이면 null)·`label`·`impactAmount`(원, 음수는 현금 감소)·`share`(0.0~1.0). `AI-06`의 `why[]`와 **같은 4개 키**이며 같은 저장값이다 | array |
| improvementSuggestions | Engine이 계산해 **이미 저장한** 후보에서 뽑은 개선안. **최대 10개**를 순위 오름차순으로 싣는다(`is_duplicate=false`인 후보 중 상위 10개). 생산자는 BE-035 | array |
| improvementSuggestions[].suggestionId | 제안 ID | String |
| improvementSuggestions[].change | 무엇을 바꾸는지 (사용자 문구) | String |
| improvementSuggestions[].candidateResultId | 이 후보의 **저장된** SimulationResult ID. 조회 시점에 Engine을 다시 돌리지 않는다 | String |
| improvementSuggestions[].minimumBalance | 이 후보의 최저 잔액(원) | number |
| improvementSuggestions[].minimumBalanceDelta | 기존 결과 대비 차이(원, 양수는 더 남음) | number |
| improvementSuggestions[].tradeoffs | 함께 고려할 점. 없으면 `null` | array/null |
| improvementSuggestions[].evidence | 선정 근거(`optimization_candidate.selection_reason` 유래) | array |
| improvementSuggestions[].limitations | 이 후보의 한계 | array |
| improvementSuggestions[].rank | 순위(1부터). 프론트의 "다음 안 보여주기" 순서 | number |
| improvementSuggestions[].monthlyEndingBalances | 이 후보의 **저장된** 월말 잔액 `[{month, endingBalance}]` (후보 결과 `profile_evaluation.monthly`). 없으면 `null` — 0원으로 채우지 않는다 (2026-09-28) | array/null |
| dataBasis | 출처·수집 기간·신뢰 수준·한계 | object |

```json
{
  "resultId": "res_01",
  "resultKind": "FINAL",
  "basis": {
    "baseDate": "2026-09-05",
    "baseMonth": "2026-09",
    "twinVersion": 14,
    "scenarioVersion": 5,
    "engineVersion": "1.3.0"
  },
  "verdict": {
    "level": "WARNING",
    "reason": "최소 유지 잔액을 1개월 위반"
  },
  "summary": {
    "annualNetCashFlow": 25000000,
    "averageMonthlyNetCashFlow": 2083333,
    "negativeNetCashFlowMonthCount": 2,
    "endingBalance": 7600000
  },
  "dailyRisk": {
    "riskBasis": { "from": "2026-09-05", "to": "2026-10-04", "resolution": "DAILY", "limitations": [] },
    "minimumReserveAmount": 3000000,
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
    "minimumGoalMargin": -1800000,
    "cashGapRecoveryMonth": null,
    "reserveRecoveryMonth": "2027-02"
  },
  "currentMonthBasis": {
    "month": "2026-09",
    "monthStartBalance": 5600000,
    "actualThrough": "2026-09-04T23:59:59+09:00",
    "actualCashIn": 2600000,
    "actualCashOut": 1900000,
    "expectedCashIn": 20400000,
    "expectedCashOut": 18600000
  },
  "historicalActualMonthly": [
    {
      "month": "2025-09",
      "cashIn": 21000000,
      "cashOut": 18500000,
      "netCashFlow": 2500000
    }
  ],
  "scenarioMonthly": [
    {
      "month": "2026-09",
      "cashIn": 23000000,
      "cashOut": 20500000,
      "netCashFlow": 2500000,
      "endingBalance": 8100000,
      "revenue": 23000000,
      "operatingExpense": 20500000
    }
  ],
  "baselineMonthly": [
    {
      "month": "2026-09",
      "cashIn": 22000000,
      "cashOut": 19000000,
      "netCashFlow": 3000000,
      "endingBalance": 8600000,
      "revenue": 20000000,
      "operatingExpense": 17000000
    }
  ],
  "comparisonMetrics": {
    "additionalFinanceCost": 420000,
    "newDebt": 12000000,
    "scheduleDelayDays": 30,
    "changedCardCount": 2
  },
  "causeContributions": [
    { "cardId": "card_01", "label": "광고", "impactAmount": -700000, "share": 0.41 },
    { "cardId": null, "label": "겨울 매출 감소 가정", "impactAmount": -450000, "share": 0.26 }
  ],
  "improvementSuggestions": [
    {
      "suggestionId": "sug_01",
      "change": "광고 실행을 12월로 이동",
      "candidateResultId": "res_candidate",
      "minimumBalance": 5100000,
      "minimumBalanceDelta": 900000,
      "tradeoffs": ["광고 효과가 한 달 늦게 나타납니다."],
      "evidence": ["현금 부족 없이 월말 목표 미달이 가장 작은 평가 후보"],
      "limitations": [],
      "rank": 1
    }
  ],
  "dataBasis": {
    "actualRange": {
      "from": "2025-09-01",
      "to": "2026-08-31"
    },
    "confidence": "MEDIUM",
    "limitations": [
      "실제 데이터 11개월"
    ]
  },
  "operatingPolicy": {
    "profileType": "KEEP_RESERVE",
    "reserveRatio": 0.3,
    "basis": "BASELINE_REVENUE",
    "targetMetric": "MONTH_END_CASH_BALANCE",
    "policyVersion": "V6_20260908"
  },
  "goalEvaluation": {
    "monthly": [
      {
        "month": "2026-09",
        "baselineRevenue": 20000000,
        "storeReserveWish": 2000000,
        "targetBalance": 6000000,
        "endingBalance": 8100000,
        "shortfall": 0
      },
      {
        "month": "2027-01",
        "baselineRevenue": 20000000,
        "storeReserveWish": 2000000,
        "targetBalance": 6000000,
        "endingBalance": 4200000,
        "shortfall": 1800000
      }
    ],
    "shortfallMonthCount": 1,
    "totalShortfall": 1800000,
    "minimumGoalMargin": -1800000,
    "totalRevenue": 276000000,
    "totalOperatingResult": 24000000,
    "hardConstraintsSatisfied": true,
    "status": "TARGET_SHORTFALL",
    "riskResolution": "MONTHLY",
    "limitations": [
      "월말 자료 기반이며 월중 자금 부족을 배제할 수 없습니다."
    ]
  }
}
```

일반 월별 배열은 첫 월, goalEvaluation.monthly는 첫 월과 목표 미달 월을 발췌한 예시다. 두 배열의 같은 월 endingBalance는 동일하다. 실제 historicalActualMonthly·scenarioMonthly·baselineMonthly는 같은 월 위치 12개를 반환한다. baseMonth=2026-09이면 전망은 2026-09~2027-08, 전년도 실제는 2025-09~2026-08이다. `annualNetCashFlow`는 scenarioMonthly 12개월 순현금흐름 합계, `averageMonthlyNetCashFlow`는 그 합계를 12로 나눈 뒤 원 단위 `HALF_UP`, `negativeNetCashFlowMonthCount`는 월 순현금흐름이 0원 미만인 월 수다. `dailyRisk`는 SIM-03과 같은 30일 일별 원장 결과이고 `monthlyRisk`는 월말 배열 평가다. `minimumReserveMargin`과 월별 목표 `minimumGoalMargin`을 합치거나 월말 값을 일별 위험으로 덮어쓰지 않는다.

하나의 `resultId`가 `dailyRisk`와 `monthlyRisk` 두 해상도를 함께 담는다. 두 해상도를 별도 `resultId`로 나누지 않으며, 응답은 **저장된 Engine 값을 그대로 반환하고 조회 시점에 다시 계산하지 않는다.** 재실행은 새 `resultId`를 만들고 과거 결과를 소급 수정하지 않는다. SIM-03·DASH-01은 같은 `resultId`의 같은 저장값을 본다.

`engineVersion`의 `1.3.0`은 **예시값이며 계약값이 아니다.** 실제 값은 결과를 만든 엔진 상수(`SimulationEngine.ENGINE_VERSION`)이고 계산 규칙이 바뀔 때만 올라간다. 소비자는 이 값을 비교·재현 키로만 쓰고 특정 버전을 가정하지 않는다.

`causeContributions[]`는 **Engine 계산값**이며 `AI-06`의 `why[]`와 같은 저장값(`simulation_result.cause_contributions`)이다. 두 계약의 키 이름이 다르면 한쪽이 값을 못 읽으므로 `cardId`·`label`·`impactAmount`·`share` 네 이름을 고정한다. `share`는 상호작용을 여러 카드에 중복 귀속하지 않아 **합계가 `1.0`이 아닐 수 있다**(FR-SIM-012). `cardId`가 `null`인 항목은 결함이 아니라 카드가 아닌 가정에서 온 원인이라는 뜻이다. 기여도가 아직 계산되지 않았으면 **빈 배열**이며, 빈 배열을 "원인 없음"으로 표시하지 않는다.

DASH-01의 `forecastSummary`는 이 응답의 `monthlyRisk`·`scenarioMonthly`에서 파생한다. 위험 지표는 `monthlyRisk`와 **같은 필드명**을 쓰고, `nextThreeMonthsNetCashFlow`는 `scenarioMonthly`의 기준월 **다음 달부터 3개월** `netCashFlow` 합계다(BR-036). SIM-02는 그 파생값을 별도 필드로 중복해 싣지 않는다.

월별 12칸은 캘린더 월이며 **30일 일별 축 뒤에 이어 붙이지 않는다.** 두 축은 같은 입력 Snapshot과 같은 `engineVersion`에서 각각 계산한다. `currentMonthBasis`는 기준월 칸이 `actualThrough` 이전 실제 누적과 그 이후 잔여 예상의 합임을 보여주며 `monthly` 첫 칸의 `cashIn`은 `actualCashIn + expectedCashIn`, `cashOut`은 `actualCashOut + expectedCashOut`과 같아야 한다. 같은 흐름을 실제와 예상에 두 번 넣지 않는다. `firstReserveBreachMonth`는 월말 잔액이 `minimumReserveAmount` 미만인 가장 이른 월, `maximumMonthEndShortfall`은 `max(0, -minimumMonthEndBalance)`다. 월별 목표가 없는 기본 예상에서는 `minimumGoalMargin`이 `null`이며 이때 0원으로 채우지 않는다.

### 3. 오류 계약

| HTTP | code | 조건 |
| --- | --- | --- |
| 401 | UNAUTHORIZED | 인증 실패 또는 Access Token 만료 |
| 404 | RESOURCE_NOT_FOUND | 사업장·매장·대상 리소스가 없거나 접근할 수 없음 |
| 409 | RESULT_NOT_READY | Simulation Job 미완료. **현재 구현에 이 코드를 던지는 지점이 없다** — 미완료 Job의 결과는 `resultId`가 아직 없어 `404`로 나간다. 실제 필요 여부를 확정할 때까지 클라이언트가 이 코드를 기대하지 않는다 |

### 4. 프런트 처리

- 전년도 실제와 계획을 같은 12개 월 위치에 나란히 비교하되 실제·예측 색과 라벨을 명확히 구분한다.
- 개선안 선택 시 candidateResultId의 계산 근거를 보여주고 즉시 원본 계획을 덮어쓰지 않는다.
- 화면 구성은 [FE 화면 계약](../../FRONTEND_PROTOTYPE_CONTRACT.md)의 SimReport 전체 순서를 따른다. FE-009/014/015가 같은 화면을 공유하며 일부 API 미연동을 이유로 구획을 제거하지 않는다. 원본 잔액 세 장면과 비교 그래프(순현금흐름)의 단위를 구분한다.

#### 전체 리포트 표시 대응 — REVIEW

| 원본 구획 | 데이터와 미제공 처리 |
| --- | --- |
| 판정·한 줄 설명 | 같은 Result의 판정/설명 근거. 값이 없으면 미제공 표시하고 프론트가 안전을 판정하지 않음 |
| 잔액 세 장면 | dataBasis와 연결된 현재 관측 잔액·관측 시각, summary의 엔진 최저 잔액/시점/해상도, 마지막 scenarioMonthly.endingBalance. 현재 관측 잔액은 별도 관측 시점 표시가 필요하며 계산 당시 기초 현금과 혼동하지 않음 |
| 유형 적합도 | operatingPolicy/goalEvaluation의 동일 정책 버전 결과. 미제공/미달/충족을 구분하고 임의 3항목 점수를 생성하지 않음 |
| 월 선택 띠·숫자 표 | 결과 생성 당시 카드 Snapshot의 cardId·이름·실행 월/회차와 월별 배열 대응. 최신 편집 중인 카드나 대시보드 일정을 임의로 붙이지 않음. 미조회와 빈 실행 월은 구분 |
| 원인·카드별 영향 | causeContributions의 원 단위 순현금 영향·합계·근거. 기여도 계산/비용 중복 방지는 엔진 소유. 미제공은 샘플값으로 대체하지 않음 |
| 개선 방법 | improvementSuggestions와 candidateResultId. 계산된 후보 없음 / 아직 미계산 / 실패를 구분. 빈 배열만으로 최적·안전을 단정하지 않음. **최대 10개를 순위순으로 받아 프론트가 하나씩 보여주고 10번째 다음은 1번으로 순환한다 — 서버는 순환 위치를 보유하지 않는다** (2026-09-14 OQ-043) |
| 하단 저장·재배치 | 원래 위치의 UI를 유지하고 실제 연결 전 비활성 이유 표시. RES-01/02와 최신 성공 결과·사용자 확인 계약 준수 |

위 표는 읽기 응답의 표시 대응 검토안이다. FE 내부 report 객체를 그대로 API DTO로 승인하지 않는다. 신규 API/DB 테이블/실제 계산 로직은 추가하지 않는다.

#### FE-014-2 분석 표시 보완 — REVIEW, 2026-09-09

- 개선안에는 원본 결과와 같은 기준월·Twin·Engine·해상도와 별도 candidateResultId가 필요하다. 변경 조건·최저 잔액·원본 대비 차이는 Engine 값만 표시하며 프론트가 차이/안전을 재계산하지 않는다.
- 원인/개선안/출처 각각 미제공·대기·실패·제공을 식별해야 한다. 제공된 빈 후보 배열은 ‘계산된 후보 없음’이지 ‘현재 배치가 최적’이 아니다. 상태 enum/응답 위치는 담당자 합의 전이며 FE 내부 상태값을 그대로 서버 계약으로 확정하지 않는다.
- 후보를 펼치면 전달된 Trade-off·한계·계산 근거를 조회한다. AI 설명이 없거나 실패해도 Engine 사실은 제공할 수 있어야 한다. 후보를 확인하는 동작으로 원본을 덮어쓰거나 저장하지 않는다.
- dataBasis의 출처별 기간·갱신 시각·품질, 적용 가정·한계는 사용자에게 표시한다. 예측 모델 버전·재계산 결과 ID·Result/Scenario·Twin/Engine 정보는 내부 추적·검증용으로 유지하고 결과 화면에는 표시하지 않는다. 분석의 사업장/매장·Result·Scenario·Twin·Engine·기준월·결과 시각/`resultKind`가 현재 리포트와 다르면 섞지 않는다. 잘못된 분석은 원본 수치와 분리해 오류로 표시한다.
- 현재 구현은 주입 loader를 통한 FE 내부 projection과 명시적 샘플이다. 새 HTTP/Job/DB 계약을 추가하지 않았으며 재시도는 기존 결과 읽기 loader를 재호출한다. 실제 어댑터 연결은 위 응답 보완을 합의한 후 수행한다. [343 Spec](../../specs/2026-09-09-result-analysis-fe014-2.md)을 참고한다.

#### FE-009 비교 표시 보완안 — REVIEW

2026-09-08 샘플 UI 구현 대조 기록이다. 실제 서버 구현·소비자 승인은 완료되지 않았으며 상태를 READY로 올리지 않는다. FR-RES-017/018 및 NFR-035가 요구하는 필드를 아래처럼 구체화한다. FE 내부 `ComparisonSnapshot` 이름을 그대로 API DTO로 확정하지 않는다.

| 응답 위치 / 보완 필드 | 의미 및 검증 |
| --- | --- |
| `basis` 및 기본 예상의 결과 ID/기준 정보 | 현재 계획과 기본 예상이 동일 baseMonth·12개월·twinVersion·engineVersion 기준임을 응답 또는 승인된 어댑터에서 검증. 다른 저장 버전의 결과를 임의로 붙이지 않음 |
| `summary.annualNetCashFlow`, `summary.averageMonthlyNetCashFlow`, `summary.negativeNetCashFlowMonthCount` | 연간 누적·월평균 순현금흐름·음수 월 수. 기존 ERD 필드와 대응하며 엔진 산출값으로 제공. 평균은 원 단위 정수와 서버 반올림 규칙을 확정 후 전달 |
| 기본 예상의 같은 요약 지표 | 계획과 같은 기준에서 비교 가능한 누적/평균 지표. 구체적 summary 포장 구조는 서버 담당자와 REVIEW |
| 월별·연간 `plan - baseline` 순현금흐름 차이 | `comparisonMetrics` 등 승인된 응답 위치로 엔진 계산값 제공. 전년도 실적 차이를 카드의 인과 효과로 오인하지 않음. 브라우저에서 재계산하지 않음 |
| 월별 현금 `cashIn`, `cashOut`, `netCashFlow`, `endingBalance` | 이번 계획의 상세·그래프·표가 동일 scenarioMonthly에서 나옴. baselineMonthly 유입/유출은 비교 상세 확장 시 같은 정의로 제공하며 `revenue`/`operatingExpense`를 현금 유입/유출로 대신 쓰지 않음 |
| `dailyRisk.minimumBalanceAt`, `dailyRisk.firstCashGapAt`, `monthlyRisk.minimumMonthEndBalanceMonth`, `goalEvaluation.riskResolution` | 월중 위험은 원래 일별 시점 보존. 월별 응답은 월 기준으로 표시하며 월중 안전을 단정하지 않음. `monthlyRisk`의 월 필드는 월 요약용이지 일별 시점의 대체 필드가 아님. **이 값들은 `summary`가 아니라 해상도별 위험 객체에 있다** |
| `historicalActualMonthly[].netCashFlow` | 정확히 1년 전 동일 월과 대응. 미관측 월도 12칸 유지하고 null/자료 품질 표시. 0원 실적과 미관측은 다름 |
| `dataBasis`의 계산/데이터 기준 시각 | 조회 시각을 계산 기준 시각으로 가장하지 않음. 시각·기간은 표시하고 결과/Scenario/Twin/Engine 식별자·버전은 내부 검증용으로만 유지 |

금액은 원 단위 안전 정수(현재 JSON number 사용 범위)인지 확인한다. 범위를 넘는 BIGINT가 필요하면 문자열 전송 계약을 먼저 합의하고 Number로 강제 변환하지 않는다. 실제 연동은 Client → Nginx → Gateway의 기존 경로를 따르며 Simulation/DB 직접 접근은 하지 않는다. 현재 FE-009에는 HTTP 호출·백엔드 계산 구현이 없다.

### 5. 백엔드·데이터 구현 메모

- summary·월별 배열·기여도·개선안 숫자는 동일 엔진 버전의 저장 결과만 반환한다.
- historicalActualMonthly는 관측값이며 baselineMonthly와 혼합하지 않는다.

### 6. 검증 항목

- [ ] 월별 합계·종료 잔액은 월별 배열과 일치하고 `dailyRisk`는 SIM-03의 같은 Result·평가 범위와 원 단위까지 일치한다.
- [ ] 월중 음수 후 월말 회복 사례의 Cash Gap을 월말 잔액으로 숨기지 않는다.
- [ ] AI 설명을 제거해도 모든 필수 결과가 남는다.
- [ ] `basis`의 baseMonth·Twin·Scenario·Engine 버전과 `resultId`가 SIM-03·DASH-01의 동일 결과 계약과 일치한다.
- [ ] scenarioMonthly·baselineMonthly가 같은 기준월부터 12개이고 각 행의 `cashIn - cashOut = netCashFlow` 및 전월 잔액 연결을 만족한다.
- [ ] 연간 누적·월평균·음수 월 수, 일별 Cash Gap·Reserve Breach·`minimumReserveMargin`, 월별 `minimumGoalMargin`을 각 원래 해상도로 독립 재계산했을 때 원 단위까지 일치한다.
- [ ] `dailyRisk.riskBasis`·`monthlyRisk.riskBasis`가 모두 존재하고 `resolution`이 각각 `DAILY`·`MONTHLY`다.
- [ ] `goalEvaluation`·`operatingPolicy`가 `BASELINE`에서 `null`이고 `minimumGoalMargin`도 `null`이다.
- [ ] DASH-01 `forecastSummary`의 위험 지표 필드명·값이 이 응답의 `monthlyRisk`와 같다.
- [ ] `causeContributions[]`의 키가 `AI-06` `why[]`와 같고 같은 `resultId`에서 같은 값이 나온다.
- [ ] `share` 합계가 `1.0`이 아니어도 응답이 유효하며 `cardId=null` 항목이 거부되지 않는다.
- [ ] `scenarioMonthly` - `baselineMonthly`의 월별 `netCashFlow` 차이를 독립 재계산하면 원 단위까지 일치한다.


---

> 상태: `REVIEW` · 담당자: 최태선 · Notion 상세 계약 이관본

## [SIM-03] 일별 상세 조회

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Simulation — Scenario는 내부 도메인 |
| 소유 스키마 | `simulation` |
| 요구사항 | FR-SIM-003, FR-SIM-004, FR-SIM-005, FR-SIM-006, FR-SIM-007, FR-SIM-008, FR-SIM-010, FR-SIM-018, FR-SIM-019 |
| 관련 이벤트 | 없음 |

날짜별 시작 잔액 · 수입 · 지출 · 종료 잔액과 해당 일의 이벤트 목록을 반환합니다. 30일 구간만 일 단위로 제공합니다.

이 상세는 기준월 포함 12개월 시뮬레이션과 기간이 겹치며 앞에 붙는 추가 30일이 아니다. 시뮬레이션 화면에 일별 차트를 강제하지 않으며 이 결과만으로 12개월 전체의 정확한 자금 부족일을 주장하지 않는다.

---

### 1. Request

```
GET /api/v1/businesses/{businessId}/stores/{storeId}/simulation-results/{resultId}/daily
```

> **2026-09-17 / 303 구현**: `SimulationResultGatewayController`가 이 공개 GET을 제공한다. 권한 범위를 검증해 내부 쿼리 문맥으로 전달하며 from/to의 짝과 순서를 확인한다. 결과 화면은 일별 상세를 펼칠 때 저장된 전체 30일을 조회한다. REVIEW 상태는 유지한다.


#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `businessId` | 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |
| `storeId` | 매장 ID | String | O | `str_01JAV8Q3M7XKPZ9WY2RTBCDEG` |
| `resultId` | 시뮬레이션 결과 ID | String | O | `res_01JG8M7XKPZ9WY2RTBCDEF` |

#### Header

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `Authorization` | 액세스 토큰 | String | O | `Bearer eyJhbGciOi...` |
| `X-Request-Id` | 요청 추적 ID. 없으면 서버 생성 | String | X | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Query Parameter

`/api/v1/businesses/biz_01JAV8/stores/str_01JAV8/simulation-results/res_01JG8/daily?from=2026-09-05&to=2026-10-04`

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| from / to | 저장 결과의 `baseDate`~`baseDate+29일` 안에서 자를 조회 기간. 양끝 포함이며 함께 생략하거나 함께 지정 | String | X | `2026-09-05` / `2026-10-04` |

---

### 2. Response — 200 OK

#### Header

| key | 설명 | 예시 |
| --- | --- | --- |
| `X-Request-Id` | 요청 추적 ID | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| resultId | 결과 ID | String | O | `res_01JG8` |
| basis | SIM-02와 같은 기준일·기준월·Twin·Scenario·Engine 버전 5개 키. 조회 경로가 `scenario_version`을 반드시 거치므로 `scenarioVersion`은 null이 될 수 없고, 시나리오 버전이 없는 결과는 조회 자체가 `404`다 | Object | O | `{}` |
| granularity | 집계 단위. `DAILY` | String(ENUM) | O | `DAILY` |
| dailyRisk | 이 결과의 30일 일별 위험 지표와 평가 기준 | Object | O | `{}` |
| dailyRisk.riskBasis | `from`, `to`, `resolution=DAILY`, `limitations` | Object | O | `{}` |
| dailyRisk.minimumReserveAmount | 접수 Snapshot에 고정한 최소 유지 잔액(원) | number | O | 3000000 |
| dailyRisk.firstCashGapAt | 일 종료 잔액이 0원 미만인 최초일. 미발생 시 null | String | X | `null` |
| dailyRisk.firstReserveBreachAt | 일 종료 잔액이 최소 유지 잔액 미만인 최초일. 미발생 시 null | String | X | `2026-09-24` |
| dailyRisk.minimumBalance / minimumBalanceAt | 30일 최저 종료 잔액과 가장 이른 발생일 | number / String | O | `2410000 / 2026-09-25` |
| dailyRisk.maximumShortfall | `max(0, -minimumBalance)` | number | O | 0 |
| dailyRisk.minimumReserveMargin | `minimumBalance - minimumReserveAmount`. 월별 목표 `minimumGoalMargin`과 다름 | number | O | -590000 |
| dailyRisk.cashGapRecoveryAt | Cash Gap 발생 후 0원 이상 최초 회복일. 미발생·미회복 시 null | String | X | `null` |
| dailyRisk.reserveRecoveryAt | Reserve Breach 발생 후 기준 이상 최초 회복일. 미발생·미회복 시 null | String | X | `2026-09-29` |
| days | 일별 목록 | Array | O | `[{}]` |
| days[].date | 날짜 | String | O | `2026-09-25` |
| days[].startingBalance | 시작 잔액(원) | number | O | 8210000 |
| days[].cashIn | 유입(원) | number | O | 1467000 |
| days[].cashOut | 유출(원) | number | O | 5820000 |
| days[].endingBalance | 종료 잔액(원) | number | O | 3857000 |
| days[].confidence | 신뢰 수준. `HIGH` \| `MEDIUM` \| `LOW` | String(ENUM) | O | `HIGH` |
| days[].events | 해당 일 이벤트 목록 | Array | O | `[{}]` |
| days[].events[].eventId | Twin 버전과 Result 안에서 안정적인 비식별 이벤트 ID | String | O | `cfe_01JC5` |
| days[].events[].label | 이벤트 명칭. Twin Snapshot이 라벨을 제공하기 전까지 `null`이다 | String | X | `null` |
| days[].events[].direction | 유입·유출. `IN` \| `OUT` | String(ENUM) | O | `OUT` |
| days[].events[].amount | 금액(원) | number | O | 5820000 |
| days[].events[].status | 현금흐름 상태. `OBSERVED` \| `EXPECTED` \| `PLANNED` \| `SCENARIO` | String(ENUM) | O | `EXPECTED` |
| days[].events[].sourceType | 출처. DataSourceType \| `USER_INPUT` | String(ENUM) | O | `BANK_ACCOUNT` |

```json
{
  "resultId": "res_01JG8",
  "basis": {
    "baseDate": "2026-09-05",
    "baseMonth": "2026-09",
    "twinVersion": 14,
    "scenarioVersion": 5,
    "engineVersion": "1.3.0"
  },
  "granularity": "DAILY",
  "dailyRisk": {
    "riskBasis": {
      "from": "2026-09-05",
      "to": "2026-10-04",
      "resolution": "DAILY",
      "limitations": []
    },
    "minimumReserveAmount": 3000000,
    "firstCashGapAt": null,
    "firstReserveBreachAt": "2026-09-24",
    "minimumBalance": 2410000,
    "minimumBalanceAt": "2026-09-25",
    "maximumShortfall": 0,
    "minimumReserveMargin": -590000,
    "cashGapRecoveryAt": null,
    "reserveRecoveryAt": "2026-09-29"
  },
  "days": [
    {
      "date": "2026-09-25",
      "startingBalance": 8210000,
      "cashIn": 1467000,
      "cashOut": 5820000,
      "endingBalance": 3857000,
      "confidence": "HIGH",
      "events": [
        { "eventId": "cfe_01JC5", "label": "직원 급여", "direction": "OUT", "amount": 5820000, "status": "EXPECTED", "sourceType": "BANK_ACCOUNT" },
        { "eventId": "cfe_01JC6", "label": "카드 정산", "direction": "IN", "amount": 1467000, "status": "EXPECTED", "sourceType": "CARD_SETTLEMENT" }
      ]
    }
  ]
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 조회 성공 |
| 400 | `INVALID_DATE_RANGE` · `from > to`, 저장 결과의 30일 범위 이탈 또는 30일 초과 요청 |
| 404 | `RESULT_NOT_FOUND` |
| 409 | `RESULT_NOT_READY` · Simulation Job 미완료. **현재 구현에 던지는 지점이 없다** (SIM-02와 같은 사유) |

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
GET /stores/{storeId}/simulation-results/{resultId}/daily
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
| 데이터 3개월 미만이면 확정 표현을 쓰지 않고 신뢰 수준을 함께 내린다 | FR-TWIN-008 |
| 기본 조회는 `baseDate`부터 `baseDate + 29일`까지 양끝을 포함한 정확히 30개 행이다. `from/to`를 함께 생략하면 전체, 한쪽만 주면 400이며 둘 다 저장된 범위 안이어야 한다 | FR-TWIN-006, FR-SIM-003 |
| 같은 날 이벤트는 `effectiveAt` → 상태 → 방향 → `sourceType` → `eventId` 순으로 고정하고 동일 `eventId` 중복은 결과를 만들지 않는다 | FR-SIM-002, NFR-001 |
| `dailyRisk`와 12개월 `monthlyRisk`를 합치지 않고 `minimumReserveMargin`을 월별 목표 `minimumGoalMargin`으로 표시하지 않는다 | FR-SIM-005~010, BR-007~008 |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  조회 성공 → `200`
- [ ]  30일 구간을 벗어난 일 단위 요청 → `400` `INVALID_DATE_RANGE`
- [ ]  계산 결과를 찾을 수 없습니다. → `404` `RESULT_NOT_FOUND`
- [ ]  Simulation Job 미완료 → 현재는 `404`. `409 RESULT_NOT_READY`는 던지는 지점이 생긴 뒤 검증한다
- [ ]  다른 사업장의 `storeId` → `404` (`403` 아님)
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  기본 조회가 `baseDate`부터 30개 행이고 각 행의 종료 잔액이 다음 행 시작 잔액으로 이어지는가
- [ ]  0원·최소 유지 잔액 동일 경계, 동일 최저 잔액의 가장 이른 날, 두 회복 시점과 기간 내 미회복 null이 정확한가
- [ ]  `basis.baseDate`·Twin·Scenario·Engine 버전과 `dailyRisk.riskBasis`가 SIM-02의 동일 Result와 일치하는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가
- [ ]  금액이 Integer인가, 시각에 offset이 있는가
- [ ]  `resultId`와 `basis`가 SIM-02의 동일 결과와 일치하고 다른 기준월·Twin·Scenario·Engine 버전의 일별 행을 섞지 않는가
- [ ]  각 행이 `startingBalance + cashIn - cashOut = endingBalance`를 만족하고 다음 날짜의 startingBalance로 이어지는가
- [ ]  같은 현금 이벤트를 `EXPECTED`와 `OBSERVED`로 이중 합산하지 않고 POS 매출 발생을 계좌 현금 유입으로 간주하지 않는가
- [ ]  월중 Cash Gap·Reserve Breach·회복 시점이 SIM-02 summary의 원래 해상도 지표와 일치하는가

---

> [!WARNING]
> 상태: `DEPRECATED` · 담당자: 최태선
> v1.5에서는 자연어 카드 구조화 또는 역산 흐름을 구현하지 않는다. 신규 호출을 금지하고 카드 직접 입력 또는 Engine 기반 개선안 탐색을 사용한다.

## [SIM-04] 한계 역산 실행

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Scenario |
| 소유 스키마 | `simulation` |
| 요구사항 | 없음 — v1.5에서 폐기된 한계 역산 계약의 이력만 보존 |
| 관련 이벤트 | 없음 |

선택한 변수 하나의 최대·최소 한계를 역산합니다. 예: 감당 가능한 최대 장비 금액, 필요한 최소 연기 기간.

---

### 1. Request

```
POST /api/v1/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}/limit-analysis
```

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `businessId` | 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |
| `storeId` | 매장 ID | String | O | `str_01JAV8Q3M7XKPZ9WY2RTBCDEG` |
| `scenarioId` | 시나리오 ID | String | O | `scn_01JG2M7XKPZ9WY2RTBCDEF` |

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
| variable.cardId | 대상 카드 | String | △ (카드 변수일 때 O) | `card_01JJ6` |
| variable.field | 역산할 필드. `amount` \| `startAt` \| `paymentTerms.months` \| `revenueChangeRate` | String | O | `amount` |
| objective | 만족시킬 목표. `NO_CASH_GAP` \| `KEEP_MINIMUM_RESERVE` | String(ENUM) | O | `NO_CASH_GAP` |
| direction | 역산 방향. `MAX` \| `MIN` | String(ENUM) | O | `MAX` |

```json
{
  "variable": { "cardId": "card_01JJ6", "field": "amount" },
  "objective": "NO_CASH_GAP",
  "direction": "MAX"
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
| jobId | Job ID | String | O | `job_01JN0` |
| type | 작업 유형. `LIMIT_ANALYSIS` | String(ENUM) | O | `LIMIT_ANALYSIS` |
| status | Job 상태. `QUEUED` | String(ENUM) | O | `QUEUED` |

```json
{
  "jobId": "job_01JN0",
  "type": "LIMIT_ANALYSIS",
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
| 404 | `SCENARIO_NOT_FOUND` |
| 422 | `UNSUPPORTED_VARIABLE` · 역산 미지원 필드 |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 404,
  "code": "SCENARIO_NOT_FOUND",
  "message": "시나리오를 찾을 수 없습니다.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 5. 이후 흐름

```
POST /stores/{storeId}/scenarios/{scenarioId}/limit-analysis
→ 202 { jobId }
   Location: .../jobs/{jobId}

GET .../jobs/{jobId}
→ 200 { status: "RUNNING", progress }
← 2초 간격

GET .../jobs/{jobId}
→ 200 { status: "SUCCEEDED", resultRef }

GET /stores/{storeId}/limit-analyses/{limitAnalysisId}
→ [SIM-05] 한계 역산 결과 조회
```

권한이 확인된 영속 접수 Job이 아직 실행되지 않았으면 `QUEUED`를 반환한다. 영속 접수 기록이 없는 ID나 접근할 수 없는 Job은 `404`로 처리한다 (FR-JOB-004, [API 공통 규약](../common.md#9-비동기-처리-202--job-폴링)).

---

### 6. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 금액은 원 단위 Integer. 실수형으로 내리지 않는다 | FR-NORM-003, [API 공통 규약](../common.md#5-데이터-표기-규약) |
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
- [ ]  시나리오를 찾을 수 없습니다. → `404` `SCENARIO_NOT_FOUND`
- [ ]  역산 미지원 필드 → `422` `UNSUPPORTED_VARIABLE`
- [ ]  `Location` 헤더가 있는가
- [ ]  동일 `Idempotency-Key` 재요청 → 자원이 1개
- [ ]  다른 사업장의 `storeId` → `404` (`403` 아님)
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

---

> [!WARNING]
> 상태: `DEPRECATED` · 담당자: 최태선
> v1.5에서는 자연어 카드 구조화 또는 역산 흐름을 구현하지 않는다. 신규 호출을 금지하고 카드 직접 입력 또는 Engine 기반 개선안 탐색을 사용한다.

## [SIM-05] 한계 역산 결과 조회

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Scenario |
| 소유 스키마 | `simulation` |
| 요구사항 | 없음 — v1.5에서 폐기된 한계 역산 계약의 이력만 보존 |
| 관련 이벤트 | 없음 |

역산 결과를 조회합니다. Job 완료 응답의 `resultRef.id`를 사용합니다. 어떤 값으로도 목표를 만족할 수 없으면 오류가 아니라 `feasible: false`로 반환합니다.

---

### 1. Request

```
GET /api/v1/businesses/{businessId}/stores/{storeId}/limit-analyses/{limitAnalysisId}
```

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `businessId` | 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |
| `storeId` | 매장 ID | String | O | `str_01JAV8Q3M7XKPZ9WY2RTBCDEG` |
| `limitAnalysisId` | 한계 역산 결과 ID | String | O | `lim_01JN1M7XKPZ9WY2RTBCDEF` |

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
| limitAnalysisId | 역산 결과 ID | String | O | `lim_01JN1` |
| variable.cardId | 대상 카드 | String | X | `card_01JJ6` |
| variable.field | 역산 필드 | String | O | `amount` |
| variable.label | 화면 표시명 | String | O | `커피머신 구매 금액` |
| objective | 만족시킬 목표. `NO_CASH_GAP` \| `KEEP_MINIMUM_RESERVE` | String(ENUM) | O | `NO_CASH_GAP` |
| limitValue | 한계값 | number | X | 8600000 |
| unit | 단위. `KRW` \| `DAYS` \| `MONTHS` \| `RATE` | String(ENUM) | O | `KRW` |
| currentValue | 현재 설정값 | number | O | 12000000 |
| feasible | 목표 달성 가능 여부 | boolean | O | true |
| message | 사용자 안내 문구 | String | O | `Cash Gap 없이 감당 가능한 최대 금액은 8,600,000원입니다.` |
| engineVersion | 엔진 버전 | String | O | `sim-1.2.0` |
| evaluatedCandidates | 평가한 후보 수 | number | O | 24 |

```json
{
  "limitAnalysisId": "lim_01JN1",
  "variable": { "cardId": "card_01JJ6", "field": "amount", "label": "커피머신 구매 금액" },
  "objective": "NO_CASH_GAP",
  "limitValue": 8600000,
  "unit": "KRW",
  "currentValue": 12000000,
  "feasible": true,
  "message": "현재 계획에서 Cash Gap 없이 감당 가능한 최대 장비 금액은 8,600,000원입니다.",
  "engineVersion": "sim-1.2.0",
  "evaluatedCandidates": 24
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 조회 성공 (`feasible: false` 포함) |
| 404 | `LIMIT_ANALYSIS_NOT_FOUND` |
| 409 | `LIMIT_ANALYSIS_NOT_FINISHED` · Job 진행 중 (`Retry-After` 포함) |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 404,
  "code": "LIMIT_ANALYSIS_NOT_FOUND",
  "message": "계산 결과를 찾을 수 없습니다.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
GET /stores/{storeId}/limit-analyses/{limitAnalysisId}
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
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  조회 성공 (`feasible: false` 포함) → `200`
- [ ]  계산 결과를 찾을 수 없습니다. → `404` `LIMIT_ANALYSIS_NOT_FOUND`
- [ ]  Job 진행 중 (`Retry-After` 포함) → `409` `LIMIT_ANALYSIS_NOT_FINISHED`
- [ ]  다른 사업장의 `storeId` → `404` (`403` 아님)
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가
- [ ]  금액이 Integer인가, 시각에 offset이 있는가
