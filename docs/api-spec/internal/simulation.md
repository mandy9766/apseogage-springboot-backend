# Internal — Simulation Service

2026-09-23 사용자 승인 후속: SIM-I06/07은 검증한 Financial envelope에 따라 inputVersion=2 또는 3을
반환한다. schema 3의 estimationProvenance는 최초 동결 본문에서 보존하며 승인 메타데이터를 만들지
않는다. 상세 계약은 [자동 기본 예상 입력](../baseline-completion.md)이다. 입력 범위·문맥·전체 해시
검증, 최초 입력 재시도와 기존 Job 경계를 유지한다. REVIEW를 승격하지 않는다.

## 2026-09-19 · 311 저장 계획 관리 연결

- `POST /internal/scenarios/{scenarioId}/copy`: 공개 SCN-06의 name/useLatestTwin을 받는다.
  생략/false만 지원하고 true는 400이다. 기존 생성과 같은 사용자·사업장·매장 잠금으로
  초안 한 개 제한을 검사한 뒤 저장 계층의 깊은 복사를 실행한다. 201/Location과
  새 ID·원본 ID·DRAFT·초기 버전·카드·evaluation:null을 반환한다.
- 기존 `DELETE /internal/scenarios/{scenarioId}`는 소유한 SAVED/ARCHIVED도 삭제 표시한다.
  ACTIVE는 기존 409 ACTIVE_SCENARIO_NOT_DELETABLE을 유지한다. 선택 `If-Match`를 받으면
  초안 교체로 처리한다. 같은 행 잠금 안에서 DRAFT 상태와 현재 버전을 모두 대조하며,
  버전 불일치 또는 저장 등 상태 변경은 409 VERSION_CONFLICT다. 일반 SAVED/ARCHIVED 삭제는
  헤더 없이 호출한다. 버전 증가 없이 저장된 계획도 초안 교체에 의해 삭제되지 않는다.
- Gateway가 Auth에서 확인한 `X-User-Id`, `X-Business-Id`, `X-Store-Id`,
  `X-Request-Id`, `X-Internal-Caller: gateway-api`를 사용한다. 요청 본문의 범위를 신뢰하지 않는다.
  공개 응답은 허용한 필드만 투영한다. DB 스키마/이벤트/Job 생성은 추가하지 않는다.
- 이름 변경 및 SAVED 상세 전체 조회 확장이 아니라 복제→기존 DRAFT 상세/편집기 연결이다.
  REVIEW를 유지하며 실제 배포 인수는 별도다.

