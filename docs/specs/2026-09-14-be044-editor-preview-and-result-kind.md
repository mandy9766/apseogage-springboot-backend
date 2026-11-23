# BE-044 — 편집기 미리보기(CARD-08) 배선과 결과 종류 이름 통일

Jira: S15P21A308-287 (Sprint 3)

작성일: 2026-09-14

근거 Requirement:
- FR-SIM-016 (편집기 미리보기와 최종 결과 구분, 미리보기에 `PREVIEW` 표시)
- FR-SIM-017 (미리보기 계산도 결정론적, 같은 입력이면 반복 실행에서 변하지 않는다)
- FR-SIM-018 (Result에 기준 시점·기간·품질·가정·Twin·Scenario·엔진 버전 포함)
- FR-SCN-016 (편집 세션의 배치 메모와 영속 초안·최종 결과 저장 구분, 입력 버전이 바뀌면 재검증)
- BR-016 (Preview 결과를 저장·비교·알림 판정에 사용하지 않는다)

관련 API:
- CARD-08 (편집기 미리보기) — 이 업무가 구현한다
- SIM-02 (결과 리포트 조회) — 응답 필드명 `runType` → `resultKind`

관련 Event:
- 없음. 미리보기는 저장하지 않으므로 Outbox·Kafka 경로가 없다.

이전 Spec:
- `docs/specs/2026-09-11-simulation-input-integrity.md` (§32·136·247·313·425 — "CARD-08 Preview 배선은 BE-044"로 인계)
- `docs/specs/2026-09-11-dashboard-goal-metrics.md` (§45·219 — 같은 인계)
- `docs/specs/2026-09-10-simulation-result-persistence.md` (§95 — Preview·최종 평가 버전 분리는 BE-044)
- `docs/specs/2026-09-14-be032-operating-policy-and-card-schedule-storage.md` (운영 정책·실행 월 저장 — 이 업무의 입력)
- `docs/specs/2026-09-14-be033-auto-placement-candidate-search.md` (`CardEffectExpander`·`OptimizationJobExecutor` — 이 업무가 재사용)
- `docs/specs/2026-09-14-be034-hard-constraint-validator.md` (`CardValidationService` 접수 차단 — 이 업무가 같은 검증기를 쓴다)

요구사항과 차이:
- `docs/open-questions.md` **OQ-046 `RESOLVED`** — 관련 요구사항 48개 → 5개 교정, Preview 미저장, `410 RESULT_EXPIRED` 삭제, 범위를 `SIM-02`로 축소.
- 요구사항 축소 2건이 OQ-046에 기록돼 있다 — `FR-RES-012`·`FR-RES-020`의 "여러 재평가 이력 **조회**" MVP 제외, BE-044 완료 기준의 "세 API 일치" → 규약 확정으로 대체.
- 관련 OQ: `OQ-035`(해상도별 이름 정리, 선행) · `OQ-031`(`baselineRevenue` 생산자 부재) · `OQ-036`(매출 축) · `OQ-040`(`minimumReserve` 입력 경로, `OPEN`).

API 변경 여부:
- **있음.** `CARD-08` Request Body에 `inputVersion`·`scenarioVersion` 추가가 **미반영**이다 (아래 §API 영향). OQ-046이 반영한 응답 필드(`resultKind`·`previewStatus`·`inputVersion`·`monthly[]`)와 `SIM-02` `resultKind`는 문서 반영 완료.

Event Contract 변경 여부:
- 없음.

---

## 전제와 확정 사항

이 Spec은 2026-09-14 사용자 결정(OQ-046) 위에 선다. 근거와 대안 비교는 `docs/open-questions.md` OQ-046 §결정 및 §함께 확정된 사항에 있다.

