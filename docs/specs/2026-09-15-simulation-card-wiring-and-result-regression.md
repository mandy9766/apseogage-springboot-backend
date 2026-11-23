# 최종 결과 카드 전개 배선과 저장 결과 회귀 검증

작성일: 2026-09-15

Jira: S15P21A308-252 (Sprint 2) — 업무 QA-003

상태: **§구현 범위 1~3(카드 전개 배선)은 별도 세션이 `S15P21A308-441`([BE-025-1], `docs/specs/2026-09-15-simulation-card-effect-wiring.md`)로 이미 구현·병합 검증 완료했다.** 이 Spec은 그 위에서 §구현 범위 4~5(Phase B 복원 + SIM-02↔SIM-03 대조)만 남겨 진행한다. 카드 배선 세부는 BE-025-1 Spec이 정본이며 이 문서에서 중복 서술하지 않는다.

근거 Requirement:

계산과 비교
- FR-SIM-002 (동일 입력 동일 결과) · FR-SIM-003 (두 축 분리 계산)
- FR-SIM-011 (기본 예상과 계획 1개 비교) · FR-SIM-012 (카드·요인별 기여도, 중복 귀속 금지)
- FR-SIM-020 (대출 3요소) · BR-032 (대출 3요소 반영) · BR-034 (카드 Snapshot 중복 차감 금지)

저장과 재현
- FR-SIM-001 (입력 Snapshot) · FR-SIM-015 (엔진 버전) · FR-SIM-018 (Result 기준 정보)
- FR-SIM-019 (하나의 `resultId`가 두 해상도, 조회 시 재계산 없음)
- NFR-001 (반복 결과 원 단위 동일) · NFR-002 (골든 결과 = 수작업 정답) · NFR-004 (재현 근거)
- NFR-026 (핵심 계산 자동 테스트)

위험 지표
- BR-005 (Cash Gap) · BR-006 (최소 유지 잔액 위반은 Gap과 별개) · BR-007 (월별 목표 안전마진, 목표 없으면 null)

화면 간 일관성
- FR-RES-019 (기간 라벨 동일 기준월) · BR-028 (동일 Result·기준월)
- BR-013 (AI 금액·날짜는 Engine 추적 가능)

> 위 ID는 `docs/requirements/{FR-SIM,FR-RES,NFR,BR}.md`에서 정의행까지 확인했다 (미실존 0).

관련 API:
- SIM-02 (결과 리포트 조회) · SIM-03 (일별 상세 조회) — 둘 다 내부 경로 `/internal/simulation-results/**`
- CARD-08 (편집기 미리보기) — 이 작업이 **일치시켜야 하는 기준**이며 수정 대상은 아니다

관련 Event:
- 없음

이전 Spec:
- `docs/specs/2026-09-15-simulation-card-effect-wiring.md` (`S15P21A308-441` [BE-025-1] — **카드 전개 배선 자체의 정본.** 구현·테스트 완료 확인함, `./gradlew :simulation-service:test` 전체 통과)
- `docs/specs/2026-09-10-simulation-golden-regression.md` (QA-003 전체 설계 — Phase A 완료, Phase B 정의)
- `docs/specs/2026-09-10-simulation-result-persistence.md` (BE-023 — 두 해상도 저장)
- `docs/specs/2026-09-11-baseline-plan-comparison.md` (BE-025 — `scenarioEntries`를 "항상 빈 리스트"로 둔 §예외상황 1·7의 출처. **이 Spec이 그 전제를 해소한다**)
- `docs/specs/2026-09-14-be033-auto-placement-candidate-search.md` (BE-033 — `CardEffectExpander` 생성)
- `docs/specs/2026-09-14-be044-editor-preview-and-result-kind.md` (BE-044 — CARD-08 미리보기가 카드를 반영하는 경로)
- `docs/specs/2026-09-10-golden-seed-fixture-implementation.md` (INF-003 — Fixture 동결)
- `docs/specs/2026-09-09-inf-004-simulation-job-worker-execution.md` (INF-004 — Worker 실행 계약)

