# BE-039 — SAVED 히스토리 요청형 최신 재평가·변화 비교

Jira: S15P21A308-288 (Sprint 3)

작성일: 2026-09-14

근거 Requirement:
- FR-SIM-019 (결과와 Dashboard의 기간 라벨은 동일 기준월에서 생성)
- FR-RES-012 (SAVED를 열거나 재계산을 요청할 때만 최신 Twin으로 재평가. 저장 당시 결과 보존 · 변화량 별도 이력 · 자동 활성화 금지)
- FR-RES-019 (결과와 Dashboard의 기간 라벨 동일 기준월)
- FR-RES-020 (히스토리에 저장 시각 · 저장 당시 요약 · 최신 재평가 요약 · 변화량 · 최종 재평가 시각)
- FR-RES-021 (ACTIVE 자동 / SAVED 요청형 분리. 실행 중 Job은 시작 Twin으로 완료)
- FR-JOB-003 (재평가 접수는 영속 Job·요청 해시·Outbox commit 후 202)
- FR-JOB-006 (동일 논리 요청은 중복 실행하지 않는다)
- NFR-004 (Twin·입력·가정·엔진 버전 추적성)
- BR-037 (Dashboard는 ACTIVE 최종 결과 / 없으면 기본 예상)
- BR-048 (SAVED는 저장 당시 결과를 보존하고 사용자가 열거나 요청할 때만 최신 결과를 별도로 생성)
- BR-016 (PREVIEW 결과는 저장·비교·알림 판정에 사용하지 않는다)
- BR-020 (장기 Job은 시작 시점 Twin 버전으로 완료)

관련 API:
- RES-04 (SAVED 시나리오 최신 재평가 — 접수·재사용 계약)
- SCN-01 · SCN-03 (이 Spec이 만든 값을 읽는 소비자. Controller는 제외 범위)
- JOB-01 (Job 상태·resultRef 조회)
- INF-004 (Simulation 내부 Job 접수 계약)

관련 Event:
- SIMULATION_JOB_REQUESTED (기존 접수 경로가 이미 발행한다. 이 Spec은 발행 조건·payload를 바꾸지 않는다)

이전 Spec:
- docs/specs/2026-09-09-durable-simulation-job-acceptance.md (접수·멱등성 골격)
- docs/specs/2026-09-09-inf-004-simulation-job-worker-execution.md (워커 실행 골격)
- docs/specs/2026-09-10-simulation-result-persistence.md (Run/Result 저장 — "재평가 트리거는 BE-039·BE-041"로 명시적으로 제외했다)
- docs/specs/2026-09-14-be033-auto-placement-candidate-search.md (OPTIMIZATION 분기 — 이번 REEVALUATION 분기의 구현 템플릿)
- docs/specs/2026-09-14-scenario-lifecycle-be043.md (SAVED_SNAPSHOT 평가 행을 쓰는 저장 경로)

요구사항과 차이:
- OQ-019 `PARTIALLY RESOLVED` — 접수 경로·트리거 분리는 해소됐고 워커 실행 경로만 남았다. 이 Spec이 그 남은 부분이다.
- OQ-047 `RESOLVED` — 변화량 2지표 확정 · `minimumMonthEndBalance` 개명 · 완료 Job 재사용 구현 · SCN-01/03 Controller 범위 밖 · `finalResult()` 완화. 이 Spec은 그 결정을 그대로 따른다.
- **OQ-047이 잡지 못한 조건 1건** — `JdbcScenarioLifecycleRepository.finalResult(...)`는 `result_type` 외에 `u.twin_version_id = v.base_twin_version_id` 조인도 걸고 있다. 더 최신 Twin으로 돈 `REEVALUATED` 행은 `result_type` 조건만 풀어도 여전히 0건이므로, OQ-047 ⑤의 결정을 실제로 성립시키려면 이 조인도 함께 다뤄야 한다. §핵심 설계 7에서 처리한다. **요구사항 변경이 아니라 결정을 성립시키는 구현 조건이다.**
- 공개 `RES-04` HTTP 라우트가 코드에 없다 (`grep -rn "reevaluate" backend/` → 0건). `res.md`의 담당자는 박재명 팀장이고 `SCENARIO_NOT_SAVED` ErrorCode도 아직 없다 → 제외 범위. 이 Spec은 Simulation 내부 접수(INF-004)까지만 책임진다.

