# SimulationRun·Result 두 해상도 영속 저장과 화면 버전 일관성

작성일: 2026-09-10

Jira: S15P21A308-261 (Sprint 2)

근거 Requirement:
- FR-SIM-001 — Engine 입력(Twin 버전·기준 시점·카드·가정·제약)을 실행 기록에 Snapshot으로 저장
- FR-SIM-002 — 동일 엔진 버전·동일 입력은 동일 결과
- FR-SIM-003 — 30일 일별과 기준월 포함 12개월 월별을 같은 입력으로 계산하되 별도 조회·표시
- FR-SIM-009 — 월별 보유 목표 대비 안전마진. 목표가 없으면 `minimumGoalMargin`은 `null`
- FR-SIM-015 — 엔진 버전을 결과와 함께 저장
- FR-SIM-018 — Result는 데이터 기준 시점·기간·품질·가정·Twin·Scenario·예측 모델·엔진 버전을 포함
- FR-SIM-019 — 편집기 입력·최종 결과·Dashboard가 같은 ScenarioVersion·SimulationResult를 참조. 하나의 `resultId`가 두 해상도를 함께 노출하고 조회 시 재계산하지 않음
- FR-TWIN-014 — 결과 화면 간 기준 일관성
- FR-RES-019 — 결과와 Dashboard의 기간 라벨은 동일 기준월에서 생성
- NFR-001 — 동일 입력 동일 결과
- NFR-002 — 화면 간 값 일관성
- NFR-004 — 재현 근거 추적
- BR-005 / BR-006 — Cash Gap과 최소 유지 잔액 위반은 별도 상태
- BR-007 — 월별 보유 목표 안전마진은 `min(월말 잔액 - 해당 월 목표)`. 목표가 없으면 판정 불가이며 `null`
- BR-008 — 30일 일별과 12개월 월별은 겹치는 별도 구간. 30일 뒤에 12개월을 붙이지 않음
- BR-020 — 장기 Job은 시작 시점 Twin 버전으로 완료
- BR-028 — Dashboard KPI·차트·결과 비교는 동일 SimulationResult와 기준월 사용
- BR-037 — Dashboard는 ACTIVE 계획이 있으면 그 최종 결과, 없으면 기본 예상 결과를 표시

관련 API:
- SIM-02 (시뮬레이션 결과 리포트 조회)
- SIM-03 (일별 상세 조회)
- DASH-01 (Dashboard 조회)
- 하위 호환 확인만: RES-05, RES-06

관련 Event:
- 없음 — `SIMULATION_JOB_REQUESTED` 접수·소비 계약은 변경하지 않는다

이전 Spec:
- `docs/specs/2026-09-09-simulation-storage-mapping.md` (v6 저장 매핑 · V2 Migration)
- `docs/specs/2026-09-10-daily-cashflow-engine.md` (BE-021 일별 엔진 — `DailyLedger`·`DailyRisk` 생산)
- `docs/specs/2026-09-10-monthly-projection-engine.md` (BE-022 월별 엔진 — `MonthlyProjection`·`MonthlyRisk`·`CurrentMonthBasis` 생산. 구현 전)
- `docs/specs/2026-09-09-inf-004-simulation-job-worker-execution.md` (Job Worker 실행)

