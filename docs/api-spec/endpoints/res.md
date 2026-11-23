# 결과·생명주기 API

> 2026-09-17 · S15P21A308-311 / FE-017: 사용자 결정으로 RES-01은 계산된 입력 버전(예: 7)을 유지하고 별도 불변 `snp_` 식별자를 저장한다. `eval_`로 대체하지 않는다. V27의 simulation.scenario_saved_snapshot이 정확한 입력 버전·성공 FINAL 결과를 참조한다. 기존 Worker는 이미 ScenarioVersion FK를 고정하므로 종전의 미연결 메모는 현행 코드에 해당하지 않는다.
> RES-02는 Gateway가 Notification의 인증 범위별 실제 자동 재평가 동의를 먼저 읽는다. 조회 불가 시 503으로 종료하며 활성 상태를 변경하지 않는다. 반환 동의는 실행 보장이나 런타임 기능 플래그가 아니다.
> 공개 adapter와 FE 연결 구현/검증 중이며 문서만으로 런타임 완료나 전체 REVIEW 계약 승인을 뜻하지 않는다.

> 최종 UI의 세션 배치 메모/undo·redo는 서버 시나리오·최종 결과 저장과 다르다. [저장 경계](../prototype-v6.md#7-최종-오프라인-ui-추가-계약)를 적용한다. 메모 삭제는 RES-03 호출이 아니며 성공한 최종 결과만 RES-01/02로 저장·활성화한다.

2026-09-08 v6 반영: [카드·배치·결과 연결 규칙](../prototype-v6.md)의 OperatingPolicy·GoalEvaluation과 [CardEffect](../card-effect.md)를 따른다. API 상태는 REVIEW이며 코드/저장소 반영 완료를 뜻하지 않는다.

> ID 접두사: `RES` · 등록 6건 · 기준 버전: v1.5

시나리오 저장·활성·재평가·비교 계약을 관리한다. 공통 인증·오류·날짜·금액 규칙은 [API 공통 규약](../common.md)을 따른다.

| ID | API 이름 | Method | Path | 상태 | 담당자 |
| --- | --- | --- | --- | --- | --- |
| `RES-01` | 시나리오 저장 | `POST` | `/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}/save` | `REVIEW` | 박재명 팀장 |
| `RES-02` | 활성 시나리오 선택 | `POST` | `/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}/activate` | `REVIEW` | 박재명 팀장 |
| `RES-03` | 시나리오 보관 (Stretch) | `POST` | `/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}/archive` | `REVIEW` | 박재명 팀장 |
| `RES-04` | SAVED 시나리오 최신 재평가 | `POST` | `/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}/reevaluate` | `REVIEW` | 박재명 팀장 |
| `RES-05` | 시나리오 버전 목록 조회 | `GET` | `/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}/versions` | `REVIEW` | 최태선 |
| `RES-06` | 시나리오 비교 | `GET` | `/businesses/{businessId}/stores/{storeId}/scenarios/compare` | `REVIEW` | 최태선 |

## v6 결과 확장

RES-05의 각 버전에는 `operatingPolicy`를, RES-06의 각 비교 열에는 `operatingPolicy`와 `goalEvaluation`을 추가한다. 결과 상세는 SIM-02이며 RES-03은 상세 조회가 아닌 보관 처리다. [GoalEvaluation](../prototype-v6.md#3-goalevaluation)의 월별 targetBalance/shortfall·계획 매출·운영손익·목표 미달/현금 부족 상태를 같은 Result Snapshot에서 읽는다. `BASELINE`은 operatingPolicy=null이다. 기존 스칼라 reserveFloor만으로 월별 목표를 표현하지 않는다. 역사 결과의 단일 기준은 당시 정책 버전과 함께 유지한다.

## 상세 명세

> 상태: `REVIEW` · 담당자: 박재명 팀장 · Notion 상세 계약 이관본

## [RES-01] 시나리오 저장

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Scenario |
| 소유 스키마 | `simulation` |
| 요구사항 | FR-RES-006, FR-RES-010, BR-016 |
| 관련 이벤트 | 없음 |

초안을 이름과 함께 저장(`SAVED`)합니다. 저장 시점의 Twin · 카드 · 제약 · 가정 · 결과 Snapshot을 함께 보존합니다. **Preview 결과로는 저장할 수 없습니다.**

---

### 1. Request

```
POST /api/v1/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}/save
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
| `If-Match` | 낙관적 락. 조회 응답의 `ETag` 값 | String | O | `"7"` |
| `Content-Type` | 요청 본문 형식 | String | O | `application/json` |
| `X-Request-Id` | 요청 추적 ID. 없으면 서버 생성 | String | X | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| name | 저장 이름 (1~40자) | String | O | `10월 채용안` |
| resultId | 저장 기준 결과 ID. FINAL만 허용 | String | O | `res_01JG8` |

```json
{
	"name": "10월 채용안",
	"resultId": "res_01JG8"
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
| scenarioId | 시나리오 ID | String | O | `scn_01JG2` |
| name | 저장 이름 | String | O | `10월 채용안` |
| status | 상태. `SAVED` | String(ENUM) | O | `SAVED` |
| scenarioVersion | 계산 결과와 같은 입력 버전. 저장만으로 증가하지 않음 | number | O | 7 |
| snapshotId | 보존된 Snapshot ID | String | O | `snp_01JQ0` |
| resultId | 연결된 결과 ID | String | O | `res_01JG8` |
| savedAt | 저장 시각 | String | O | `2026-09-05T11:58:00+09:00` |

```json
{
  "scenarioId": "scn_01JG2",
  "name": "10월 채용안",
  "status": "SAVED",
  "scenarioVersion": 7,
  "snapshotId": "snp_01JQ0",
  "resultId": "res_01JG8",
  "savedAt": "2026-09-05T11:58:00+09:00"
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 저장 성공 |
| 404 | `SCENARIO_NOT_FOUND` / `RESULT_NOT_FOUND` |
| 409 | `VERSION_CONFLICT` |
| 422 | `PREVIEW_RESULT_NOT_SAVABLE` · Preview 결과로 저장 시도 |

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

### 4. 이후 흐름

```
POST /stores/{storeId}/scenarios/{scenarioId}/save
→ 200

POST /stores/{storeId}/scenarios/{scenarioId}/activate
→ [RES-02] 활성 시나리오 선택
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 시각은 offset 포함(`+09:00`). 없으면 클라이언트가 자기 타임존으로 해석한다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| `businessId`는 권한 경계, `storeId`는 분석 단위다. 둘 다 검증한다 | 기획서 §77 |
| 타 사업장 자원은 `403`이 아니라 `404`로 처리한다 | [API 공통 규약](../common.md#2-인증--권한) |
| `If-Match` 불일치는 `409 VERSION_CONFLICT`. 조용히 덮어쓰지 않는다 | [API 공통 규약](../common.md#3-공통-요청-헤더) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  저장 성공 → `200`
- [ ]  / → `404` `SCENARIO_NOT_FOUND`
- [ ]  오류 조건 → `409` `VERSION_CONFLICT`
- [ ]  Preview 결과로 저장 시도 → `422` `PREVIEW_RESULT_NOT_SAVABLE`
- [ ]  다른 사업장의 `storeId` → `404` (`403` 아님)
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

---

> 상태: `REVIEW` · 담당자: 박재명 팀장 · Notion 상세 계약 이관본

## [RES-02] 활성 시나리오 선택

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Scenario |
| 소유 스키마 | `simulation` |
| 요구사항 | FR-RES-008, FR-RES-009, BR-017 |
| 관련 이벤트 | 없음 |

저장 시나리오를 `ACTIVE`로 전환합니다. 사업장에는 활성 시나리오가 최대 1개만 존재하므로 이전 활성은 자동으로 `SAVED`로 해제됩니다. 활성 시나리오는 대시보드의 목표 미래로 표시되고 자동 재평가 대상이 됩니다.

---

### 1. Request

```
POST /api/v1/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}/activate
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
| scenarioId | 시나리오 ID | String | O | `scn_01JG2` |
| status | 상태. `ACTIVE` | String(ENUM) | O | `ACTIVE` |
| activatedAt | 활성 시각 | String | O | `2026-09-05T12:00:00+09:00` |
| deactivatedScenario | 해제된 이전 활성 시나리오 | Object | X | `{}` |
| deactivatedScenario.scenarioId | 이전 활성 ID | String | O | `scn_01JF7` |
| deactivatedScenario.status | 변경된 상태. `SAVED` | String(ENUM) | O | `SAVED` |
| autoReevaluationEnabled | 자동 재평가 동의 상태 | boolean | O | true |

```json
{
  "scenarioId": "scn_01JG2",
  "status": "ACTIVE",
  "activatedAt": "2026-09-05T12:00:00+09:00",
  "deactivatedScenario": { "scenarioId": "scn_01JF7", "status": "SAVED" },
  "autoReevaluationEnabled": true
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 활성 전환 성공 |
| 404 | `SCENARIO_NOT_FOUND` |
| 409 | `SCENARIO_ALREADY_ACTIVE` |
| 422 | `SCENARIO_NOT_SAVED` · DRAFT를 바로 활성화 시도 |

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

### 4. 이후 흐름

```
POST /stores/{storeId}/scenarios/{scenarioId}/activate
→ 200

GET /alerts
→ [ALT-01] 알림 목록 조회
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

- [ ]  활성 전환 성공 → `200`
- [ ]  시나리오를 찾을 수 없습니다. → `404` `SCENARIO_NOT_FOUND`
- [ ]  이미 활성 상태입니다. → `409` `SCENARIO_ALREADY_ACTIVE`
- [ ]  DRAFT를 바로 활성화 시도 → `422` `SCENARIO_NOT_SAVED`
- [ ]  다른 사업장의 `storeId` → `404` (`403` 아님)
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

---

> 상태: `REVIEW` · 담당자: 박재명 팀장 · Notion 상세 계약 이관본

## [RES-03] 시나리오 보관 (Stretch)

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Scenario |
| 소유 스키마 | `simulation` |
| 요구사항 | FR-RES-016 (Stretch) |
| 관련 이벤트 | 없음 |

저장 시나리오를 보관(`ARCHIVED`) 상태로 전환합니다. 기본 목록에서 분리되지만 삭제되지는 않습니다.

---

### 1. Request

```
POST /api/v1/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}/archive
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
| scenarioId | 시나리오 ID | String | O | `scn_01JF7` |
| status | 상태. `ARCHIVED` | String(ENUM) | O | `ARCHIVED` |
| archivedAt | 보관 시각 | String | O | `2026-09-05T12:05:00+09:00` |

```json
{
	"scenarioId": "scn_01JF7",
	"status": "ARCHIVED",
	"archivedAt": "2026-09-05T12:05:00+09:00"
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 보관 성공 |
| 404 | `SCENARIO_NOT_FOUND` |
| 409 | `ACTIVE_SCENARIO_NOT_ARCHIVABLE` · 활성 시나리오는 먼저 해제 필요 |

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

### 4. 이후 흐름

```
POST /stores/{storeId}/scenarios/{scenarioId}/archive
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

- [ ]  보관 성공 → `200`
- [ ]  시나리오를 찾을 수 없습니다. → `404` `SCENARIO_NOT_FOUND`
- [ ]  활성 시나리오는 먼저 해제 필요 → `409` `ACTIVE_SCENARIO_NOT_ARCHIVABLE`
- [ ]  다른 사업장의 `storeId` → `404` (`403` 아님)
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

---

## [RES-04] SAVED 시나리오 최신 재평가

| 항목 | 내용 |
| --- | --- |
| 상태 | `REVIEW` |
| 담당자 | 박재명 팀장 |
| 담당 서비스 | Simulation Service (Scenario 도메인) · 공개 진입 Gateway |
| 요구사항 | FR-RES-012, FR-RES-013, FR-RES-020, FR-RES-021 · FR-JOB-003, FR-JOB-006 · BR-048 |
| 인증 | Bearer Access Token |

SAVED 계획을 사용자가 히스토리에서 열거나 재계산을 요청한 경우 최신 확정 Twin으로 재평가한다. ACTIVE 자동 재평가와는 별도 진입점이다.

> **2026-09-10 FE 구현 현황:** 273은 기존 304 히스토리의 명시적 `USER_REQUESTED` 버튼 → Job 상태/복원/재시도 → 원본·버전 검증 후 최신 결과 갱신 연결부를 구현했다. 현재 공개 Gateway RES/JOB/SIM 경로와 인증된 저장 계획 맥락은 미구현이므로 실제 HTTP 통합 완료가 아니다. 샘플에서는 재계산을 비활성화한다. 내부 FE binding은 아래 HTTP DTO와 별개이며 이 API는 **REVIEW 유지**다. [구현 Spec](../../specs/2026-09-10-saved-reevaluation-fe020.md).

`jobType=REEVALUATION`이며 `trigger`는 Job의 `triggerType`으로 저장한다. 시나리오 상세·버전 목록 등 조회 API 자체는 Job을 만들지 않고, 이 RES-04 호출만 `USER_OPENED`·`USER_REQUESTED` Job을 접수한다 (FR-RES-012). ACTIVE의 `TWIN_UPDATED` 자동 재평가는 이 API를 쓰지 않는다 (FR-RES-021). 접수·멱등성·진행 정보·재시도·취소·Worker 실행은 [Simulation Job 상세 계약](../simulation-job-contract.md)을 따른다.

### 1. Request

Authorization과 Idempotency-Key는 필수다. 서버는 현재 사용자·사업장·시나리오 접근을 검증하고 요청 해시를 비교한 뒤 재사용 여부를 결정한다.

`POST /api/v1/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}/reevaluate`



| 필드 | 설명 | 타입 | 필수 |
| --- | --- | --- | --- |
| trigger | USER_OPENED 또는 USER_REQUESTED | enum | O |
| expectedScenarioVersion | 재평가할 불변 ScenarioVersion | integer | O |
| expectedTwinVersion | 클라이언트가 확인한 최신 Twin 버전 | integer | O |
| compareWithSaved | 저장 당시 결과 비교 생성 | boolean | X(기본 true) |

```json
{
  "trigger": "USER_REQUESTED",
  "expectedScenarioVersion": 5,
  "expectedTwinVersion": 14,
  "compareWithSaved": true
}
```

### 2. Response — 202 Accepted

#### Header

| Header | 설명 |
| --- | --- |
| `Location` | `/api/v1/businesses/{businessId}/jobs/{jobId}` · `JOB-01` 상태 조회 |
| `X-Request-Id` | 요청 추적 ID |

#### Body

| 필드 | 설명 | 타입 |
| --- | --- | --- |
| jobId | 재평가 Job ID | string |
| status | QUEUED | enum |
| scenarioId | 대상 계획 | string |
| sourceResultId | 저장 당시 결과 | string |
| targetTwinVersion | 재평가 Twin 버전 | integer |

```json
{
  "jobId": "job_reeval_01",
  "status": "QUEUED",
  "scenarioId": "scn_01",
  "sourceResultId": "res_old",
  "targetTwinVersion": 14
}
```

### 2.1 Response — 200 OK (기존 Job/결과 재사용)

인증·권한·요청 본문 해시 검증 후 같은 Idempotency-Key이면 기존 Job을 우선 반환한다. 다른 키라도 사업장·scenarioId·scenarioVersion·twinVersion·engineVersion이 같으면 기존 진행/완료 Job을 반환한다. 같은 키에 다른 본문은 409 IDEMPOTENCY_KEY_REUSED다. 최신 결과의 존재 자체는 오류가 아니다.

```json
{"jobId":"job_reeval_01","status":"SUCCEEDED","scenarioId":"scn_01","scenarioVersion":5,"sourceResultId":"res_old","targetTwinVersion":14,"reused":true,"resultRef":{"type":"SIMULATION_RESULT","id":"res_latest"}}
```

200 응답은 jobId, status, scenarioId, scenarioVersion, sourceResultId, targetTwinVersion, reused=true, resultRef를 포함한다. 진행 중 또는 실패/취소이면 실제 Job status와 resultRef=null을 반환한다. 실패 시 JOB-01의 retryable을 확인해 JOB-03을 사용하며 같은 의미의 새 Job을 만들지 않는다. Location은 기존 JOB-01이며 신규 접수만 202다. 같은 키 재시도는 원접수의 Engine 버전·원본 결과를 유지한다. 새 키 요청만 현재 Engine 버전으로 의미 키를 평가한다.

### 3. 오류 계약

| HTTP | code | 조건 |
| --- | --- | --- |
| 400 | VALIDATION_ERROR | 형식·필수값·허용 범위 위반 |
| 401 | UNAUTHORIZED | 인증 실패 또는 Access Token 만료 |
| 404 | RESOURCE_NOT_FOUND | 사업장·매장·대상 리소스가 없거나 접근할 수 없음 |
| 409 | VERSION_CONFLICT | 신규 접수 시 현재 Scenario 또는 Twin 버전이 요청 expected 버전과 다름 |
| 409 | IDEMPOTENCY_KEY_REUSED | 같은 사업장·연산 범위·키에 다른 요청 본문 |
| 422 | SCENARIO_NOT_SAVED | 현재 상태가 SAVED가 아님. ACTIVE는 자동 재평가 경로 사용 |

### 4. 프런트 처리

- 신규 202 또는 재사용 200의 Location을 사용한다. QUEUED/RUNNING은 JOB-01을 조회하고 SUCCEEDED는 resultRef를 연다.
- 완료 후 저장 당시 결과와 최신 결과를 함께 유지해 변화량을 표시한다. **변화량 필드는 [SCN-01](scn.md)의 `latestReevaluation.minimumMonthEndBalanceDelta`(금액 차이)와 `cashGapChange`(돈 마르는 시점 변화) 둘이다** (2026-09-14 OQ-047).

### 5. 백엔드·데이터 구현 메모

- SAVED 전체를 순회하는 Scheduler를 MVP에 만들지 않는다.
- scenarioId+scenarioVersion+twinVersion+engineVersion을 멱등 키에 포함하고 기존 완료 결과가 있으면 재사용한다.
- > **2026-09-14 확정 (OQ-047) — 완료 Job 재사용을 접수 전에 조회한다.** `V9`의 부분 유니크 인덱스 `simulation_job_reevaluation_basis_uq (business_id, scenario_version_id, twin_version_no, engine_version) WHERE job_type='REEVALUATION'`가 이미 있으나 **현재 접수 코드는 `QUEUED`·`RUNNING`만 보는 `findActiveByRequestHash`만 조회한다.** 그래서 완료된 재평가가 있는 상태에서 같은 조건으로 재요청하면 INSERT가 인덱스에 걸린 뒤 `resolveExisting(...)`이 requestHash·키 기준으로만 찾아 canonical Job을 놓칠 수 있다. **접수 전에 이 인덱스 키로 완료 Job까지 조회해 `200 reused=true` + `resultRef`로 반환한다.** 생산자는 BE-039.
- 키가 달라도 `(businessId, operationScope=REEVALUATION, requestHash)`가 같은 `QUEUED`·`RUNNING` Job이 있으면 새 Job을 만들지 않고 그 키를 기존 canonical Job에 매핑해 `200 reused=true`를 반환한다.
- 저장 당시 결과는 수정하지 않는다. 재평가 결과는 **`result_type='REEVALUATED'`인 새 Run/Result**로 저장하고 최신 재평가 포인터만 갱신해 여러 재평가 이력을 보존한다 (FR-RES-012, FR-RES-020). `BR-048`의 불변성은 **DB 트리거로 강제되지 않으므로**(`prototype-v6.md` §144) 이 저장 경로가 지켜야 한다.
- `scenario_evaluation`에 `evaluation_type='LATEST_REEVALUATION'` 행을 추가하고 **`previous_evaluation_id`·`latest_twin_version_id`·`delta_summary`를 채운다** — 세 컬럼 모두 `V1`에 이미 있으나 현재 INSERT 컬럼 목록에 없어 항상 `NULL`이다. `is_stale`도 현재 리터럴 `false`이며 최신 Twin 비교로 판정해야 한다.
- **저장 경로가 `FINAL`만 허용한다.** `JdbcScenarioLifecycleRepository.finalResult(...)`가 `result_type != 'FINAL'`이면 `RESULT_NOT_FOUND`를 던져 `REEVALUATED` 결과를 붙일 수 없다. `FINAL`·`REEVALUATED` 둘 다 허용하도록 완화한다 (`PREVIEW` 거부는 유지 — `BR-016`). 참고로 `SimulationResultReadTool`은 이미 `IN ('FINAL','REEVALUATED')`로 둘 다 읽는다.
- 재평가 성공이 SAVED를 자동으로 ACTIVE로 바꾸지 않는다. 활성화는 사용자 명시 동작(RES-02)뿐이다.
- 진행 정보는 `PREPARING → CALCULATING(unit=PERIOD) → SAVING(unit=RESULT)`이며 실행 제한은 기본 60초다.
- 사용자 요청 재평가는 ACTIVE 자동 재평가보다 Worker 우선순위가 높다.

### 6. 검증 항목

- [ ] 목록 조회만으로 Job이 생성되지 않는다.
- [ ] 상세 GET만으로 Job이 생성되지 않고, RES-04 호출에서만 접수된다.
- [ ] 같은 불변 ScenarioVersion·Twin·Engine 조합의 중복 요청이 계산을 한 번만 실행하고 기존 Job ID를 반환한다.
- [ ] 다른 키·같은 요청 본문을 실행 중에 재요청 → 새 Job 없이 `200` `reused=true`, 같은 `jobId`.
- [ ] SAVED 내용을 수정해 ScenarioVersion이 증가하면 기존 결과를 재사용하지 않는다.
- [ ] 재평가 성공 후에도 저장 당시 결과가 남아 있고 변화량을 비교할 수 있다.
- [ ] 재평가 성공이 시나리오 상태를 SAVED에서 ACTIVE로 바꾸지 않는다.


---

> 상태: `REVIEW` · 담당자: 최태선 · Notion 상세 계약 이관본

## [RES-05] 시나리오 버전 목록 조회

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Scenario |
| 소유 스키마 | `simulation` |
| 요구사항 | FR-RES-010, FR-SIM-018, NFR-004 |
| 관련 이벤트 | 없음 |

시나리오 버전별 카드 · 정책 · 가정 Snapshot과 결과를 조회합니다. 과거 입력 근거를 다시 확인할 때 사용합니다.

---

### 1. Request

```
GET /api/v1/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}/versions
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
| content | 버전 목록 | Array | O | `[{}]` |
| scenarioVersion | 시나리오 버전 | number | O | 7 |
| createdAt | 생성 시각 | String | O | `2026-09-05T11:35:00+09:00` |
| cardCount | 카드 수 | number | O | 3 |
| lockedCardCount | 잠긴 카드 수 | number | O | 1 |
| operatingPolicy | v6 OperatingPolicy Snapshot. 기본 예상은 null | object/null | O | 공통 계약 참조 |
| baseTwinVersion | 기준 Twin 버전 | number | O | 18 |
| resultId | 해당 버전의 결과 ID | String | X | `res_01JG8` |
| snapshotId | Snapshot ID | String | X | `snp_01JJ7` |
| isCurrent | 현재 버전 여부 | boolean | O | true |

```json
{
  "content": [
    {
      "scenarioVersion": 7,
      "createdAt": "2026-09-05T11:35:00+09:00",
      "cardCount": 3,
      "lockedCardCount": 1,
      "operatingPolicy": {
        "profileType": "KEEP_RESERVE",
        "reserveRatio": 0.3,
        "basis": "BASELINE_REVENUE",
        "targetMetric": "MONTH_END_CASH_BALANCE",
        "policyVersion": "V6_20260908"
      },
      "baseTwinVersion": 18,
      "resultId": "res_01JG8",
      "snapshotId": "snp_01JJ7",
      "isCurrent": true
    }
  ],
  "page": {
    "number": 0,
    "size": 20,
    "totalElements": 7,
    "totalPages": 1
  }
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 조회 성공 |
| 404 | `SCENARIO_NOT_FOUND` |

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

### 4. 이후 흐름

```
GET /stores/{storeId}/scenarios/{scenarioId}/versions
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
- [ ]  시나리오를 찾을 수 없습니다. → `404` `SCENARIO_NOT_FOUND`
- [ ]  다른 사업장의 `storeId` → `404` (`403` 아님)
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

---

> 상태: `REVIEW` · 담당자: 최태선 · Notion 상세 계약 이관본

## [RES-06] 시나리오 비교

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Simulation — Scenario는 내부 도메인 |
| 소유 스키마 | `simulation` |
| 요구사항 | FR-RES-002, FR-RES-003, FR-RES-004, FR-RES-017 · FR-TWIN-011, FR-TWIN-014 · FR-SIM-007, FR-SIM-009, FR-SIM-010, FR-SIM-011 · NFR-035 · BR-007, BR-008, BR-028 |
| 관련 이벤트 | 없음 |

기준 미래와 최대 3개 시나리오를 동일 기간 축에서 비교합니다. 조건 · 최저 잔액 · Cash Gap · 안전마진 · 비용 · 지연을 함께 반환합니다.

---

### 1. Request

```
GET /api/v1/businesses/{businessId}/stores/{storeId}/scenarios/compare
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

`/api/v1/businesses/biz_01JAV8/stores/str_01JAV8/scenarios/compare?scenarioIds=scn_01JG2,scn_01JF7&includeBaseline=true&granularity=MONTHLY`

| key | 설명 | 타입 | 기본값 | 필수 | 예시 |
| --- | --- | --- | --- | --- | --- |
| scenarioIds | 비교 대상 (콤마 구분, 최대 3개) | String | - | O | `scn_01JG2,scn_01JF7` |
| includeBaseline | 기준 미래 포함 여부 | boolean | true | X | true |
| granularity | 집계 단위. `MONTHLY` \| `DAILY` | String(ENUM) | `MONTHLY` | X | `MONTHLY` |

---

### 2. Response — 200 OK

#### Header

| key | 설명 | 예시 |
| --- | --- | --- |
| `X-Request-Id` | 요청 추적 ID | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| period.from / to | 비교 기간 | String | O | `2026-09-05` |
| period.granularity | 집계 단위. `MONTHLY` \| `DAILY` | String(ENUM) | O | `MONTHLY` |
| twinVersion | 기준 Twin 버전 | number | O | 18 |
| columns | 비교 열 목록 | Array | O | `[{}]` |
| columns[].key | 열 식별자. `BASELINE` \| 시나리오 ID | String | O | `BASELINE` |
| columns[].label | 표시명 | String | O | `기준 미래` |
| columns[].resultId | 결과 ID. 기준 미래는 없음 | String | X | `res_01JG8` |
| columns[].resultKind | 결과 종류. `FINAL` \| `REEVALUATED` | String(ENUM) | X | `FINAL` |
| columns[].operatingPolicy | v6 OperatingPolicy Snapshot, BASELINE은 null | object/null | O | 공통 계약 참조 |
| columns[].goalEvaluation | 해당 resultId의 목표 평가, BASELINE은 null | object/null | O | SIM-02와 동일 |
| columns[].conditions | 적용 조건 목록 | Array | O | `["직원 1명 채용(10월, 잠금)"]` |
| columns[].metrics.riskResolution | 이 열 지표의 계산 해상도. `DAILY` \| `MONTHLY`. 요청 `granularity`와 같다 | String(ENUM) | O | `MONTHLY` |
| columns[].metrics.firstCashGapAt | Cash Gap 최초일. **`DAILY`일 때만** | String | X | `null` |
| columns[].metrics.firstReserveBreachAt | 최소 유지 잔액 미달 최초일. **`DAILY`일 때만** | String | X | `null` |
| columns[].metrics.minimumBalance / minimumBalanceAt | 30일 일별 최저 잔액과 발생일. **`DAILY`일 때만** | number / String | X | `null` |
| columns[].metrics.minimumReserveMargin | `minimumBalance - minimumReserveAmount`. **`DAILY`일 때만**. 월별 목표 마진과 다름 | number | X | `null` |
| columns[].metrics.firstCashGapMonth | 월말 잔액이 0원 미만인 최초 월. **`MONTHLY`일 때만** | String | X | `2027-02` |
| columns[].metrics.firstReserveBreachMonth | 월말 잔액이 `minimumReserveAmount` 미만인 최초 월. **`MONTHLY`일 때만** | String | X | `2027-01` |
| columns[].metrics.minimumMonthEndBalance / minimumMonthEndBalanceMonth | 최저 월말 잔액과 그 월. **`MONTHLY`일 때만** | number / String | X | `-840000 / 2027-02` |
| columns[].metrics.minimumGoalMargin | `min(월말 잔액 - 해당 월 목표)`. 월별 목표가 없으면 null. **`MONTHLY`일 때만** | number\|null | X | `-3840000` |
| columns[].metrics.totalCost | 총 비용(원) | number | O | 18400000 |
| columns[].metrics.scheduleDelayDays | 일정 지연(일) | number | O | 30 |
| columns[].metrics.endingBalance | 기말 잔액(원) | number | O | 4120000 |
| columns[].series | 월별 cashIn/cashOut/netCashFlow/endingBalance. 성과 그래프는 netCashFlow | Array | O | `[{}]` |
| dataOrigin.actualUntil | 실제 데이터 구간 종료일 | String | O | `2026-09-04` |
| dataOrigin.expectedUntil | 예정 데이터 구간 종료일 | String | O | `2026-10-04` |
| dataOrigin.assumptionFrom | 가정 기반 구간 시작일 | String | O | `2026-10-05` |

```json
{
  "period": { "from": "2026-09-05", "to": "2027-09-04", "granularity": "MONTHLY" },
  "twinVersion": 18,
  "columns": [
    {
      "key": "BASELINE",
      "label": "기준 미래",
      "conditions": [],
      "metrics": {
        "riskResolution": "MONTHLY",
        "firstCashGapMonth": null,
        "firstReserveBreachMonth": "2026-09",
        "minimumMonthEndBalance": 2410000,
        "minimumMonthEndBalanceMonth": "2026-09",
        "minimumGoalMargin": null,
        "totalCost": 0,
        "scheduleDelayDays": 0,
        "endingBalance": 8120000
      },
      "series": [{ "month": "2026-10", "endingBalance": 9820000 }]
    },
    {
      "key": "scn_01JG2",
      "label": "10월 채용 + 12월 머신",
      "resultId": "res_01JG8",
      "resultKind": "FINAL",
      "conditions": ["직원 1명 채용(10월, 잠금)", "커피머신 구매(12월, 6개월 분할)"],
      "metrics": {
        "riskResolution": "MONTHLY",
        "firstCashGapMonth": "2027-02",
        "firstReserveBreachMonth": "2027-01",
        "minimumMonthEndBalance": -840000,
        "minimumMonthEndBalanceMonth": "2027-02",
        "minimumGoalMargin": -3840000,
        "totalCost": 18400000,
        "scheduleDelayDays": 30,
        "endingBalance": 4120000
      },
      "series": [{ "month": "2026-10", "endingBalance": 9410000 }]
    }
  ],
  "dataOrigin": { "actualUntil": "2026-09-04", "expectedUntil": "2026-10-04", "assumptionFrom": "2026-10-05" }
}
```

#### 위험 지표 해상도 정렬 — REVIEW, 2026-09-11

`metrics`가 `granularity`와 무관하게 일자형 필드 하나로 되어 있었다. `granularity=MONTHLY` 요청에
`firstCashGapAt: "2027-02-25"` 같은 **일자**를 담으면 월말 배열 평가값을 월중 발생일처럼 보이게 해
`BR-008`·`FR-SIM-007`의 해상도 분리가 무너진다. [계산 API 보완안 §5](../financial-calculation.md#5-위험-지표의-해상도)의
`dailyRisk`·`monthlyRisk` 이름을 그대로 쓰도록 정렬했다. 같은 결함이 `DASH-01`에도 있었다 —
[OQ-035](../../open-questions.md) 참조.

| 이전 이름 | 현재 이름 | 정정 사유 |
| --- | --- | --- |
| `safetyMargin` | `DAILY`는 `minimumReserveMargin`, `MONTHLY`는 `minimumGoalMargin` | §5가 "API에서 둘을 `safetyMargin` 하나로 합치지 않는다"고 금지했다. 이전 예시값 `-590000`은 SIM-02 `dailyRisk.minimumReserveMargin`과 같은 **일별** 마진이었다 |
| `firstCashGapAt` / `firstReserveBreachAt` | `MONTHLY`에서는 `firstCashGapMonth` / `firstReserveBreachMonth` | 월별 축 값에 일자 이름을 붙이면 월중 판정이 있는 것처럼 읽힌다 |
| `minimumBalance` | `MONTHLY`에서는 `minimumMonthEndBalance` (+ `minimumMonthEndBalanceMonth`) | SIM-02 `monthlyRisk`와 같은 이름. 일별 최저(월중)와 다른 값이다 |
| — | `riskResolution` 신설 | 응답만 보고 이 열이 어떤 해상도인지 확인할 수 있어야 한다 |

`granularity=DAILY`면 일별 이름 5개를, `MONTHLY`면 월별 이름 5개를 담는다. **둘을 동시에 담지 않고
빈 쪽을 `0`이나 월말일로 채우지 않는다.** `minimumGoalMargin`은 월별 보유 목표가 없는 `BASELINE`에서
`null`이며 `0`으로 채우지 않는다 (BR-007).

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 조회 성공 |
| 400 | `TOO_MANY_SCENARIOS` · 4개 이상 요청 |
| 404 | `SCENARIO_NOT_FOUND` |
| 422 | `NO_RESULT_TO_COMPARE` · 계산 결과 없는 시나리오 포함 |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 400,
  "code": "TOO_MANY_SCENARIOS",
  "message": "한 번에 3개까지 비교할 수 있습니다.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
GET /stores/{storeId}/scenarios/compare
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
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  조회 성공 → `200`
- [ ]  4개 이상 요청 → `400` `TOO_MANY_SCENARIOS`
- [ ]  시나리오를 찾을 수 없습니다. → `404` `SCENARIO_NOT_FOUND`
- [ ]  계산 결과 없는 시나리오 포함 → `422` `NO_RESULT_TO_COMPARE`
- [ ]  다른 사업장의 `storeId` → `404` (`403` 아님)
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가
- [ ]  `metrics.riskResolution`이 요청 `granularity`와 같고 해당 해상도의 필드만 담긴다
- [ ]  `MONTHLY` 응답에 일자형 위험 필드가 없고, `DAILY` 응답에 월형 위험 필드가 없다
- [ ]  `minimumReserveMargin`과 `minimumGoalMargin`을 `safetyMargin` 하나로 합치지 않는다
- [ ]  `BASELINE` 열의 `operatingPolicy`·`goalEvaluation`·`minimumGoalMargin`이 `null`이고 `0`이 아니다
- [ ]  모든 열이 같은 `twinVersion`·같은 기간 축이며 다른 저장 버전의 결과를 섞지 않는다