API 변경 여부:
- 있음 — INF-004 내부 접수 응답에 `resultRef` 추가, 요청에 `trigger` 추가. 공개 RES-04의 HTTP 계약은 `res.md`가 이미 규정한 것을 구현만 한다 (계약 문구 변경 없음).

Event Contract 변경 여부:
- 없음

## 목표

SAVED 계획을 사용자가 히스토리에서 열거나(`USER_OPENED`) 재계산을 요청하면(`USER_REQUESTED`),
최신 Twin으로 같은 Engine을 다시 돌려 **저장 당시 결과를 건드리지 않고** 별도의 `REEVALUATED`
결과와 변화량을 만든다. 같은 기준의 재요청은 계산을 반복하지 않고 완료 결과를 재사용한다.

이 Spec은 **값을 만들어 저장하는 데까지**다. 화면에 내보내는 것은 SCN-01·SCN-03 소관이다.

## 구현 범위

1. **워커 `REEVALUATION` 분기 개방.** `SimulationJobWorker.run()`이 `REEVALUATION`을
   `ENGINE_EXECUTION_FAILED(retryable=false)`로 막는 방어 분기를 걷어내고 `SIMULATION`과 같은
   `PREPARING → CALCULATING → SAVING` 경로를 타게 한다. **Engine 계산부(일별 30일 + 월별 12개월,
   Baseline 비교, 목표·안전마진, 원인 기여도)는 한 줄도 새로 만들지 않는다** — 재평가는 같은
   Engine을 최신 Twin으로 다시 돌리는 것이다.
2. **`result_type='REEVALUATED'` Run/Result 저장.** `SimulationRun.completed(...)`가 항상
   `"FINAL"`을 박는 것을 Job의 `jobType`에서 결정하도록 바꾼다
   (`REEVALUATION` → `REEVALUATED`, 그 외 → `FINAL`).
3. **`scenario_evaluation`에 `evaluation_type='LATEST_REEVALUATION'` 행 INSERT.**
   `previous_evaluation_id` · `latest_twin_version_id` · `delta_summary` 세 컬럼을 함께 채운다
   (V1에 이미 있으나 현재 INSERT 목록에 없어 항상 `NULL`이다).
4. **`is_stale` 실판정.** 새 `LATEST_REEVALUATION` 행은 `is_stale=false`로, 같은
   `scenario_version_id`의 `SAVED_SNAPSHOT` 행은 재평가 Twin과 다르면 `is_stale=true`로 갱신한다.
5. **변화량 2지표 계산** (OQ-047 ①) — `delta_summary` JSONB에 저장한다.

   | 필드 | 뜻 |
   |---|---|
   | `minimumMonthEndBalanceDelta` | 12개월 최저 월말 잔액의 차이(원 정수). 최신 − 저장 당시. 음수면 줄었다 |
   | `cashGapChange` | `NONE` / `APPEARED` / `RESOLVED` / `MOVED` |

6. **완료 Job·결과 재사용을 접수 전에 조회** (OQ-047 ③). `jobType=REEVALUATION`이면 새 Job을
   만들기 전에 `simulation_job_reevaluation_basis_uq`와 같은 키
   `(business_id, scenario_version_id, twin_version_no, engine_version)`로 **상태 무관** 조회해
   기존 Job을 반환한다.
7. **내부 접수 응답에 `resultRef` 추가.** 재사용된 Job이 `SUCCEEDED`면
   `{type:"SIMULATION_RESULT", id:<result publicId>}`를, 그 외에는 `null`을 반환한다.
   `SimulationJobQuery`가 이미 쓰는 조회를 재사용한다.
8. **`trigger` 전달.** INF-004 접수 요청에 `trigger`(`USER_OPENED` / `USER_REQUESTED`)를 받아
   `simulation_job.trigger_type`에 저장한다. 현재 `SimulationJob.queued(...)`가
   `"USER_REQUESTED"`를 하드코딩하는데, `SimulationJobRepository.findNextQueued`의 우선순위
   `CASE`가 이미 `USER_OPENED`(2)를 기대하고 있다.
9. **`finalResult()`의 `FINAL` 전용 조건 완화** (OQ-047 ⑤). `FINAL`·`REEVALUATED` 둘 다 허용하고
   `PREVIEW` 거부는 유지한다(`BR-016`). §핵심 설계 7의 Twin 조인 조건을 함께 다룬다.
10. **tripwire 테스트 교체.** `SimulationJobWorkerTest.reevaluationNotYetSupported()`는 의도된
    tripwire다(테스트 주석이 이미 밝혔다). 실제 실행·저장 검증으로 바꾼다.

