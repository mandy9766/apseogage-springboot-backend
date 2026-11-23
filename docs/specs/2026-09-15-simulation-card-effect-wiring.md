# 일반 시뮬레이션 실행 경로에 카드 효과 전개·카드별 기여도 배선

작성일: 2026-09-15

Jira: S15P21A308-441 (Sprint 4) — `[BE-025-1]` BE-025 후속. BE-025(`S15P21A308-263`)·BE-033(`S15P21A308-281`)은 둘 다 `완료` 상태라 재사용하지 않고 새 이슈를 발급했다.

근거 Requirement:
- FR-SIM-003 — 기준일부터 30일의 일별 진단과 기준월 포함 12개월의 월별 시뮬레이션을 같은 입력으로 계산하되 별도 조회·표시한다
- FR-SIM-011 — 기본 예상과 사용자 계획 1개의 잔액·매출·변동비·공헌이익·운영비·현금흐름·일정 차이를 계산한다
- FR-SIM-012 — 카드·요인별 결과 기여도를 계산하고 직접 효과와 나비효과의 비교 기준을 표시한다. **상호작용을 각 카드에 중복 귀속하지 않는다**
- FR-SIM-014 — AI가 생성한 숫자를 금융 입력으로 사용하지 않는다
- FR-SIM-015 — 엔진 버전을 결과와 함께 저장한다
- FR-SIM-018 — Result는 데이터 기준 시점·기간·품질·가정·Twin·Scenario·예측 모델·엔진 버전을 포함한다
- FR-TWIN-008 — 데이터가 부족하면 확정적 표현을 쓰지 않는다
- NFR-001 — 동일 엔진 버전과 동일 입력은 동일 결과를 반환한다 (원 단위 동일)
- NFR-004 — 데이터 시점·기간·품질·Twin·입력·가정·예측 모델·엔진 버전을 추적한다
- BR-007 — 월별 목표가 없으면 판정 불가이며 `null`로 두고 목표를 0원으로 가정하지 않는다
- BR-008 — 30일 일별 진단과 12개월 월별 시뮬레이션은 겹치는 별도 조회 구간이다. 30일 뒤에 12개월을 붙이지 않는다
- BR-047 — `executionMonths`는 회차 시작 월, `runDurationMonths`는 회차 길이다. 직접 효과는 회차별 적용하고 나비효과는 `FIRST_EXECUTION` 기준 기간에 한 번 적용한다. 겹침·기간 초과·구형 분모 누락을 **확인 없이 수정하거나 중복 누적하지 않는다**

관련 API:
- SIM-02 (시뮬레이션 결과 리포트 조회) — `scenarioMonthly` · `comparisonMetrics` · `causeContributions` · `dataBasis.limitations`
- AI-06 — `why[]`가 `causeContributions`와 **같은 저장값**(`simulation_result.cause_contributions`)을 읽는다. 값이 채워지면 AI-06도 함께 채워진다

관련 Event:
- 없음

이전 Spec:
- `docs/specs/2026-09-11-baseline-plan-comparison.md` (BE-025) — 이 Spec의 §예외상황 7 "카드 전개(BE-028~BE-033) 미완 — `scenarioEntries`가 항상 비어 예외 1로 흘러간다"를 **해소한다**
- `docs/specs/2026-09-14-be033-auto-placement-candidate-search.md` (BE-033) — `CardEffectExpander`를 만든 Spec. 계산 규칙의 정본
- `docs/specs/2026-09-14-be044-editor-preview-and-result-kind.md` (BE-044) — `OptimizationJobExecutor.computePlacement`를 공개 seam으로 만든 Spec

요구사항과 차이:
- **`OQ-031` `OPEN`** — FIN-I01이 12개월 월별 매출 전망(`monthlyBaseline`)을 주지 않는다. 이 Spec은 OQ-031을 해결하지 않으며, `baselineRevenue`·`baselineOperatingExpense`를 계속 `null`로 넘긴다. 결과로 `SALES_RATE`·`COST_RATE` 계열 효과는 `unresolvedEffectIds`로 빠진다 (0원 대체 금지, BR-007 정신)
- **`OQ-032` `OPEN`** — `coverageThrough` 검사(`MonthlyProjectionInput`)가 현재 FIN-I01 응답을 항상 거부한다. 따라서 **이 Spec의 완료 판정은 단위·골든 테스트로만 가능하며, 실제 운영 경로 E2E로는 아직 증명할 수 없다.** 이 제약은 결함이 아니라 OQ-031 미결의 결과다. OQ-032 자체(실패 코드 분리)는 이 Spec 범위 밖이다