요구사항과 차이:
- `OQ-031` `OPEN` — `baselineRevenue` 생산자 부재. 카드의 **매출 비율 효과(`SALES_RATE`)·비용 비율 효과(`COST_RATE`)가 전개되지 않는다.** 배선 후에도 FINAL이 카드를 일부만 반영한다 (§핵심 설계 4).
- `OQ-036` `OPEN` — 매출·운영비 축 미생산. `scenarioMonthly[].revenue`·`operatingExpense`는 계속 `null`이다.
- `OQ-035` `OPEN` — DASH-01 필드명 정렬 미완. 이 Spec은 DASH-01을 다루지 않는다.
- `OQ-021` `OPEN` — 고정 Seed 기준월과 실행 `asOf` 불일치. Phase A와 같이 검증 대상에서 제외한다.
- `OQ-022` `RESOLVED` · `OQ-033` `RESOLVED` · `OQ-046` `RESOLVED` — Phase A가 이미 반영했다.

API 변경 여부:
- **없음.** 응답 **스키마**는 바뀌지 않는다. 다만 `comparisonMetrics`가 0 상수에서 실제 값으로, `causeContributions`가 빈 배열에서 실제 항목으로 **채워진다**. `docs/api-spec/endpoints/sim.md`는 이미 이 동작을 계약으로 적고 있으므로 명세 수정이 필요 없다.

Event Contract 변경 여부:
- 없음

---

## 목표

**편집기 미리보기(CARD-08)와 최종 결과(SIM-01→SIM-02)가 같은 카드 반영 기준을 쓰게 한다.**
그리고 저장된 두 해상도 결과가 동결 골든 정답과 원 단위로 일치함을 회귀로 고정한다.

지금은 한쪽만 카드를 본다. `ScenarioPreviewService`는 `CardEffectExpander`를 거쳐 카드를 전개한 12개월을 돌려주는데,
`SimulationJobWorker`는 `scenarioEntries = List.of()`를 하드코딩해 **카드를 무시한 결과를 `FINAL`로 저장한다.**
같은 시나리오를 편집기에서 보다가 「시뮬레이션 실행」을 누르면 숫자가 달라진다 — FR-SIM-019·BR-028이 금지하는 상태다.

---

## 구현 범위

### 1~3. 카드 전개 배선 — **구현·검증 완료 (BE-025-1, 별도 세션)**

이 절이 계획했던 배선은 `S15P21A308-441`([BE-025-1])이 `docs/specs/2026-09-15-simulation-card-effect-wiring.md`로
별도 착수해 이미 구현했다. 실제 구현은 이 절이 계획한 것과 세부가 다르다 — **정본은 BE-025-1 Spec**이며
아래는 이 Spec이 참조하던 계획이 실제로 어떻게 바뀌었는지만 기록한다.

- `withScenarioEntries` seam 대신 **`OptimizationJobExecutor.computePlacement(...)`를 재사용**했다. `PlacementEvaluation`에
  `planInput`·`cardGroups`·`unresolvedEffectIds` 3개 필드를 추가해 카드별 분리와 이중 계산 문제를 동시에 풀었다 —
  이 Spec이 "computePlacement를 부르면 안 된다"고 적었던 우려가 틀렸다. `resolvePlacedCards`(옛 `mergeWinningAssignments`)로
  실행 월 없는 카드를 제외하는 판정도 최적화 경로와 공유한다.
- `causeContributions`·`comparisonMetrics.changedCardCount`가 실제 값으로 채워진다. `additionalFinanceCost`·`newDebt`·
  `scheduleDelayDays` 셋은 대출·일정 모델이 없어 여전히 0이다 (근거 없는 값을 지어내지 않음).
- 미반영 구간은 **구조화 JSON이 아니라 기존 관례대로 평문 문자열**로 `data_basis_limitations`에 실린다
  (`ScenarioPreviewService`의 `MONTHLY_ONLY_LIMITATION` 패턴과 동일). 카드 제목·효과 ID는 문구에 싣지 않는다(NFR-006·NFR-032).
- 확인: `git diff` 검토 + `./gradlew :simulation-service:test` **전체 통과**(2026-09-15).

원래 이 절이 담았던 §1-3 상세 설계(아래, 취소선 대신 원문 보존)는 실제 구현과 다르므로 구현 참조용으로 쓰지 않는다.

<details>
<summary>원래 계획 (참고용 — 실제 구현과 다름)</summary>