## 제외 범위

- **SCN-01 · SCN-03 Controller와 응답 조립** — BE-038·BE-043 소유 (박재명 팀장, OQ-047 ④).
  `ScenarioLifecycleService` 클래스 주석이 `/** BE-043 internal use cases; not a public HTTP contract. */`로
  경계를 이미 그었다. `scenario/presentation/`은 빈 디렉터리다.
- **공개 `RES-04` HTTP 라우트 · Gateway 라우팅 · `422 SCENARIO_NOT_SAVED` 판정** — 코드에 라우트도
  ErrorCode도 없고 `res.md` 담당자가 박재명 팀장이다. 이 Spec은 Simulation 내부 접수까지다.
- **시나리오 CRUD · 복제 · 삭제 · 버전 Snapshot** — BE-038.
- **시나리오 상태 전환(`DRAFT`/`SAVED`/`ACTIVE`/`ARCHIVED`)** — BE-043.
- **ACTIVE 자동 재평가 · `FINANCIAL_TWIN_UPDATED` Consumer · `SCENARIO_RISK_CHANGED` 발행** — BE-041.
- **공통 Job 상태·재시도·멱등성 골격** — BE-042. 이 Spec은 재평가 전용 재사용 조회만 얹는다.
- **재평가 이력 목록 조회 API** — MVP 제외 (OQ-046 계승, OQ-047이 확정). 최신 1건으로 충분하다.
- **SAVED 전체 순회 Scheduler** — MVP 제외 (`FR-RES-021`).
- **알림 발행** — BE-041·BE-045.
- **프론트 연결** — FE-015 · FE-020. 어댑터(`SavedPlanReevaluation`)는 이미 `REEVALUATED`·`stale`·`latest`를 기대한다.
- **DB Migration** — 없음. 필요한 컬럼·인덱스가 V1 · V8 · V9에 모두 있다.

## 핵심 설계

**1. Engine은 재사용하고 분기만 연다 (CLAUDE.md §8, ponytail).**
`REEVALUATION`은 `SIMULATION`과 계산이 같다. 새 Executor·새 서비스·새 인터페이스를 만들지 않고
`run()`의 방어 분기를 `SIMULATION`·`REEVALUATION` 둘 다 통과시킨 뒤, **저장 시점에서만** 갈린다
(`result_type` 결정 + 평가 행 INSERT). OPTIMIZATION처럼 별도 메서드로 빼지 않는 이유는 계산이
같기 때문이다 — `runOptimization(...)`은 계산 자체가 달라서 나뉘었다.

**2. 저장 트랜잭션 경계 — 하나다.**
`simulation_run` INSERT → `simulation_result` INSERT → `simulation_timeline` 54행 batch →
`scenario_evaluation` 갱신(기존 `is_current=false`) → `LATEST_REEVALUATION` INSERT →
`SAVED_SNAPSHOT.is_stale` 갱신 → `jobs.completeSuccess(...)`가 **모두 같은 트랜잭션**이다.
`completeSuccess`가 0을 반환하면(취소 확정·lease 상실) 전체를 롤백한다 — 기존 SIMULATION 경로의
규칙을 그대로 따르며, 평가 행만 남는 상태를 만들지 않는다.

**3. `BR-048` 불변성은 애플리케이션이 지킨다.**
DB 트리거를 추가하지 않는다 (`prototype-v6.md:144`가 이미 그렇게 규정했고 OQ-047이 확인했다).
구체적으로:

- 저장 당시의 `simulation_run` · `simulation_result` · `simulation_timeline` 행을 **UPDATE하지 않는다.**
  재평가는 오직 INSERT다.
- `SAVED_SNAPSHOT` 평가 행에 대한 유일한 쓰기는 `is_current` · `is_stale` **두 플래그**다.
  결과 포인터(`simulation_run_id` · `simulation_result_id` · `twin_version_id`)는 건드리지 않는다.
  이 둘은 "저장 당시 결과"가 아니라 "지금 어느 것이 최신인가"를 가리키는 파생 플래그다.
- `activate()`가 쓰는 `savedResultId(...)`는 `evaluation_type='SAVED_SNAPSHOT'`과
  `ORDER BY created_at LIMIT 1`로 조회하므로 `is_current` 플래그 변경에 영향받지 않는다. 확인했다.