요구사항과 차이:
- `OQ-022` `RESOLVED` — 축 결합(13개월) 결함과 두 벌 저장 결정은 확정됐다. 다만 그 2단계 권고("Run당 DAILY/MONTHLY 2행")는 `resultId` 계약과 맞지 않아 **물리 저장 형태 선택을 이 Spec에 위임**한다는 제약이 같은 OQ에 기록돼 있다. 이 Spec이 형태를 고른다.
- `OQ-031` `OPEN` — 12개월 월별 전망 숫자를 Financial이 만드는지 Simulation이 만드는지 미결이다. **저장 계층 설계(컬럼·트랜잭션·Timeline 구조)는 이 결정에 관계없이 성립한다** — 입력 출처가 바뀌면 저장 컬럼이 아니라 BE-022 쪽 입력 계약이 바뀐다. 다만 **실제 SIMULATION Job의 End-to-End 성공은 이 결정에 관계있다** — 현재 FIN-I01 계약으로는 `coverageThrough`(월별 축, `baseDate+29일`)가 요구 조건(`baseMonth+11` 말일)에 못 미쳐 Worker가 매번 `INVALID_JOB_INPUT`으로 실패한다(`OQ-037`). 이 Spec은 그 실패 상태에서도 저장 계층 자체는 완결됨을 주장하는 것이고, 실제 Job 성공은 별도로 보장하지 않는다.
- `OQ-021` `OPEN` — 고정 Seed 기준월과 실행 시점 `asOf`의 불일치. 골든 Fixture가 `unmetRequirements`로 FR-BT-002(기준월 중복) 미충족을 선언하고 있어, 기준월 실제 누적이 0인 Fixture로는 이 경로를 검증할 수 없다. 테스트 기준에서 제외 사유로 명시한다.
- `OQ-033` `RESOLVED` — BR-006 위반 판정이 `CashflowTimeline`(배타, 표시 규칙)과 `DailyLedger`·`MonthlyProjection`(포함, 계산 규칙)으로 갈려 있고, **현재 저장 경로가 배타 쪽이라 `first_reserve_breach_at`이 실제보다 늦게 잡힌다**(골든 CASE-09 월별 축에서 3개월 지연). Worker를 두 축 분리 호출로 옮기는 이 Spec의 §구현 범위 1이 이 부채를 함께 해소한다. `CashflowTimeline.Point.isReserveBreach`를 남긴다면 표시 범주임이 드러나게 이름과 Javadoc 근거(FR-RES-014)를 한정하고, `GoldenBaselineTest:195`·`hand-check.md:121`의 근거 오귀속 정정을 인계 대상에 포함한다.
- `OQ-037` `OPEN` (구현 후 신설) — §구현 범위 1을 실제 Worker에 연결한 결과, 현재 FIN-I01 응답으로는 `OQ-031` 미결로 인해 SIMULATION Job이 항상 `INVALID_JOB_INPUT`으로 실패한다. 저장 계층(이 Spec)은 완결되나 실제 Job 성공은 `OQ-031` 해결 전까지 불가하다. 머지 조건은 팀 결정 사항으로 남긴다.
- `OQ-038` `OPEN` (구현 후 신설) — SIM-01 `horizonMonths`(1~12)가 이 Spec의 축 분리 이후 월별 축 계산에 더 이상 반영되지 않는다(월별 축은 FR-SIM-003대로 항상 12개월 고정). 값은 접수 요청 그대로 `input_snapshot`에 기록되지만 계산에 쓰인 값이라고 주장하지 않는다.

API 변경 여부:
- 없음 — SIM-02·SIM-03·DASH-01의 응답 필드는 2026-09-10 확정분을 그대로 쓴다. 이 작업은 그 계약을 **만족시키는 저장 계층**을 만든다. `docs/api-spec/endpoints/sim.md`의 "저장된 Engine 값을 그대로 반환하고 조회 시점에 다시 계산하지 않는다" 문구가 이 Spec의 상위 계약이다.

Event Contract 변경 여부:
- 없음

---

## 목표

한 `SimulationRun`의 일별·월별 두 해상도 결과와 재현 메타데이터를 `simulation` 스키마에 영속 저장하고,
SIM-02·SIM-03·DASH-01이 **같은 `resultId`에서 재계산 없이** 같은 값을 반환하게 만든다.

**이 목표의 검증은 `TwinSnapshotPort` Stub 기준이다.** 실제 FIN-I01 경로에서는 `OQ-037`(월별 축
입력 미완결로 Job이 항상 실패)이 남아 있어, SIM-02·SIM-03·DASH-01이 실제로 값을 반환하는 것까지는
이 Spec 완료가 보장하지 않는다.

이 Spec이 만들지 않은 기존 결함도 하나 더 있다 — `OQ-039`(`simulation_run.scenario_version_id`가
Worker 저장 경로에서 항상 `NULL`이라 조회 SQL의 `JOIN`이 매칭되지 않는다). Twin 버전 PK/번호 혼용과
`granularity='MONTH'` 오타는 별도 브랜치(`S15P21A308-421`)가 이미 고쳐 Develop에 머지했다 — 이
Spec 브랜치가 다음 Develop 병합 때 그 수정을 받아야 하며, 그때 이 Spec이 수정한 `SimulationResultReadTool`
쪽과 충돌이 예상된다.

현재는 세 가지가 막혀 있다.