```
① 시나리오 버전의 활성 카드 조회   JdbcCardSnapshotRepository.findAll(scenarioVersionId)
② 카드별 전개                      CardEffectExpander.expand(effects, executionMonths,
                                     latestCoveredMonth, baselineRevenueByMonth, baselineOpexByMonth)
③ scenarioEntries 누적 + CardGroup 동시 생성
④ 기존 seam 그대로               withScenarioEntries(monthlyInput, scenarioEntries)
⑤ 계획 축 재실행                  engine.runMonthly(planInput)
```

`CARD_EFFECT_UNRESOLVED` 구조화 JSON 한계 코드를 계획했으나, 실제로는 평문 한계 문구로 구현됐다:

```
{ "code": "CARD_EFFECT_UNRESOLVED", "message": "일부 카드 효과를 계산하지 못했습니다.", "effectIds": [...] }
```

</details>

실제 구현에서도 원칙은 같다 — **0원으로 대체하지 않는다** (BR-007·FR-TWIN-008). 값이 없으면 없다고 적는다.

### 4. Phase B 저장값 회귀 복원

미병합 브랜치 `docs/qa-003-golden-regression-phase-b-S15P21A308-252`(`a178b2f`·`d25b27d`)에 이미 작성된
테스트 파일 4개를 현재 HEAD로 가져온다.

| 파일 | 내용 |
|---|---|
| `run/GoldenScenarioPersistenceTest.java` | 저장값 ↔ 골든 대조 (292줄) |
| `run/support/GoldenFixtureTwinSnapshotPort.java` | 골든 Fixture 기반 Twin 스텁 (`@Primary`) |
| `run/application/SimulationJobWorkerTimelineRowsTest.java` | Timeline 행 빌더 단위 테스트 |
| `SimulationJobWorker`의 테스트 seam | `buildTimelineRows` 접근성 |

**브랜치를 rebase하지 않고 파일만 가져온다.** 브랜치 맨 아래가 `2d150fb wip: BE-025 + QA-003 mixed`인데
BE-025는 이미 Develop에 병합돼 통째로 rebase하면 충돌한다.

가져온 뒤 맞춰야 하는 것 2가지:
- `IntakeCommand`가 인자 9개 → **10개**(`trigger` 추가, `SimulationJobIntake.java:470-473`)
- `buildTimelineRows`를 static으로 여는 부분 — 현재는 인스턴스 메서드 `buildDailyEventsJson`(`objectMapper` 사용, V12 이후)을 호출하므로 그대로 static 전환이 안 된다

검증 대상:

| 항목 | 기대 |
|---|---|
| `simulation_timeline` 행 수 | **54행** — DAILY 30 + MONTHLY(SCENARIO) 12 + MONTHLY(BASELINE) 12 (`SimulationJobWorker:964`, `:500-503`) |
| `simulation_result` 일별 컬럼 | `minimum_balance`·`minimum_balance_at`·`maximum_shortfall`·`minimum_reserve_margin`·`first_cash_gap_at`·`cash_gap_recovery_at`·`first_reserve_breach_at`·`reserve_recovery_at` |
| `simulation_result` 월별 컬럼 | `first_cash_gap_month`·`first_reserve_breach_month`·`minimum_month_end_balance`·`minimum_month_end_balance_month`·`maximum_month_end_shortfall`·`minimum_goal_margin`·`cash_gap_recovery_month`·`reserve_recovery_month` |
| 두 해상도 분리 | 일별 값이 월별 컬럼에, 월별 값이 일별 컬럼에 **들어가지 않음** |
| `input_snapshot` 왕복 | `baseDate`·`baseMonth`·`minimumReserveAmount`·`twinVersionId`·`versionNo`·`engineVersion` 6개 |
| 재실행 불변 | 새 `resultId`가 생기고 이전 Result가 그대로 남음 |

### 5. SIM-02 ↔ SIM-03 계약 대조

`InternalSimulationResultControllerTest`에 메서드를 추가한다. 이 클래스는 이미
`@SpringBootTest` + `@AutoConfigureMockMvc` + `PostgresTestSupport`(Testcontainer)로
**진짜 Job을 접수·실행해 저장된 결과를 조회**하고 있고, 같은 `resultId`로 SIM-02와 SIM-03을 둘 다 호출한다.
지금은 두 응답을 각각만 검증하고 **서로 대조하지 않는다.**