**4. 변화량 판정 규칙.**
기준은 같은 `scenario_version_id`의 `SAVED_SNAPSHOT` 행이 가리키는 `simulation_result`다.

- `minimumMonthEndBalanceDelta = 최신.minimum_month_end_balance − 저장당시.minimum_month_end_balance`
  (원 단위 정수. 부동소수점 금지)
- `cashGapChange` — `first_cash_gap_month` 비교

  | 저장 당시 | 최신 | 결과 |
  |---|---|---|
  | `NULL` | `NULL` | `NONE` |
  | `NULL` | 값 | `APPEARED` |
  | 값 | `NULL` | `RESOLVED` |
  | 값 | 같은 값 | `NONE` |
  | 값 | 다른 값 | `MOVED` |

`minimumMonthEndBalance`는 `SIM-02 monthlyRisk.minimumMonthEndBalance`와 **같은 값·같은 해상도**다
(V8 `minimum_month_end_balance` COMMENT). 일별 축 `dailyRisk.minimumBalance`가 아니다 — OQ-035가
폐기한 이름을 새 기능이 확산시키지 않는다.

**5. 멱등성 — 키는 4개다.**
`scenarioId + scenarioVersion + twinVersion + engineVersion`. `res.md:537` · `common.md:254` ·
`V9` 부분 유니크 인덱스가 모두 4개다.

접수 순서:

1. 같은 `Idempotency-Key` → 기존 canonical Job (`reused=true`) — 기존 경로 유지
2. 다른 키 · 같은 `requestHash`의 `QUEUED`/`RUNNING` → 기존 Job에 키를 매핑 — 기존 경로 유지
3. **(신설)** `jobType=REEVALUATION`이면 basis 4키로 **상태 무관** 조회 → 있으면 그 Job 반환
4. 없으면 신규 접수

3단계는 `simulation_job_reevaluation_basis_uq`가 `job_type='REEVALUATION'`에 대해 상태와 무관하게
유일성을 강제하므로 **최대 1건**이다. 조회 결과가 곧 canonical Job이다.

**6. 동시 경합.**
현재 `resolveExisting(...)`은 키·`requestHash`(`QUEUED`/`RUNNING`)만 본다. basis 인덱스 위반으로
`DataIntegrityViolationException`이 났을 때 이 경로가 해석하지 못하면 접수가 그대로 실패한다.
따라서 `resolveExisting(...)`에도 **REEVALUATION basis 조회를 같은 순서로 얹는다.**
`trigger`는 `requestHash`에 넣지 않는다 — `USER_OPENED`와 `USER_REQUESTED`는 같은 계산이므로
하나의 Job으로 수렴해야 한다.

**7. `finalResult()` 완화 — 조건 두 개를 함께 본다.**
현재 쿼리는 `result_type='FINAL'` 외에 `u.twin_version_id = v.base_twin_version_id`도 건다.
재평가는 정의상 **다른(더 최신) Twin**으로 돌기 때문에, `result_type` 조건만 풀면 `REEVALUATED`
행은 여전히 0건이고 OQ-047 ⑤의 결정이 성립하지 않는다.

판정: **Twin 동일성 검사를 `FINAL`에만 적용한다.** `FINAL`은 지금처럼 시나리오 버전의 기준 Twin과
같아야 하고(저장 시점 무결성), `REEVALUATED`는 그 검사를 받지 않는다. `PREVIEW` 거부(`BR-016`) ·
사업장·매장 소유 검증 · `SUCCEEDED` 검증은 **전부 그대로 유지한다.**

**8. 재사용은 Outbox를 다시 발행하지 않는다.**
`appendJobRequestedEvent(...)`는 신규 Job 생성 경로에만 있다. 재사용 응답은 이벤트를 만들지
않는다 — `FR-JOB-006`의 "Job과 최초 Outbox는 하나다".

**9. `BR-020` — Twin은 접수 시점에 고정된다.**
워커는 `job.getTwinVersionNo()`로 Twin을 받는다. 실행 중 Twin이 갱신돼도 시작 버전으로 완료한다.
`TwinSnapshotPort`가 "최신"을 요청하지 않는 것은 이 규칙 때문이며 재평가도 예외가 아니다.
`1 SimulationRun = 1 Twin Snapshot` (CLAUDE.md §6).

**10. 서비스 경계.**
전부 Simulation 내부다. `financial` 스키마를 직접 조회하지 않는다 — Twin은
`fetchProjectionInputs(...)`(FIN-I01 Internal REST)로만 받는다. 새 Topic·새 Consumer 없음.