API 변경 여부:
- **없음.** `docs/api-spec/endpoints/sim.md:482`가 이미 `causeContributions`를 "기여도가 아직 계산되지 않았으면 빈 배열"로 규정했다. 이 작업은 응답 구조를 바꾸지 않고 **값만 채운다**

Event Contract 변경 여부:
- 없음

---

## 목표

일반 시뮬레이션 Job(`SimulationJobWorker`의 `SIMULATION` 분기)에서 **카드를 하나 넣으면 12개월 결과가 실제로 달라지게** 한다. 그리고 그 변화가 **어느 카드 때문인지** `causeContributions`로 설명되게 한다.

현재 이 경로는 `scenarioEntries = List.of()`·`cardGroups = List.of()`로 고정돼 있어, 계획(SCENARIO) 결과가 기본 예상(BASELINE)과 같은 객체로 저장되고 `comparisonDelta`가 전부 0이다. 계산기(`CardEffectExpander`)와 기여도 계산(`CauseAttribution`)은 **이미 구현돼 있고 테스트도 있다** — 없는 것은 이 경로의 배선뿐이다.

## 구현 범위

1. **카드 조회** — `SimulationJobWorker`의 `SIMULATION` 분기에서 `JdbcCardSnapshotRepository.findAll(job.getScenarioVersionId())`로 카드 스냅샷을 읽는다. 최적화 분기가 쓰는 것과 같은 조회다.

2. **실행 월 확정(`ResolvedCard` 변환)** — 각 카드의 `executionMonths`를 중복 제거·정렬해 `ResolvedCard`로 만든다. 다음 카드는 **계산에서 제외**하고 그 사실을 §구현범위 6으로 남긴다.
   - `enabled=false`인 카드 (`CardEffectExpander`가 이미 효과 단위로 건너뛰지만, 카드 단위로도 명시 제외한다)
   - `executionMonths`가 비어 있는 카드 — 특히 `scheduleMode=AUTO_PLACED`인데 아직 배치되지 않은 카드. **월을 임의로 고르지 않는다** (BR-047 "확인 없이 수정하지 않는다")

3. **월별 축 카드 전개** — `OptimizationJobExecutor.computePlacement`를 **재사용한다.** 새 전개 경로를 만들지 않는다. 이 메서드는 이미 `baselineInput.entries()` + 카드별 `CardEffectExpander.expand` 결과를 합쳐 `runMonthly`를 돌린다. CARD-06 `autoPlace=false` 경로·CARD-08 미리보기와 **같은 계산**을 쓰게 되어 세 경로의 숫자가 일치한다.

4. **카드별 흐름 묶음 확보** — `CauseAttribution.CardGroup(cardPublicId, label, entries)`를 만들려면 **카드별로 분리된** `CashflowEntry` 목록이 필요하다. 현재 `computePlacement`는 합쳐진 `MonthlyProjection`만 돌려준다. `PlacementEvaluation` 레코드에 카드별 전개 결과와 `unresolvedEffectIds`를 **추가 필드로 덧붙인다.** 기존 두 호출자(최적화·미리보기)는 새 필드를 읽지 않으면 그대로 동작한다 — 새 클래스·새 인터페이스를 만들지 않는다.

5. **기여도 계산 배선** — 4에서 얻은 `cardGroups`를 `CauseAttribution.compute(engine, planInput, baselineMonthly, comparisonDelta, cardGroups, causeAttributionMaxCards)`에 넘긴다. `causeAttributionMaxCards`(기본 50) 상한과 상한 초과 시 빈 배열 규칙은 **기존 그대로 유지**한다.

