# 비동기 Job API

2026-09-19 S15P21A308-300 / FE-010 후속: 공개 JOB-01이 소유자·사업장·매장 검증 후
Simulation OPTIMIZATION Job도 반환한다. 성공 참조는 `resultRef={type:"OPTIMIZATION_RUN",id:"opt_..."}`이다.
공개 JOB-04는 동일한 소유 검증 후 기존 Simulation 취소 계약을 중계한다. QUEUED는 200/CANCELLED,
RUNNING은 202/RUNNING 접수이며 JOB-01로 확정 상태를 확인한다. Financial Job 취소로 확대하지 않는다.

2026-09-16 BE-020 후속 사용자 승인: JOB-01/03에 Financial `twin_build_job`의 TWIN_BUILD를
추가한다. 기존 IMPORT 분기는 유지하며, Simulation 전체 Job 연결 완료를 뜻하지 않는다.
TWIN 성공의 `resultRef={type:"TWIN",twinVersion:18}`은 공개 버전 번호로 조회한다.
이 변형에서는 `resultRef.id`가 필요하지 않다. 부분 분석 성공과 시뮬레이션 준비 완료는 다르다.
[생성·복원·재시도와 부분 결과 계약](../twin-public-partial.md)을 따른다.

> 2026-09-14 S15P21A308-240 / BE-009 [사용자 승인 명세 저장·완료 계약](../../specs/2026-09-14-delivery-statement-storage-contract-be009.md):
> IMPORT Job은 Financial의 `sync_job`에서 조회한다. 명세 행·결과를 영속 저장하면 SUCCEEDED이며
> 입금 완료나 Twin 갱신 완료를 뜻하지 않는다. `resultRef.type=IMPORT`, `resultRef.id=imp_...`로
> IMP-03을 조회하여 `createdEvents`·`cashFlowStatus`를 확인한다. 공개 JOB-01/03의 Financial IMPORT 분기를 구현했다. 이 변경으로 Simulation Job 조회·취소를 구현한 것은 아니다. 팀 전체 READY와 공유 환경 배포는 별도다.

> ID 접두사: `JOB` · 등록 4건 · 기준 버전: v1.5

비동기 작업 상태·재시도·취소 계약을 관리한다. 공통 인증·오류·날짜·금액 규칙은 [API 공통 규약](../common.md)을 따른다.

| ID | API 이름 | Method | Path | 상태 | 담당자 |
| --- | --- | --- | --- | --- | --- |
| `JOB-01` | Job 상태 조회 | `GET` | `/businesses/{businessId}/jobs/{jobId}` | `REVIEW` | 최태선 |
| `JOB-02` | 진행 중 Job 목록 조회 | `GET` | `/businesses/{businessId}/jobs` | `REVIEW` | 최태선 |
| `JOB-03` | 실패 Job 재시도 | `POST` | `/businesses/{businessId}/jobs/{jobId}/retry` | `REVIEW` | 최태선 |
| `JOB-04` | Job 취소 (Stretch) | `POST` | `/businesses/{businessId}/jobs/{jobId}/cancel` | `REVIEW` | 최태선 |

## 상세 명세

> 상태: `REVIEW` · 담당자: 최태선 · Notion 상세 계약 이관본

## [JOB-01] Job 상태 조회

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Gateway API |
| 소유 스키마 | `financial` · `simulation` (Gateway가 소유 서비스 조회를 중계; 별도 AI 대화 Job 저장소 없음) |
| 요구사항 | FR-JOB-002, FR-JOB-003, FR-JOB-004, FR-JOB-006, FR-JOB-007 |
| 관련 이벤트 | 없음 |
| 상태 | ⚠️ **구현 전 스키마·인프라 작업 필요** |

AI_CFO는 Simulation 서비스가 소유하고 성공 시 resultRef={type:AI_CFO,id:agentRunId}로 AI-09를 조회한다. JOB-02의 type 필터도 AI_CFO를 허용한다. 동기·무저장 챗봇 AI-11과는 별개다.