1. `SimulationJobWorker`가 두 축을 한 번에 계산해 **13개월**을 만든다 (`OQ-022`).
2. `simulation_result`에 위험 지표가 **한 벌뿐**이라 월별 지표를 담을 자리가 없다.
3. `simulation_timeline` 테이블은 있지만 **쓰는 코드가 없다.** 읽는 코드는 있는데 값이 어긋난다.

## 구현 범위

1. **Worker의 축 분리** — `SimulationJobWorker`가 Engine을 두 번 호출한다. 일별은 `runDaily(DailyLedgerInput)`(BE-021, 30일), 월별은 `runMonthly(MonthlyProjectionInput)`(BE-022, 기준월 포함 12개월)이다. **`PlanningPeriod`·`engine.run()`(두 축 결합 경로)은 쓰지 않는다** — 그 경로는 30일 뒤에 12개월을 이어 붙여 13개월을 만드는 부채가 있다(OQ-022, BR-008). 두 호출은 `TwinSnapshotPort.fetchProjectionInputs()` 한 번으로 얻은 같은 Twin Snapshot과 같은 `engineVersion`을 쓴다 (원안은 `PlanningPeriod` 두 번 호출이었으나, 그 경로의 13개월 결합 부채(`OQ-022`)를 피하기 위해 이 방식으로 정정됐다 — `OQ-033`은 별개로, 이 정정이 그 위반 판정 지연 부채도 함께 해소한다는 점만 §요구사항과 차이에서 언급한다).
2. **`simulation_result`에 월별 지표 컬럼 추가** — 일별 지표와 서로 다른 컬럼으로 둔다.
3. **`simulation_timeline` 쓰기 구현** — Entity·Repository를 만들고 DAILY 30행 + MONTHLY 12행을 저장한다.
4. **`granularity` 값 확정과 정정** — `DAILY` / `MONTHLY`로 고정하고 `CHECK` 제약을 추가한다. `SimulationResultReadTool`의 `'MONTH'` 리터럴을 `'MONTHLY'`로 고친다.
5. **`current_month_basis` 저장** — 기준월 칸의 실제 누적과 잔여 예상 분리 근거를 저장한다.
6. **`safety_margin` 의미 정정** — 이 컬럼은 **일별** `minimumReserveMargin`이다. 올바른 이름의 컬럼을 추가하고 기존 컬럼은 전환용으로 남긴다.
7. **입력 Snapshot 확정** — `simulation_run.input_snapshot`에 `baseDate`·`baseMonth`·`minimumReserveAmount`·`twinVersionId`·`versionNo`·`scenarioVersion`·`engineVersion`·가정 버전을 굳힌다.
8. **조회 경로가 재계산하지 않음을 고정** — SIM-02·SIM-03·DASH-01 조회는 저장값만 읽는다.

## 제외 범위

- **일별·월별 지표의 계산 자체** — BE-021(완료)·BE-022(진행 중) 소유. 이 작업은 `DailyRisk`·`MonthlyRisk`·`CurrentMonthBasis`를 **입력으로 받는다.**
- **Dashboard 핵심 지표 계산** (BE-024), **기본 예상·계획 비교와 원인 기여도** (BE-025), **AI 숫자 차단** (BE-027)
- **공통 Job 상태·재시도·idempotency** (BE-042) — 기존 접수·멱등 계약을 그대로 쓴다
- **재평가 트리거** (BE-039·BE-041), **Preview와 최종 결과의 평가 버전 분리** (BE-044)
- **`safety_margin` 컬럼 삭제** — 전환 후 별도 Spec에서 제거한다. 이번에는 DROP하지 않는다.
- **API 응답 필드 추가·변경** — 계약은 이미 확정됐다
- **월별 전망 입력 출처 결정** — `OQ-031`
- **화면 구현** — FE 범위
- **다른 서비스 스키마·Migration** — `financial`·`core`·`notification`은 건드리지 않는다

## 핵심 설계

### 1. 물리 저장 형태 — 한 행에 컬럼 분리 (`OQ-022`가 위임한 선택)

`simulation_result`를 **Run당 1행**으로 유지하고 일별·월별 지표를 서로 다른 컬럼에 둔다.

