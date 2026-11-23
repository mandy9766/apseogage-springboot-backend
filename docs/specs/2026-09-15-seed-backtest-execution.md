# SEED 9→3 백테스트 실행과 예측 오차 지표 검증

작성일: 2026-09-15

Jira: S15P21A308-253 (Sprint 2) — 업무 QA-009

상태: 구현 완료(1차) + 리뷰 2라운드 반영. 아래 팀 확인 표(§팀 확인이 필요한 항목) 1~5는 아직 확인 대기.

근거 Requirement:

백테스트
- FR-BT-004 (9→3 고정 Holdout, 평가 구간 누수 없이 2개 기준 방법과 비교)
- FR-BT-005 (MAE/WAPE, 분모 0이면 null+사유, MAE 원 단위 `HALF_UP`·WAPE 소수 6자리)
- FR-BT-006 (검증 월별 실제/예측, `balanceDiff = actual − predicted`)
- FR-BT-007 (데이터·Schema·Feature·모델·Benchmark·Engine 버전 저장, 같은 묶음으로 원 단위 재현)
- FR-BT-008 (고정 퍼센트 대신 재현 가능 지표와 한계 공개) · BR-023 (정확도 과장 금지)

비동기 Job
- FR-JOB-001 (`BACKTEST` 유형 구분) · FR-JOB-002 (5개 상태값)
- FR-JOB-003 (영속 commit 후 `202`) · FR-JOB-004 (진행 단계·단위·처리 수)
- FR-JOB-006 (멱등 canonical Job) · FR-JOB-007 (접수 시점 불변 Snapshot)
- BR-020 (장기 Job은 시작 시점 Twin 버전으로 완료)

데이터셋
- FR-DATA-021 (`adapterMode=MOCK` 합성 Seed) · FR-DATA-022 (12개월 고정 Seed 불변 버전)
- BR-030 (기본 예상은 최근 수준·영업일 반영. 전년도 복사·무근거 복리 금지)

품질
- NFR-001 (반복 결과 원 단위 동일) · NFR-002 (골든 결과 = 수작업 정답)
- NFR-004 (재현 근거) · NFR-020 (PostgreSQL System of Record) · NFR-026 (자동 테스트)

> 위 ID는 `docs/requirements/{FR-BT,FR-JOB,FR-DATA,NFR,BR}.md`에서 정의행까지 확인했다 (미실존 0).

관련 API:
- BT-01 (백테스트 실행) · BT-02 (백테스트 결과 조회) — **내부 엔드포인트까지만**
- JOB-01 (Job 상태 조회) — 기존 내부 엔드포인트 재사용

관련 Event:
- `SIMULATION_JOB_REQUESTED` (`jobType=BACKTEST`) — **기존 Topic 재사용. 새 Topic을 만들지 않는다**

이전 Spec:
- `docs/specs/2026-09-09-backtest-execution.md` (설계 정본. **구현 0줄이며 현재 코드와 어긋난 곳이 있다** — §요구사항과 차이)
- `docs/specs/2026-09-09-durable-simulation-job-acceptance.md` (BE-042 — 접수·멱등성 계약)
- `docs/specs/2026-09-09-kafka-async-execution-structure.md` (INF-009 — Outbox·Consumer 구조)
- `docs/specs/2026-09-09-inf-004-simulation-job-worker-execution.md` (INF-004 — Worker 선점·lease·진행률·취소)
- `docs/specs/2026-09-14-be033-auto-placement-candidate-search.md` (BE-033 — **jobType 분기 추가의 본보기**)
- `docs/specs/2026-09-10-golden-seed-fixture-implementation.md` (INF-003 — Fixture·manifest·Gradle 복사 규칙)
- `docs/specs/2026-09-15-simulation-card-wiring-and-result-regression.md` (QA-003 — 같은 라운드, `SimulationJobWorker`를 함께 만진다)

요구사항과 차이:

`2026-09-09-backtest-execution.md`는 병합된 문서이므로 **고치지 않는다**(SDD §11). 아래를 이 Spec의 정정으로 남긴다.

| # | 이전 Spec | 현재 확정 |
|---|---|---|
| 1 | `datasetType=BUSINESS_HISTORY \| SEED` | **`SEED` 전용.** 과거 실적 공급자 BE-020이 코드 0줄이다 |
| 2 | 매출·비용·순현금흐름 MAE/WAPE | **순현금흐름·종료 잔액만.** 매출·비용은 예측 생산자 부재(`OQ-031`·`OQ-036` `OPEN`)로 `null` + 구조화된 사유 |
| 3 | requestHash에 Feature·모델·Benchmark·Engine 버전 포함 | 실제 해시는 `SimulationJobIntake:116-122`의 6항목 + `input`이다. **해시 공식을 바꾸지 않고** 나머지를 `input` Map에 싣는다 |
| 4 | "기존 `backtest_run`·`backtest_timeline`·`simulation_job`을 사용한다" | **`simulation_run`이 빠졌다.** `backtest_run.simulation_run_id`가 NOT NULL FK(`V1:583`)라 `simulation_run` 행이 선행해야 한다 |
| 5 | BT-01 Gateway 노출 전제 | **내부 엔드포인트까지.** SIM-02·SIM-03 전례와 같다 |
| 6 | 근거에 `NFR-021`(5단계 사용성) | 백테스트와 무관하다. 요구사항 정의서 정본에서 제거했고 `NFR-002`·`NFR-026`으로 대체한다 |
| 7 | 제외 범위 "INF-003 Seed 생성·QA-003 골든 회귀" | 둘 다 **완료**다. 제외가 아니라 선행 완료다 |
| 8 | CALCULATING `unit=PERIOD`, `0~3/3` | 유효하다. 현행 SIMULATION 경로는 `0~42/42`를 쓰므로 BACKTEST만 다른 단위를 쓴다 |
| 9 | 학습 구간을 `SimulationEngine.runMonthly`로 계산 | **엔진을 부르지 않는다.** 엔진 입력이 12개월 계약이라 9개월 학습 구간과 맞지 않는다 — §핵심 설계 5 참조 (2026-09-16 리뷰 정정) |