대조 항목:
- `resultId` 동일
- `basis` 5키 동일 — `baseDate`·`baseMonth`·`twinVersion`·`scenarioVersion`·`engineVersion`
- `dailyRisk` 10키 동일 (SIM-03의 `dailyRisk`와 SIM-02의 `dailyRisk`)
- SIM-03 `days[]`의 잔액 연쇄에서 파생한 최저 잔액이 SIM-02 `dailyRisk.minimumBalance`와 일치

---

## 제외 범위

- **일별 축의 카드 반영** — `CardEffectExpander`가 만드는 `CashflowEntry`는 **월 단위 앵커**다. 일별 원장에 실을 수 없다. 배선 후에도 `simulation_result`의 일별 컬럼과 `simulation_timeline` DAILY 30행은 카드 미반영으로 남는다 (§핵심 설계 3).
- **매출 비율·비용 비율 효과** — `baselineRevenue`·`baselineOperatingExpense`가 `null`이라(`OQ-031` `OPEN`) `SALES_RATE`·`COST_RATE` 효과는 전부 `unresolvedEffectIds`로 빠진다. OQ 해소 후 재개한다.
- **`scenarioMonthly[].revenue`·`operatingExpense`** — `OQ-036` `OPEN`. 계속 `null`이다.
- **TWIN-05·DASH-01을 포함한 4자 계약 일치** — 두 API가 코드 0줄이다(각각 김민서·박재명 소유). **요구사항을 축소한 것이 아니라 선행 부재로 실행 시점을 미룬 것이며, 재개 조건은 두 API의 병합이다.**
- **`MAX_REVENUE` 목표 평가 비교** — `baselineRevenue` 부재(`OQ-031`). 두 운영 유형이 같은 기본 예측·카드 효과 가정을 쓰는지만 확인한다.
- **`CardEffectExpander` 자체의 계산 로직 수정** — BE-033 소유다. 이 Spec은 **연결만** 한다.
- **Gateway 공개 라우팅** — SIM-02·SIM-03의 공개 경로는 아직 어느 코드로도 서빙되지 않는다. 별도 작업이다.
- **Fixture 생성·수정** — INF-003이 동결했다. `infra/seed/**`를 수정하지 않는다.

---

## 핵심 설계

### 1. 트랜잭션 경계

**바꾸지 않는다.** 카드 조회(①)는 기존 `resolveOperatingPolicy`(`:366`)와 같은 읽기 구간에 들어가고,
전개(②③)는 순수 계산이며, 저장은 기존 `tx.execute` 블록(`:484-503`)을 그대로 쓴다.
새 트랜잭션·새 Outbox·새 멱등성 키가 없다.

### 2. 카드 조회 경로

`SimulationJobWorker` 생성자(`:135-177`)에 `JdbcCardSnapshotRepository`가 **주입돼 있지 않다.**
OPTIMIZATION 경로는 그때그때 새로 만든다 — `:586` `new JdbcCardSnapshotRepository(jdbc.getDataSource()).findAll(...)`.

**같은 방식을 쓴다.** `@Repository` 빈이라 생성자 주입도 가능하지만, 생성자 시그니처를 바꾸면
기존 테스트 12개 이상이 영향을 받는다. 최소 변경으로 OPTIMIZATION 전례를 따른다.

`job.getScenarioVersionId()`는 배선 지점(`:388`) 앞 `:366`에서 이미 쓰이고 있어 별도 조회가 필요 없다.
**`null`일 수 있으므로**(`resolveOperatingPolicy:739`가 null 가드) 카드 조회도 같은 가드를 둔다 — null이면 카드 0장으로 처리한다.

### 3. 일별·월별 기준이 갈리는 문제

배선 후 SIM-02의 `dailyRisk`(카드 미반영)와 `monthlyRisk`(카드 반영)가 **서로 다른 기준**이 된다.
이것은 결함이 아니라 `CardEffectExpander`의 월 앵커 설계에서 오는 구조적 한계다.

`simulation_result.daily_risk_basis`(V13, JSONB)의 `limitations`에 사유를 싣는다.

```
{ "code": "DAILY_AXIS_EXCLUDES_CARDS", "message": "일별 지표는 카드 효과를 반영하지 않습니다." }
```

**값을 지어내 맞추지 않는다.** CARD-08도 같은 이유로 날짜형 3필드를 `null`로 둔다(BE-044 Spec).

### 4. 카드가 일부만 반영되는 상태를 감춘다면 BR-013 위반이다