| # | 확정 | 이 Spec에서의 의미 |
|---|---|---|
| ① | 결과 종류 필드명을 **`resultKind`**로 통일 | `SimulationResultQuery`의 `runType` 키를 바꾼다. DB 컬럼(`result_type`)은 그대로다 |
| ② | **`PREVIEW`를 저장하지 않는다** | 응답 전용 계산이다. `resultId`(`prv_`)를 발급하지 않고 `simulation_run`·`simulation_result` 행을 만들지 않는다 |
| ③ | `410 RESULT_EXPIRED` 삭제, 대신 `previewStatus`·`inputVersion` | 만료가 아니라 **응답 순서 역전**을 막는다 |
| ④ | 범위를 `SIM-02`로 좁히고 정렬 규약만 확정 | `DASH-01`·`SCN-01` 구현은 박재명 팀장 소유. 이 업무는 `sim.md` 규약표까지 |
| ⑤ | 소비 측 방어 3종은 **삭제하지 않고 주석 명시** | Preview 미저장으로 당분간 도달하지 않는 코드가 된다 |

추가 확정(OQ-046 §함께 확정된 사항): `result_type`·`run_type`에 **DB CHECK 제약을 걸지 않는다** · 알림 경로의 PREVIEW 배제를 **강제 추가하지 않는다** · `engineVersion`은 **불투명 문자열 동등 비교**만 한다 · `BACKTEST`는 enum에 유지(QA-009).

---

## 목표

편집기에서 카드를 옮길 때마다 서버가 **12개월 월말 잔액과 목표선을 다시 계산해 응답만** 돌려주고, 그 결과가 최종 결과(`FINAL`)와 섞이지 않게 한다.

지금 상태는 한 방향으로만 완성돼 있다 — **Preview를 못 쓰게 막는 소비 측 방어는 3중으로 다 돼 있고(BE-021~027), Preview를 만드는 생산 측이 통째로 없다.** `SimulationRun.completed(...)`가 `result_type`을 항상 `FINAL`로 넣고, 모든 PREVIEW 테스트가 `UPDATE ... SET result_type='PREVIEW'`로 픽스처를 조작한다. 이 업무가 생산 측을 만든다.

---

## 구현 범위

### 1. `CARD-08` 미리보기 계산 경로 신설

`POST /internal/scenarios/{scenarioId}/preview` — `InternalTimelineController`(CARD-07)와 **같은 규약**이다: `@Profile("api")`, 호출자는 Gateway뿐, Nginx가 `/internal/**`을 외부에서 차단, 저장 계층이 `businessId`·`storeId`를 다시 조건에 넣는다(NFR-007).

계산 순서는 Worker의 `SIMULATION` 경로를 그대로 따르되 **저장 단계가 없다.**

```
① 시나리오 현재 버전 해석   JdbcScenarioVersionRepository.current(business, store, scenario, lock=false)
② 카드 입력 검증            CardValidationService.checkCurrentInputs(...)  → 위반 시 422
③ Twin 1회 조회             TwinSnapshotPort.fetchProjectionInputs(...)    → 1 Preview = 1 Twin Snapshot
④ 운영 정책 조회            scenario_version.operating_policy
⑤ 기준 미래(카드 없음)      SimulationEngine.runMonthly(baselineInput)
⑥ 계획(카드 전개 포함)      OptimizationJobExecutor.evaluatePlacement 계열 재사용
⑦ 응답 조립                 저장하지 않는다
```

- **③은 한 번만 호출한다.** `1 SimulationRun = 1 Financial Twin Snapshot`(CLAUDE.md §6)과 같은 규칙을 미리보기에도 적용한다 — 기준 미래와 계획이 다른 Twin을 보면 `diffFromBaseline`이 의미를 잃는다.
- **⑥은 새 계산기를 만들지 않는다.** `OptimizationJobExecutor.evaluatePlacement(...)`가 이미 "실행 월이 확정된 카드 묶음 하나를 전개해 계산"한다. 다만 지금은 `GoalEvaluation`만 반환하고 `MonthlyProjection`을 버린다 — 미리보기는 월별 12칸이 필요하다. **`evaluatePlacement`가 `(MonthlyProjection, GoalEvaluation)` 쌍을 돌려주도록 반환형만 넓히고, 기존 호출부는 `GoalEvaluation`만 꺼내 쓰게 한다.** 같은 계산을 두 번 구현하지 않는다.
- 카드 집합은 `JdbcCardSnapshotRepository.findAll(scenarioVersionId)`의 **활성 카드**다. `AUTO_PLACED` 자동 배치 탐색은 하지 않는다 — 미리보기는 **현재 저장된 배치**를 그리는 것이지 더 나은 배치를 찾는 것이 아니다(그것은 `CARD-06`이다).