**Living Document 변경 (SDD §21 — 이 MR에 함께 들어간다):**

| 문서 | 변경 | 이유 |
|---|---|---|
| `docs/requirements/FR-JOB.md` | FR-JOB-001 인수 기준에 `BACKTEST` 추가 | 접수 가능한 `jobType`은 시스템의 **외부 행동**이다. 코드만 늘리고 Requirement를 두면 정본이 구현보다 좁아진다 |
| `docs/requirements/FR-BT.md` | **변경하지 않음.** FR-BT-005·FR-BT-006(둘 다 Highest, 매출·비용·순현금흐름 MAE/WAPE 요구)은 그대로 두고, `bt.md`만 1차 구현 범위로 좁힌다(아래 행) | 예측(`predicted*`) 부재는 `OQ-031`·`OQ-036`이 이미 등록된 미결이라 그대로 인용한다. 실제값(`actual*`)까지 비운 것은 이번에 발견된 **별도 결함**이었다 — 근거가 맞지 않아 `OQ-053`로 재분류하고 계약(`bt.md`)만 그 항목을 반영해 좁힌다. Requirement 자체를 좁히지 않는 이유는 이 범위 축소가 **팀 확인 전** 임시 조치이기 때문이다(§팀확인 4·§관련 OQ) |
| `docs/api-spec/endpoints/bt.md` | `metrics.revenue`·`metrics.cost`, `monthly[]`의 매출·비용 4필드를 필수 `O` → `X`(항상 `null`) | `predictedRevenue`/`predictedCost`는 예측 생산자가 없어서(`OQ-031`·`OQ-036`), `actualRevenue`/`actualCost`는 실적 집계 방식이 정해지지 않아서(`OQ-053`, FR-TWIN-008) — **사유가 서로 다르다.** 둘 다 0으로 채우면 근거 없는 확정값이 된다 |
| `docs/api-spec/simulation-job-contract.md` | 변경 없음 | `backtestTimeout`을 별도 설정으로 분리하라는 기존 문구를 **구현이 따라간 것**이다(`JobWorkerProperties`) |

관련 OQ:
- `OQ-021` `OPEN` — 고정 Seed 기준월과 실행 `asOf` 불일치. FR-BT-004가 걸려 있다. **이 Spec은 SEED 실행에 한정해 `evaluationBaseMonth=2026-06`을 고정할 뿐 OQ의 운영 기준월 정책을 대신 확정하지 않는다** (BE-034 전례와 같은 범위 결정).
- `OQ-031`·`OQ-036` `OPEN` — **예측(predicted)** 매출·비용 지표를 막는다.
- `OQ-053` `OPEN` (2026-09-16 신설) — **실제(actual)** 매출·비용 지표를 막는다. FR-BT-005·FR-BT-006(둘 다 Highest)이 요구하는 값의 절반이 이 OQ로 비어 있다 — 팀 확인·집계 방식 결정 전까지의 임시 상태다.
- `OQ-014` `RESOLVED` — `twinVersion`은 번호(정수)다. `bt.md`의 String 표기를 정정했다.
- `OQ-046` `RESOLVED` — `BACKTEST`를 `result_type` enum에 유지하기로 했다.

API 변경 여부:
- **있음.** BT-01·BT-02를 신설한다. 공개 경로 계약은 `docs/api-spec/endpoints/bt.md`에 이미 있고 1차 범위 주석까지 반영됐다. 이 작업은 **내부 경로**로 구현한다.

Event Contract 변경 여부:
- **없음.** `docs/event-contract.md:290`(2026-09-09 승인)이 `jobType=BACKTEST`를 이미 허용한다. payload 구조가 바뀌지 않아 Envelope `schemaVersion`을 유지하고 새 Topic도 만들지 않는다.

---

## 목표

**INF-003이 동결한 12개월 Seed로 9→3 Holdout 백테스트를 실제로 돌리고, 예측 오차를 수작업 정답과 대조한다.**

`evaluationBaseMonth=2026-06` 직전 9개월(2025-09-01~2026-05-31)만 입력으로 쓰고 이후 3개월(2026-06~08)로 채점한다.
평가 구간 정보가 학습 입력에 유입되면 실행을 실패로 끝낸다.

이 업무는 **검증만이 아니라 파이프라인 구현까지 담당한다** (`docs/요구사항 정의서.md:1180`).
현재 `simulation/backtest/`는 `.gitkeep` 4개와 README뿐이고 `JobType` enum에 `BACKTEST` 값이 없다.

---

## 구현 범위

### 1. 접수 경로에 `BACKTEST` 끼우기

| # | 대상 | 변경 |
|---|---|---|
| 1-1 | `SimulationJobIntake.JobType`(`:456-457`) | `BACKTEST` 추가. `operationScope()`가 `name()`이라 scope는 자동 파생된다 |
| 1-2 | `SimulationJobIntake.tryAccept`(`:162-193`) | jobType 분기 — BACKTEST면 `scenarioVersions.historical(...)`와 `rejectIfInvalidCardInputs(...)`를 **건너뛴다**. 백테스트에는 시나리오가 없다 |
| 1-3 | `IntakeCommand`(`:470-473`) | `scenarioId` → nullable, `long scenarioVersion` → `Long`. 기존 3경로에 null 가드 |
| 1-4 | `InternalSimulationJobController.IntakeRequest`(`:243`, `:250`) | `@NotBlank`·`@NotNull @Positive`를 **조건부 검증**으로 |
| 1-5 | requestHash | **공식을 바꾸지 않는다.** `datasetType`·`seedVersion`·`evaluationBaseMonth`를 `input` Map에 실으면 기존 `canonicalJson`이 정렬해 해시에 반영한다 |