모든 비동기 작업(동기화 · Import · Twin 생성 · Simulation · 탐색 · 재평가 · 백테스트)이 이 엔드포인트를 공유합니다. 새로고침 후에도 같은 `jobId`로 진행 상황이 복원됩니다.

---

### 1. Request

```
GET /api/v1/businesses/{businessId}/jobs/{jobId}
```

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `businessId` | 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |
| `jobId` | Job ID | String | O | `job_01JM1M7XKPZ9WY2RTBCDEF` |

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
| jobId | Job ID | String | O | `job_01JL1` |
| requestId | 요청 추적 ID | String | O | `9f1c3a5e-2b41-...` |
| type | 작업 유형. `INITIAL_SYNC` \| `INCREMENTAL_SYNC` \| `IMPORT` \| `TWIN_BUILD` \| `SIMULATION` \| `OPTIMIZATION` \| `LIMIT_ANALYSIS` \| `REEVALUATION` \| `BACKTEST` \| `AI_CFO` | String(ENUM) | O | `OPTIMIZATION` |
| status | Job 상태. `QUEUED` \| `RUNNING` \| `SUCCEEDED` \| `FAILED` \| `CANCELLED` | String(ENUM) | O | `SUCCEEDED` |
| progress | 진행률. 0~100. **같은 단위의 `totalCount`를 알 때만 채우고 모르면 null** (OQ-018) | number | X | 100 |
| phase | 현재 단계. 공통 완료 `COMPLETED`; Simulation 서비스 장기 Job(`SIMULATION`·`OPTIMIZATION`·`REEVALUATION`·`BACKTEST`)은 `PREPARING` \| `CALCULATING` \| `SAVING`을 사용하고 `QUEUED`에서는 null | String(ENUM) | X | `COMPLETED` |
| unit | 처리 단위. Simulation·재평가·Backtest `PERIOD`, Optimization `CANDIDATE`, 저장 `RESULT`. 건수 개념이 없으면 null | String(ENUM) | X | `CANDIDATE` |
| processedCount | 현재 단계의 실제 처리 건수. 건수 개념이 없으면 null | number | X | 100 |
| totalCount | 현재 단계의 전체 건수. 추정 불가 시 null. **추정값을 만들지 않는다** | number | X | 100 |
| updatedAt | 진행 정보 갱신 시각. 최대 1초 또는 설정한 처리 묶음마다 갱신 | String | X | `2026-09-09T12:00:00+09:00` |
| retryable | 재시도 가능 여부 | boolean | O | false |
| error | 실패 원인. 정상이면 null | Object | X | `null` |
| error.code | 오류 코드 | String | O | `FILE_ROW_PARSE_ERROR` |
| error.message | 오류 메시지 | String | O | `88행 금액 형식 오류` |
| error.hint | 대응 안내 | String | X | `오류 행을 건너뛰고 재시도할 수 있습니다.` |
| resultRef | 결과 리소스 위치 | Object | X | `{}` |
| resultRef.type | 결과 유형. `SIMULATION_RESULT` \| `OPTIMIZATION` \| `IMPORT` \| `TWIN` \| `LIMIT_ANALYSIS` \| `BACKTEST` \| `AI_CFO` | String(ENUM) | O | `OPTIMIZATION` |
| resultRef.id | 결과 ID | String | O | `opt_01JL9` |
| staleTwin | 실행 중 Twin 갱신됨 → 재실행 안내 | boolean | O | false |
| lastSucceededAt | 실패 시 마지막 성공 시각 | String | X | `2026-09-05T11:44:00+09:00` |
| startedAt / finishedAt | 시작·종료 시각 | String | X | `2026-09-05T11:45:00+09:00` |

**진행 중**

```json
{
  "jobId": "job_01JM1",
  "type": "SIMULATION",
  "status": "RUNNING",
  "progress": 45,
  "phase": "CALCULATING",
  "unit": "PERIOD",
  "processedCount": 18,
  "totalCount": 40,
  "updatedAt": "2026-09-05T11:45:03+09:00",
  "retryable": true,
  "error": null,
  "resultRef": null,
  "startedAt": "2026-09-05T11:45:00+09:00",
  "finishedAt": null
}
```