### 2. 응답 필드 매핑 고정 — 축은 **월별 12개월 하나**다

미리보기는 **월별 축만 계산한다.** 일별 30일 축을 돌리지 않는다.

이유: `CardEffectExpander`가 만드는 `CashflowEntry`는 **월 단위 앵커**다. 일별 원장에 카드 효과를 실을 수 없으므로, 일별 축을 돌리면 "카드를 반영하지 않은 날짜 지표"가 카드 편집 화면에 섞인다. 편집기 그래프가 필요로 하는 것은 `monthly[].endingBalance` 하나다(`card.md` CARD-08 머리말).

| CARD-08 응답 필드 | 채우는 값 | 해상도 |
|---|---|---|
| `resultKind` | 상수 `"PREVIEW"` | — |
| `previewStatus` | §3 판정 | — |
| `inputVersion` | 요청값 그대로 echo | — |
| `monthly[].month` / `.endingBalance` / `.netCashFlow` | 계획 `MonthlyProjection.months()[i]` | 월말 |
| `scenarioVersion` / `twinVersion` / `engineVersion` | 실제 계산에 쓴 값 (FR-SIM-018) | — |
| `operatingPolicy` | `scenario_version.operating_policy` Snapshot | — |
| `goalEvaluation` | `GoalEvaluation.evaluate(...)` 전체 | `riskResolution`·`limitations` 그대로 |
| `summary.minimumBalance` | `monthlyRisk.minimumMonthEndBalance` | **월말** |
| `summary.safetyMargin` | `minimumMonthEndBalance − minimumReserve` (BR-007 정의) | 월말 |
| `summary.endingBalance` | 12번째 달 `endingBalance` | 월말 |
| `summary.firstCashGapAt` / `.firstReserveBreachAt` / `.recoveryAt` | **`null`** + `limitations` 문구 | 일별 축 미계산 |
| `diffFromBaseline.minimumBalance` / `.endingBalance` | 계획 − 기준 미래 | 월말 |
| `notice` / `computedAt` | 고정 문구 / 계산 시각 | — |

- 날짜형 세 필드는 계약에서 **필수가 아니다**(`card.md` CARD-08 응답 표 `필수 X`). 월 해상도 값을 날짜로 바꿔 채우지 않는다 — **없는 값을 지어내지 않는다**(BR-001, FR-TWIN-008). `card.md`가 이미 "일자형 위험은 원장을 확보한 구간에서만 반환한다"고 적어 뒀다.
- `limitations`에 사유를 싣는다: `"미리보기는 월말 잔액 기준으로만 판정했습니다."` — `GoalEvaluation.limitations`의 월중 판정 한계 문구와 같은 자리에 붙인다.
- 계약 JSON 예시에만 있고 필드 표에 없는 키(`summary.minimumBalanceAt`·`summary.maximumShortfall`)는 **싣지 않는다.** 둘 다 일별 해상도 개념이다.

### 3. `previewStatus`·`inputVersion` — 응답 순서 역전 방지

| 값 | 판정 |
|---|---|
| `READY` | 요청이 기준을 선언하지 않았거나, 선언한 `scenarioVersion`이 실제 계산에 쓴 버전과 같다 |
| `STALE` | 요청이 선언한 `scenarioVersion`이 실제 계산에 쓴 현재 버전과 **다르다** |