**Producer·Consumer는 코드 변경이 없다.** Outbox payload가 `jobType`을 문자열로 그대로 싣고(`:289-301`),
Consumer `SimulationJobListener:37-51`은 `jobType`을 아예 보지 않는다 — **계약이 요구한 "Consumer 선배포"가 사실상 이미 끝나 있다.**

### 2. Worker 실행 분기

`SimulationJobWorker.run(...)`의 `:309` 바로 아래, `runOptimization`과 같은 층에 추가한다.

```java
if ("BACKTEST".equals(job.getJobType())) {
    return runBacktest(ctx, startedAt);
}
```

지금은 `:313-317`에서 `ENGINE_EXECUTION_FAILED`로 죽는다.

그대로 재사용하는 공통 인프라 (전부 `run()` 바깥이라 손대지 않는다):
선점·lease(`:223-252`) · MDC/Timer/heartbeat(`:254-301`) · 확인지점(`:1149-1164`) ·
진행률(`:1195-1198`) · 실패 확정(`:1203-1225`) · 취소 확정(`:1166-1171`) · 입력 파싱(`:1227-1236`).

`JobWorkerProperties`(`:17-42`)에 `backtestTimeout`을 추가하고 `timeoutFor`에 분기 1줄을 넣는다.
(없어도 `simulationTimeout` 60초로 동작하지만 계약이 분리를 요구한다.)

### 3. 예측 규칙 — `recent-3m-businessday-v1`

**코드베이스에 전례가 없다.** `forecast|movingAverage|trailing|holdout|추세` grep 결과 0건이고,
엔진은 주어진 `entries[]`를 누적할 뿐이며 FIN-I01 서버 구현도 없다. 처음부터 만든다.

9개월로는 12개월 계절성을 추정할 수 없으므로 **최근 수준 + 영업일 보정**만 쓴다 (BR-030).

```
① 학습 마지막 3개월(2026-03·04·05)의 월별 순현금흐름을 구한다
② 각 월의 영업일 수로 나눠 "영업일당 순현금흐름"을 얻는다   ← calendar.json
③ 세 값을 단순 평균한다
④ 예측 월(2026-06·07·08)의 영업일 수를 곱한다
⑤ 예측 종료 잔액 = 학습 마지막 월말 잔액 + ④의 누적
```

- `forecastRuleVersion = "recent-3m-businessday-v1"`
- 영업일은 `calendar.json`의 `weeklyClosedDay: "MONDAY"` + `closedDates[16]`로 판정한다. **검증 구간 휴무는 매주 월요일 + 2026-08-15다.**
- **전년도 값을 복사하지 않고, 근거 없는 복리·원가율 0 대체를 하지 않는다** (BR-030).
- **이 규칙은 벤치마크 대비 우위를 목표로 하지 않는다.** 이번 범위는 파이프라인이 정확히 도는지 검증하는 것이며, 예측 품질 개선은 별도 작업이다. FR-BT-008이 고정 정확도를 완료 조건에서 배제한다.

### 4. 기준 방법(Benchmark) 2종

| role | method | 계산 |
|---|---|---|
| `PRIMARY` | `RECENT_3_MONTH_SAME_WEEKDAY_AVERAGE` | 학습 마지막 3개월의 **같은 요일** 일별 순현금흐름 평균을 예측 월의 해당 요일마다 적용해 합산 |
| `SECONDARY` | `PREVIOUS_MONTH_SAME_DAY` | 학습 마지막 월(2026-05)의 **같은 일자** 값을 예측 월에 그대로 적용해 합산 |

- `benchmarkVersion = "v1"`
- **예측 규칙과 같은 기간·같은 실제값으로 비교한다.** 셋이 서로 다른 방식이어야 비교가 의미를 갖는다 (예측 규칙은 월별 영업일 스케일, PRIMARY는 일별 요일, SECONDARY는 일별 일자).

### 5. 지표 계산기

- **MAE** — 마지막 단계에서 **원 단위 `HALF_UP`** (FR-BT-005)
- **WAPE** — 소수점 6자리. **분모가 0이면 값은 `null`, 사유는 `{"code":"ZERO_ACTUAL_DENOMINATOR","message":...}`**
- **`balanceDiff` = 실제 종료 잔액 − 예측 종료 잔액** (FR-BT-006). 부호를 뒤집지 않는다
- 전체 + **예측 거리별(horizon 1·2·3개월)** 산출
- 매출·비용은 **`null` + 구조화된 사유** (`OQ-031`·`OQ-036`)

### 6. 누수 차단과 탐지

- 학습 입력은 **2026-05-31로 자른다.** `futureLeakageCutoff = 2026-05-31`
- **정산은 입금 예정일(`expectedSettlementDate`) 기준으로 자른다** (§핵심 설계 3)
- 검증 구간 값이 학습 입력·Feature·가정에 섞이면 **실행을 실패로 끝낸다**
- `JobFailure`에 전용 코드 `FUTURE_DATA_LEAKAGE_DETECTED(false, ...)`를 신설한다 (§핵심 설계 4)

### 7. 저장 계층

- `backtest_run`·`backtest_timeline` Repository 신규 — `JdbcOptimizationRunRepository` 패턴
- `simulation_run` 행 선행 생성 — `backtest_run.simulation_run_id`가 NOT NULL FK다
- `SimulationRun.completed(...)`(`:101`)의 `resultType` 결정에 BACKTEST 분기 추가 (`result_type='BACKTEST'`)
- `SimulationJobQuery.toDetailWithResult`(`:69-76`)에 BACKTEST → `resultRef.type="BACKTEST"` 분기
- `PublicId.Prefix.BACKTEST`(`bt_`) 최초 사용처 배선