2행 분리를 택하지 않는 이유는 `resultId` 계약이다. `simulation_result.public_id`가 API의
`resultId`(`res_ULID`)이고, SIM-02는 **하나의 `resultId` 응답에 `dailyRisk`와 `monthlyRisk`를 함께**
담는다. SIM-03도 `/simulation-results/{resultId}/daily`로 같은 id를 쓴다. 2행이면 `resultId`가
둘이 되어 두 계약이 깨진다. 대표 행에만 `public_id`를 주는 변형은 나머지 한 행이 조회 불가능한
고아가 되어 저장 구조가 계약을 설명하지 못한다.

시계열 자체는 이미 `simulation_timeline`이 `granularity`로 분리해 두므로, 축별 행 분리는
**Timeline 레벨에서 이미 성립한다.** Result는 축별 **요약 판정**이라 컬럼으로 나누는 것이 자연스럽다.

### 2. 트랜잭션 경계

`SimulationRun` · `SimulationResult` · `SimulationTimeline` 42행을 **하나의 트랜잭션**으로 commit한다.
기존 `SimulationJobWorker`의 `tx.execute` 블록을 그대로 쓰고 Timeline 저장만 그 안에 넣는다.

Engine 호출(순수 계산)은 트랜잭션 **밖**에서 한다. 트랜잭션 안에서 외부 I/O(Twin Internal REST)를
하지 않는다 — Twin Snapshot은 이미 Job 시작 시 1회 조회해 고정된 값이다 (BR-020).

Timeline 42행은 JDBC batch insert 한 번으로 넣는다. 행 단위 42회 `save`를 쓰지 않는다.

### 3. 멱등성 · 재실행

재실행은 **새 Run·새 Result**를 만든다. 과거 Result를 UPDATE하지 않는다 (FR-TWIN-004의 버전 보존
원칙과 같은 방향). 같은 Job의 중복 실행 방지는 기존 `simulation_job` 멱등 계약이 담당하며
이 Spec은 그것을 바꾸지 않는다.

Worker가 이미 저장 성공 여부를 `saved` 플래그로 판정하므로, Timeline 저장 실패도 같은 트랜잭션에서
롤백돼 부분 저장이 남지 않는다.

### 4. 세 지표를 섞지 않는다

이름이 비슷해 실제로 혼동이 발생한 지표가 셋이다. **서로 다른 컬럼에 둔다.**

| 지표 | 정의 | 저장 위치 | 근거 |
|---|---|---|---|
| 일별 최소 유지 마진 | 30일 최저 종료 잔액 − 최소 유지 잔액 | `minimum_reserve_margin` (신규) | FR-SIM-006/007 |
| 월별 목표 마진 | `min(월말 잔액 − 해당 월 목표)`. 목표 없으면 `NULL` | `minimum_goal_margin` (신규) | BR-007, FR-SIM-009 |
| 최저 월말 잔액 − 최소 유지 잔액 | 월별 축의 보조 파생값 | **저장하지 않는다** | 계약에 없음 |

세 번째는 API 계약(`monthlyRisk`)에 없으므로 컬럼을 만들지 않는다. 골든 Fixture의
`golden/scenario-results.json`이 `monthly.safetyMargin`이라는 이름으로 이 값을 담고 있으나
(`monthly.safetyMargin.amount = minimum_month_end_balance − effective_reserve_amount`),
이는 Fixture의 옛 이름이다. 검증 측은 저장된 두 컬럼에서 파생해 대조한다.

### 5. `safety_margin` 전환

`safety_margin`은 `NOT NULL`이고 현재 **일별** 마진 값이 들어간다. COMMENT만 BR-007(월별 목표)을
가리켜 잘못돼 있다.

- V8에서 `minimum_reserve_margin BIGINT NULL`을 추가하고 기존 행을 `safety_margin`에서 백필한다.
- 전환 기간에는 두 컬럼에 같은 값을 쓴다. `minimum_reserve_margin = safety_margin` 불변식을 테스트로 고정한다.
- `safety_margin`의 COMMENT를 "DEPRECATED — 일별 `minimumReserveMargin`. 신규 코드는 `minimum_reserve_margin`을 쓴다"로 정정한다.
- DROP은 이 Spec 범위 밖이다. 읽는 코드가 없어진 것을 확인한 뒤 후속 Spec에서 제거한다.

**롤백**: V8은 컬럼 추가·백필·COMMENT·CHECK만 하므로 되돌릴 때 데이터 손실이 없다. 실패하면 새
Migration으로 정정하고 V8 파일은 수정하지 않는다.

### 6. `current_month_basis`는 JSONB로 둔다

