# 개선안 탐색 API

2026-09-08 v6 반영: [카드·배치·결과 연결 규칙](../prototype-v6.md)의 OperatingPolicy·GoalEvaluation과 [CardEffect](../card-effect.md)를 따른다. API 상태는 REVIEW이며 코드/저장소 반영 완료를 뜻하지 않는다.

2026-09-09 반영: OPT-01의 내부 접수·멱등성·진행 정보·취소·Worker 실행은 [Simulation Job 상세 계약](../simulation-job-contract.md)을 따른다. `jobType=OPTIMIZATION`이며 진행 단위는 `CANDIDATE`다.

2026-09-14 결정(BE-033, **팀 확인 대기**): `OPT-01`(접수)과 `OPT-03`(선택 Plan 반영)을 `DEPRECATED`로 전환한다. 자동 배치 후보 탐색의 **접수는 [CARD-06](card.md)**, **선택 후보의 승인은 [CARD-07](card.md)**이 대신한다. `OPT-02`는 **유지**한다 — CARD-06이 `202`로 접수한 Job의 `resultRef.type=OPTIMIZATION_RUN`이 가리키는 결과 조회처가 이 API다. 근거와 범위는 `docs/specs/2026-09-14-be033-auto-placement-candidate-search.md`.

> ID 접두사: `OPT` · 등록 3건 · 기준 버전: v1.5

Simulation Engine 기반 개선안 탐색 계약을 관리한다. 공통 인증·오류·날짜·금액 규칙은 [API 공통 규약](../common.md)을 따른다.

| ID | API 이름 | Method | Path | 상태 | 담당자 |
| --- | --- | --- | --- | --- | --- |
| `OPT-01` | 「이 미래 살리기」 탐색 실행 | `POST` | `/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}/rescue-plans` | `DEPRECATED` | 최태선 |
| `OPT-02` | 탐색 결과 조회 | `GET` | `/businesses/{businessId}/stores/{storeId}/optimizations/{optimizationId}` | `REVIEW` | 최태선 |
| `OPT-03` | 선택 Plan 반영 | `POST` | `/businesses/{businessId}/stores/{storeId}/optimizations/{optimizationId}/plans/{planId}/apply` | `DEPRECATED` | 최태선 |

## 상세 명세

> 상태: `DEPRECATED` · 담당자: 최태선 · Notion 상세 계약 이관본

## [OPT-01] 「이 미래 살리기」 탐색 실행

> **`DEPRECATED` (2026-09-14, 팀 확인 대기) — 대체: [CARD-06](card.md) 운영 유형 적용·자동 배치**
> 후보 탐색 접수를 CARD-06으로 일원화했다. CARD-06은 탐색공간 `N`에 따라 `200`(동기 완탐) 또는 `202`(Job 접수)를 반환하며, `202` 경로의 `jobType=OPTIMIZATION`·`operationScope`·멱등성·진행 정보(`unit=CANDIDATE`)·취소는 이 문서가 정의한 것을 **그대로 승계한다.**
> 종료 일정: BE-033 구현 완료 시점. 그때까지 기존 소비자의 전환 참고용으로만 남긴다.

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Scenario |
| 소유 스키마 | `simulation` |
| 요구사항 | FR-OPT-001 ~ 011, FR-AI-006, FR-AI-007, NFR-013, FR-OPT-002, FR-OPT-003, FR-OPT-004, FR-OPT-005, FR-OPT-006, FR-OPT-009, FR-OPT-012 |
| 관련 이벤트 | 접수 시 `SIMULATION_JOB_REQUESTED` 발행 |

허용된 탐색 변수로 후보를 생성하고 모든 후보를 Simulation Engine으로 계산한 뒤, Hard Constraint 위반 후보를 제거하고 서로 다른 Trade-off의 대표 후보를 선택합니다. AI는 결과 숫자를 작성하지 않습니다.

---

### 1. Request