### 8. 내부 엔드포인트

- **BT-01** — `InternalSimulationJobController`가 흡수한다. `jobType=BACKTEST`로 접수한다
- **BT-02** — `InternalBacktestController` 신규. `@Profile("api")`, `GET /internal/backtests/{backtestId}`. `InternalSimulationResultController` 패턴을 따른다
- `SUCCEEDED` 결과만 `200`. 그 외 상태·실패 원인은 JOB-01에서 조회한다

### 9. `ErrorCode` 3개 (simulation)

| 코드 | HTTP | 대응 선례 |
|---|---|---|
| `INSUFFICIENT_DATA_PERIOD` | 422 | — |
| `BACKTEST_NOT_FOUND` | 404 | `OPTIMIZATION_NOT_FOUND` |
| `BACKTEST_NOT_COMPLETED` | 409 | `OPTIMIZATION_NOT_FINISHED` |

BT-01·BT-02가 내부 Controller이므로 **simulation에만** 넣는다.
`SIMULATION_INTAKE_UNAVAILABLE`(503)은 Gateway가 주체이고 이미 있다.

### 10. `V19` Migration

### 11. 골든 정답 (Fixture)

- `infra/seed/1.0.0/golden/`에 백테스트 정답 파일을 **새로 추가**한다. 기존 7개 파일을 수정하지 않는다
- **`seedVersion`은 `1.0.0`을 유지한다.** `"1.0.0"`이 financial-service 테스트 6곳 이상에 리터럴로 박혀 있어 올리면 전부 깨진다. 기존 정답을 하나도 안 고치므로 동결 규칙도 어기지 않는다
- `manifest.json` `files[]`에 4필드 엔트리(`path`/`scope`/`sha256`/`bytes`)를 추가한다. `scope`는 `golden/` 접두어로 자동 판정된다
- **`infra/seed/tools/generate_seed.py`도 함께 고친다** — 안 고치면 `--verify`의 재생성 바이트 동일성 검사가 깨져 드리프트 CI가 빨개진다
- **정답은 Engine 출력에서 복사하지 않는다.** `infra/seed/hand-check/1.0.0.md`에 수작업 계산 근거를 남긴다 (NFR-002)

---

## 제외 범위

- **`BUSINESS_HISTORY` 데이터셋** — 과거 실적 공급자 BE-020이 코드 0줄이다. `400 VALIDATION_ERROR`로 거부한다. **요구사항을 축소한 것이 아니라 선행 부재로 실행 시점을 미룬 것이며, 재개 조건은 BE-020의 병합이다.**
- **매출·비용 MAE/WAPE** — `OQ-031`·`OQ-036` `OPEN`. `null` + 구조화된 사유로 반환한다. OQ 해소 후 실제 값으로 채운다.
- **Gateway 공개 노출과 JOB-01~04 라우팅 확장** — 별도 범위다. 현재 JOB-01·JOB-03은 Financial IMPORT 전용이고 JOB-02·JOB-04는 Gateway에 없다. Gateway 공개 Job DTO의 `JobType` enum이 `IMPORT` 하나뿐이라 `BACKTEST` 직렬화가 불가능한 것도 그 범위에서 푼다.
- **`evaluationBaseMonth`를 `2026-06` 외의 값으로 받는 것** — Fixture가 12개월을 완주하는 유일한 후보다. 다른 값은 `400`.
- **예측 품질 개선·모델 고도화** — 이번은 파이프라인 검증이다 (FR-BT-008).
- **프론트 백테스트 화면** — FE 범위이며 표시할 화면이 아직 정해지지 않았다.
- **기존 Fixture 파일 수정과 `seedVersion` 상향** — INF-003 동결 범위다.

---

## 핵심 설계

### 1. 트랜잭션 경계와 저장 순서

`backtest_run.simulation_run_id`가 NOT NULL FK(`V1:583`)라 **`simulation_run` → `backtest_run` → `backtest_timeline`** 순서로 같은 트랜잭션에 넣는다.

`runOptimization`의 저장 블록(`:621-645`)이 가장 가까운 본보기다.

```
tx.execute(s -> {
    simulationRuns.save(...)          // twin_version_id·scenario_version_id는 §2
    backtestRuns.save(...)
    backtestTimelines.saveAll(...)    // 3행
    jobs.updateProgress(..., SAVING, RESULT, 1, 1, completedAt)
    if (jobs.completeSuccess(...) == 0) { s.setRollbackOnly(); return false; }
    return true;
});
```

접수 측 멱등성·Outbox는 **기존 경로를 그대로 쓴다.** 새 멱등성 규칙을 만들지 않는다 (FR-JOB-006).

### 2. 시나리오·Twin 컬럼 — nullable + CHECK

백테스트에는 시나리오가 없고, SEED 백테스트는 Financial Twin을 거치지 않는다.
그런데 `simulation_job.scenario_public_id`·`scenario_version_no`(`V4:47-48`)와
`simulation_run.twin_version_id`(`V1:176`)가 NOT NULL이다.

**센티널(`'scn_LEGACY'`/`0`)을 쓰지 않는다.** 존재하지 않는 "시나리오 버전 0번", "Twin 버전 0번"이
DB에 진짜 있는 것처럼 남아 나중에 조인·집계에서 걸린다.

`V1:503`의 `simulation_job_reevaluation_basis_ck`가 **같은 모양의 선례**다.