## API 영향

| API | 변경 |
|---|---|
| `INF-004` 내부 접수 | 요청에 `trigger`(`USER_OPENED`/`USER_REQUESTED`) 추가. 응답에 `resultRef` 추가 |
| `RES-04` | **계약 변경 없음.** `res.md`가 규정한 200 재사용·`resultRef`·4키 멱등성을 구현만 한다 |
| `SCN-01` · `SCN-03` | **이 Spec은 건드리지 않는다.** 값의 생산자일 뿐이다 |
| `JOB-01` | 변경 없음. `REEVALUATION`의 `resultRef`는 이미 `SIMULATION_RESULT`로 계약돼 있다 |

## DB 영향

**Migration 없음.** 쓰는 컬럼·인덱스가 전부 존재한다.

| 대상 | 현재 | 이 Spec 이후 |
|---|---|---|
| `simulation_run.result_type` | 항상 `'FINAL'` | `REEVALUATION` Job이면 `'REEVALUATED'` |
| `scenario_evaluation.evaluation_type` | `'SAVED_SNAPSHOT'`만 INSERT | `'LATEST_REEVALUATION'` 추가 |
| `scenario_evaluation.previous_evaluation_id` | 항상 `NULL` | 직전 `SAVED_SNAPSHOT` 행의 PK |
| `scenario_evaluation.latest_twin_version_id` | 항상 `NULL` | 재평가가 실제로 쓴 Twin 내부 PK |
| `scenario_evaluation.delta_summary` | 항상 `NULL` | 변화량 2지표 JSONB |
| `scenario_evaluation.is_stale` | 리터럴 `false` | Twin 비교 판정 |
| `scenario_evaluation.is_current` | `SAVED_SNAPSHOT` INSERT 시 갱신 | 재평가 행도 같은 규칙으로 갱신 |
| `simulation_job.trigger_type` | 하드코딩 `'USER_REQUESTED'` | 요청의 `trigger` 값 |
| `simulation_job_reevaluation_basis_uq` (V9) | 조회하는 코드 없음 | 접수 전 조회에 사용 |

`delta_summary` JSONB 모양:

```json
{"minimumMonthEndBalanceDelta": -500000, "cashGapChange": "APPEARED"}
```

## Event 영향

없음. `SIMULATION_JOB_REQUESTED`의 Topic · payload · schemaVersion · Producer/Consumer 책임을
바꾸지 않는다. 발행은 기존 접수 경로의 Outbox가 신규 Job에 한해 그대로 수행한다.

## 예외 상황

| 상황 | 처리 |
|---|---|
| 대상 `scenario_version_id`에 `SAVED_SNAPSHOT` 평가 행이 없다 | `INVALID_JOB_INPUT`(retryable=false)로 Job 실패. 재시도해도 같다 |
| 저장 당시 결과의 `minimum_month_end_balance`가 `NULL`(V8 이전 행) | `minimumMonthEndBalanceDelta`는 `null`, `cashGapChange`는 정상 산출. 0으로 위조하지 않는다 |
| Twin 조회 실패 | 기존 매핑 유지 — `TwinNotFound`→`SNAPSHOT_NOT_FOUND`(false), `TwinUnavailable`→`TWIN_SERVICE_UNAVAILABLE`(true) |
| Engine이 일별 30행·월별 12행을 못 채웠다 | 기존 검증 그대로 `ENGINE_EXECUTION_FAILED`. 부분 저장 금지 |
| 저장 직전 취소 확정 또는 lease 상실 | 기존 경로 그대로 전체 롤백 후 `CANCELLED`. 평가 행도 함께 롤백된다 |
| 같은 basis의 완료 Job이 `FAILED`/`CANCELLED` | 새 Job을 만들지 않고 실제 status + `resultRef=null` 반환. 재시도는 `JOB-03`이다 (`res.md` §2.1) |
| 같은 basis 동시 접수 | 인덱스가 한쪽을 막고, 진 쪽은 `resolveExisting(...)`의 basis 조회로 canonical Job에 수렴 |
| 재평가 성공 | 시나리오 상태를 바꾸지 않는다. `SAVED`는 `SAVED`로 남는다 — 활성화는 `RES-02`뿐이다 |
| `PREVIEW` 결과를 시나리오에 붙이려는 시도 | `PREVIEW_RESULT_NOT_SAVABLE` 유지 (`BR-016`) |

## 테스트 기준