`{month, monthStartBalance, actualThrough, actualCashIn, actualCashOut, expectedCashIn, expectedCashOut}`
7개 필드를 응답에 **그대로 내보내는 단일 객체**이고 이 값으로 조회·집계·정렬을 하지 않는다.
`assumption_snapshot`·`profile_evaluation`이 JSONB인 기존 관례(이전 Spec)와 같다.
개별 컬럼 7개를 만들면 조회 이득 없이 스키마만 넓어진다.

단, 금액은 JSON 안에서도 **원 단위 정수**로 넣는다. 실수형을 쓰지 않는다.

## API 영향

계약 변경은 없다. 저장 컬럼과 응답 필드의 대응만 고정한다.

| API 응답 필드 | 저장 위치 |
|---|---|
| `dailyRisk.firstCashGapAt` / `firstReserveBreachAt` | `first_cash_gap_at` / `first_reserve_breach_at` |
| `dailyRisk.minimumBalance` / `minimumBalanceAt` | `minimum_balance` / `minimum_balance_at` |
| `dailyRisk.maximumShortfall` | `maximum_shortfall` |
| `dailyRisk.minimumReserveMargin` | `minimum_reserve_margin` (신규) |
| `dailyRisk.cashGapRecoveryAt` / `reserveRecoveryAt` | `cash_gap_recovery_at` / `reserve_recovery_at` |
| `dailyRisk.minimumReserveAmount` | `effective_reserve_amount` |
| `monthlyRisk.firstCashGapMonth` / `firstReserveBreachMonth` | `first_cash_gap_month` / `first_reserve_breach_month` (신규) |
| `monthlyRisk.minimumMonthEndBalance` / `...Month` | `minimum_month_end_balance` / `..._month` (신규) |
| `monthlyRisk.reserveBreachMonthCount` | `reserve_breach_month_count` (기존) |
| `monthlyRisk.maximumMonthEndShortfall` | `maximum_month_end_shortfall` (신규) |
| `monthlyRisk.minimumGoalMargin` | `minimum_goal_margin` (신규, NULL 허용) |
| `monthlyRisk.cashGapRecoveryMonth` / `reserveRecoveryMonth` | `cash_gap_recovery_month` / `reserve_recovery_month` (신규) |
| `currentMonthBasis` | `current_month_basis` JSONB (신규) |
| `basis.baseMonth` | `base_month` (기존) |
| `basis.twinVersion` / `scenarioVersion` / `engineVersion` | `simulation_run`의 기존 컬럼 |
| SIM-03 `daily[]` 30행 | `simulation_timeline` `granularity='DAILY'` |
| SIM-02 `scenarioMonthly[]` / `baselineMonthly[]` 12행 | `simulation_timeline` `granularity='MONTHLY'` |

조회 계층은 위 컬럼을 **그대로 읽어** 응답을 만든다. 조회 시 Engine을 호출하거나 값을 다시 계산하지 않는다.

## DB 영향

새 Migration **`simulation_result_two_resolution.sql`** 하나. `simulation` 스키마만 건드린다.
작성 시점에는 `V8`(V7은 `S15P21A308-276`, BE-028이 이미 Develop에 머지해 선점했다)이지만,
**절대 번호는 이 Spec이 보증하지 않는다** — 머지 시점에 다른 동시 작업이 더 앞선 번호를 선점했으면
그 다음 번호로 재번호한다(실제로 이 작업 도중에도 `V9`가 동시 세션에서 선점됐다). 기존 Migration
전체는 수정하지 않는다.

**`simulation.simulation_result` 컬럼 추가 (전부 NULL 허용)**

| 컬럼 | 타입 | 비고 |
|---|---|---|
| `minimum_reserve_margin` | `BIGINT` | 일별. 기존 `safety_margin`에서 백필 |
| `first_cash_gap_month` | `DATE` | 해당 월 1일. 미발생 NULL |
| `first_reserve_breach_month` | `DATE` | 해당 월 1일. 미발생 NULL |
| `minimum_month_end_balance` | `BIGINT` | |
| `minimum_month_end_balance_month` | `DATE` | 해당 월 1일 |
| `maximum_month_end_shortfall` | `BIGINT` | `max(0, -minimum_month_end_balance)` |
| `minimum_goal_margin` | `BIGINT` | **목표 없으면 NULL.** 0으로 채우지 않는다 |
| `cash_gap_recovery_month` | `DATE` | 미회복 NULL |
| `reserve_recovery_month` | `DATE` | 미회복 NULL |
| `current_month_basis` | `JSONB` | 7키 객체 |