```sql
-- V19
ALTER TABLE simulation.simulation_job
    ALTER COLUMN scenario_public_id  DROP NOT NULL,
    ALTER COLUMN scenario_version_no DROP NOT NULL;
ALTER TABLE simulation.simulation_job
    ADD CONSTRAINT simulation_job_scenario_basis_ck
    CHECK (job_type = 'BACKTEST'
           OR (scenario_public_id IS NOT NULL AND scenario_version_no IS NOT NULL));

ALTER TABLE simulation.simulation_run
    ALTER COLUMN twin_version_id DROP NOT NULL;
ALTER TABLE simulation.simulation_run
    ADD CONSTRAINT simulation_run_twin_basis_ck
    CHECK (run_type = 'BACKTEST' OR twin_version_id IS NOT NULL);
```

`twin_version_id`는 **물리 FK가 아니라 논리 FK**다 (`V1:865` COMMENT — cross-schema라 제약이 없다).
nullable로 내려도 참조 무결성 문제가 없다.

**CHECK가 있으므로 "SIMULATION인데 시나리오가 없는 행"은 여전히 막힌다. 안전이 내려가지 않는다.**

### 3. 정산 절단 키 — 입금 예정일

`settlements.json`을 2026-05-31로 자를 때 `expectedSettlementDate`(입금 시점)와
`salesPeriodEnd`(매출 발생 시점)가 경계에서 3~5일 차이 난다. **입금 예정일로 자른다.**

- 백테스트가 채점하는 것은 **현금흐름**이다. 지표가 순현금흐름·종료 잔액이다.
- `BR-001`("POS 매출은 현금 유입이 아니다")·`BR-003`("실제 입금이 잔액 계산의 기준")이 이 방향을 지시한다.
- `salesPeriodEnd`로 자르면 **"매출은 5월, 입금은 6월 3일"인 건이 학습에 들어간다.** 그 입금액을 미리 아는 셈이라 **그 자체가 누수**다. 완료 기준을 스스로 어긴다.
- 기존 선례도 같다 — `financial-service`의 `GoldenFixtureTest:380`이 `expectedSettlementDate` 기준으로 자른다.

### 4. 누수 탐지는 전용 실패 코드를 쓴다

`JobFailure`의 메시지는 **사용자 화면에 그대로 나간다**(클래스 주석 `:9`).
기존 `ENGINE_EXECUTION_FAILED`의 문구는 "계산 중 오류가 발생했습니다. 조건을 확인해 주세요."인데,
누수는 **사용자가 조건을 고쳐 해결할 수 있는 것이 아니라 개발자가 고쳐야 하는 결함**이다.

그리고 누수 차단은 완료 기준이라 테스트가 **"정확히 이 실패로 끝났다"**를 단언할 수 있어야 한다.
다른 원인의 실패와 뭉치면 그 단언이 무의미해진다.

```java
FUTURE_DATA_LEAKAGE_DETECTED(false, "검증 구간 데이터가 학습 입력에 섞였습니다. 관리자에게 문의해 주세요."),
```

`retryable = false` — 재시도해도 결과가 같다.

### 5. Twin을 거치지 않고 입력을 조립한다

`TwinSnapshotPort.fetchProjectionInputs(...)`를 부르지 않는다. 이유는 두 가지다.

1. **FIN-I01 서버 구현이 없다.** `financial-service`의 `twin/` 패키지가 `.gitkeep`뿐이라 호출할 상대가 없다.
2. 골든 Twin(`financial-twin.json`)은 `asOfDate=2026-08-31`·`baseDate=2026-09-01`이고 `entries[232]`가 **전부 2026-09-01 이후**다. 학습·검증 구간(2025-09~2026-08)에 기여하는 값이 0이며, 그대로 쓰면 **구성상 검증 구간 안쪽을 보게 된다.**

**`SimulationEngine.runMonthly`도 부르지 않는다** (2026-09-16 리뷰 정정 — 이 Spec은 아직
Merge 전이므로 SDD §16에 따라 여기서 고친다).

최초 설계는 "축적 로직을 다시 만들지 않으려면 엔진을 재사용한다"였다. 그러나 엔진의 입력인
`MonthlyProjectionInput`은 **12개월 전망** 계약이고, 생성자가
`coverageThrough >= baseMonth.plusMonths(11).atEndOfMonth()`를 강제한다(`:106-111`). 그 검증의
이유는 레코드 javadoc에 그대로 적혀 있다 — *"월별 전망 입력을 0원·추정으로 채우지 않는다
(OQ-031)"*. 학습 구간은 **9개월**이라 이 계약을 만족시킬 방법이 없고, `coverageThrough`에
검증 구간 끝(2026-08-31)을 넣어 통과시키면 **불변식이 막으려던 상황(데이터 없는 3개월을
엔진이 0원으로 계산)을 불변식을 통과한 채로 만들어낸다.** 같은 레코드에 서로 모순되는 두
정의가 공존하게 되므로 채택하지 않는다.

엔진이 이 경로에서 해주는 일은 카드·목표·최소 유지 잔액이 전부 없는 상태의
**"월별 합산 + 러닝 잔액"** 뿐이고, 그것은 §핵심 설계 6에서 검증 구간 실제값을 구할 때 이미
쓰는 것과 같은 코드다. 두 구간을 같은 방식으로 집계한다 — 값은 원 단위로 동일하며
`InternalBacktestControllerTest`의 골든 단언 12개가 그 동일성을 판정한다.

따라서 이 경로는 `MonthlyProjectionInput`을 **만들지 않으며**, `twinVersion` 센티널(`0L`)도
만들지 않는다(§핵심 설계 2와 일관). `BacktestExecutor.run`은 Engine·Clock·Repository를 인자로
받지 않고 Fixture만 받는다 — 그래서 단위 테스트가 Spring 컨텍스트 없이 돈다.