```
POST /api/v1/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}/rescue-plans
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
| goal | 달성 목표. `NO_CASH_GAP` \| `KEEP_MINIMUM_RESERVE` | String(ENUM) | - | O | `NO_CASH_GAP` |
| allowNewLoan | false면 대출 후보를 생성하지 않음 | boolean | - | O | false |
| maxCandidates | 최대 후보 수. 1~1000 | number | 100 | X | 100 |
| preferences | 우선순위 재지정 | Array | 시나리오 정책 | X | `[{}]` |

```json
{
	"goal": "NO_CASH_GAP",
	"allowNewLoan": false,
	"maxCandidates": 100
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
| jobId | Job ID | String | O | `job_01JL1` |
| type | 작업 유형. `OPTIMIZATION` | String(ENUM) | O | `OPTIMIZATION` |
| status | Job 상태. `QUEUED` | String(ENUM) | O | `QUEUED` |

```json
{
  "jobId": "job_01JL1",
  "type": "OPTIMIZATION",
  "status": "QUEUED"
}
```

---

### 3. Response — 200 OK (중복 요청)

동일 `Idempotency-Key`로 다시 요청하면 **새 자원을 만들지 않고 기존 것을 반환**한다 ([API 공통 규약](../common.md#9-비동기-처리-202--job-폴링)).

키가 달라도 `(businessId, operationScope=OPTIMIZATION, requestHash)`가 같은 `QUEUED`·`RUNNING` Job이 있으면 새 Job을 만들지 않고 그 키를 기존 canonical Job에 매핑해 `200 reused=true`를 반환한다. 네트워크 재시도·중복 클릭·다중 탭이 Job을 두 개 만들지 않는다 ([상세 계약](../simulation-job-contract.md#키가-다른-실행-중-중복-요청)).

Body 구조는 `202 Accepted`과 같다. 상태 값만 조회 시점의 실제 상태다.

---

### 4. Status

| status | response content |
| --- | --- |
| 202 | 접수 성공 |
| 200 | 같은 키 재요청 또는 같은 요청 해시의 실행 중 Job 재사용 (`reused=true`) |
| 409 | `OPTIMIZATION_ALREADY_RUNNING` · **요청 해시가 다른** 탐색이 이미 QUEUED·RUNNING |
| 409 | `IDEMPOTENCY_KEY_REUSED` · 같은 키를 다른 요청 본문에 재사용 |
| 422 | `SEARCH_SPACE_TOO_LARGE` · `details`에 조합 수와 축소 권장 변수 |
| 422 | `NO_SEARCHABLE_VARIABLE` · 모든 카드가 잠겨 탐색 변수 없음 |
| 503 | `SIMULATION_INTAKE_UNAVAILABLE` · 접수 commit을 확인하지 못함. `jobId`를 반환하지 않는다 |

위 표는 `DEPRECATED` 시점(2026-09-14)의 계약을 보존한 것이다. **후속 계약은 [CARD-06](card.md)이며 세 줄이 다르다** (2026-09-21, Spec `2026-09-18-optimization-search-capacity`).

| 이 표 | CARD-06의 현재 계약 |
| --- | --- |
| `409 OPTIMIZATION_ALREADY_RUNNING` | **없다.** 실행 중인 탐색이 있어도 거절하지 않고 `202 QUEUED`로 받는다. "사업장당 `RUNNING` 하나"(INF-004)는 워커 선점에서 지킨다 |
| `422 SEARCH_SPACE_TOO_LARGE` · 조합 상한 초과 | **없다.** 넘으면 줄여서 탐색하고, 줄여도 못 미치면 그대로 탐색해 `BEST_SO_FAR`를 낸다(`FR-OPT-003`). 조합 수를 `long`으로 셀 수 없는 최대 부하(카드 20장 × 12개월 = `12²⁰`)도 거부하지 않는다 |
| 동기 배치 API의 `422 NO_VALID_PLACEMENT` | **없다.** 동기 탐색 경로 자체가 사라졌다 |

`NO_SEARCHABLE_VARIABLE`(모든 카드가 잠겨 탐색 변수가 없음)만 여전히 **접수 단계**의 거부다.

탐색을 실행했으나 Hard Constraint를 만족하는 후보가 하나도 없는 경우는 **실패가 아니다.** Job은 `SUCCEEDED`로 끝나고 OPT-02가 `feasible: false`와 `conflicts`·`minimumRelaxations`·평가 후보 수를 반환한다 (FR-OPT-010, FR-OPT-002). 이 경우 프론트는 재시도 버튼이 아니라 제약 완화 안내를 보여준다.

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 409,
  "code": "OPTIMIZATION_ALREADY_RUNNING",
  "message": "이미 대안을 찾고 있습니다.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 5. 이후 흐름

```
POST /stores/{storeId}/scenarios/{scenarioId}/rescue-plans
→ 202 { jobId }
   Location: .../jobs/{jobId}

GET .../jobs/{jobId}
→ 200 { status: "RUNNING", phase: "CALCULATING", unit: "CANDIDATE",
        processedCount: 40, totalCount: 100 }
← 2초 간격

GET .../jobs/{jobId}
→ 200 { status: "SUCCEEDED", resultRef }

GET /jobs/{jobId}
→ [JOB-01] Job 상태 조회

GET /stores/{storeId}/optimizations/{optimizationId}
→ [OPT-02] 탐색 결과 조회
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
| Job·요청 해시·Outbox의 DB commit을 확인하기 전에는 `202`나 `jobId`를 반환하지 않는다 | FR-JOB-003, NFR-020 |
| 진행 정보는 `CALCULATING` 단계에서 `unit=CANDIDATE`와 실제 평가 후보 수를 쓴다. 추정 백분율을 만들지 않는다 | [상세 계약](../simulation-job-contract.md#job-01-진행-정보) |
| 실행 제한 시간은 Optimization 기본 30초이며 초과 시 `JOB_EXECUTION_TIMEOUT`(retryable) | [상세 계약](../simulation-job-contract.md#leasetimeout취소) |
| 취소는 후보 또는 후보 묶음 계산 사이에서 확인하고 부분 후보를 결과로 공개하지 않는다 | FR-JOB-008 |
| 유효 후보 0건은 `FAILED`가 아니라 `SUCCEEDED` + OPT-02 `feasible: false` 결과다 | FR-OPT-010 |

---

### 7. 검증 항목

- [ ]  접수 성공 → `202`
- [ ]  요청 해시가 다른 탐색이 실행 중 → `409` `OPTIMIZATION_ALREADY_RUNNING`
- [ ]  `details`에 조합 수와 축소 권장 변수 → `422` `SEARCH_SPACE_TOO_LARGE`
- [ ]  모든 카드가 잠겨 탐색 변수 없음 → `422` `NO_SEARCHABLE_VARIABLE`
- [ ]  `Location` 헤더가 있는가
- [ ]  동일 `Idempotency-Key` 재요청 → 자원이 1개
- [ ]  **다른 키·같은 요청 본문**을 실행 중에 재요청 → 새 Job 없이 `200` `reused=true`, 같은 `jobId`
- [ ]  DB commit 미확인 → `503` `SIMULATION_INTAKE_UNAVAILABLE`, `jobId` 없음
- [ ]  RUNNING 진행 조회 → `unit=CANDIDATE`, `processedCount` 증가, `totalCount`를 모르면 백분율 null
- [ ]  Hard Constraint 만족 후보 0건 → `SUCCEEDED` + OPT-02 `feasible: false`, 재시도 버튼 미노출
- [ ]  30초 초과 → `FAILED` `JOB_EXECUTION_TIMEOUT`, `retryable=true`
- [ ]  다른 사업장의 `storeId` → `404` (`403` 아님)
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

---

> 상태: `REVIEW` · 담당자: 최태선 · Notion 상세 계약 이관본

## [OPT-02] 탐색 결과 조회

> **유지 (2026-09-14).** [CARD-06](card.md)이 `202`로 접수한 Job이 `SUCCEEDED`가 되면 `JOB-01`의 `resultRef { type: "OPTIMIZATION_RUN", id }`가 이 API를 가리킨다. `N`이 작아 CARD-06이 `200`으로 즉답한 경우에는 호출하지 않는다.
> 후보 수 4종(`generatedCandidates`·`evaluatedCandidates`·`rejectedByConstraint`·`retryCount`, FR-OPT-002)과 불가능 상태(`feasible:false`·`conflicts`·`minimumRelaxations`, FR-OPT-010)는 이 응답에만 있다. **2026-09-19 FE-010 사용자 승인 정정:** CARD-06 동기 `200`은 Preview, OPT-02는 후보 목록 구조다. 동기 응답의 optimizationId로도 이 조회를 사용할 수 있다. 공통 승인 자료는 아래 plans[].approval이다.

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Scenario |
| 소유 스키마 | `simulation` |
| 요구사항 | FR-AI-007 ~ 009, FR-OPT-007 ~ 010, BR-014, BR-015, FR-OPT-008, FR-OPT-010, FR-AI-009 |
| 관련 이벤트 | 없음 |

KEEP_RESERVE·MAX_REVENUE 관점별로 상위 최대 10개를 순위대로 제시합니다(2026-09-24 변경, 이전: 유형별 1등만 최대 2개). 각 관점의 1등이 추천안이며, 두 1등이 같은 배치면 중복 표시를 제공합니다. 하나를 절대적 최적안으로 강요하지 않으며 최종 선택은 사용자에게 남깁니다. **유효 후보가 없어도 오류가 아니라 200으로 반환합니다.**

---

### 1. Request

```
GET /api/v1/businesses/{businessId}/stores/{storeId}/optimizations/{optimizationId}
```

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `businessId` | 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |
| `storeId` | 매장 ID | String | O | `str_01JAV8Q3M7XKPZ9WY2RTBCDEG` |
| `optimizationId` | 탐색 ID | String | O | `opt_01JL9M7XKPZ9WY2RTBCDEF` |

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
| optimizationId | 탐색 ID | String | O | `opt_01JL9` |
| scenarioId | 시나리오 ID | String | O | `scn_01JG2` |
| scenarioVersion | 시나리오 버전 | number | O | 7 |
| twinVersion | 기준 Twin 버전 | number | O | 18 |
| goal | 달성 목표. `NO_CASH_GAP` \| `KEEP_MINIMUM_RESERVE` | String(ENUM) | O | `NO_CASH_GAP` |
| resultState | 결과 상태. `OPTIMAL` \| `BEST_IN_REDUCED` \| `BEST_SO_FAR` \| `INFEASIBLE`. **[CARD-06](card.md)과 같은 필드·같은 enum이다** (2026-09-14 확정) | String(ENUM) | O | `OPTIMAL` |
| feasible | 유효 후보 존재 여부. **하위 호환용 파생 필드이며 신규 구현의 판정 기준으로 쓰지 않는다.** ~~`resultState != INFEASIBLE`과 항상 같다~~ — 2026-09-14 이후로는 **같지 않다**: 예산이 소진돼 유효 후보를 못 찾으면 `resultState=BEST_SO_FAR`(불가능을 증명하지 못했다)인데 `feasible=false`다. 상태는 `resultState`로 판정한다 | boolean | O | true |
| generatedCandidates | 생성 후보 수 | number | O | 96 |
| evaluatedCandidates | 평가 후보 수 | number | O | 96 |
| rejectedByConstraint | 제약 위반으로 제거된 수 | number | O | 71 |
| retryCount | **AI 축소 라운드 재시도 횟수**(AI-003 소유, `FR-OPT-003`). `FR-OPT-009`(제한 재탐색)는 MVP 제외라 사용자 트리거 재탐색을 세지 않는다 (2026-09-14 OQ-044) | number | O | 0 |
| plans | 관점별 상위 대안 (**관점당 최대 10개, 합계 최대 20개** — 2026-09-24 변경, 이전: 운영 유형별 1등 최대 2개, OQ-043). `KEEP_RESERVE` 전체 → `MAX_REVENUE` 전체 순이며 각 관점 안에서 `rank` 오름차순이다. 두 관점의 1등이 같은 배치여도 **둘 다 담고** 두 1등 모두 `duplicateAcrossProfiles=true`. 관점별 순위를 낼 수 없으면(예: 매출 자료 부재로 MAX_REVENUE `NOT_EVALUABLE`) 그 관점 항목은 0개다. **이때도 다른 관점 목록은 그대로 내리며 `resultState`는 `INFEASIBLE`이 아니다** — 유효 후보가 있는 관점이 하나라도 있으면 답이 있는 것이다(2026-09-24, FR-OPT-010) | Array | O | `[{}]` |
| plans[].approval | 고정 입력에 근거한 CARD-07 승인 자료. 과거 근거가 부족하면 null 또는 생략 | object | X | 아래 설명 |
| plans[].planId | Plan ID | String | O | `pln_1` |
| plans[].perspective | 관점. `KEEP_RESERVE` \| `MAX_REVENUE`. **운영 유형 enum과 같은 값이다** (2026-09-14 OQ-043 — 구형 `STABILITY`/`SCHEDULE`/`GROWTH` 3종을 대체) | String(ENUM) | O | `KEEP_RESERVE` |
| plans[].duplicateAcrossProfiles | 두 운영 유형의 1등이 같은 배치인지. `rank=1` 항목에서만 `true`가 될 수 있다. `true`면 화면에 "두 유형 추천이 같습니다"를 표시한다 (`FR-OPT-008`). 2위 이하에서 같은 배치가 두 관점에 나와도 표시하지 않는다 | boolean | O | false |
| plans[].selectionReason | 이 안을 고른 근거. `optimization_candidate.selection_reason` (BE-035). 2순위부터 `"{n}순위 — "` 접두가 붙는다(2026-09-24). 지키기형: `현금 부족 없이 {목표문구} 미달 합계 {x}원, 최저 잔액 {y}원` — 목표문구는 `V7_20260921`·`V8_20260924`가 `월 순현금 유보 목표`, `V6_20260908`이 `월말 목표`. 최고 매출형: `현금 부족 없이 12개월 계획 매출 {x}원, 최저 잔액 {y}원` | String | O | `현금 부족 없이 월 순현금 유보 목표 미달 합계 408000원, 최저 잔액 1420000원` |
| plans[].rank | 해당 관점 안에서의 순위 1~10. `rank=1`이 추천안이다. 순위 기준은 [CARD-06 처리 규칙](card.md)(`FR-OPT-007`) | number | O | 1 |
| plans[].title | 표시명. 1순위는 `지키기형 추천`·`최고 매출형 추천`, 2순위부터 `지키기형 {n}순위`·`최고 매출형 {n}순위` (2026-09-24) | String | O | `지키기형 추천` |
| plans[].changes | 변경 내역 | Array | O | `[{}]` |
| plans[].changes[].effectId | 효과 속성을 바꿀 때 필수인 효과 ID | String | X | `eff_machine` |
| plans[].changes[].field | 실행 월은 executionMonths, 효과 필드는 [효과 계약](../card-effect.md) 기준 | String | O | `executionMonths` |
| plans[].changes[].from / to | 변경 전·후 값 | Any | O | `["2026-11"]` / `["2026-12"]` |
| plans[].changes[].label | 변경 설명 | String | O | `머신 구매 1개월 연기` |
| plans[].kept | 유지된 항목 (잠금 카드 등) | Array | O | `[{}]` |
| plans[].simulationResultId | 해당 Plan의 결과 ID. 2026-09-24 이후 탐색은 모든 항목에 있다. 그 전 탐색은 추천안·개선안에만 결과가 있어 **결과가 없는 2위 이하 항목은 plans[]에 내리지 않는다**. 1순위는 평가 실패로 결과가 없으면 `null`일 수 있다 | String | O | `res_01JP1` |
| plans[].metrics.firstCashGapAt | Cash Gap 최초일 | String | X | `null` |
| plans[].metrics.minimumBalance | 최저 잔액(원) | number | O | 1420000 |
| plans[].metrics.safetyMargin | 안전마진(원) | number | O | -1580000 |
| plans[].metrics.additionalFinanceCost | 추가 금융비용(원) | number | O | 180000 |
| plans[].metrics.scheduleDelayDays | 일정 지연(일) | number | O | 30 |
| plans[].metrics.newDebt | 신규 부채(원) | number | O | 0 |
| plans[].tradeOff | 감수해야 하는 점 | String | X | `머신 도입이 1개월 늦어집니다.` |
| plans[].actions | 실행 행동 | Array | X | `["12월 1일 계약"]` |
| conflicts | 충돌 조건(무엇이 걸렸는지). `resultState != INFEASIBLE`이면 빈 배열. 생산자는 **BE-034**다 (2026-09-14 OQ-044) | Array | O | `[{}]` |
| minimumRelaxations | 최소 완화 조건. **MVP 범위 밖이라 항상 빈 배열이다** (2026-09-14 확정, OQ-044 — BE-036 폐기로 생산자가 없다). 사용자는 `conflicts` 목록을 보고 직접 제약을 고쳐 [CARD-06](card.md)을 다시 호출한다 | Array | O | `[]` |
| goalEvaluation | **1등 후보의 월별 보유 목표 평가 12칸.** [CARD-06](card.md) `200` 응답의 같은 이름 필드와 **같은 값·같은 모양**이다 — 탐색이 끝난 시점에 계산해 저장하고(V17) 조회 때 그대로 내리므로 재계산하지 않는다. 유효 후보가 없으면 `null` (2026-09-14 BE-033) | object | X | `{"monthly":[...],"status":"MET"}` |
| notice | 안내 문구 | String | O | `최종 선택과 실행 책임은 사용자에게 있습니다.` |

**해 있음**

```json
{
  "optimizationId": "opt_01JL9",
  "scenarioId": "scn_01JG2",
  "scenarioVersion": 7,
  "twinVersion": 18,
  "goal": "NO_CASH_GAP",
  "feasible": true,
  "generatedCandidates": 96,
  "evaluatedCandidates": 96,
  "rejectedByConstraint": 71,
  "retryCount": 0,
  "plans": [
    {
      "planId": "pln_1",
      "perspective": "KEEP_RESERVE",
      "duplicateAcrossProfiles": false,
      "selectionReason": "현금 부족 없이 월 순현금 유보 목표 미달 합계 0원, 최저 잔액 1420000원",
      "rank": 1,
      "title": "지키기형 추천",
      "changes": [
        { "cardId": "card_01JJ6", "field": "executionMonths", "from": ["2026-11"], "to": ["2026-12"], "label": "머신 구매 1개월 연기" },
        { "cardId": "card_01JJ6", "effectId": "eff_machine", "field": "paymentTerms.installmentMonths", "from": 1, "to": 6, "label": "6개월 분할" }
      ],
      "kept": [{ "cardId": "card_01JJ5", "label": "10월 채용 유지(잠금)" }],
      "simulationResultId": "res_01JP1",
      "metrics": {
        "firstCashGapAt": null,
        "firstReserveBreachAt": null,
        "minimumBalance": 1420000,
        "safetyMargin": -1580000,
        "additionalFinanceCost": 180000,
        "scheduleDelayDays": 30,
        "newDebt": 0
      },
      "tradeOff": "머신 도입이 1개월 늦어지지만 현금 부족은 발생하지 않습니다.",
      "actions": ["12월 1일 계약", "6개월 분할 결제 협의"]
    },
    {
      "planId": "pln_2",
      "perspective": "MAX_REVENUE",
      "duplicateAcrossProfiles": false,
      "selectionReason": "현금 부족 없이 12개월 계획 매출 120000000원, 최저 잔액 320000원",
      "rank": 1,
      "title": "최고 매출형 추천",
      "changes": [
        { "cardId": "card_01JJ6", "effectId": "eff_machine", "field": "paymentTerms.installmentMonths", "from": 1, "to": 6, "label": "결제 방식만 변경" }
      ],
      "simulationResultId": "res_01JP2",
      "metrics": {
        "firstCashGapAt": null,
        "minimumBalance": 320000,
        "safetyMargin": -2680000,
        "additionalFinanceCost": 260000,
        "scheduleDelayDays": 0,
        "newDebt": 0
      },
      "tradeOff": "일정은 유지되지만 안전마진이 낮습니다."
    }
  ],
  "notice": "최종 선택과 실행 책임은 사용자에게 있습니다.",
  "computedAt": "2026-09-05T11:45:08+09:00"
}
```

**유효 후보 없음 (임의 대안을 만들지 않고 충돌 조건과 최소 완화 조건 표시)**

```json
{
  "optimizationId": "opt_01JLA",
  "feasible": false,
  "plans": [],
  "conflicts": [
    {
      "constraints": ["FIXED_CARD_DATE(직원 채용 10월)", "NO_NEW_LOAN", "MAX_DELAY_2_MONTHS(장비)"],
      "reason": "세 조건을 동시에 만족하는 조합이 없습니다."
    }
  ],
  "minimumRelaxations": [
    { "constraint": "MAX_DELAY_2_MONTHS", "suggestedValue": "3개월", "expectedEffect": "최저 잔액 +1,240,000원" },
    { "constraint": "NO_NEW_LOAN", "suggestedValue": "허용", "expectedEffect": "최저 잔액 +3,800,000원" }
  ],
  "generatedCandidates": 42,
  "rejectedByConstraint": 42
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 조회 성공 (`feasible: false` 포함) |
| 404 | `OPTIMIZATION_NOT_FOUND` |
| 409 | `OPTIMIZATION_NOT_FINISHED` · Job 진행 중 (`Retry-After` 포함) |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 404,
  "code": "OPTIMIZATION_NOT_FOUND",
  "message": "탐색 결과를 찾을 수 없습니다.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
GET /stores/{storeId}/optimizations/{optimizationId}
→ 200

POST /stores/{storeId}/optimizations/{optimizationId}/plans/{planId}/apply
→ [OPT-03] 선택 Plan 반영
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
| Cash Gap(잔액 < 0)과 Reserve Breach(최소 유지 잔액 미만)를 분리해 내린다 | [API 공통 규약](../common.md#11-구현-시-반드시-지킬-것) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  조회 성공 (`feasible: false` 포함) → `200`
- [ ]  탐색 결과를 찾을 수 없습니다. → `404` `OPTIMIZATION_NOT_FOUND`
- [ ]  Job 진행 중 (`Retry-After` 포함) → `409` `OPTIMIZATION_NOT_FINISHED`
- [ ]  다른 사업장의 `storeId` → `404` (`403` 아님)
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

---

> 상태: `DEPRECATED` · 담당자: 최태선 · Notion 상세 계약 이관본

## [OPT-03] 선택 Plan 반영

> **`DEPRECATED` (2026-09-14, 팀 확인 대기) — 대체: [CARD-07](card.md) 타임라인 실행 월 편집**
> 선택한 후보를 ScenarioVersion에 고정하는 경로가 CARD-07과 중복이다. CARD-07이 `operatingPolicy`와 실행 월을 한 트랜잭션에 저장하므로(BE-032) 그쪽으로 일원화한다.
> 종료 일정: BE-033 구현 완료 시점.

| 항목 | 내용 |
| --- | --- |
| 담당 서비스 | Scenario |
| 소유 스키마 | `simulation` |
| 요구사항 | FR-SCN-017, BR-015 |
| 관련 이벤트 | 없음 |

사용자가 선택한 Plan을 시나리오 카드에 반영합니다. 잠긴 카드는 변경하지 않습니다. 반영 후 최종 Simulation을 다시 실행해야 합니다.

---

### 1. Request

```
POST /api/v1/businesses/{businessId}/stores/{storeId}/optimizations/{optimizationId}/plans/{planId}/apply
```

#### Path Parameter

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `businessId` | 사업장 ID | String | O | `biz_01JAV8Q3M7XKPZ9WY2RTBCDEF` |
| `storeId` | 매장 ID | String | O | `str_01JAV8Q3M7XKPZ9WY2RTBCDEG` |
| `optimizationId` | 탐색 ID | String | O | `opt_01JL9M7XKPZ9WY2RTBCDEF` |
| `planId` | Rescue Plan ID | String | O | `pln_1` |

#### Header

| key | 설명 | 타입 | 필수 | 예시 |
| --- | --- | --- | --- | --- |
| `Authorization` | 액세스 토큰 | String | O | `Bearer eyJhbGciOi...` |
| `If-Match` | 낙관적 락. 조회 응답의 `ETag` 값 | String | O | `"7"` |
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
| scenarioVersion | 증가된 버전 | number | O | 8 |
| appliedPlanId | 반영된 Plan ID | String | O | `pln_1` |
| appliedChanges | 반영된 변경 내역 | Array | O | `[{}]` |
| skippedChanges | 잠금 등으로 건너뛴 변경 | Array | O | `[]` |
| simulationRequired | 최종 Simulation 재실행 필요 여부 | boolean | O | true |

```json
{
  "scenarioId": "scn_01JG2",
  "scenarioVersion": 8,
  "appliedPlanId": "pln_1",
  "appliedChanges": [{ "cardId": "card_01JJ6", "field": "executionMonths", "to": ["2026-12"] }],
  "skippedChanges": [],
  "simulationRequired": true
}
```

---

### 3. Status

| status | response content |
| --- | --- |
| 200 | 반영 성공 |
| 404 | `PLAN_NOT_FOUND` |
| 409 | `VERSION_CONFLICT` · 적용 사이 시나리오 변경 |
| 422 | `PLAN_STALE` · 탐색 이후 Twin·카드 변경으로 재탐색 필요 |

---

#### 에러 응답 예시

```json
{
  "timestamp": "2026-09-05T10:23:11+09:00",
  "status": 404,
  "code": "PLAN_NOT_FOUND",
  "message": "대안을 찾을 수 없습니다.",
  "details": [],
  "requestId": "9f1c3a5e-2b41-4c8a-9a77-0d2f7f5f0c11"
}
```

---

### 4. 이후 흐름

```
POST /stores/{storeId}/optimizations/{optimizationId}/plans/{planId}/apply
→ 200

POST /stores/{storeId}/scenarios/{scenarioId}/simulations
→ [SIM-01] 시뮬레이션 실행
```

---

### 5. 구현 시 지킬 것

| 항목 | 근거 |
| --- | --- |
| 응답에 내부 PK(BIGINT)를 노출하지 않는다. `public_id`를 쓴다 | [API 공통 규약](../common.md#5-데이터-표기-규약) |
| `businessId`는 권한 경계, `storeId`는 분석 단위다. 둘 다 검증한다 | 기획서 §77 |
| 타 사업장 자원은 `403`이 아니라 `404`로 처리한다 | [API 공통 규약](../common.md#2-인증--권한) |
| `If-Match` 불일치는 `409 VERSION_CONFLICT`. 조용히 덮어쓰지 않는다 | [API 공통 규약](../common.md#3-공통-요청-헤더) |
| `BusinessException`으로 던지고 `GlobalExceptionHandler`가 응답을 만든다 | [API 공통 규약](../common.md#8-에러) |

---

### 6. 검증 항목

- [ ]  반영 성공 → `200`
- [ ]  대안을 찾을 수 없습니다. → `404` `PLAN_NOT_FOUND`
- [ ]  적용 사이 시나리오 변경 → `409` `VERSION_CONFLICT`
- [ ]  탐색 이후 Twin·카드 변경으로 재탐색 필요 → `422` `PLAN_STALE`
- [ ]  다른 사업장의 `storeId` → `404` (`403` 아님)
- [ ]  응답에 내부 PK(BIGINT)가 없는가
- [ ]  `X-Request-Id`가 응답 헤더에 있는가

## v6 두 목표와 개선안의 관계

카드 배치의 기본 비교 목표는 KEEP_RESERVE/MAX_REVENUE이며 저장된 OperatingPolicy를 따른다. **추천안(`plans[]`)의 `perspective`도 같은 2종을 쓴다 (2026-09-14 확정, OQ-043 `RESOLVED`)** — 구형 `STABILITY`/`SCHEDULE`/`GROWTH` 3종은 구형 운영 유형 3종(`STABLE`/`BALANCED`/`GROWTH`) 시절의 잔재이며 폐기한다. `plans[]`는 ~~운영 유형별 1등 정확히 2개~~ → **운영 유형별 상위 최대 10개**다(2026-09-24 변경). 각 유형의 `rank=1`이 추천안이고, 두 유형의 1등이 같은 배치를 가리키면 둘 다 남긴 채 `duplicateAcrossProfiles=true`로 안내한다(`FR-OPT-008` "두 유형의 1등이 같은 배치면 동일 배치임을 안내한다"). 유보 비율을 두 유형 모두 받으므로(`V8_20260924`) 실행 정책과 무관하게 두 목록을 한 탐색에서 만든다. 생산자는 BE-035다. NO_CASH_GAP은 현금 부족 금지다. **`KEEP_MINIMUM_RESERVE`(보유 목표의 Hard Constraint 승격)는 MVP 범위 밖이다 (2026-09-14 확정, OQ-042 `RESOLVED`)** — 접수 API였던 OPT-01이 `DEPRECATED`가 되었고 대체 입력을 신설하지 않으므로 이 enum 값은 실제로 들어오지 않는다. 기본 지키기형의 목표 미달만으로 NO_SOLUTION을 만들지 않는다. 허용하지 않은 금액·비율·기간·신규 대출은 바꾸지 않는다.

**BE-032([card.md](card.md) CARD-06)와의 경계**: [CARD-06] 기본 흐름의 `goalEvaluation`에서는 희망 잔액(`storeReserveWish`) 미달이 항상 Soft Target(`TARGET_SHORTFALL`)이며 하드 제약이 아니다. **승격 경로는 MVP에 존재하지 않는다 (2026-09-14 확정, OQ-042 `RESOLVED`).** OQ-041이 지정했던 이 API의 `goal=KEEP_MINIMUM_RESERVE`는 OPT-01 폐기로 사라졌고 대체 입력을 만들지 않으므로, **모든 흐름에서 희망 잔액 미달은 Soft Target이며 Hard Constraint는 Cash Gap 하나뿐이다**(FR-OPT-006/BR-046, `docs/open-questions.md` OQ-041·OQ-042).


## 2026-09-19 · FE-010 공개 조회 및 후보 승인 자료 (사용자 승인)

Gateway는 로그인 사용자와 사업장·매장 권한을 확인하고 검증한 내부 businessId/storeId로 Simulation 조회를 요청한다. 결과 저장 Job의 매장이 일치하지 않으면 404 OPTIMIZATION_NOT_FOUND다. 브라우저는 내부 경로에 접근하지 않는다.

`plans[].approval`은 다음 객체다. 기존 plans/candidates 필드는 유지한다.

- source: scenarioVersion, twinVersion, engineVersion, policyVersion. 실제 탐색의 고정 버전.
- operatingPolicy: 해당 후보 관점과 탐색 당시 확인된 정책. 임의의 최신 초안 값으로 보충하지 않는다.
- moves: cardId, scheduleMode, executionMonths(전체 회차), allowedMonths, runDurationMonths. 직접 선택/잠긴 카드의 입력을 보존한다.

프론트는 approval과 expectedScenarioVersion=source.scenarioVersion을 CARD-07에 제출한다. 기존 후보 변경 요약이나 첫 시작 월로 전체 회차를 다시 만들지 않는다. 추천 조회·닫기는 저장하지 않는다.

기존 Job input_snapshot에 요청 operatingPolicy와 placementScheduleVersion=1을 함께 보존한다. 동결 자료가 없는 과거 추천은 approval=null/생략이며 저장을 막는다. DB migration은 없다. 카드·정책·기본 예상이 변경되면 기존 추천을 적용하지 않고 새로 조회한다.

INFEASIBLE은 정상 결과이며 조건 확인 안내를 제공한다. BEST_IN_REDUCED/BEST_SO_FAR는 전역 최적이라고 표시하지 않는다. Job의 CANDIDATE 처리 수만 진행 표시로 사용한다.