6. **계산 못 한 효과를 숨기지 않는다** — `CardEffectExpander.Result.unresolvedEffectIds()`가 비어 있지 않거나 2에서 제외된 카드가 있으면, 전개에 쓰는 `MonthlyProjectionInput`의 `limitations`에 고정 문구를 추가한다. `RestTwinSnapshotClient.withReserveAmbiguity`가 이미 쓰는 같은 관례다. **효과 ID·카드 제목 등 식별자를 문구에 싣지 않는다** (NFR-006·NFR-032 마스킹 관례).

7. **일별 축은 카드 미반영으로 유지하고 그 사실을 명시한다** — 카드 효과는 월 단위 앵커라 일별 30일 축에 실을 근거가 없다(`ScenarioPreviewService`가 같은 이유로 일별 축을 아예 돌리지 않는다). SIM 경로는 일별 30행이 필수 검증이라 계산은 유지하되, 카드가 1장 이상 반영된 Run이면 `limitations`에 "30일 일별 지표는 카드 반영 전 기준"임을 남긴다. **월 해상도 값을 날짜로 바꿔 채우지 않는다** (BR-001, BR-008, FR-TWIN-008).

8. **`comparison_metrics.changedCardCount`를 실제 반영된 카드 수로 채운다** — 이 값은 "카드 전개가 없어 항상 0"이라는 주석과 함께 하드코딩돼 있었다. 카드를 적용하면서 0으로 두면 응답이 사실과 어긋난다(FR-TWIN-008). 나머지 세 지표(`additionalFinanceCost`·`newDebt`·`scheduleDelayDays`)는 대출·일정 모델이 없어 계산 근거가 여전히 없으므로 **0으로 둔다** — 값을 지어내지 않는다. *(구현 중 발견해 SDD §16에 따라 Merge 전 Spec에 추가한 항목이다.)*

## 제외 범위

- **`OQ-031` 해결.** FIN-I01에 `monthlyBaseline`을 추가하지 않는다. `baselineRevenue`·`baselineOperatingExpense`는 계속 `null`이다. Financial 담당자·김민서(BE-020)와의 별도 결정 사안이다
- **`OQ-032` 해결.** `coverageThrough` 거부의 실패 코드 분리(`JobFailure` 신설)를 하지 않는다
- **`CardEffectExpander`의 계산 규칙 변경.** 부호 규칙·`REPLACE` 미지원·`WEEKLY` 미지원·`scopeType != STORE` 미지원은 BE-033 Spec이 정한 그대로 둔다. 이 Spec은 전개기를 **호출만** 한다
- **일별 30일 축에 카드 반영.** 근거(일 단위 앵커)가 계약에 없다
- **`unresolvedEffectIds`를 SIM-02 응답의 별도 필드로 노출.** API 계약 변경이라 별건이다. 이번에는 기존 `limitations` 배열만 쓴다
- **최적화 경로·미리보기 경로의 동작 변경.** `PlacementEvaluation`에 필드를 더할 뿐, 두 경로의 결과 숫자는 바뀌지 않아야 한다
- **`share` 정규화.** `Σ share ≠ 1.0`은 FR-SIM-012가 요구한 정상 동작이다
- **FE 화면 변경**

## 핵심 설계

### 1. 새 계산 코드를 만들지 않는다 (`ponytail` 판정)
전개기(`CardEffectExpander`)·합산 경로(`computePlacement`)·기여도(`CauseAttribution`)가 모두 존재한다. 이 작업은 **호출 배선 + 기존 반환 레코드에 필드 추가**로 끝난다. 새 클래스·새 서비스·새 인터페이스를 만들지 않는다. 만들려는 유혹이 생기면 `computePlacement`를 다시 읽는다.

### 2. 세 경로가 같은 계산을 쓴다

```
CARD-06 autoPlace=false  ┐
CARD-08 미리보기          ├─→ OptimizationJobExecutor.computePlacement
SIM 일반 실행 (이번 작업)  ┘
```

같은 카드·같은 Twin이면 세 경로의 12개월 `endingBalance`가 원 단위까지 같아야 한다. 이것이 이번 배선의 가장 중요한 회귀 방어선이다.