기존 `reserve_breach_month_count`(월별)는 그대로 쓴다. 새 컬럼을 `NOT NULL`로 만들지 않는다 —
기존 행을 안전하게 보존하고 (skill §3) BASELINE·목표 부재를 `NULL`로 표현해야 하기 때문이다.

**`simulation.simulation_result` 제약 추가 (컬럼 추가를 넘어서는 결정, 리뷰 반영)**

- `simulation_result_reserve_margin_ck` — `minimum_reserve_margin IS NULL OR minimum_reserve_margin = safety_margin`. §5의 전환 기간 불변식을 테스트뿐 아니라 DB 에도 고정한다. **`safety_margin`을 DROP하는 후속 Spec은 이 CHECK를 먼저 DROP해야 한다** — 그 사실을 그 Migration에 남긴다.
- `simulation_result_month_end_shortfall_ck` — `(minimum_month_end_balance IS NULL AND maximum_month_end_shortfall IS NULL) OR (minimum_month_end_balance IS NOT NULL AND maximum_month_end_shortfall = GREATEST(0::bigint, -minimum_month_end_balance))`. `GREATEST(0, NULL)`이 Postgres에서 0을 돌려주는 허점을 막기 위해 두 컬럼의 NULL 여부를 함께 묶는다.

**`simulation.simulation_timeline` 제약 추가**

- `CHECK (granularity IN ('DAILY','MONTHLY'))` — 현재 제약이 없어 `'MONTH'` 같은 값이 들어갈 수 있다
- `INDEX (simulation_run_id, granularity, period_start)` — 존재 여부를 확인하고 없으면 추가. 조회 패턴이 이 순서다 (V1 COMMENT가 이미 이 인덱스를 전제한다)

**COMMENT 정정**

- `simulation_result.safety_margin` — DEPRECATED, 일별 마진임을 명시. BR-007 참조를 제거한다
- `simulation_result.minimum_goal_margin` — BR-007·FR-SIM-009. 목표 부재 시 NULL
- `simulation_result.minimum_reserve_margin` — FR-SIM-006/007

**금액 컬럼은 전부 `BIGINT`(원 단위 정수)다.** 스키마 간 FK는 만들지 않는다.

## Event 영향

없음. Outbox·Topic·Payload·`schemaVersion`을 바꾸지 않는다.

## 예외 상황

| 상황 | 처리 |
|---|---|
| 월별 보유 목표가 없다 (BASELINE, OperatingPolicy 없음) | `minimum_goal_margin`을 `NULL`로 저장. 0원으로 채우지 않는다 (BR-007) |
| 월별 축에서 Cash Gap·위반이 미발생 | 해당 `*_month` 컬럼을 `NULL`로 저장. 미발생과 미회복을 같은 `NULL`로 두고 구분은 발생 컬럼 유무로 판단한다 |
| Timeline 행 수가 30/12가 아니다 | 저장 전 검증해 실패시킨다. 부분 저장으로 넘기지 않는다 |
| Engine이 두 축 중 하나만 반환 | Job을 `FAILED`로 끝낸다. 한쪽만 저장하지 않는다 |
| 같은 Run에 Result가 이미 있다 | 재실행이 아니라 중복 실행이다. 기존 멱등 계약이 막는다. UPDATE로 덮지 않는다 |
| `'MONTH'`로 저장된 기존 행 | 쓰는 코드가 없어 실제 행이 없다. 백필 대상이 아니며 CHECK 추가 전에 행 수 0을 확인한다 |
| `current_month_basis`의 합이 월별 첫 칸과 다르다 | 저장 전 검증해 실패시킨다 (`actual + expected = monthly[0]`) |
| 조회 시 Result가 아직 없다 | SIM-02의 기존 `409 RESULT_NOT_READY`를 그대로 쓴다 |

## 테스트 기준

**정상 흐름**