누수 검사 대상과 계산 대상은 **같은 리스트**여야 한다. `entriesUpTo(trainEnd)`가 돌려준
바로 그 리스트를 `LeakageGuard`가 검사하고 학습 집계가 소비한다 — 검사한 것과 계산한 것이
다르면 검사가 의미를 잃는다.

### 6. 실제값(actual) 오라클과 그 함정

`golden/expected-metrics.json`의 월별 실제값을 쓴다. 이 파일은 **현재 어떤 Java 테스트도 읽지 않아** 기존 단언과 충돌하지 않는다.

검증 3개월 순현금흐름: `2026-06` 1,874,500 / `2026-07` 5,957,000 / `2026-08` 1,276,000

**함정 2가지 — 반드시 처리한다.**

1. **`seed-acct-reserve`는 2026-07·08 엔트리가 없다.** 분기별 이자만 움직이는 계좌라서다. 총 잔액을 만들려면 마지막 알려진 값 `2,458,200`을 이월해야 한다. 검산: `15,549,700 + 2,458,200 = 18,007,900` = `financial-twin.json`의 `openingBalance` — **이 읽기가 의도된 것임이 확인된다.**
2. **`netCashflow`는 두 계좌 합계이고 `monthEndBalanceByAccount`는 계좌별이다.** 2026-06 main 증분은 `8,316,700 − 6,456,900 = 1,859,800`이고 `netCashflow` 1,874,500과 **14,700 차이**(reserve 분기 이자). **main 계좌 델타만으로 순현금흐름을 대조하면 안 된다.**

### 7. 진행률

`CALCULATING`에서 `unit=PERIOD`, `processedCount=0~3`, `totalCount=3` (계약 `job.md:641`).
`ProgressUnit.PERIOD`가 이미 있고 DB CHECK(`V6:28-29`)도 허용하므로 **enum·마이그레이션 추가가 없다.**
현행 SIMULATION 경로는 `0~42/42`를 쓰므로 BACKTEST만 다른 단위를 쓰게 된다.

### 8. 결정론 (NFR-001)

같은 `(seedVersion, evaluationBaseMonth, forecastRuleVersion, benchmarkVersion, engineVersion)`이면
모든 지표가 **원 단위로 같아야 한다.**

- 시스템 현재 시각에 의존하지 않는다. `evaluationBaseMonth`를 명시 주입한다
- `HashMap`·`HashSet` 순회에 의존하는 누적을 넣지 않는다
- 반올림은 **마지막 단계에서 한 번만** 한다 (중간 반올림 누적 금지)

---

## API 영향

| API | 변경 | 위치 |
|---|---|---|
| BT-01 | 신설 (내부 경로) | `InternalSimulationJobController`가 `jobType=BACKTEST`로 흡수 |
| BT-02 | 신설 (내부 경로) | `InternalBacktestController` 신규 |
| JOB-01 | 변경 없음 | 내부 조회 경로 재사용. `resultRef.type="BACKTEST"` 분기만 추가 |

`docs/api-spec/endpoints/bt.md`는 이미 1차 구현 범위 주석까지 반영돼 있다 — **추가 수정이 필요 없다.**
공개 경로(`/api/v1/businesses/.../backtests`)는 Gateway 프록시 신설 전까지 서빙되지 않는다.

**`ErrorCode` 신규 3개** — `INSUFFICIENT_DATA_PERIOD`(422) · `BACKTEST_NOT_FOUND`(404) · `BACKTEST_NOT_COMPLETED`(409).
`docs/api-spec/common.md` §8 공통 표에도 같은 행을 추가한다.

---

## DB 영향

**`V19` 하나를 추가한다.** V18이 최신이다.

### 1. `backtest_run` 컬럼 추가

기존 컬럼으로 커버되는 것: `dataset_type`·`data_version`(seedVersion 재사용)·`train/validation_start/end_at`·
`net_cash_flow_mae/wape`·`balance_mae`·`sales_*`·`expense_*`·`feature/model/assumption_version`·`status`·`public_id`.

BT-02 응답을 채우려면 부족한 것:

| 컬럼 | 타입 | 담는 것 |
|---|---|---|
| `evaluation_base_month` | DATE | 검증 첫 월(해당 월 1일) |
| `sample_count` | INT | 표본 수 |
| `evaluation_method` | JSONB | `{type:"HOLDOUT", trainMonths:9, testMonths:3, futureLeakageCutoff:"2026-05-31"}` |
| `metrics_by_horizon` | JSONB | 예측 거리 1·2·3개월별 지표 |
| `benchmarks` | JSONB | PRIMARY·SECONDARY 각각의 method와 지표 |
| `versions` | JSONB | `inputSchemaVersion`·`forecastRuleVersion`·`benchmarkVersion` |
| `limitations` | JSONB | 구조화 배열 (기존 `metric_limitation VARCHAR(500)` 1칸으로는 지표 4개분을 담을 수 없다) |
| `wape_unavailable_reasons` | JSONB | 지표별 `{code, message}` |

`V15~V17`이 `optimization_run`에 JSONB를 덧붙인 것과 같은 패턴이다.

**`backtest_timeline`은 손대지 않는다.** BT-02의 `monthly[]`를 이미 완전히 커버한다.

### 2. NOT NULL 완화 + CHECK

§핵심 설계 2의 DDL. `simulation_job` 2컬럼, `simulation_run` 1컬럼.

### 3. COMMENT 정정 3건

| 대상 | 현재 | 정정 |
|---|---|---|
| `backtest_run.dataset_type` (`V1:971`) | `GOLDEN / SEED / USER` | `BUSINESS_HISTORY / SEED` |
| `backtest_run.status` (`V1:989`) | `QUEUED / RUNNING / SUCCEEDED / FAILED` | `CANCELLED` 추가 (CLAUDE.md §14) |
| `simulation_run.run_type` (`V18`) | `SIMULATION / OPTIMIZATION / REEVALUATION` | `BACKTEST` 추가 |
| `simulation_job.operation_scope` (`V3`) | 3값 | 4값 |