`baselineRevenue`가 `null`이라 비율 효과가 조용히 빠진다. 사용자는 카드를 넣었는데 결과가 거의 안 움직이는 것을 본다.
§구현 범위 3의 `CARD_EFFECT_UNRESOLVED` 한계를 **반드시** 싣는다. 이것이 없으면
"Engine 또는 승인 입력으로 추적되지 않는 금액"을 만든 것과 같아진다.

### 5. 결정론 (NFR-001)

- 카드 순서는 `JdbcCardSnapshotRepository.findAll`의 `ORDER BY scenario_card_id`로 고정된다.
- 효과 순서는 `ORDER BY display_order, card_effect_id`다.
- **`HashMap`·`HashSet` 순회에 의존하는 누적을 넣지 않는다.**
- `CashflowEntry`의 `eventId` 중복이 생기면 `MonthlyProjectionInput` 생성자가 거부한다(`:117-125`) — 카드 전개가 만드는 id에 카드 식별자를 포함해 충돌을 막는다.

### 6. 자기 검증을 구조로 막는다 (Phase A와 동일)

골든 테스트가 구현을 베끼면 위반을 정답으로 굳힌다. `OQ-022`에서 실제로 일어난 사고다.
- 기대값을 Engine 출력에서 복사하지 않는다.
- GOLDEN 8개는 `manifest.json`의 sha256과 직접 대조한다(`goldenFixturesMatchManifestSha256`).
- 실패하면 기대값을 실제 출력으로 고치지 않고 **구현을 의심한다.**

### 7. 골든 대조의 두 가지 원리적 한계

1. **`reserveBreach`는 개정 전 BR-006 규칙(음수 달 제외)으로 생성됐다.** Cash Gap이 있는 축·케이스는 골든 값과 직접 대조하지 않고 "위반은 Gap과 같거나 먼저 시작한다"는 호환성 불변식만 확인한다. Phase A와 같은 처리다.
2. **`simulation_timeline`은 행별 원 단위 대조가 불가능하다.** `scenario-results.json`에 케이스당 요약 판정만 있고 행별 시계열 정답이 없다. **행 수(54) + 최저 종료 잔액**까지만 대조한다. 단 `baseline-result.json.daily.timeline[]`에는 BASELINE 30칸의 행별 값이 있어 그 축은 행별 대조가 가능하다.
3. **`monthly.safetyMargin`을 `minimum_goal_margin`과 대조하지 않는다.** 골든에 운영 정책이 없어 `minimum_goal_margin`은 항상 `null`이다. Fixture의 옛 이름은 `minimum_month_end_balance − minimumReserve` 파생값이다.

---

## API 영향

**스키마 변경 없음.** 다음 두 필드의 **값**이 달라진다.

| 필드 | 지금 | 배선 후 |
|---|---|---|
| `comparisonMetrics` | 모든 결과에 4키 0 상수 | 실제 비교값. 기본 예상은 계약대로 `null` |
| `causeContributions` | 항상 빈 배열 | 카드별 기여 항목 |

`docs/api-spec/endpoints/sim.md`는 이미 이 동작을 계약으로 적고 있다 — 명세를 고치지 않는다.
`sim.md:302`에 "계획 축에 카드 효과가 전개된 결과를 전제한다"가 이미 반영돼 있다.

**프론트 영향**: `comparisonMetrics`가 0이라고 가정한 화면이 있으면 값이 바뀐다. 파싱은 깨지지 않는다(타입 불변).

---

## DB 영향

**스키마 변경 없음.** 테이블·컬럼·인덱스·제약을 추가하지 않는다. Migration 파일을 만들지 않는다.

기존 컬럼 2개에 **지금까지 비어 있던 내용이 채워진다**:
- `simulation_result.comparison_summary` — 0 상수 대신 실제 비교
- `simulation_result.cause_contributions` — 빈 배열 대신 카드별 항목

`data_basis_limitations`(V14)·`daily_risk_basis`(V13)에 한계 코드 2종이 추가로 실린다. **컬럼 타입은 그대로다**(JSONB).

Phase B 테스트는 기존 `simulation` 스키마를 **읽기·쓰기 검증용으로** 쓴다. PostgreSQL 17.11 Testcontainer이며
공용·운영 DB를 건드리지 않는다. `down -v`·`clean`을 실행하지 않는다.

---

## Event 영향