### 3. 이중 계산 방지
`computePlacement`는 `baselineInput.entries()`를 복사한 뒤 카드 전개분만 **추가**한다. `SimulationJobWorker`는 `baselineMonthly`를 만들 때 쓴 것과 **같은** `monthlyInput`을 그대로 넘긴다. 카드가 반영된 입력을 다시 baseline으로 쓰지 않는다.

### 4. eventId 충돌
카드가 만드는 `CashflowEntry`의 `eventId`는 Twin 흐름의 `flowId` 계열과 겹치면 안 된다. `MonthlyProjectionInput`이 중복 `eventId`를 거부하므로 겹치면 Job이 통째로 실패한다. 테스트로 고정한다(§테스트 기준 실패 흐름 2).

### 5. 결정론 (NFR-001)
- 카드 순회는 `JdbcCardSnapshotRepository.findAll`의 정렬 순서를 그대로 쓴다. `HashSet`·`HashMap` 순회 순서에 의존하지 않는다
- `executionMonths`는 `distinct().sorted()`로 정규화한다 — `mergeWinningAssignments`가 쓰는 것과 같은 규칙
- 동일 입력 2회 실행 시 `entries` 순서까지 동일해야 한다

### 6. 트랜잭션 경계
카드 조회(`findAll`)는 **트랜잭션 밖**에서 한다 — Twin(외부 HTTP)이 이미 조회된 시점이고, 전개·엔진 실행은 순수 계산이다. 기존 SAVING 트랜잭션 경계를 넓히지 않는다. 카드·정책은 같은 `scenarioVersionId`로 읽으므로 서로 다른 버전이 섞이지 않는다 (`ScenarioPreviewService`와 같은 근거).

### 7. 성능 (NFR-013)
`CauseAttribution`은 leave-one-out으로 카드 수만큼 `runMonthly`를 재실행한다. 기존 `causeAttributionMaxCards`(기본 50) 상한이 이미 방어하고 있으므로 **상한을 바꾸지 않는다.** 상한 초과 시 빈 배열 + `limitExceeded` 규칙은 BE-025 Spec 그대로다.

### 8. 카드 0장일 때의 기존 동작 보존
카드가 없거나 전부 제외되면 `scenarioEntries`가 비고, 기존의 "엔진을 두 번 돌리지 않고 같은 결과를 두 계열로 쓴다" 분기가 그대로 탄다. **BASELINE-only Run의 저장값이 이번 변경으로 달라지면 안 된다.**

## API 영향

- `SIM-02` 응답 **구조 변경 없음**. `causeContributions[]`가 빈 배열에서 실제 값으로 바뀐다. 키는 `cardId`·`label`·`impactAmount`·`share` 네 개 고정 (`docs/api-spec/endpoints/sim.md:305`, `:482`)
- `AI-06` `why[]`는 같은 저장값을 읽으므로 자동으로 함께 채워진다. AI 쪽 코드 변경 없음
- `dataBasis.limitations[]`에 문구가 추가될 수 있다. 배열 타입이라 계약 변경 아님

## DB 영향

- Schema 변경 **없음**. Migration 없음
- `simulation.simulation_result.cause_contributions` — 기존 컬럼에 실제 값이 들어간다
- `simulation.card_snapshot` 계열 — **읽기만** 한다

## Event 영향

- 없음

## 예외 상황

1. **카드 0장** — 기존 동작 그대로. `causeContributions`는 빈 배열, BASELINE = SCENARIO. 결함이 아니다
2. **모든 카드가 제외됨** (`enabled=false`이거나 `executionMonths` 빔) — 1번과 같게 처리하고 `limitations`에 제외 사실을 남긴다
3. **일부 효과가 `unresolved`** — 전개된 효과만 반영하고 계산을 계속한다. 0원으로 대체하지 않는다. `limitations` 문구를 추가한다
4. **모든 효과가 `unresolved`** — 3번과 같으나 결과 숫자는 2번과 같아진다. 이때도 `causeContributions`는 빈 배열이며 "원인 없음"이 아니다
5. **카드 수 > `causeAttributionMaxCards`** — 월별 계산은 정상 수행하고 `causeContributions`만 빈 배열로 둔다 (BE-025 §예외상황 5 그대로)
6. **`coverageThrough` 거부 (OQ-031)** — 카드 전개 이전 단계에서 `INVALID_JOB_INPUT`으로 실패한다. 이 Spec이 바꾸지 않는다. **현재 실제 FIN-I01 응답으로는 여기서 멈춘다**
7. **`eventId` 중복** — Job 전체가 `INVALID_JOB_INPUT`으로 실패한다. 부분 저장하지 않는다
8. **전개 결과가 12개월 밖으로 나감** — `CardEffectExpander`가 이미 `unresolved`로 뺀다. 잘라서 부분 계산하지 않는다