**CHECK 제약을 값 도메인에 추가하지 않는다** — `V18`이 OQ-046 결정으로 같은 판단을 했고, 쓰기 경로가 하나라 코드로 이미 고정된다.

---

## Event 영향

**없음.** `docs/event-contract.md:290`(2026-09-09 승인)이 이미 정한 대로 따른다.

- Topic 추가 없음 — `SIMULATION_JOB_REQUESTED` 재사용
- payload 구조 불변 — Envelope `schemaVersion` 유지
- 계산 입력·데이터셋·평가 기준 월은 **영속 Job에서 읽는다.** payload에 싣지 않는다
- 배포 순서: Consumer가 `BACKTEST`를 먼저 인식하도록 배포한 뒤 Producer 활성화 — **Consumer가 `jobType`을 아예 안 보므로 이미 만족된 상태다**

---

## 예외 상황

| 상황 | 처리 |
|---|---|
| 12개월 미만 데이터 | `422 INSUFFICIENT_DATA_PERIOD`. **Job·Outbox를 만들지 않는다.** `details`에 보유 개월 수 |
| `datasetType=BUSINESS_HISTORY` | `400 VALIDATION_ERROR` (1차 구현 범위 밖) |
| `evaluationBaseMonth ≠ 2026-06` | `400 VALIDATION_ERROR` |
| `datasetType=SEED`인데 `seedVersion` 누락 | `400 VALIDATION_ERROR` |
| `trainMonths`·`testMonths`·`baseDate` 전송 | `400 VALIDATION_ERROR` — 서버 고정 계약이라 Request로 받지 않는다 |
| 접수 commit 미확인 | `503 SIMULATION_INTAKE_UNAVAILABLE` (Gateway 주체). 같은 키·본문으로 재요청 |
| 같은 키·다른 본문 | `409 IDEMPOTENCY_KEY_REUSED`. 새 Job 없음 |
| 키가 다른 실행 중 동일 본문 | 기존 canonical Job에 수렴, `200`, `reused=true` |
| 학습 입력에 검증 구간 값 유입 | **실행 실패** — `FUTURE_DATA_LEAKAGE_DETECTED`, `retryable=false` |
| WAPE 분모 0 | 값 `null` + `{"code":"ZERO_ACTUAL_DENOMINATOR"}`. **0으로 대체하지 않는다** |
| 매출·비용 지표 요청 | `null` + 구조화된 사유 (`OQ-031`·`OQ-036`). 지어내지 않는다 |
| BT-02를 `SUCCEEDED` 아닌 상태로 조회 | `409 BACKTEST_NOT_COMPLETED`. 상태·실패 원인은 JOB-01에서 |
| 없는 `backtestId`·타 사업장 | `404 BACKTEST_NOT_FOUND` (`403` 아님 — 존재 여부를 알려주지 않는다) |
| `simulation_run`에 BACKTEST 행이 생겨 SIM-02가 잡음 | SIM-02 조회가 `result_type`을 필터하는지 확인하고, 안 하면 **이 Spec에서 필터를 추가한다** |
| Testcontainer 기동 불가 | 통합 테스트를 실행할 수 없다. **완료로 보고하지 않는다** (CLAUDE.md §10) |

---

## 테스트 기준

**정상 흐름 — 접수**

- `datasetType=SEED`·`seedVersion=1.0.0`·`evaluationBaseMonth=2026-06` → `202`, `type=BACKTEST`, `status=QUEUED`, `twinVersion` 포함
- 시나리오 없이 접수돼도 `simulation_job` 행이 생긴다 (`scenario_public_id`·`scenario_version_no`가 `NULL`)
- `operationScope=BACKTEST`가 서버에서 파생된다. 클라이언트 값을 신뢰하지 않는다
- Outbox에 `SIMULATION_JOB_REQUESTED` 1건, `jobType=BACKTEST`

**정상 흐름 — 실행**

- 학습 구간이 `2025-09-01~2026-05-31`, 검증 구간이 `2026-06-01~2026-08-31`로 생성된다
- `backtest_timeline` **3행**(2026-06·07·08)이 저장된다
- 각 행의 `actual_net_cash_flow`가 `expected-metrics.json`의 값과 일치 (1,874,500 / 5,957,000 / 1,276,000)
- `balance_difference = actual_closing_balance − predicted_closing_balance` (부호 확인)
- 진행률이 `unit=PERIOD`, `0→3`, `totalCount=3`으로 갱신된다
- `simulation_run.result_type='BACKTEST'`, `run_type='BACKTEST'`, `twin_version_id IS NULL`
- JOB-01이 `resultRef.type="BACKTEST"`를 반환한다

**정상 흐름 — 지표**

- 순현금흐름 MAE가 **수작업 정답과 원 단위 일치** (Engine 출력 복사 금지, NFR-002)
- WAPE가 소수 6자리
- MAE 반올림이 **마지막 단계에서 한 번만** 일어난다 (중간 반올림 누적 시 값이 달라짐을 확인)
- 예측 거리 1·2·3개월별 지표가 각각 나온다
- 벤치마크 2종이 **예측 규칙과 같은 기간·같은 실제값**을 쓴다
- 매출·비용 지표가 `null`이고 사유가 실린다

**결정론 (NFR-001)**

- 같은 버전 묶음으로 20회 반복 → 모든 지표가 원 단위로 동일
- 시스템 날짜를 바꿔도 결과가 같다

**누수 차단 (FR-BT-004)**