- `STALE`이어도 **`200`으로 결과를 돌려준다.** 서버는 항상 **현재 저장된 최신 상태**로 계산하며, "네가 말한 기준과 내가 계산한 기준이 다르다"는 사실만 표시한다.
- `inputVersion`은 **클라이언트의 편집 세션 로컬 카운터**다. 서버는 해석하지 않고 그대로 돌려준다. 프론트가 자기 최신 값과 다른 응답을 버린다 — 늦게 도착한 과거 응답이 최신 그래프를 덮지 않게 하는 장치는 이것이다.
- 서버는 `inputVersion`을 저장하지 않는다. 미리보기 요청 사이에 서버 상태가 없다.

### 4. `runType` → `resultKind` (확정 ①)

- `SimulationResultQuery.report(...)`의 `body.put("runType", ...)` → `"resultKind"`.
- **DB 컬럼·Repository record 이름은 바꾸지 않는다.** `SimulationResultDetailRepository.ResultRow.runType`은 `simulation_run.result_type`을 담는 자리이며, 이름 혼동이 사고의 원인이었으므로 **javadoc으로 "이 필드가 담는 값은 `result_type`"임을 명시**한다. 컬럼 rename은 이 업무 범위 밖이다(최소 변경).
- `InternalSimulationResultControllerTest`의 `$.runType` 단언을 `$.resultKind`로 교체한다 — **단언을 지우지 않고 새 이름으로 옮긴다.**

### 5. 도달하지 않는 방어 3종 주석 (확정 ⑤)

Preview를 저장하지 않기로 했으므로 아래 셋은 당분간 도달하지 않는다. **삭제하지 않는다** — 나중에 저장 정책이 바뀔 때 방어가 없으면 사고가 난다.

| 위치 | 방어 |
|---|---|
| `JdbcScenarioLifecycleRepository` | `422 PREVIEW_RESULT_NOT_SAVABLE` |
| `SimulationResultReadTool` | `result_type IN ('FINAL','REEVALUATED')` |
| `ResultExplanationService` | `409 EXPLANATION_NOT_AVAILABLE_FOR_PREVIEW` |

각 위치에 "**BE-044(OQ-046) 결정으로 `PREVIEW` 행을 만드는 경로가 없어 현재 도달하지 않는다. 저장 정책이 바뀌면 다시 쓰인다**" 한 줄을 남긴다. `PublicId.Prefix.RESULT`의 `PREVIEW(prv_)` 언급 주석도 같은 문구로 보정한다.

### 6. `V18` — `simulation_run.run_type` COMMENT 교정

주석이 `BASELINE/SCENARIO/CANDIDATE/REEVALUATION/BACKTEST`인데 **실제 저장값은 Job의 `SIMULATION`/`OPTIMIZATION`/`REEVALUATION`**이다(`SimulationJobWorker`가 `job.getJobType()`을 그대로 넣는다). 값 도메인 불일치이며, 이 혼동이 `runType`/`resultKind` 사고의 배경이다.

- `COMMENT ON COLUMN` 한 줄만 바꾼다. **CHECK 제약을 추가하지 않는다**(OQ-046 확정 — 쓰기 경로가 `SimulationRun.completed()` 하나뿐이라 코드로 이미 고정된다).

### 7. `SIM-02` 정본 정렬 규약표 확정 (확정 ④)

`docs/api-spec/endpoints/sim.md` [SIM-02] 머리말에 **반영 완료**다. 이 업무에서 추가로 할 일은 표의 내용과 코드 응답 필드명이 어긋나지 않는지 확인하는 것까지다. `DASH-01`·`SCN-01`의 실제 필드 변경은 소유자(박재명 팀장)가 한다.

---

## 제외 범위