**완료**

```json
{
  "jobId": "job_01JL1",
  "type": "OPTIMIZATION",
  "status": "SUCCEEDED",
  "progress": 100,
  "phase": "COMPLETED",
  "processedCount": 100,
  "totalCount": 100,
  "retryable": false,
  "resultRef": { "type": "OPTIMIZATION", "id": "opt_01JL9" },
  "staleTwin": false,
  "finishedAt": "2026-09-05T11:45:08+09:00"
}
```

**실패**

```json
{
  "jobId": "job_01JL2",
  "type": "IMPORT",
  "status": "FAILED",
  "progress": 62,
  "phase": "SAVING",
  "retryable": true,
  "error": {
    "code": "FILE_ROW_PARSE_ERROR",
    "message": "88행 금액 형식 오류",
    "hint": "오류 행을 건너뛰고 재시도할 수 있습니다."
  },
  "lastSucceededAt": "2026-09-05T11:44:00+09:00",
  "resultRef": null
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 조회 성공 |
| 404 | `JOB_NOT_FOUND` |

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 404,
  "code": "JOB_NOT_FOUND",
  "message": "작업을 찾을 수 없습니다.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
GET /jobs/{jobId}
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

### 6. ⚠️ 구현 전 필요한 것

**1. Job 저장소가 도메인별로 나뉜다**

`GET .../jobs/{jobId}` 하나로 모든 Job을 조회하지만 Job은 도메인 소유 서비스별 저장소에 있다. AI 질의응답은 동기 응답이라 Job 을 만들지 않으므로 이 계약에 포함되지 않는다 (FR-AI-021).

```
financial.SYNC_JOB        INITIAL_SYNC / INCREMENTAL_SYNC / RECONCILIATION / IMPORT
simulation.SIMULATION_JOB SIMULATION / OPTIMIZATION / REEVALUATION / BACKTEST
```

컬럼 구성도 다르다. `SYNC_JOB`은 `processed_count`·`created_count`·`duplicate_count`를, `SIMULATION_JOB`은 `generated_candidate_count`·`evaluated_candidate_count`·`infeasible_reason`을 가진다.

| 안 | 내용 | 영향 |
| --- | --- | --- |
| **A** | `jobId` 접두어 또는 등록된 owner로 분기. Gateway API가 소유 서비스의 Adapter를 조회해 공통 형태로 변환 | Gateway에 매핑 로직. 응답 스키마는 하나로 유지 |
| B | Job 테이블 통합 | 마이그레이션 큼. 서비스 간 스키마 소유 원칙 위반 |
| C | `/sync-jobs/{id}`, `/simulation-jobs/{id}`로 분리 | 클라이언트 폴링 코드가 도메인별로 나뉨 |

**A를 권장한다.** 클라이언트는 어떤 작업이든 `jobId` 하나로 폴링하면 되고, 서비스 경계도 지켜진다.

**2. 유형별 상세 필드**

응답의 `processedCount`·`totalCount`는 현재 처리 단계와 단위를 기준으로 매핑한다. Simulation 계열은 [상세 계약](../simulation-job-contract.md)의 PERIOD/CANDIDATE/RESULT 규칙을 따른다. SYNC의 단계 목록·부분 실패 전달 필드는 관련 담당자가 별도로 합의해야 하며, 저장소 컬럼이나 프로토타입 수치를 공통 진행률로 그대로 복사하지 않는다.

BE-009 IMPORT 구현: count 단위는 파일의 비어 있지 않은 데이터 행이며 생성 현금흐름 수가 아니다.
PREPARING에서 원본/검증을 확인하고 SAVING에서 정상·오류 제외·확인된 중복 행의 처리 수를 센다.
진행률은 commit 전 100 미만이며, 명세와 완료 결과가 commit되면 COMPLETED/100으로 전환한다.
입금일이 없다는 이유로 Job을 RUNNING에 남기지 않는다. 실패한 저장 트랜잭션의 수를 완료 건수로 표시하지 않는다.

S15P21A308-241 / BE-010의 POS 표준 CSV도 같은 IMPORT Job 경로와 행 수 단위를 사용한다.
오류가 여러 개인 행은 한 번만 제외 수에 센다. POS 일별 매출·계보·결과의 commit으로 성공하며,
`appliedRows + skippedRows + duplicatedRows = totalRows`다. 현금흐름/Twin 반영 완료는 아니다.
[BE-010 Spec](../../specs/2026-09-15-import-validation-be010.md).

2026-09-09 FE-020은 [내부 표시 모델/주입 adapter](../../specs/2026-09-09-job-status-fe020.md)까지만 구현한다. 이 모델의 scope·steps·count·result는 wire DTO가 아니며 새로운 응답 필드로 확정한 것이 아니다. JOB-01~03의 REVIEW 상태와 실제 HTTP 연동 경계는 유지한다.

---

### 7. 검증 항목

- [ ]  조회 성공 → `200`
- [ ]  작업을 찾을 수 없습니다. → `404` `JOB_NOT_FOUND`
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

---

> 상태: `REVIEW` · 담당자: 최태선 · Notion 상세 계약 이관본

## [JOB-02] 진행 중 Job 목록 조회

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Gateway API |
| 소유 스키마 | `financial` · `simulation` (소유 서비스 조회 중계; AI-11 제외) |
| 요구사항 | FR-JOB-004, E2E-09 |
| 관련 이벤트 | 없음 |

새로고침 후 진행 중이던 작업을 복원할 때 사용합니다. 중복 Job을 생성하지 않고 기존 Job의 진행 상황을 이어서 표시합니다. AI 질의응답은 Job 을 만들지 않으므로 이 목록에 나타나지 않습니다 (FR-AI-021).

---

### 1. Request

```
GET /api/v1/businesses/{businessId}/jobs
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