- 학습 입력에 2026-06-01 이후 값이 하나도 없다
- 정산이 **입금 예정일** 기준으로 잘린다 — `expectedSettlementDate=2026-06-03`인 5월 매출 건이 학습에 **없다**
- 검증 구간 값을 학습 입력에 강제로 섞으면 → `FUTURE_DATA_LEAKAGE_DETECTED`로 실행 실패
- 검증 구간 실제값을 바꿔도 **예측값이 변하지 않는다** (학습 불변)

**멱등성 (FR-JOB-006)**

- 같은 키·같은 본문 → 같은 `jobId`, `200`, `reused=true`
- 같은 키·다른 본문 → `409 IDEMPOTENCY_KEY_REUSED`, 새 Job 없음
- 다른 키·실행 중 동일 본문 → 기존 Job에 수렴
- 같은 이벤트가 두 번 전달돼도 실행은 1회

**실패 흐름**

- 12개월 미만 → `422 INSUFFICIENT_DATA_PERIOD`, **Job·Outbox 행이 생기지 않음을 DB로 확인**
- `BUSINESS_HISTORY` → `400`
- `evaluationBaseMonth=2026-07` → `400`
- BT-02를 `RUNNING` 상태로 조회 → `409 BACKTEST_NOT_COMPLETED`
- 타 사업장 `backtestId` → `404` (`403` 아님)

**Edge Case**

- 검증 구간 휴무일(매주 월요일 + 2026-08-15)이 영업일 수에서 제외된다
- `seed-acct-reserve`의 2026-07·08 잔액이 마지막 값 이월로 채워진다
- 순현금흐름과 계좌별 잔액 증분의 14,700원 차이(분기 이자)를 혼동하지 않는다
- 2월(윤년 아님)·연말 경계

**DB 제약**

- `job_type='SIMULATION'`인데 `scenario_public_id`가 `NULL`이면 CHECK 위반으로 INSERT 실패
- `run_type='SIMULATION'`인데 `twin_version_id`가 `NULL`이면 CHECK 위반

**실행 명령** (Java 21 · Docker 필요)

```sh
./gradlew :simulation-service:test
./gradlew :simulation-service:test --tests "*Backtest*"
./gradlew :financial-service:test          # seedVersion 1.0.0 리터럴이 안 깨지는지
python infra/seed/tools/generate_seed.py --verify
```

---

## 완료 판정

- 위 단언이 전부 통과하고 **실행 결과를 기록한다** — "아마 된다"는 완료가 아니다 (CLAUDE.md §10)
- 동일 버전 묶음의 반복 실행 결과가 **원 단위까지 같다**
- **미래 데이터 누수 차단 검증이 통과한다**
- 기대 오차 지표가 **Engine 출력 복사가 아닌 수작업 정답**과 대조된다 (NFR-002). 계산 근거가 `hand-check/1.0.0.md`에 남는다
- BT-01·BT-02와 JOB-01에서 접수·진행·성공 결과가 일치한다
- 데이터 범위·평가 방식·표본 수·예측 거리·기준 방법·구조화된 한계를 BT-02에서 확인할 수 있다
- **고정 정확도 퍼센트를 완료 조건으로 쓰지 않는다** (FR-BT-008·BR-023)
- `generate_seed.py --verify`가 통과한다
- `financial-service` 테스트가 `seedVersion` 때문에 깨지지 않는다
- 제외한 항목과 재개 조건이 본문에 남아 있다
- `@Disabled`·skip이 0개다

---

## 팀 확인이 필요한 항목

구현 전에 확인한다. 임의로 결정하지 않는다 (CLAUDE.md §1).

| # | 항목 | 이 Spec의 제안 | 확인 대상 |
|---|---|---|---|
| 1 | **예측 규칙 `recent-3m-businessday-v1`의 설계** — 코드베이스에 전례가 없어 처음부터 만든다. 9개월로는 계절성을 추정할 수 없어 최근 수준 + 영업일 보정만 쓴다 | 이번 범위는 파이프라인 검증이며 벤치마크 대비 우위를 목표로 하지 않는다 (FR-BT-008) | 팀 |
| 2 | `simulation_job`·`simulation_run` NOT NULL 완화 | 센티널 대신 nullable + CHECK. `V1:503` 선례와 같은 모양이고 안전이 내려가지 않는다 | 팀 (공용 스키마) |
| 3 | `evaluationBaseMonth=2026-06` 고정 | Fixture가 12개월을 완주하는 유일한 후보다. **`OQ-021`의 운영 기준월 정책을 대신 확정하지 않는다** — SEED 실행에 한정한 범위 결정이다 | 팀 |
| 4 | BT-02의 매출·비용 지표를 `null`로 반환 | 예측(`predicted*`)은 생산자가 없다(`OQ-031`·`OQ-036`). 실제(`actual*`)는 집계 방식이 정해지지 않았다(`OQ-053`, 2026-09-16 재분류 — FR-BT-005/006이 요구하는 값인데 근거를 예측 부재와 혼동해 함께 비웠던 것을 바로잡았다). 0으로 채우면 BR-013 위반이다 | 박재명 · 김민서 |
| 5 | `infra/seed/`에 골든 파일 추가 | `seedVersion`을 올리지 않는다. 기존 정답을 하나도 고치지 않으므로 동결 규칙을 어기지 않는다. 다만 이것이 `calculation-notes.md`의 "Fixture 수정 시 seedVersion 상향" 규칙과 어떻게 읽히는지 확인이 필요하다 | 김민서 (INF-003) |
| 6 | 같은 라운드에 QA-003도 `SimulationJobWorker`를 만진다 | 위치가 다르다(QA-003은 `:383-396`, 이 작업은 `:309` 아래). 브랜치를 QA-003 위에서 따고 병합 후 rebase한다 | — (구현 방식) |