## 테스트 기준

### 정상 흐름
1. **카드 1장 → 결과가 달라진다** (이 Spec의 핵심 판정) — 고정 Twin 스텁 + `ONE_TIME` 지출 카드 1장. `monthly`의 해당 월 `endingBalance`가 `baselineMonthly`보다 정확히 그 금액만큼 작다. 원 단위 일치
2. **`causeContributions`가 채워진다** — 위 1의 Run에서 항목 1건, `cardId`가 카드 `publicId`와 같고 `impactAmount`가 예상 금액과 원 단위 일치
3. **카드 2장 상호작용** — `Σ share ≠ 1.0`을 **허용**하는 단언. 합계를 1.0으로 정규화하지 않음을 고정 (FR-SIM-012)
4. **세 경로 일치** — 같은 카드·같은 Twin 입력으로 `computePlacement` 직접 호출(CARD-08 경로)과 `SimulationJobWorker` SIMULATION 경로의 12개월 `endingBalance`가 원 단위까지 동일
5. **결정론** — 동일 입력 2회 실행 결과가 원 단위까지 동일 (NFR-001)

### 실패 흐름
1. **`coverageThrough` 거부 회귀** — 실제 FIN-I01 계약 형태 응답이 여전히 `INVALID_JOB_INPUT`으로 거부된다 (기존 `RestTwinSnapshotClientMonthlyNormalizationTest` 유지)
2. **`eventId` 중복** — 카드 전개가 Twin 흐름과 같은 `eventId`를 만들면 Job이 실패하고 부분 저장이 없다
3. **엔진 실패** — `runMonthly`가 던지면 `ENGINE_EXECUTION_FAILED`로 분류되고 `simulation_result` 행이 생기지 않는다

### 주요 Edge Case
1. **카드 0장** — `causeContributions`가 빈 배열이고, **이번 변경 전후 저장값이 동일**하다 (회귀 방어)
2. **`enabled=false` 카드만 존재** — 카드 0장과 같은 결과 + `limitations` 문구
3. **`scheduleMode=AUTO_PLACED`인데 `executionMonths`가 빔** — 제외되고 임의 월이 배정되지 않는다
4. **카드 51장 (`causeAttributionMaxCards`=50 초과)** — 월별 계산은 정상, `causeContributions`만 빈 배열
5. **`SALES_RATE` 효과 1건** — `baselineRevenue=null`이므로 `unresolved`로 빠지고 **0원으로 더해지지 않는다**. `limitations` 문구 추가
6. **최적화 경로 회귀** — `PlacementEvaluation` 필드 추가로 CARD-06 결과 숫자가 바뀌지 않는다
7. **미리보기 경로 회귀** — CARD-08 응답이 바뀌지 않는다

### 실행 명령

```bash
./gradlew :simulation-service:test --tests "*CardEffectExpanderTest"
./gradlew :simulation-service:test --tests "*CauseAttribution*"
./gradlew :simulation-service:test --tests "*RestTwinSnapshotClient*"
./gradlew :simulation-service:test --tests "*OptimizationJobExecutor*"
./gradlew :simulation-service:test --tests "*ScenarioPreview*"
./gradlew :simulation-service:test --tests "*SimulationJobWorker*"
./gradlew :simulation-service:test
```

**완료 판정**: 위 전부 통과 + 정상 흐름 1·2·4가 신규 테스트로 존재할 것. `OQ-031`이 미결이라 **실제 FIN-I01 응답을 쓰는 E2E는 완료 판정에 포함하지 않는다** — 그 경로는 §예외상황 6에서 멈추는 것이 현재의 정상 동작이다.