없음. Outbox에 넣을 새 상태 변화가 없고 Topic을 추가하지 않는다.

---

## 예외 상황

| 상황 | 처리 |
|---|---|
| `scenarioVersionId`가 `null` | 오류가 아니다. 카드 0장으로 처리하고 기존 경로(엔진 1회)를 탄다 |
| 활성 카드 0장 | 오류가 아니다. `scenarioEntries`가 비고 기존 `if (isEmpty())` 분기가 그대로 동작한다 |
| 실행 월이 없는 카드 | `CardEffectExpander.expand`가 `IllegalArgumentException`을 던진다(`:84-86`). 접수 단계 `CardValidationService`가 이미 막지만, Worker에서도 해당 카드를 건너뛰고 `unresolvedEffectIds`에 싣는다 |
| 비율 효과인데 `baselineRevenue`가 없음 | **0원으로 대체하지 않는다.** `unresolvedEffectIds`로 빠지고 `CARD_EFFECT_UNRESOLVED` 한계가 실린다 |
| 전개 결과 `eventId` 충돌 | `MonthlyProjectionInput` 생성자가 거부한다 → `INVALID_JOB_INPUT`(retryable=false) |
| 골든 정답과 저장값 불일치 | **구현을 의심한다.** 요구사항과 재대조하고 보고한다. 기대값을 실제 출력으로 맞추지 않는다 |
| Fixture sha256 불일치 | 누군가 동결 Fixture를 수정했다. 즉시 실패시키고 원인을 보고한다. 새 해시로 갱신하지 않는다 |
| 카드 배선 후 기존 테스트가 깨짐 | 예상된 결과다. "0/빈 배열"을 단언하던 테스트를 실제 값 단언으로 **옮긴다.** 단언을 지우지 않는다 |
| Testcontainer 기동 불가 | Phase B·SIM 대조 테스트를 실행할 수 없다. **완료로 보고하지 않는다** (CLAUDE.md §10) |

---

## 테스트 기준

**정상 흐름 — 카드 배선**

- 실행 월이 확정된 활성 카드 2장 → `scenarioMonthly`가 `baselineMonthly`와 **다른 값**을 가진다
- 같은 시나리오·같은 Twin 버전에서 **CARD-08 미리보기의 `monthly[].endingBalance`와 SIM-02의 `scenarioMonthly[].endingBalance`가 같은 달에서 같은 값**이다 (이 Spec의 목표 그 자체)
- 카드 0장 → `scenarioMonthly == baselineMonthly`, `comparisonMetrics` 4키가 0, `causeContributions`가 빈 배열
- `causeContributions`의 `share` 합이 1.0을 넘지 않고, 한 카드가 두 `CardGroup`에 속하지 않는다 (FR-SIM-012·BR-034)
- 대출 카드 1장 → 실행 현금 유입·부채 증가·이후 원금/이자 상환 유출이 **함께** 반영된다 (FR-SIM-020·BR-032)
- 비율 효과만 있는 카드 → 그 효과만 빠지고 `CARD_EFFECT_UNRESOLVED` 한계가 실린다. **0원으로 채우지 않는다**

**정상 흐름 — Phase B 저장값**

- SCENARIO 9개 케이스에서 `simulation_result` 두 해상도 컬럼이 골든 정답과 **원 단위 일치**
- `simulation_timeline`이 정확히 **54행** (DAILY 30 / MONTHLY SCENARIO 12 / MONTHLY BASELINE 12)
- 일별 지표가 월별 컬럼에, 월별 지표가 일별 컬럼에 들어가지 않음
- `input_snapshot`의 6개 기준값을 왕복 조회 가능
- 조회 경로에서 Engine 호출 **0회** (스파이로 단언)
- 재실행 후 새 `resultId`가 생기고 이전 `resultId` 조회 결과가 불변
- 월별 목표가 없는 결과에서 `minimum_goal_margin`이 `NULL` 유지 (0원으로 채우지 않음)

**정상 흐름 — SIM-02 ↔ SIM-03**

- 같은 `resultId`에서 `basis` 5키가 동일
- `dailyRisk` 10키가 동일
- SIM-03 `days[]`의 최저 종료 잔액이 SIM-02 `dailyRisk.minimumBalance`와 일치
- SIM-02 `dailyRisk.riskBasis.resolution == "DAILY"`, `monthlyRisk.riskBasis.resolution == "MONTHLY"`