- **`PREVIEW` 결과의 DB 저장·TTL·정리 배치** — OQ-046 ②로 MVP 제외. `prv_` 접두사를 발급하지 않는다.
- **`410 RESULT_EXPIRED`** — OQ-046 ③으로 명세에서 삭제됐다. `ErrorCode`에도 등록하지 않는다.
- **`DASH-01`·`SCN-01` 구현·필드 변경** — 박재명 팀장 소유. 이 업무는 규약표 확정까지다.
- **평가 이력 목록 조회 API** — MVP 제외(OQ-046).
- **`REEVALUATED` 생성** — BE-039·BE-041. **`BACKTEST`** — QA-009.
- **Gateway 공개 라우팅 신설** — BE-032·BE-033 전례와 같이 별도 작업이다. Gateway가 `POST /api/v1/businesses/{businessId}/stores/{storeId}/scenarios/{scenarioId}/preview`를 내부 경로로 중계하는 설정은 이 업무가 만들지 않는다.
- **`AUTO_PLACED` 자동 배치 탐색** — `CARD-06`(BE-033). 미리보기는 저장된 배치만 그린다.
- **`historicalActualMonthly`·`revenue`·`operatingExpense`·`improvementSuggestions`** — 생산자 없음(OQ-031·OQ-036) 또는 BE-035.
- **12개월 배열 계산·저장, 일별/월별 지표 분리, `basis` 버전 조회** — BE-021~027 **구현 완료**.
- **프론트 그래프 연결·undo/redo** — FE 담당. undo/redo·버전 칩은 편집 세션의 **로컬** 배치 메모이며 서버 Result를 만들지 않고 메모 삭제에 `RES-03`을 호출하지 않는다(FR-SCN-016).
- **`minimumReserve` 입력 경로** — OQ-040 `OPEN`. 미리보기도 0원으로 계산한다.

---

## 핵심 설계

### 트랜잭션 경계

미리보기는 **읽기 전용**이다.

- `@Transactional(readOnly = true)` 하나로 ①②④⑥의 조회를 묶는다. 쓰기가 없으므로 Outbox·멱등성 키·Job 행이 없다.
- `JdbcScenarioVersionRepository.current(..., lock=false)` — **행 잠금을 걸지 않는다.** 미리보기가 편집 저장 경로(CARD-07)를 막으면 안 된다.
- Twin 조회(③)는 외부 HTTP다. **트랜잭션 안에서 호출하지 않는다** — DB 커넥션을 외부 응답 대기 시간만큼 붙잡지 않는다.

### 결정론 (FR-SIM-017)

같은 `(scenarioVersion, twinVersion, engineVersion, operatingPolicy, minimumReserve)`이면 `monthly[]`·`summary`·`goalEvaluation`·`diffFromBaseline`이 **바이트 단위로 같아야 한다.**

- 카드 순서는 `JdbcCardSnapshotRepository.findAll`의 `ORDER BY scenario_card_id`로 고정된다. 효과 순서는 `ORDER BY display_order, card_effect_id`다. **`HashMap`·`HashSet` 순회에 의존하는 누적을 넣지 않는다.**
- `computedAt`은 결정론 대상이 아니다(계산 시각). 테스트는 이 키를 제외하고 비교한다.
- **`twinVersion` 미지정 요청은 "최신"을 따라가므로 Twin이 올라가면 결과가 바뀐다.** 이는 결정론 위반이 아니다 — 결정론은 **버전을 고정했을 때**의 성질이다. 응답에 실제 사용한 `twinVersion`을 반드시 싣는다(FR-SIM-018).

### 만들지 않는 것 (CLAUDE.md §8, `ponytail`)

| 안 만드는 것 | 대신 쓰는 것 |
|---|---|
| 미리보기 전용 Engine·계산기 | `SimulationEngine.runMonthly` + `CardEffectExpander` (기존) |
| 미리보기 전용 카드 전개 경로 | `OptimizationJobExecutor.evaluatePlacement` 반환형만 확장 |
| 미리보기 전용 입력 검증기 | `CardValidationService.checkCurrentInputs` (기존) |
| `PreviewResult` 도메인·테이블·TTL·정리 배치 | 없음 — 응답 DTO 하나로 끝난다 |
| `prv_` PublicId 발급기 | 없음 (확정 ②) |
| 미리보기 Redis 캐시 | 없음 — 매 요청 재계산이 결정론의 근거이고 캐시 키가 곧 입력 전체다 |