**정상 흐름**

1. `REEVALUATION` Job을 접수해 dispatch하면 `SUCCEEDED`로 끝나고
   `simulation_run.result_type='REEVALUATED'`인 행이 1건 생긴다.
2. 같은 트랜잭션에서 `scenario_evaluation`에 `evaluation_type='LATEST_REEVALUATION'` 행이 생기고
   `previous_evaluation_id` · `latest_twin_version_id` · `delta_summary`가 **`NULL`이 아니다.**
3. `delta_summary.minimumMonthEndBalanceDelta`가 `최신 − 저장 당시`와 정확히 일치한다(원 정수).
4. `cashGapChange`가 5개 조합(둘 다 없음 / 없다가 생김 / 있다가 사라짐 / 같은 달 / 다른 달)에서
   각각 `NONE` · `APPEARED` · `RESOLVED` · `NONE` · `MOVED`를 낸다.
5. 일별 30행 · 월별 12행 · timeline 54행이 `SIMULATION` 경로와 같게 저장된다.
6. `JOB-01` 조회가 `resultRef.type='SIMULATION_RESULT'`로 재평가 결과를 가리킨다.

**실패 흐름**

7. `SAVED_SNAPSHOT` 평가 행이 없는 `scenario_version_id`로 접수·실행 → `INVALID_JOB_INPUT`,
   `retryable=false`.
8. Twin 조회 5xx → `TWIN_SERVICE_UNAVAILABLE`, `retryable=true`.
9. 저장 직전 취소가 확정되면 `CANCELLED`로 끝나고 `simulation_run` · `simulation_result` ·
   `scenario_evaluation` 어느 쪽에도 행이 남지 않는다.
10. `PREVIEW` 결과 저장 시도는 여전히 `PREVIEW_RESULT_NOT_SAVABLE`이다.

**멱등성·재사용**

11. 같은 4키로 재요청 → 새 Job이 생기지 않고 `reused=true` + 같은 `jobId` +
    `resultRef`가 완료 결과를 가리킨다. **`simulation_job` 행 수가 늘지 않는다.**
12. 다른 `Idempotency-Key` · 같은 basis로 재요청 → 같은 canonical `jobId`로 수렴한다.
13. `scenarioVersion`이 증가하면 basis가 달라져 **새 Job이 생긴다** (재사용하지 않는다).
14. `twinVersion`이 달라지면 새 Job이 생긴다.
15. 같은 basis 동시 2건 접수 → 최종적으로 Job 1건, 두 요청 모두 같은 `jobId`를 받는다.
16. 재사용 응답이 Outbox 이벤트를 추가로 만들지 않는다 (`outbox` 행 수 불변).

**`BR-048` 불변성 (핵심)**

17. 재평가 성공 후 저장 당시 `simulation_result`의 모든 금액 컬럼이 재평가 이전과 **비트 단위로 같다.**
18. 저장 당시 `SAVED_SNAPSHOT` 행의 `simulation_run_id` · `simulation_result_id` ·
    `twin_version_id`가 변하지 않는다.
19. 재평가 Twin이 저장 당시 Twin과 다르면 `SAVED_SNAPSHOT.is_stale=true`, 새
    `LATEST_REEVALUATION.is_stale=false`가 된다.
20. 재평가 두 번을 연달아 돌리면 `LATEST_REEVALUATION` 행이 2건 보존되고 `is_current`는 1건만 `true`다.
21. 재평가 성공 후에도 `scenario.status`가 `SAVED`다 (`ACTIVE`로 바뀌지 않는다).
22. 재평가 후 `activate()`가 여전히 **저장 당시 결과**를 집는다 (`savedResultId(...)` 회귀 검증).

**경계·회귀**

23. `SIMULATION` Job의 `result_type`이 여전히 `'FINAL'`이다 (기존 경로 회귀 없음).
24. `finalResult(...)`가 `REEVALUATED`를 허용하되 `PREVIEW`는 여전히 거부하고, 다른 사업장·매장의
    결과는 여전히 `RESULT_NOT_FOUND`다.
25. `trigger='USER_OPENED'`와 `'USER_REQUESTED'` Job이 큐에 함께 있으면
    `findNextQueued`가 `USER_REQUESTED`를 먼저 집는다.
26. `SimulationJobWorkerTest.reevaluationNotYetSupported()`가 제거되고 그 자리를 실제 실행 검증이 대신한다.

**실행 명령**

```
./gradlew :simulation-service:test
```