**실패 흐름**

- 실행 월 없는 카드 포함 → 해당 카드가 `unresolvedEffectIds`로 빠지고 나머지는 계산된다
- `eventId` 충돌 유발 입력 → `INVALID_JOB_INPUT`, `retryable=false`
- Fixture 1바이트 변경 → 무결성 검증 실패
- 다른 사업장 `storeId`로 SIM-02 조회 → `404` (`403` 아님)

**RED 확인** (각 단계 시작 시 1회, 결과를 MR 설명에 기록)

| 주입할 결함 | 실패해야 하는 단언 |
|---|---|
| `scenarioEntries`를 다시 `List.of()`로 되돌린다 | 미리보기 ↔ 최종 결과 일치 |
| 한 카드를 두 `CardGroup`에 넣는다 | 기여도 중복 귀속 없음 |
| 일별 마진을 월별 컬럼에 쓴다 | 두 해상도 분리 |
| `minimum_goal_margin` 부재를 0으로 채운다 | 목표 부재 NULL 유지 |
| Timeline 행 하나를 빠뜨린다 | 54행 |

**Edge Case**

- 기준월 부분월에서 두 축이 어긋나지 않음
- 최저 잔액이 여러 날 같을 때 가장 이른 날 선택
- 기간 내 미회복(CASE-13B)에서 회복 시점이 `null`
- 연말 경계(`2026-12` → `2027-01`)
- 29~31일이 없는 달의 반복 지출

**실행 명령** (Java 21 · Docker 필요)

```sh
./gradlew :simulation-service:test
./gradlew :simulation-service:test --tests "*GoldenScenarioPersistenceTest"
./gradlew :simulation-service:test --tests "*InternalSimulationResultControllerTest"
python infra/seed/tools/generate_seed.py --verify
```

---

## 완료 판정

- 위 단언이 전부 통과하고 **실행 결과를 기록한다** — "아마 된다"는 완료가 아니다 (CLAUDE.md §10)
- **CARD-08 미리보기와 SIM-02 최종 결과가 같은 시나리오에서 같은 월별 잔액을 돌려준다**
- 저장된 두 해상도 결과가 골든 정답과 원 단위로 일치하고, 재실행이 이전 Result를 남긴다
- SIM-02·SIM-03이 같은 `resultId`·`basis`·`dailyRisk`를 반환한다
- `@Disabled`·skip이 0개다
- 카드가 일부만 반영된 경우 그 사실이 응답의 구조화된 한계로 확인된다
- RED 확인 기록이 MR 설명에 남는다
- **TWIN-05·DASH-01 4자 일치는 완료 조건이 아니다** (§제외 범위)

---

## 팀 확인이 필요한 항목

구현 전에 확인한다. 임의로 결정하지 않는다 (CLAUDE.md §1).

| # | 항목 | 이 Spec의 제안 | 확인 대상 |
|---|---|---|---|
| 1 | **`CardEffectExpander`의 부호 규칙이 미검증이다.** 클래스 주석: "검증된 참조 계산 없이 저장 검증 규칙에서 역추론했다. 프로덕션 전 카드 도메인 담당자 교차 검증 필요." 지금까지 미리보기·최적화에만 쓰였는데 배선하면 **FINAL 결과에 물린다** | 배선 전에 골든 케이스 1건으로 부호를 수작업 검산하고 결과를 기록한다 | 박상은 (카드 도메인) |
| 2 | 일별 축이 카드 미반영으로 남는 것 | 구조적 한계이므로 `daily_risk_basis.limitations`에 명시한다. 값을 지어내 맞추지 않는다 | 박재명 · 박상은 |
| 3 | 카드가 일부만 반영되는 상태(`OQ-031`)를 FINAL로 저장해도 되는가 | 저장하되 `CARD_EFFECT_UNRESOLVED` 한계를 반드시 싣는다. 대안은 `OQ-031` 해소까지 배선을 미루는 것인데, 그러면 미리보기와 최종 결과의 불일치가 그대로 남는다 | 팀 |
| 4 | Phase B 브랜치 처리 | 통째로 rebase하지 않고 **테스트 파일 4개만** 현재 HEAD로 가져온다. 브랜치 base의 `wip: BE-025 + QA-003 mixed` 커밋이 이미 병합된 BE-025와 충돌하기 때문이다 | — (구현 방식) |