신규 파일은 **`ScenarioPreviewService` 1개 + Controller 1개 + 요청/응답 DTO 2개 + `V18` 1개**로 제한한다.

### 미리보기는 Job이 아니다

동기 `200`이다. `simulation_job` 행을 만들지 않고 `JOB-01` 폴링을 태우지 않는다. 따라서 **취소·재시도·lease·진행률이 없다.** 편집 중 매 조작마다 Job을 만들면 큐가 미리보기로 가득 찬다.

---

## API 영향

| API | 변경 | 상태 |
|---|---|---|
| CARD-08 머리말·응답(`resultKind`·`previewStatus`·`inputVersion`·`monthly[]`) | OQ-046 반영 | 반영 완료 |
| **CARD-08 §1 Request Body** | **`inputVersion`(integer, 필수)·`scenarioVersion`(number, 선택) 행 추가** | **미반영 — 이 업무에서 반영** |
| CARD-08 §2 응답 | 날짜형 3필드가 미리보기에서 `null`임을 주석으로 명시 | 이 업무에서 반영 |
| SIM-02 `runType` → `resultKind` | OQ-046 반영 | 문서 반영 완료 · **코드 미반영** |
| SIM-02 `410 RESULT_EXPIRED` 삭제 | OQ-046 반영 | 반영 완료 |

**계약 자체의 모순이었다.** 응답이 "요청에 실린 입력 버전을 그대로 돌려준다"고 규정하는데 요청 표에는 `twinVersion` 한 줄뿐이라 돌려줄 값의 출처가 없었다. 요청 표를 채우지 않으면 `previewStatus`·`inputVersion` 둘 다 구현할 수 없다.

### `ErrorCode` 신규 등록

`CARD-08` §3이 선언한 `503 ENGINE_UNAVAILABLE`이 `ErrorCode`에 **없다.** 이 업무에서 등록한다 — Twin 조회 실패(`TwinUnavailableException`)와 Engine 실행 실패를 이 코드로 옮긴다. `common.md` §8 공통 표에도 같은 행을 추가한다.

나머지 3개(`TWIN_NOT_READY`·`INCOMPLETE_CARD_EXISTS`·`VALIDATION_ERROR`)는 이미 있다. **쓰이지 않는 코드를 미리 만들지 않는다.**

---

## DB 영향

- **스키마 변경 없음.** 테이블·컬럼·인덱스를 추가하지 않는다.
- `V18__simulation_run_run_type_comment.sql` — `COMMENT ON COLUMN simulation.simulation_run.run_type` 한 줄 교정(§구현 범위 6). 데이터·제약을 건드리지 않는다.
- 미리보기는 **쓰기가 없다.** `simulation_run`·`simulation_result`·`simulation_timeline`에 행이 생기지 않는다.

---

## Event 영향

없음. 미리보기는 저장하지 않으므로 Outbox에 넣을 상태 변화가 없고, Kafka Topic도 추가하지 않는다.

---

## 프론트 영향 (이 업무에서 구현하지 않음)

프론트 연동은 완료 조건이 아니다(§제외 범위). 다만 **`SIM-02`를 실제로 붙이는 순간 파싱이 깨지므로** FE 담당(박재명 · FE-014/FE-020)에게 어휘 변경을 인계한다.

| 위치 | 현재 | 필요한 변경 |
|---|---|---|
| `frontend/src/features/result-comparison/analysis.ts:16` | `runType: z.enum(['FINAL','REEVALUATED'])` | 키를 `resultKind`로 |
| `frontend/src/features/result-comparison/model.ts:33` | `runType: 'FINAL' \| 'REEVALUATED'` | 같음 |
| `frontend/src/features/simulation-history/model.ts:108` | `runType: 'PREVIEW' \| 'FINAL' \| 'REEVALUATED'` | 같음 |