2026-09-18 사용자 승인 확장: SIM-I06 기본 예상 결과에 `dataProvenance`를 추가한다.
`kinds/testDataBased/datasets`는 Financial의 해당 버전 forecastBasis에서 수신·해시 고정한
입력의 복사본이다. 과거 결과에 없는 필드는 UNKNOWN이며 조회 시 현재 출처를 재조회하지 않는다.
계산식·Engine·Event schema는 변경하지 않는다. [확장 계약](../baseline-completion.md#출처와-보유-카드-근거--2026-09-18).

> 제공: Simulation Service (최태선 · CARD-I01~04 는 박상은) · 소비: Gateway (SIM-02·SIM-03은 `simulationresult/SimulationResultGatewayController`, CARD-01~08은 `card/CardGatewayController`)
>
> 호출 규약은 [`common.md` §13](../common.md#13-내부-호출-규약-internal-rest)을 따른다.

| ID | 용도 | 소비자 | 상태 |
|---|---|---|---|
| [`SIM-I01`](#sim-i01-시뮬레이션-결과-리포트-조회) | 시뮬레이션 결과 리포트 조회 (SIM-02 내부 경로) | Gateway | `REVIEW` |
| [`SIM-I02`](#sim-i02-일별-상세-조회) | 일별 상세 조회 (SIM-03 내부 경로) | Gateway | `REVIEW` |
| [`SIM-I03`](#sim-i03-저장-전-카드-영향-요약) | 저장 전 카드 영향 요약 (CARD-09 내부 경로) | Gateway | `REVIEW` |
| [`SIM-I06`](#sim-i06-동결-기본-예상-조회) | 카드 없는 기본 예상 계산 상태·결과 | Gateway | `REVIEW` · 2026-09-17 사용자 승인 구현 |
| [`SIM-I07`](#sim-i07-동결-기본-예상-재시도) | 실패한 같은 입력 계산 재시도 | Gateway | `REVIEW` · 2026-09-17 사용자 승인 구현 |
| [`SIM-I05`](#sim-i05-카드-나비효과-정성-추천) | 카드 나비효과 정성 추천 (CARD-10 내부 경로) | Gateway | `REVIEW` |
| [`SIM-I08`](#sim-i08-서울-상권-자료-적재-트리거) | 서울 상권 자료 적재 (API·CSV) | 운영자 | `구현됨` · 2026-09-26 |
| [`CARD-I01`](#card-i01-기본-카드-프리셋-조회) | 기본 카드 프리셋 조회 (CARD-01 내부 경로) | Gateway | `REVIEW` |
| [`CARD-I02`](#card-i02-카드-추가) | 카드 추가 (CARD-02 내부 경로) | Gateway | `REVIEW` |
| [`CARD-I03`](#card-i03-카드-수정비활성잠금) | 카드 수정·비활성·잠금 (CARD-03 내부 경로) | Gateway | `REVIEW` |
| [`CARD-I04`](#card-i04-카드-삭제) | 카드 삭제 (CARD-04 내부 경로) | Gateway | `REVIEW` |

이미 있는 `/internal/simulation-jobs`(`InternalSimulationJobController`, SIM-01·JOB-01~04)와 같은 서비스가 소유한다. 새 파일로 나눈 이유는 담당 기능(`run`)은 같지만 계약 대상 자원(Job vs Result)이 달라 `endpoints/sim.md`의 SIM-02·SIM-03과 1:1로 대응시키기 위해서다.

## Gateway 프록시 — CARD 및 SIM 결과 조회

**CARD-01~08 의 공개 프록시는 `gateway-api/card/CardGatewayController` + `RestCardClient` 다** (S15P21A308-300,
`docs/specs/2026-09-15-card-public-api-and-editor-fe010.md`). Ownership 판정은 거기서 끝나고 아래 CARD-I 계약은
검증된 문맥을 헤더로 받는다.

2026-09-17 / 303에서 SIM-02·SIM-03 공개 GET을 연결했다. Gateway는 인증된 사업장·매장 ID를
내부 숫자 쿼리로 바꾸고, 각 중첩 응답의 공개 필드만 전달한다. SIM-01 접수는 별도다.
실제 resultId 화면의 SIM-02와 펼침형 SIM-03 연결은 [303 Spec](../../specs/2026-09-17-result-public-read-fe014.md)을 따른다.
REVIEW 상태와 내부 쿼리 문맥 계약은 유지하며, transport 테스트를 실제 DB/서버 E2E로 간주하지 않는다.

## 헤더 규약과 실제 구현의 차이 — 알려진 편차

`common.md` §13.2는 `X-Business-Id`·`X-Store-Id`·`X-Request-Id`·`X-Internal-Caller` **헤더**로 문맥을 전달하라고 정한다. 그런데 기존 `InternalSimulationJobController`(SIM-01·JOB-01~04)는 이미 `businessId`를 헤더가 아니라 **쿼리 파라미터**(`@RequestParam long businessId`)로 받는다. 이 문서가 정의하는 SIM-I01·SIM-I02도 **그 기존 관례를 그대로 따른다** — 같은 Controller 계열 안에서 절반만 헤더로 바꾸면 Gateway 쪽 프록시 구현이 두 가지 방식을 나눠 처리해야 한다. 헤더 방식으로 통일할지는 별도 결정 사항이며 이 문서가 임의로 정하지 않는다.

`X-Request-Id`는 기존 관례대로 헤더로 받되 필수는 아니다 — 없으면 Gateway가 만든다 (SIM-01과 동일).

### 과도기 규칙 — 2026-09-15 결정 (S15P21A308-300 Spec 결정 ②)

정본은 `common.md` §13.2(헤더)다. **신규 내부 API 에 헤더 이외의 관례를 늘리지 않는다.**

| 경로 | 문맥 전달 | 비고 |
|---|---|---|
| `CARD-I02~I04`·`SIM-I03` (신규) · `CARD-07` `InternalTimelineController` · `CARD-08` `InternalScenarioPreviewController` | **헤더** (`InternalContext` — `X-User-Id`·`X-Business-Id`·`X-Store-Id`·`X-Internal-Caller`, 누락은 `401`) | 07·08 은 BE-032·BE-044 때부터 이미 헤더였다 |
| `CARD-I01` (신규) | `X-User-Id`·`X-Internal-Caller` 만 | 사업장 범위가 없는 정적 카탈로그. `InternalContext` 는 `X-Business-Id` 를 필수로 요구해 쓸 수 없다 |
| `CARD-06` `OperatingProfileController` | **요청 본문 필드** (`businessId`·`storeId`·`scenarioId`) | 이번 범위에서 바꾸지 않는다. Gateway 가 공개 본문의 허용 필드 4개만 골라 새 객체를 만들고 검증된 범위를 주입한다 — 클라이언트가 본문에 넣은 범위 값은 폐기된다 |
| `SIM-I01`·`SIM-I02` · `OptimizationResultController` · `InternalSimulationJobController` | **쿼리 파라미터** | 기존 관례. 전면 통일은 별도 이슈 `[BE] 내부 호출 문맥 전달 방식 전면 통일` |

## [SIM-I01] 시뮬레이션 결과 리포트 조회

SIM-I06/I07은 아래 별도 자원 계약을 따른다. 기존 SIM/Job 접수·카드 결과로 가장하지 않는다.

| 항목 | 내용 |
|---|---|
| 상태 | `REVIEW` |
| 제공 | Simulation Service |
| 소비 | Gateway — SIM-02 공개 조회 프록시 (303) |
| 근거 | `docs/api-spec/endpoints/sim.md` [SIM-02], NFR-007 |

### 1. Request

```
GET /internal/simulation-results/{resultId}?businessId={businessId}&storeId={storeId}
```

| 항목 | 내용 |
|---|---|
| `resultId` | 공개 결과 ID (`res_ULID`). 형식이 다르면 DB 조회 전 `400`(`PublicId.parse`) |
| `businessId`/`storeId` | Gateway 가 판정한 내부 숫자 ID. `simulation_result` → `simulation_run` → `simulation.scenario_version` → `simulation.scenario` JOIN 체인에서 다시 검증한다(NFR-007) — Gateway 가 이미 검증했다고 재검증을 생략하지 않는다 |

### 2. Response — 200 OK

`endpoints/sim.md` [SIM-02] §2 응답과 같다 — 이 내부 API가 그 공개 계약의 몸통이다. 생산자가 없는 필드는 지어내지 않고 정직하게 비운다:

| 필드 | 현재 상태 |
|---|---|
| `historicalActualMonthly` | 항상 빈 배열 — Financial 소유, 생산자 없음 |
| `scenarioMonthly[].revenue` / `operatingExpense` | 항상 없음(JSON 직렬화 시 키 자체가 빠진다) — 엔진이 손익 축을 만들지 않는다 (`OQ-036`) |
| `improvementSuggestions` | **BE-035 완료 (2026-09-15).** 운영 정책이 있으면 `optimization_candidate`(같은 관점, `is_duplicate=false`) 상위 10개를 순위순으로 싣는다 — 대응하는 탐색이 없거나 `BASELINE`(정책 없음)이면 빈 배열이다. 조회 시점 Engine 재실행이 아니라 **저장된 후보 조회**다 (`JdbcOptimizationRunRepository.findImprovementSuggestions`, 2026-09-14 OQ-043·OQ-049). **2026-09-28** — 탐색은 같은 시나리오·같은 Twin 버전에서 결과 버전 **이하** 최신 1건을 쓴다(추천 적용으로 버전이 올라가도 찾는다). 이전 버전 탐색은 카드가 배치(실행 월·고정)만 다를 때만 쓰고, 결과가 이미 쓰는 배치와 같은 후보는 뺀다. 항목마다 `monthlyEndingBalances`(후보 저장 월말 잔액, 없으면 `null`)를 싣는다 |
| `dataBasis.actualRange` / `confidence` | 항상 없음 — 저장 경로가 없다 |
| `dataBasis.limitations` | `MonthlyProjection.limitations` 를 그대로 저장·조회한다(`simulation_result.data_basis_limitations` JSONB, V14). 값이 없으면 빈 배열 |
| `operatingPolicy` / `goalEvaluation` / `comparisonMetrics` | `BASELINE`(정책 없음)이면 없음. 응답의 `null` 은 Jackson 기본 설정(`NON_NULL`)에 따라 키 자체가 빠지는 형태로 나간다 |

### 3. 오류 계약

| HTTP | code | 조건 |
|---|---|---|
| `404` | `RESULT_NOT_FOUND` | 없거나 타 사업장(§13.4 — `403` 을 쓰지 않는다) |

`endpoints/sim.md`가 정의한 `401`·`409 VERSION_CONFLICT`·`409 RESULT_NOT_READY`·`410 RESULT_EXPIRED`는 Gateway 프록시가 붙는 단계에서 §13.2 인증 실패·버전 충돌 경로와 함께 확정한다. 특히:

- `409 RESULT_NOT_READY` — 현재 구현에서 `resultId` 는 Job 이 `SUCCEEDED` 로 끝난 뒤에만 발급된다(`SimulationJobWorker` SAVING 단계). 그래서 "결과는 있는데 계산 중"인 상태에 도달하는 경로가 없다 — 코드는 있지만(`ErrorCode.RESULT_NOT_READY`) 실제로 던지는 곳이 없다.
- `410 RESULT_EXPIRED` — Preview 결과가 만료되는 개념 자체가 아직 구현되지 않았다(`BR-016`이 "저장 불가"까지만 정한다). 이번 라운드에서 구현하지 않았다.

## [SIM-I02] 일별 상세 조회

| 항목 | 내용 |
|---|---|
| 상태 | `REVIEW` |
| 제공 | Simulation Service |
| 소비 | Gateway — SIM-03 공개 조회 프록시 (303) |
| 근거 | `docs/api-spec/endpoints/sim.md` [SIM-03] |

### 1. Request

```
GET /internal/simulation-results/{resultId}/daily?businessId={businessId}&storeId={storeId}&from={from}&to={to}
```

`from`/`to` 는 함께 생략하거나 함께 지정한다. 한쪽만 주면 `400 INVALID_DATE_RANGE`.

### 2. Response — 200 OK

`endpoints/sim.md` [SIM-03] §2 응답과 같다.

### 3. 오류 계약

| HTTP | code | 조건 |
|---|---|---|
| `400` | `INVALID_DATE_RANGE` | `from`/`to` 중 한쪽만 지정, `from > to`, 또는 저장된 30일 범위(`baseDate`~`baseDate+29`) 이탈 |
| `404` | `RESULT_NOT_FOUND` | 없거나 타 사업장 |

`409 RESULT_NOT_READY` 는 SIM-I01과 같은 이유로 현재 도달하지 않는다.

---

## [CARD-I01] 기본 카드 프리셋 조회

| 항목 | 내용 |
|---|---|
| 상태 | `REVIEW` |
| 제공 | Simulation Service — `card/presentation/InternalCardPresetController` |
| 소비 | Gateway — CARD-01 프록시 |
| 근거 | `docs/api-spec/endpoints/card.md` [CARD-01], FR-SCN-007·011·012 |

### 1. Request

```
GET /internal/card-presets?category={ALL|STAFF|FACILITY|MARKETING|FINANCE|OPERATION|EXTERNAL}&page={n}&size={n}
```

| 헤더 | 필수 | 내용 |
|---|---|---|
| `X-User-Id` | O | Gateway 가 판정한 내부 사용자 ID. 누락·형식 오류는 `401` |
| `X-Internal-Caller` | O | `gateway-api`. 누락은 `401` |
| `X-Request-Id` | X | 없으면 Gateway 가 만든다 |

`X-Business-Id` 는 받지 않는다 — 사업장 범위가 없는 정적 카탈로그다. `industry` 는 공개 계약의 미승인 제안이라 받지 않는다.
`size` 상한은 100 이다.

### 2. Response — 200 OK

`endpoints/card.md` [CARD-01] §2 와 같다. `content[]` 의 `directInputSchema`·`effectSchemas`·`scheduleSchema` 는
`CardPresetResponse`에서 중첩 필드까지 공개 어휘로 변환한다. 직접 입력은 `effectType`·`valueUnit`·`amountBasis`,
효과는 `effectRole`·`effectType`·`valueModes`, 일정은 `monthFormat`·`runDurationMonths.min/max`를 사용한다.
직접 효과도 `effectSchemas` 첫 항목에 포함한다. 원래 의미·미합의 값은 보존하며 `defaultValue`는 명시적 null이다.
`guidance`·`reviewReasons`·`industries`는 내보내지 않는다. 범위를 넘는 양수 페이지는 200 빈 목록이다.

### 3. 오류 계약

| HTTP | code | 조건 |
|---|---|---|
| `400` | `VALIDATION_ERROR` | 모르는 `category`, `page < 0`, `size < 1` |
| `401` | `UNAUTHORIZED` | 내부 문맥 헤더 누락 (fail-closed) |

---

## [CARD-I02] 카드 추가

| 항목 | 내용 |
|---|---|
| 상태 | `REVIEW` |
| 제공 | Simulation Service — `card/presentation/InternalCardController` |
| 소비 | Gateway — CARD-02 프록시 |
| 근거 | `endpoints/card.md` [CARD-02], `card-effect.md` §저장 어휘 매핑 |

### 1. Request

```
POST /internal/scenarios/{scenarioId}/cards
```

| 헤더 | 필수 | 내용 |
|---|---|---|
| `X-User-Id` · `X-Business-Id` · `X-Store-Id` · `X-Internal-Caller` | O | `InternalContext`. 매장 범위가 없으면 `404` |
| `If-Match` | O | 현재 `scenarioVersion` (`"3"` 또는 `W/"3"`). 누락·형식 오류는 `400`, 불일치는 `409` |
| `Idempotency-Key` | O | `(scenario_id, key)` 로 durable 저장된다(V20 `scenario_card_idempotency`). 누락은 `400` (Spec 결정 ⑧) |

본문은 `endpoints/card.md` [CARD-02] §1 그대로다. 효과의 공개 어휘는 `card-effect.md` §저장 어휘 매핑에 따라
저장 어휘로 바뀐다 — `SETTLEMENT_DELAY` 와 `valueUnit=DAY` 는 저장 어휘가 없어 `400` 이다.

**카드 수준 확정**: 켠 효과가 전부 `confirmedByUser=true` 면 카드도 확정이다 (Spec 결정 ⑦). 하나라도 미확인이면
`missingFields` 에 `confirmedByUser` 가 남아 `INCOMPLETE` 다.

### 2. Response — 201 Created · 200 OK(재사용)

| 헤더 | 내용 |
|---|---|
| `ETag` | 현재 `scenarioVersion` (`"4"`). Gateway 가 그대로 내보낸다 |

본문은 `endpoints/card.md` [CARD-02] §2 와 같다 (`cardId` … `scenarioVersion`). `Location` 은 Gateway 가 공개 경로로 만든다.

**멱등 판정 순서 (Spec 결정 ⑧).** 시나리오 행을 잠근 뒤 **멱등 조회를 가장 먼저** 한다 — `If-Match`
비교보다도, `DRAFT` 상태 검사보다도 앞이다. 뒤에 두면 "201 을 못 받아 화면을 새로 읽고 재시도" 라는,
멱등성이 실제로 필요한 경로가 그 전에 `409` 로 떨어진다.

| 상황 | 응답 |
|---|---|
| 최초 | `201` + 새 카드 |
| 같은 키 · 같은 본문 | `200` + **기존 카드와 현재 `ETag`** |
| 같은 키 · 다른 본문 | `409 IDEMPOTENCY_KEY_REUSED` |
| 같은 키 · 그 카드가 `CARD-04` 로 삭제됨 | `404 RESOURCE_NOT_FOUND` — 지운 카드를 되살리지 않는다 |
| 다른 시나리오 · 같은 키 | 별개 카드 (`201`) |

요청 해시는 요청 본문만으로 계산하고 **`expectedVersion`/`If-Match` 는 재료에서 뺀다** —
넣으면 위 두 번째 행이 "다른 본문" 으로 판정된다.

### 3. 오류 계약

| HTTP | code | 조건 |
|---|---|---|
| `400` | `VALIDATION_ERROR` | 형식·어휘·필수값 위반, `If-Match` 누락, 요청에 `effectId` 가 있음 |
| `401` | `UNAUTHORIZED` | 내부 문맥 헤더 누락 |
| `404` | `RESOURCE_NOT_FOUND` | 시나리오 없음·타 사업장·매장 범위 없음 |
| `409` | `VERSION_CONFLICT` | `If-Match` ≠ 현재 버전. 아무것도 저장하지 않는다. **멱등 히트가 이보다 먼저 판정된다** |
| `409` | `IDEMPOTENCY_KEY_REUSED` | 같은 키에 다른 본문 |
| `422` | `INVALID_EXECUTION_MONTHS` | 실행 월 중복, `runDurationMonths` 기준 회차 겹침, `AUTO_PLACED` 의 실행 월이 허용 월 밖 |

---

## [CARD-I03] 카드 수정·비활성·잠금

| 항목 | 내용 |
|---|---|
| 상태 | `REVIEW` |
| 제공 | Simulation Service — `card/presentation/InternalCardController` |
| 소비 | Gateway — CARD-03 프록시 |

### 1. Request

```
PATCH /internal/scenarios/{scenarioId}/cards/{cardId}
```

헤더는 CARD-I02 와 같다 (`Idempotency-Key` 없음). 본문은 `endpoints/card.md` [CARD-03] §1 — **필드 부재는 유지,
`null` 은 지우기**다. 저장 계층은 `runDurationMonths` 만 `null` 로 지우는 것을 허용하고 나머지 필드의 `null` 은 `400` 이다.
`status`: `INACTIVE → enabled=false`, `READY → enabled=true`. 최종 `status` 는 서버가 다시 계산한다.

### 2. Response — 200 OK

`ETag` = 새 `scenarioVersion`. 본문은 CARD-I02 와 같은 모양이다.

### 3. 오류 계약

CARD-I02 와 같고, 추가로 `422 CARD_LOCKED` — 잠긴 카드의 일정을 잠금 해제 없이 바꾸려 함.

---

## [CARD-I04] 카드 삭제

| 항목 | 내용 |
|---|---|
| 상태 | `REVIEW` |
| 제공 | Simulation Service — `card/presentation/InternalCardController` |
| 소비 | Gateway — CARD-04 프록시 |

### 1. Request

```
DELETE /internal/scenarios/{scenarioId}/cards/{cardId}
```

헤더는 CARD-I02 와 같다 (`Idempotency-Key` 없음). 본문 없음.

### 2. Response — 204 No Content

`ETag` = 새 `scenarioVersion`. 본문 없음.

### 3. 오류 계약

`400 VALIDATION_ERROR`(`If-Match` 누락·형식) · `401` · `404`(카드·시나리오 없음, 타 사업장) · `409 VERSION_CONFLICT`.

---

## [SIM-I03] 저장 전 카드 영향 요약

| 항목 | 내용 |
|---|---|
| 상태 | `REVIEW` |
| 제공 | Simulation Service |
| 소비 | Gateway — CARD-09 프록시 (`CardImpactGatewayController`, 구현 완료) |
| 근거 | `docs/api-spec/endpoints/card.md` [CARD-09] · `docs/specs/2026-09-15-ai002-card-impact-summary.md` |

문맥은 헤더로 받는다 — 위 [과도기 규칙](#과도기-규칙--2026-09-15-결정-s15p21a308-300-spec-결정-)의 첫 행이다.
`InternalContext`(`X-User-Id`·`X-Business-Id`·`X-Store-Id`·`X-Internal-Caller`)를 쓰고 누락은 `401`이다.

### 1. Request

```
POST /internal/stores/{storeId}/card-impact-summary
```

본문은 `endpoints/card.md` [CARD-09] §1과 같다. 효과 공통 계약의 전체 모양을 받되
요약이 쓰는 필드만 읽는다 — `costLink`·`paymentTerms`·`scope`·`changeCause`·`source`·
`confirmedByUser`·`effectId`는 무시한다. 저장하지 않으므로 저장 계약의 필드가 필요 없다.

`effectType`은 형식(`^[A-Z][A-Z0-9_]{0,49}$`)으로만 검증한다. 계약이 "…등"으로 열어 둔
집합이라 값을 열거하지 않는다. `rateBasis`는 계약이 열거한 세 값만 받고, 지출 비율 변화에
매출 분모를 붙인 조합은 `400`이다(효과 공통 계약의 교차 규칙).

경로의 `storeId`와 `X-Store-Id`가 다르면 `404`다. 범위는 **헤더가 정본이다**(`OQ-013`).

`Idempotency-Key`를 받지 않는다. 쓰기가 없어 같은 요청이 상태를 바꾸지 않는다.

### 2. Response — 200 OK

`endpoints/card.md` [CARD-09] §2 응답과 같다 (`status` · `summary` · `limitations`).

내부 판정은 3상태(`VERIFIED` / `DISCARDED` / `UNAVAILABLE`)지만 응답은 2상태로 줄인다.
**로그에서는 3개를 구분해 남긴다** — `DISCARDED`(숫자·기간이 어긋나 버렸다)와
`UNAVAILABLE`(AI를 쓸 수 없었다)은 원인이 다르고, 요청 ID로 단계별 상태를 구분하라는 것이
`FR-AI-015`의 요구다.

### 3. 오류 계약

| HTTP | code | 조건 |
|---|---|---|
| `400` | `VALIDATION_ERROR` | 효과·실행 월 형식 또는 범위 위반. AI를 부르지 않는다 |
| `401` | `UNAUTHORIZED` | 필수 문맥 헤더 누락 |
| `404` | `RESOURCE_NOT_FOUND` | 경로와 헤더의 매장 불일치 |

**AI 장애는 오류가 아니다.** 타임아웃(20초 상한)·연결 실패·빈 응답·입력과 어긋난 출력은
모두 `200` + `status=UNAVAILABLE` + `summary=null`이다 (`FR-AI-013`). `5xx`를 쓰지 않는다 —
AI가 죽어도 카드 저장과 Simulation 경로는 열려 있어야 한다.

---

## [SIM-I04] 사업장 상권 비교 기준 조회·설정

| 항목 | 내용 |
|---|---|
| 상태 | `REVIEW` |
| 제공 | Simulation Service |
| 소비 | **아직 없다** — Gateway 프록시와 공개 API ID가 없다. 그전까지 운영자가 직접 호출한다 |
| 근거 | `docs/specs/2026-09-16-commercial-area-external-source.md` · `OQ-054` · `FR-AI-017` · `BR-045` |

`AI-11`의 외부 상권 근거가 쓸 **기준 행정동·업종**을 보관한다.

`COMMERCIAL_AREA_READ` Tool은 행정동코드 + 서울시 서비스업종코드가 있어야 조회하는데
Simulation은 둘 다 갖고 있지 않다 — 주소는 `core.store`·`financial.store_profile`에,
업종은 `core.business.business_type`에 있고 셋 다 읽을 수 없다(CLAUDE.md §6).
게다가 `business_type`은 `CAFE`/`RESTAURANT`/`ETC` 3종인데 서울시 생활밀접업종은 100개라
**어디서 값을 가져와도 자동 매핑이 성립하지 않는다**. 그래서 사용자가 확인한 값만 저장한다(`OQ-054`).

문맥은 헤더로 받는다 — 위 [과도기 규칙](#과도기-규칙--2026-09-15-결정-s15p21a308-300-spec-결정-)의 첫 행이다.
`InternalContext`(`X-User-Id`·`X-Business-Id`·`X-Internal-Caller`)를 쓰고 누락은 `401`이다.
`X-Store-Id`는 쓰지 않는다 — 이 설정의 단위는 사업장이다.

### 1. Request

```
GET /internal/businesses/{businessId}/commercial-profile
PUT /internal/businesses/{businessId}/commercial-profile
```

경로의 `businessId`와 `X-Business-Id`가 다르면 `404`다. 범위는 **헤더가 정본이다**(`OQ-013`).
조용히 헤더를 따르지 않는 이유는, 어느 사업장을 고치려 했는지가 모호해지고 로그에는
헤더 쪽만 남아 사후에 구분할 수 없기 때문이다.

`PUT` 본문:

| 필드 | 설명 | 타입 |
|---|---|---|
| `adminDongCode` | 행정안전부 주민등록 행정기관코드. 원자료의 `ADSTRD_CD` | string(20), 필수 |
| `serviceIndustryCode` | 서울시 서비스업종코드. 원자료의 `SVC_INDUTY_CD` (예 `CS100001`) | string(20), 필수 |

```json
{ "adminDongCode": "11440700", "serviceIndustryCode": "CS100001" }
```

**참조 자료에 없는 조합은 `400`이다.** 넣어 두면 조회가 영구히 0건이고 사용자는 이유를
알 수 없다 — "자료가 없다"로만 보인다. 서울 밖 행정동도 여기서 걸린다(설정 시점에는
사용자가 값을 고칠 수 있으므로 오류가 맞다. 조회 시점의 서울 밖은 오류가 아니다).

같은 사업장에 여러 번 `PUT`해도 행은 하나다(`business_commercial_profile_uk`).

### 2. Response

`GET` — 설정돼 있으면 `200`, 아니면 **`204 No Content`**다. `404`를 쓰지 않는다 —
사업장은 존재하고 설정만 없는 상태이며, `404`면 사업장 자체가 없는 것으로 읽힌다.

`PUT` — `200`.

| 필드 | 설명 | 타입 |
|---|---|---|
| `adminDongCode` | 기준 행정동코드 | string |
| `serviceIndustryCode` | 기준 업종코드 | string |
| `confirmedAt` | 사용자가 확인한 시각 | datetime |

```json
{
  "adminDongCode": "11440700",
  "serviceIndustryCode": "CS100001",
  "confirmedAt": "2026-09-16T10:05:03+09:00"
}
```

`confirmedByUserId`는 반환하지 않는다. 화면에 쓸 값이 아니고, 사용자 식별자는 필요 없는
곳에 보내지 않는다(`NFR-034`). 저장은 한다 — `BR-045`의 "기준 지역 표시" 출처가 사용자
확인이라는 사실을 추적 가능하게 두기 위해서다.

### 3. 오류 계약

| HTTP | code | 조건 |
|---|---|---|
| `400` | `VALIDATION_ERROR` | 코드 누락·형식 위반, 또는 참조 자료에 없는 행정동·업종 조합 |
| `401` | `UNAUTHORIZED` | 필수 문맥 헤더 누락 |
| `404` | `RESOURCE_NOT_FOUND` | 경로와 헤더의 사업장 불일치 |

### 4. AI 경계

**이 값을 바꾸는 Tool은 존재하지 않는다.** `ToolCode`에 쓰기 Tool을 등록하지 않았고
(`FR-AI-020`), `COMMERCIAL_AREA_READ`는 이 값을 **읽기만** 한다. AI가 프로필을 바꿀 수
있으면 자기가 비교 대상을 고르게 된다.

기준 지역·업종은 `AI-11` 요청에서도 받지 않는다. 클라이언트가 실어 보낸 값을 서버가
검증할 수 없는데 그 값이 답변의 근거(`sources[].region`)로 남기 때문이다(`BR-045`).

## [SIM-I08] 서울 상권 자료 적재 트리거

| 항목 | 내용 |
|---|---|
| 상태 | `구현됨` (2026-09-26) |
| 제공 | Simulation Service (`api` 프로파일) |
| 소비 | **운영자만** — 컨테이너 안에서 호출한다. Gateway 프록시·공개 API 없음 |
| 근거 | `docs/specs/2026-09-26-ai-chat-demo-upgrade.md` §D · `docs/specs/2026-09-16-commercial-area-external-source.md` |
| 절차 | `docs/runbooks/commercial-area-load.md` |

```
POST /internal/commercial-area/loads
X-Internal-Caller: operator        (필수. 누락이면 401)
Content-Type: application/json

{ "yearQuarter": "20252", "source": "CSV" }
```

| 필드 | 설명 | 타입 |
|---|---|---|
| `yearQuarter` | 기준 분기. 원자료의 `STDR_YYQU_CD` (`20252` = 2025년 2분기) | string(5), 필수 |
| `source` | `API`(기본, 서울 열린데이터광장 OpenAPI · `SEOUL_OPEN_DATA_API_KEY` 필요) 또는 `CSV` | enum |

`CSV`는 **요청으로 경로를 받지 않는다.** `apseogage.commercial-area.csv-dir`(기본 `/data/commercial-area`,
compose 가 읽기 전용으로 붙인다)의 고정 파일 두 개만 읽는다 — `서울시 상권분석서비스(점포-행정동).csv`,
`서울시 상권분석서비스(추정매출-행정동).csv`. 인코딩은 cp949(UTF-8 BOM 판본도 읽는다). 열 이름을
OpenAPI 필드로 바꿔 **API 경로와 같은 매핑**(`CommercialAreaIngestor`)으로 적재한다. 점포수(평균의 분모)는
`유사_업종_점포_수`(= `SIMILR_INDUTY_STOR_CO`), 판본에 따라 `전체_점포_수`다.

**멱등이다.** 같은 분기를 다시 적재하면 `(행정동, 업종, 분기)` UNIQUE 로 덮어쓴다. 행 수는 늘지 않는다.

`200`:

```json
{ "yearQuarter": "20252", "source": "CSV", "applied": 42517 }
```

`applied=0`이면 그 분기 자료가 없다.

| HTTP | code | 조건 |
|---|---|---|
| `400` | `VALIDATION_ERROR` | 분기 형식 오류, 모르는 `source`, CSV 파일 없음·필요한 열 없음 |
| `401` | `UNAUTHORIZED` | `X-Internal-Caller` 누락 |
| `503` | `SERVICE_UNAVAILABLE` | `API`인데 인증키 미설정, 또는 제공 기관 호출 실패 — `CSV`로 적재하라고 안내한다 |

인증키는 응답·로그·예외 메시지에 남기지 않는다(CLAUDE.md §9).

## [SIM-I06] 동결 기본 예상 조회

2026-09-17 사용자 승인 구현. 팀 공통 `REVIEW`를 `READY`로 승격한 것이 아니다.
`GET /internal/baseline-results?storeId=42&twinVersion=18`은 `api` 프로파일에서만 제공한다.
`X-User-Id`, `X-Business-Id`, `X-Internal-Caller`는 기존 InternalContext 필수 헤더이며
`X-Store-Id`가 요청 storeId와 일치해야 한다. 내부 숫자 scope ID는 Gateway의 검증 대상이고 공개 ID로 복사하지 않는다.

```text
200 {
  businessId, storeId, twinVersion,
  status: NOT_REQUESTED|PENDING|RUNNING|SUCCEEDED|FAILED, retryable: boolean,
  asOf: ISO instant|null, inputVersion: 2|null,
  assumptionVersion: SHA256|null, modelVersion: string|null, engineVersion: string|null,
  minimumReserveAmount: integer|null,
  monthly: [{month,startingBalance,cashIn,cashOut,endingBalance,confidence}]|null,
  monthlyRisk: <기존 MonthlyRisk 필드, 금액은 정수>|null,
  daily: [{date,startingBalance,cashIn,cashOut,endingBalance,confidence}]|null,
  dailyRisk: <기존 DailyRisk 필드, 금액은 정수>|null,
  limitations: string[]
}
```

모든 위 키는 응답에 존재하며 미제공 값은 **명시적 JSON null**이다. 미생성 행은 `NOT_REQUESTED`,
retryable=false, 모든 계산 메타/결과 null, limitations=[]다. 이는 Simulation 행이 아직 없다는 뜻으로,
Financial의 ready 명시 캡처와 Outbox가 먼저 존재할 수 있다. Gateway는 그 전달 대기 상태만 PENDING으로
합성하고 제한된 polling/지연 안내를 제공한다. partial/contextless는 NOT_REQUESTED를 유지한다.
GET은 Financial HTTP·Engine·쓰기·작업 생성을 하지 않는다.

PENDING/RUNNING/FAILED는 동결 입력 확보 전이면 메타도 null이다. 입력 확보 후에는 asOf/inputVersion/
assumptionVersion/modelVersion/reserve/limitations를 보존하되 엔진 결과는 null이다. SUCCEEDED만
engineVersion/monthly/monthlyRisk가 존재한다. 일별 근거가 없으면 SUCCEEDED여도 daily/dailyRisk는 null이다.
monthlyRisk.minimumGoalMargin과 발생하지 않은 위험/회복 시점도 명시적 null이며, 최소 유지 잔액 0은 확인된 0이다.
금액은 원 정수, 잔액·차이는 음수가 가능하나 절댓값은 9,007,199,254,740,991 이하다.
엔진 합산 후 이 한계를 넘으면 결과를 성공 처리하지 않는다. 승인자·요청자·requestId·원천 키는 결과에 노출하지 않는다.

Financial schema2의 readiness와 dated futureCash를 검증하고 같은 잔여 원장을 기존 runDaily/runMonthly에
전달한다. 관측 INCOMPLETE는 그대로 유지하며 이전 recurring/expected를 다시 합산하지 않는다.
월말 최저를 일별 위험으로 대체하지 않는다. 기간 밖 지급/입금은 입력에 보존하고 결과 창에서 제외한다.
일반 카드/Optimization Job은 자기 접수 actor/reserve를 유지하며, daily 미지원은 명시적 입력 오류로 거절한다.

## [SIM-I07] 동결 기본 예상 재시도

`POST /internal/baseline-results/retry` body는 정확히 `{storeId,twinVersion}`의 양의 정수 두 필드다.
헤더·scope 규칙은 SIM-I06과 같고 X-Request-Id는 기존 필터로 정제/생성한다. 클라이언트가 reserve/actor를
본문으로 바꿀 수 없다. 200은 현재 SIM-I06 응답이며 계산 완료를 뜻하지 않는다.

PENDING/RUNNING/SUCCEEDED는 기존 상태를 반환한다. FAILED + retryable=true만 현재 인증 사용자로
FIN-I01의 **같은 버전**을 읽어 원래 requester/requestId/reserve와 저장된 입력 SHA256을 대조한 뒤 PENDING으로 바꾼다.
최초 HTTP 실패로 입력이 없던 경우에도 원래 이벤트 requester/requestId와 Financial의 동결 reserve를 고정한다.
재시도/lease 복구에서 확보된 입력 JSON을 재사용하며 최신 Twin/Auth 설정을 조회하여 대체하지 않는다.
일시 조회/실행/저장 장애는 retryable=true, 잘못된 입력·문맥·금액 범위는 false인 FAILED로 영속한다.
오류 원문은 저장/반환하지 않고 고정 오류 코드만 내부 기록한다.

| HTTP | code | 조건 |
|---|---|---|
| 400 | VALIDATION_ERROR | 비양수·비정수·잘못된 파라미터 또는 retry 본문의 추가/누락 필드 |
| 401 | UNAUTHORIZED | 사용자/사업장/caller 필수 헤더 누락 또는 무효 |
| 404 | RESOURCE_NOT_FOUND | 매장 헤더 누락/불일치 |
| 409 | TWIN_NOT_READY | retry 대상 없음·immutable incomplete·비재시도 실패·동결 입력 불일치 |
| 503 | SERVICE_UNAVAILABLE | retry 확인 중 Financial 일시 장애 |
---

## [SIM-I05] 카드 나비효과 정성 추천

| 항목 | 내용 |
|---|---|
| 상태 | `REVIEW` |
| 제공 | Simulation Service |
| 소비 | Gateway (`CARD-10` 공개 경로) |
| 타임아웃 | 30초 (Financial 조회 + AI 호출, Gateway 가 정한다) |
| 근거 | `FR-SCN-029`, `FR-AI-004`, `FR-AI-010`, `FR-AI-013`, `BR-035`, `BR-042`, `NFR-034` |
| Spec | `docs/specs/2026-09-16-card-effect-recommendations.md` |

**`SIM-I04` 가 아니다.** 그 번호는 `S15P21A308-392`(사업장 상권 비교 기준 조회·설정)가
2026-09-16 에 가져갔다.

공개 계약 `CARD-10` 을 Gateway 가 이 경로로 넘긴다. 공개 경로의 `businessId` 가 여기 없는
것은 의도다 — **범위는 헤더가 정본이다** (`OQ-013`).

**저장하지 않는다.** `POST` 이지만 만들어지는 자원이 없어 `Location` 도 `201` 도 없다.
멱등성 키를 받지 않는 것도 같은 이유다 — 쓰기가 없어 중복 요청이 상태를 바꾸지 않는다.

### 1. Request

```
POST /internal/stores/{storeId}/card-effect-recommendations
```

헤더: `X-User-Id`·`X-Business-Id`·`X-Store-Id`·`X-Request-Id`·`X-Internal-Caller` (§13.2)

본문은 `CARD-10` 요청과 같다 — `presetId` 또는 `customTitle`, `directEffects`,
`twinVersion`, `useExternalContext`.

### 2. Response — 200 OK

`CARD-10` 응답과 같다. `status` 는 `AVAILABLE` / `UNAVAILABLE` 이다.

> [!IMPORTANT]
> **`context` 는 확인된 근거가 있을 때만 채운다.** Twin 을 조회하지 못했으면 `null` 이다.
> 현재 시각이나 요청에서 온 `twinVersion` 을 채우면 검증되지 않은 값이 근거 시점으로
> 표시된다 — 요청값은 우리가 확인한 것이 아니라 사용자가 보낸 것이다.
>
> 이 구분이 `UNAVAILABLE` 두 경우를 가른다. `context` 가 있으면 **매장 기준은 확인됐고 AI 만
> 실패한 것**, `null` 이면 **기준 자체를 확인하지 못한 것**이다.

### 3. 오류 계약

| HTTP | code | 조건 |
|---|---|---|
| `400` | `VALIDATION_ERROR` | 카드·직접 입력 형식 오류 |
| `401` | `UNAUTHORIZED` | 필수 헤더 누락 |
| `404` | `RESOURCE_NOT_FOUND` | 경로와 헤더의 매장 불일치 · Twin 접근 불가 |
| `409` | `VERSION_CONFLICT` | 지정 Twin 을 현재 조건으로 쓸 수 없음 |
| `422` | `EXTERNAL_CONTEXT_CONSENT_REQUIRED` | `useExternalContext=true` — 동의·허용 출처 계약이 아직 없다 |

> [!WARNING]
> **`AI-I05` 의 오류를 그대로 올리지 않는다.** 그 계약은 빈 추천과 미지원 유형을 `422`
> `AI_SCHEMA_ERROR` 로 돌려주는데, 이것은 **AI 계층의 실패**이므로 `200` +
> `status=UNAVAILABLE` + `suggestions=[]` 로 바꾼다 (`FR-AI-013`).
>
> 공개 계약의 `422` 는 **`useExternalContext` 전용**이다. 두 가지를 같은 코드로 내보내면
> 클라이언트가 "동의가 필요하다" 와 "AI 가 실패했다" 를 구분할 수 없다.

### 4. 구현·검증

- AI 타임아웃·`5xx`·연결 실패·빈 추천·미지원 유형·안전정책 위반·정량 표현 검출은 모두
  `200` + `UNAVAILABLE` 이다. 직접 입력·카드 저장·Simulation 흐름을 막지 않는다
- Scenario 자체가 죽으면 `503` 이다 — AI 계층의 장애를 가리는 축약과 구분한다
- 추천 문자열(`title`·`reason`·추천별 `limitations`·전체 `limitations`)에 정량·기간 표현이
  하나라도 있으면 **응답 전체를 폐기**한다. 부분 수정하지 않는다
- `sourceKey` 는 서버가 조립한 허용 목록 안에서만 받는다. `referenceId`·`label`·`asOf` 는
  서버가 원본 메타데이터로 채운다 (`BR-042`)
- 프롬프트·AI 응답 본문을 로그에 남기지 않는다 (`NFR-034`)

### 2026-09-17 소비자 구현 보완

FIN-I01 동기 조회를 연결했다. 요청 사용자·사업장·매장 헤더와 버전 번호를 전달하고,
하나의 응답에서 근거 시점과 숫자 없는 관찰 라벨을 함께 얻는다. 제공자의 현재 내부 숫자
ID 응답과 범위를 대조한다(문서의 공개 ID 표기와 기존 차이 있음). 404/다른 범위는 404,
409는 `UNAVAILABLE` + null context, 연결/형식 오류는 503이다. Financial 설정이 빈 경우만
기존 포트 미연동 처리를 유지한다. 실제 담당자 합의·READY 전환은 이 변경으로 선언하지 않는다.

## SCN-01 저장 히스토리 · RES-01/02/04 공개 소비자 (2026-09-17 / 311)

`gateway/savedscenario`가 인증/사업장·매장 매핑 후 아래 Simulation API를 호출한다.
공통 `X-User-Id`, `X-Business-Id`, `X-Store-Id`, `X-Request-Id`, `X-Internal-Caller` 헤더가 필요하다.
이 경로는 `api` 프로파일에서만 노출한다.

- `GET /internal/scenarios?status=SAVED|ACTIVE|ARCHIVED&page=0&size=20&includeEvaluationSummary=true&includeCardTimeline=true`: 명시적 상태별 페이지, 저장 시각, 저장/최신 평가의 저장된 월말 지표, 카드 일정. 읽기로 접수하지 않는다. DRAFT는 306의 별도 조건부 매핑이다. 미지원 season 조건은 공개 API에서 400으로 거절한다.
- `POST /internal/scenarios/{scenarioId}/save`: `{name,resultId,expectedScenarioVersion}`. 성공한 정확한 현재 FINAL만 저장한다. 버전은 유지하며 별도 `snp_`를 저장한다. 공개 If-Match와 결과 버전을 일치시킨다.
- `POST /internal/scenarios/{scenarioId}/activate`: 본문 없음. 기존 lifecycle의 사업장 단위 ACTIVE 교체. Gateway가 먼저 실제 Notification 동의를 읽으며 내부 Simulation에는 동의 값의 소유권을 옮기지 않는다.
- `POST /internal/scenarios/{scenarioId}/reevaluate`: 공개 RES-04 본문과 Idempotency-Key를 받는다. 새 키는 SAVED·입력 버전·현재 ready Twin을 확인하고 저장된 결과의 최소 유지 잔액을 사용한다. 같은 키는 별도 receipt에 고정된 원본 결과/입력으로 재사용하며 새 Twin 조회 실패가 기존 접수 복원을 막지 않는다. Job+Outbox+receipt는 같은 접수 트랜잭션에 속한다.

SIM-02의 Gateway 소비자는 303, REEVALUATION JOB-01/03 공개 상태/재시도 소비자는 306의 통합 의존성이다. 독립 311 브랜치만으로 그 경로를 구현했다고 주장하지 않는다. 오류/금액 누락을 0 또는 샘플로 보정하지 않는다.

## 2026-09-17 · 303 / FE-014 원본 계획 식별

SIM-I01 결과 리포트는 scenarioId를 함께 반환한다. 결과→실행→scenario_version→scenario의
기존 범위 검증 조인에서 얻은 공개 ID이며, 현재 초안이나 최신 입력 버전으로 대체하지 않는다.
Gateway SIM-02가 이를 노출해 RES-01 저장 시 계산 버전과 원본 계획을 그대로 지정한다.