`/api/v1/businesses/biz_01JAV8/jobs?status=QUEUED,RUNNING&type=OPTIMIZATION`

| key | 설명 | 타입 | 기본값 | 필수 | 예시 |
| --- | --- | --- | --- | --- | --- |
| status | 상태 필터 (콤마 다중). JobStatus | String(ENUM) | 전체 상태 | X | `QUEUED,RUNNING` |
| type | 작업 유형 필터 (콤마 다중). JobType 값을 사용 | String(ENUM) | 전체 유형 | X | `OPTIMIZATION` |

---

### 2. Response — 200 OK

#### Header

| key | 설명 | 예시 |
| --- | --- | --- |
| `X-Request-Id` | 요청 추적 ID | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

#### Body

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| content | 진행 중 Job 목록 | Array | O | `[{}]` |
| content[].jobId | Job ID | String | O | `job_01JM1` |
| content[].type | 작업 유형. JobType | String(ENUM) | O | `SIMULATION` |
| content[].status | Job 상태. `QUEUED` \| `RUNNING` | String(ENUM) | O | `RUNNING` |
| content[].progress | 진행률 (0~100). 같은 단위의 `totalCount`를 알 때만 채우고 모르면 null (OQ-018) | number | X | 45 |
| content[].phase | 현재 단계. Simulation·Optimization·재평가·Backtest는 `PREPARING` \| `CALCULATING` \| `SAVING`, `QUEUED`에서는 null | String | X | `CALCULATING` |
| content[].unit | 처리 단위. `PERIOD` \| `CANDIDATE` \| `RESULT`. 건수 개념이 없으면 null | String(ENUM) | X | `PERIOD` |
| content[].processedCount | 현재 단계의 처리 건수 | number | X | 18 |
| content[].totalCount | 현재 단계의 전체 건수. 추정 불가 시 null | number | X | 40 |
| content[].startedAt | 시작 시각 | String | X | `2026-09-05T11:45:00+09:00` |
| page | 페이지 정보 | Object | O | `{}` |