zod `z.enum`이 필수 키라 서버가 `resultKind`만 내려주는 순간 **런타임 파싱 실패**가 된다. 서버는 옛 이름을 함께 내려주지 않는다 — 두 이름이 공존하면 같은 사고가 반복된다(OQ-046 ①).

`CARD-08` 연동 시 함께 전달할 것: 날짜형 3필드는 응답에서 **빠진다**(`non_null` 직렬화), `previewStatus=STALE`도 `200`이며 결과는 최신 기준으로 계산된 값이다, `inputVersion`은 요청에 반드시 실어야 한다.

---

## 예외 상황

| 상황 | 처리 |
|---|---|
| 실행 월 미선택·기준값 미확정 카드 존재 | `422 INCOMPLETE_CARD_EXISTS`, `details[]`에 `cardId`와 누락 필드 (CARD-08 §3) |
| Twin 미생성·생성 중 | `409 TWIN_NOT_READY` |
| Twin 서비스 장애·Engine 실행 실패 | `503 ENGINE_UNAVAILABLE` |
| 시나리오 없음·타 사업장 | `404` (존재 여부를 알려주지 않는다) |
| `operatingPolicy` 미설정 | **오류가 아니다.** `goalEvaluation = null`, `operatingPolicy = null`로 응답한다. 카드 실행 월이 있으면 `monthly[]`는 그린다 — 편집 중에는 아직 운영 유형을 안 골랐을 수 있다 |
| `baselineRevenue` 부재 (OQ-031) | 매출 비율 효과는 **unresolved로 빠진다.** 0원으로 대체하지 않는다. `goalEvaluation.status`가 `NOT_EVALUABLE`이 될 수 있다 |
| `minimumReserve = 0` (OQ-040) | `firstReserveBreach` 계열은 실효가 없고 Cash Gap만 판정된다. `safetyMargin == minimumBalance`가 된다 |
| 활성 카드 0개 | **오류가 아니다.** 카드 없는 12개월(= 기준 미래)을 그리고 `diffFromBaseline`은 전부 0이다. `CARD-08` §3에 `NO_ACTIVE_CARD`가 없다 |
| 요청 `scenarioVersion`이 현재와 다름 | `200` + `previewStatus=STALE` (§구현 범위 3). 오류로 만들지 않는다 |
| `card.md`·`sim.md`가 `REVIEW` 상태 | BE-032·BE-033·BE-034 전례대로 `REVIEW` 계약 위에서 구현한다. **박상은 협의로 `card.md`가 바뀌면 이 Spec과 구현을 다시 맞춘다** |

---

## 테스트 기준

### 정상 흐름
- 활성 카드 2개(실행 월 확정) → `200`, `monthly[]` **12행**, `resultKind="PREVIEW"`, `previewStatus="READY"`
- `monthly[].endingBalance`와 `goalEvaluation.monthly[].endingBalance`가 **같은 달에서 같은 값** (편집기 그래프와 목표선이 한 계산에서 나온다)
- `netCashFlow`가 `endingBalance`와 **다른 값**으로 실린다 (잔액 대신 표시 금지 — `card.md` 머리말)
- `diffFromBaseline` = 계획 − 기준 미래. 카드 0개면 전부 `0`
- 응답의 `scenarioVersion`·`twinVersion`·`engineVersion`이 실제 계산에 쓴 값과 일치 (FR-SIM-018)

### 저장하지 않음 (확정 ②, BR-016)
- 미리보기 호출 전후로 `simulation_run`·`simulation_result`·`simulation_timeline` **행 수가 변하지 않음을 DB로 확인**
- 응답에 `resultId` 키가 **없음**
- 미리보기 호출 후 `simulation_job` 행이 생기지 않음