- 한 Job 실행 후 `simulation_timeline`에 `DAILY` 30행 + `MONTHLY` 12행이 저장된다
- `MONTHLY` 첫 행의 `period_start`가 `base_month` 1일이고 12번째가 11개월 뒤다. **13개월이 되지 않는다**
- `DAILY` 첫 행이 `baseDate`, 30번째가 `baseDate + 29일`이다
- 일별·월별 지표가 각자의 컬럼에 저장되고 서로 덮어쓰지 않는다
- `minimum_reserve_margin = safety_margin` 불변식이 성립한다
- `current_month_basis`의 `actualCashIn + expectedCashIn`이 `MONTHLY` 첫 행 `cash_in`과 같다
- `input_snapshot`에서 `baseDate`·`baseMonth`·`minimumReserveAmount`·`twinVersionId`·`versionNo`·`engineVersion`을 다시 읽을 수 있다

**골든 대조** (INF-003 `seedVersion=1.0.0`, 불변)

- 저장된 30행·12행이 `golden/scenario-results.json`의 `daily`·`monthly` 정답과 **원 단위까지** 일치한다
- 같은 입력으로 두 번 실행한 두 Result의 모든 컬럼이 원 단위까지 같다 (NFR-001)
- 저장→조회 왕복 값이 Engine 반환값과 같다. **조회가 재계산하지 않음을 확인한다** — Engine을 스파이로 감싸 조회 경로에서 호출 0회를 단언한다
- `monthly.safetyMargin`(Fixture 옛 이름)은 `minimum_month_end_balance − effective_reserve_amount`로 파생 대조한다. `minimum_goal_margin`과 대조하지 않는다

**실패 흐름**

- Timeline 행 수가 30/12가 아니면 트랜잭션이 롤백되고 Run·Result·Timeline 어느 것도 남지 않는다
- `granularity`에 `'MONTH'`를 넣으면 CHECK 제약으로 거부된다
- 목표가 없는 BASELINE 결과에서 `minimum_goal_margin`이 `NULL`로 저장되고 조회 응답도 `null`이다
- 재실행이 이전 Result를 수정하지 않고 새 `resultId`를 만든다. 이전 `resultId`로 조회하면 이전 값이 그대로 나온다

**Migration**

- 신규 DB 전체 Migration(이 Migration까지 전부)과, 이 Migration 직전 상태에서 이 Migration으로의
  업그레이드가 모두 성공한다
- 이 Migration 재실행이 안전하다
- 이 Migration 이전 파일들의 checksum이 바뀌지 않는다
- 기존 `simulation_result` 행이 보존되고 `minimum_reserve_margin`이 `safety_margin` 값으로 백필된다
- 다른 스키마(`core`·`financial`·`notification`)에 변화가 없다

**Edge Case**

- 기준월이 12월이라 월별 축이 연도를 넘는다 (`2026-12` → `2027-01`)
- 29~31일이 없는 달의 반복 지출이 `invalidDayPolicy`대로 저장된다
- 일별 30일 구간과 월별 기준월 칸이 같은 흐름을 **이중 계산하지 않는다** — 두 축의 기준월 부분 합계를 교차 검증한다
- 최저 잔액이 여러 날 같으면 가장 이른 날이 저장된다
- 회복이 기간 내에 없으면 `*_recovery_*`가 `NULL`이다

**제외 사유가 있는 항목**

- FR-BT-002 "기준월 중복" 경로는 Fixture가 `unmetRequirements`로 미충족을 선언했다 (`baseDate=2026-09-01`이라 기준월 실제 누적이 0). `OQ-021` 결정 후 별도로 검증한다.

**실행 명령** (Java 21 · Docker 필요. 이전 Spec의 검증 방식과 같은 PostgreSQL Testcontainer를 쓴다)

```sh
./gradlew :simulation-service:test
node docs/reviews/tools/validate-work-items.cjs
```

---

**완료 판정**: 위 테스트가 전부 통과하고, 같은 `resultId`로 SIM-02·SIM-03·DASH-01을 호출했을 때
`baseMonth`·Twin·Scenario·Engine 버전과 두 해상도 지표가 저장값과 원 단위까지 일치할 때 완료다.
"테스트를 안 돌렸지만 아마 된다"는 완료로 인정하지 않는다.

**이 판정은 `TwinSnapshotPort` Stub 으로 실행한 테스트 기준이다.** 실제 FIN-I01 연동 경로에서
SIM-02·SIM-03·DASH-01 이 값을 반환하는 것은 `OQ-037`·`OQ-039` 해결 전까지 별도로 보장하지 않는다
(§목표 참조).