```json
{
  "content": [
    { "jobId": "job_01JG9", "type": "REEVALUATION", "status": "RUNNING", "phase": "CALCULATING", "unit": "RESULT", "processedCount": 7, "totalCount": 10, "progress": 70 }
  ],
  "page": { "number": 0, "size": 20, "totalElements": 1, "totalPages": 1 }
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 조회 성공 (진행 중 Job 없으면 빈 배열) |
| 400 | `VALIDATION_ERROR` · `status`·`type`에 정의되지 않은 값 전달 |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 400,
  "code": "VALIDATION_ERROR",
  "message": "`status`·`type`에 정의되지 않은 값 전달",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
GET /jobs
→ 200
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 시각은 offset 포함(`+09:00`). 없으면 클라이언트가 자기 타임존으로 해석한다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  조회 성공 (진행 중 Job 없으면 빈 배열) → `200`
- [ ]  `status`·`type`에 정의되지 않은 값 전달 → `400` `VALIDATION_ERROR`
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

---

> 상태: `REVIEW` · 담당자: 최태선 · Notion 상세 계약 이관본

## [JOB-03] 실패 Job 재시도

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Gateway API |
| 소유 스키마 | `financial` · `simulation` (소유 서비스 조회 중계; AI-11 제외) |
| 요구사항 | FR-JOB-005, NFR-003, NFR-016 |
| 관련 이벤트 | 없음 |

실패한 Job을 안전한 경우에 한해 재시도합니다. 재시도가 중복 거래·중복 결과를 만들지 않습니다.

---

### 1. Request

```
POST /api/v1/businesses/{businessId}/jobs/{jobId}/retry
```

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `businessId` | 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |
| `jobId` | Job ID | String | O | `job_01JM1M7XKPZ9WY2RTBCDEF` |

#### Header

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `Authorization` | 액세스 토큰 | String | O | `Bearer eyJhbGciOi...` |
| `Idempotency-Key` | 중복 실행 방지 | String(UUID) | O | `4e2b8c1a-7f3d-4b21-9c8e-1a2b3c4d5e6f` |
| `X-Request-Id` | 요청 추적 ID. 없으면 서버 생성 | String | X | `9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11` |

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
| jobId | 재시도 Job ID | String | O | `job_01JL3` |
| retriedFromJobId | 원본 Job ID | String | O | `job_01JL2` |
| type | 작업 유형. JobType | String(ENUM) | O | `IMPORT` |
| status | Job 상태. `QUEUED` | String(ENUM) | O | `QUEUED` |

```json
{
  "jobId": "job_01JL3",
  "retriedFromJobId": "job_01JL2",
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
| 202 | 재시도 접수 |
| 404 | `JOB_NOT_FOUND` |
| 409 | `JOB_NOT_RETRYABLE` · `retryable: false` |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 404,
  "code": "JOB_NOT_FOUND",
  "message": "작업을 찾을 수 없습니다.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 5. 이후 흐름

```
POST /jobs/{jobId}/retry
→ 202 { jobId }
   Location: .../jobs/{jobId}

GET .../jobs/{jobId}
→ 200 { status: "RUNNING", progress }
← 2초 간격

GET .../jobs/{jobId}
→ 200 { status: "SUCCEEDED", resultRef }
```

권한이 확인된 영속 접수 Job이 아직 실행되지 않았으면 `QUEUED`를 반환한다. 영속 접수 기록이 없는 ID나 접근할 수 없는 Job은 `404`로 처리한다 (FR-JOB-004, [API 공통 규약](../common.md#9-비동기-처리-202--job-폴링)).

---

### 6. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 타 사업장 자원은 `403`이 아니라 `404`로 처리한다 | [API 공통 규약](../common.md#2-인증--권한) |
| 동일 `Idempotency-Key` 재요청은 새 자원을 만들지 않는다 | [API 공통 규약](../common.md#9-비동기-처리-202--job-폴링) |
| 이벤트 발행은 Outbox를 거친다. `KafkaTemplate`을 직접 부르지 않는다 | NFR-020 |
| 실행 중 데이터가 갱신돼도 시작 시점 버전으로 완료한다 | [API 공통 규약](../common.md#11-구현-시-반드시-지킬-것) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 7. 검증 항목

- [ ]  재시도 접수 → `202`
- [ ]  작업을 찾을 수 없습니다. → `404` `JOB_NOT_FOUND`
- [ ]  `retryable: false` → `409` `JOB_NOT_RETRYABLE`
- [ ]  `Location` 헤더가 있는가
- [ ]  동일 `Idempotency-Key` 재요청 → 자원이 1개
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

---

> 상태: `REVIEW` · 담당자: 최태선 · Notion 상세 계약 이관본

## [JOB-04] Job 취소 (Stretch)

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Gateway API |
| 소유 스키마 | `financial` · `simulation` (조회) |
| 요구사항 | FR-JOB-008 (Stretch) |
| 관련 이벤트 | 없음 |

오래 걸리는 탐색 Job을 취소합니다. 취소된 Job의 결과는 최종 저장 결과로 사용하지 않습니다.

Simulation 계열은 QUEUED의 즉시 취소만 아래 200 예시를 사용한다. RUNNING은 202와 `jobId, status=RUNNING, cancelRequestedAt`을 반환하고, JOB-01로 CANCELLED 확정을 확인한다. 취소 대기 재요청은 202, 이미 CANCELLED는 200이다. 취소 요청과 결과 저장의 DB 확정 순서로 승자를 결정한다.

---

### 1. Request

```
POST /api/v1/businesses/{businessId}/jobs/{jobId}/cancel
```

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `businessId` | 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |
| `jobId` | Job ID | String | O | `job_01JM1M7XKPZ9WY2RTBCDEF` |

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
| jobId | Job ID | String | O | `job_01JL1` |
| status | Job 상태. `CANCELLED` | String(ENUM) | O | `CANCELLED` |
| cancelledAt | 취소 시각 | String | O | `2026-09-05T11:46:00+09:00` |

```json
{
	"jobId": "job_01JL1",
	"status": "CANCELLED",
	"cancelledAt": "2026-09-05T11:46:00+09:00"
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 취소 완료 |
| 202 | Simulation RUNNING 취소 요청 접수; 실제 중단 전 |
| 404 | `JOB_NOT_FOUND` |
| 409 | `JOB_ALREADY_FINISHED` |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 404,
  "code": "JOB_NOT_FOUND",
  "message": "작업을 찾을 수 없습니다.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
POST /jobs/{jobId}/cancel
→ QUEUED: 200 CANCELLED
→ RUNNING: 202 → JOB-01 조회 → CANCELLED
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 시각은 offset 포함(`+09:00`). 없으면 클라이언트가 자기 타임존으로 해석한다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| 타 사업장 자원은 `403`이 아니라 `404`로 처리한다 | [API 공통 규약](../common.md#2-인증--권한) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  대기 Job 취소 완료 → `200`
- [ ]  실행 중 취소 → `202`, 중단 확인 뒤 CANCELLED
- [ ]  취소/완료 경합 및 반복 취소 응답 검증
- [ ]  작업을 찾을 수 없습니다. → `404` `JOB_NOT_FOUND`
- [ ]  이미 완료된 작업입니다. → `409` `JOB_ALREADY_FINISHED`
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가
# Simulation 계열 JOB 계약 보완

JOB-01 진행 정보, JOB-03 사용자 재시도, JOB-04 취소는 [2026-09-09 승인 계약](../simulation-job-contract.md)을 따른다. `BACKTEST`는 `CALCULATING`에서 `unit=PERIOD`, `processedCount=0~3`, `totalCount=3`을 사용한다. 아래 공통 예시는 그 밖의 Job 종류에 자동 확대 적용하지 않는다.

2026-09-18 / S15P21A308-355 · INF-006-3: 공개 JOB-01/03은 Financial 일시 장애 시에도
Simulation의 Job 소유·매장 권한을 확인해 조회·재시도할 수 있다. 소유가 확인되지 않으면
503을 유지한다. 상세 오류 우선순위와 POST 재전송 제한은 위 계약의 Gateway adapter 보충을 따른다.