### `previewStatus` (확정 ③)
- 요청 `scenarioVersion` = 현재 버전 → `READY`
- 요청 `scenarioVersion` ≠ 현재 버전 → `200` + `STALE`, 결과는 **현재 버전 기준**으로 계산됨
- 요청 `scenarioVersion` 생략 → `READY`
- `inputVersion=7` 요청 → 응답 `inputVersion=7` (서버가 해석·가공하지 않음)

### 결정론 (FR-SIM-017)
- 같은 입력 20회 반복 → `computedAt`을 제외한 응답 JSON이 매회 **바이트 단위 동일**
- 카드 저장 순서를 바꿔 넣어도(같은 집합) 결과 동일

### 실패 흐름
- 실행 월 미선택 카드 포함 → `422 INCOMPLETE_CARD_EXISTS`, `details[]`에 `cardId`
- Twin 미생성 → `409 TWIN_NOT_READY`
- Twin 서비스 5xx → `503 ENGINE_UNAVAILABLE`
- 타 사업장 `storeId` → `404` (`403` 아님)
- 운영 정책 미설정 → `200`, `goalEvaluation=null`, `operatingPolicy=null`

### Edge Case
- 활성 카드 0개 → `200`, `diffFromBaseline` 전부 `0`
- 매출 비율 효과만 있는 카드 (OQ-031) → 그 효과만 빠지고 `200`. **0원으로 채우지 않음**
- 날짜형 3필드가 `null`이고 `limitations`에 사유가 있음

### 회귀
- `InternalSimulationResultControllerTest` `$.runType` → `$.resultKind` 교체 후 나머지 단언 불변
- `OptimizationJobExecutor.evaluatePlacement` 반환형 확장 후 BE-033 최적화 테스트·골든 결과가 **바뀌지 않을 것**
- `FlywayMigrationTest`(V18 추가) · `ArchitectureRulesTest` · Simulation 서비스 전체 테스트 통과

---

## 완료 판정

- 위 테스트 전부 통과. **실행 결과를 기록한다** — "아마 된다"는 완료가 아니다(CLAUDE.md §10)
- `CARD-08`이 12개월 `endingBalance`와 같은 월 목표선을 돌려준다
- 입력이 바뀌면 `previewStatus=STALE`과 echo된 `inputVersion`으로 과거 응답을 버릴 수 있다
- `SIM-02` 응답의 결과 종류 필드명이 `resultKind`다
- 미리보기 호출이 DB에 아무 행도 남기지 않음이 테스트로 확인된다
- `sim.md` 정렬 규약표와 코드 응답 필드명이 어긋나지 않는다
- **프론트 연동·Gateway 공개 라우팅은 완료 조건이 아니다** (§제외 범위)

---

## 팀 확인이 필요한 항목

구현 전에 확인한다. 임의로 결정하지 않는다(CLAUDE.md §1).

| # | 항목 | 이 Spec의 제안 | 확인 대상 |
|---|---|---|---|
| 1 | `CARD-08` Request에 `inputVersion`·`scenarioVersion` 추가 | 응답 계약이 요구하는데 요청에 자리가 없다 — 추가해야 구현 가능 | 박상은 (CARD-08 소유) |
| 2 | 미리보기의 날짜형 3필드를 `null`로 두고 월별 축만 계산 | 카드 전개가 월 단위 앵커라 일별 축에 실을 수 없다. 값을 지어내지 않는다 | 박상은 · 박재명 |
| 3 | `summary.minimumBalance`의 해상도 = **월말**(`minimumMonthEndBalance`) | `OQ-035`가 폐기한 이름이 `CARD-08`·`SCN-01`에 남아 있다. `SCN-01` 쪽 동일 문제는 OQ-046 §남은 협의 3번 | 박재명 |
| 4 | `503 ENGINE_UNAVAILABLE` 신규 등록 | `CARD-08` §3이 선언했는데 `ErrorCode`에 없다 | — (등록으로 해소) |
