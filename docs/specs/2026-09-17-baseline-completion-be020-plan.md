# BE-020 승인 가정·기본 예상 완성 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 사용자가 실제 자료의 부족한 가정을 확인하면 새 Twin에 고정하고 Simulation 엔진으로 기본 예상을 계산하며 같은 버전의 월별 근거를 조회한다.

**Architecture:** Financial은 가정과 원천·예측 현금 일정을 원자 저장한다. Simulation은 명시적 계산 문맥이 있는 Twin 이벤트만 독립 소비하여 결과를 영속하고 Gateway가 같은 버전을 합성한다. 기존 보고서·진단에 확인 모달과 동결 월별 상세를 연결한다.

**Tech Stack:** Java 21, Spring Boot 4, JDBC/PostgreSQL/Flyway, Kafka/Outbox, React/TypeScript/Vitest, 기존 결정론적 Simulation Engine.

**Spec:** [사용자 승인 설계](2026-09-17-baseline-completion-be020.md)

## 실행 결과 — 2026-09-17

- [x] Task 1: 승인 가정·현금 일정 도메인과 계약
- [x] Task 2: Financial 원자 저장·동결 입력·FIN-I01
- [x] Task 3: Simulation 비동기 기본 예상
- [x] Task 4: Gateway 공개 저장·결과 합성
- [x] Task 5: 동결 월별 상세
- [x] Task 6: 기존 보고서·진단의 실제 API 연결
- [x] Task 7: 격리 실제 서비스·브라우저 통합 검증 및 문서 정합성
- [x] 작업별 독립 리뷰, 전체 변경 리뷰, 최종 수정 1회와 범위 한정 재검토

아래 단계별 체크리스트는 착수 당시 실행 지시를 보존한다. 실제 명령·대체 검증·미검증 범위와
12개 설계 해석은 [최종 검증 기록](../reviews/2026-09-17-baseline-completion-verification.md)이 기준이다.
로컬 변경만 완료했으며 최신 확인 Develop `baeced70` 병합·커밋·푸시·MR·배포는 하지 않았다.

## Global Constraints

- 자동 Twin 갱신과 ACTIVE 자동 재평가는 계속 기본 비활성이다.
- Financial은 자료·가정·매출/비용 전망과 현금 일정 입력을 소유한다. 잔액·위험 계산은 기존 Simulation Engine을 사용한다.
- 사용자 확인은 실제 관측 완전성을 증명하지 않는다. 실행 가능성과 관측 품질을 별도로 저장한다.
- 금액은 원 단위 정수, 비율은 정확한 십진수, 달력은 Asia/Seoul이다. 계산에 시스템 현재 시간을 숨겨 사용하지 않는다.
- 기존 V1~V18 Financial/V1~V24 Simulation migration과 과거 JSON·병합 Spec을 수정하지 않는다. 신규 migration 번호는 작성 전 origin/Develop 파일 목록을 확인한다.
- 고정 아키텍처 HTML은 수정하지 않는다. 최종 프로토타입의 기존 보고서·진단·MonthDetail 배치는 유지한다. 승인한 확인 모달만 추가한다.
- Auth가 확인한 최소 유지 잔액만 최초 요청에 고정한다. 클라이언트 입력·재시도 당시 설정으로 덮어쓰지 않는다.
- 커밋·푸시·MR·Jira·배포는 하지 않는다. 검증 외부 금융 호출, 운영/공유 DB 변경은 하지 않는다.
- 모든 편집은 apply_patch. 기존 사용자 작업·다른 worktree는 보존한다.

## 작업 경계·공통 wire

작업 폴더는 `.worktrees/be259-baseline`, 브랜치는 `feature/be-baseline-completion-S15P21A308-259`, 시작 HEAD는 `c6131bf0`이다. 각 작업은 앞 작업의 통과한 인터페이스를 소비하며 구현자 한 명씩 수행한다. 리뷰에서 변경한 인터페이스는 다음 작업 brief에 전달한다.

신규 승인 문서 `docs/api-spec/baseline-completion.md`에 아래 wire와 오류를 고정한다. 기존 REVIEW를 팀 READY로 올리지 않는다.

```text
TWIN-04 PUT /businesses/{businessId}/stores/{storeId}/twins/current/assumptions
  If-Match: <positive twin version>; Idempotency-Key: UUID
  { revenueTrend?, materialCostRate?, seasonality?, userConfirmed: true,
    baselineAssumptions: <ApprovedBaselineAssumptions> }
  200 { twinVersion, assumptions, rerunRequired:true, affectedScenarioIds:null,
        calculation: {status:NOT_REQUESTED|PENDING|RUNNING|SUCCEEDED|FAILED, retryable:boolean},
        readiness: {monthly:boolean,daily:boolean,limitations:string[]} }
  No synchronous engine execution. 409 version/idempotency conflict; 400 validation; 422 unconfirmed.
FIN-I28 PUT /internal/twin-views/current/assumptions (trusted user/business/store headers,
  expectedVersion, idempotencyKey, minimumReserveAmount added by Gateway)
FIN-I29 GET /internal/twin-views/versions/{version}/months/{month}?direction=ALL|IN|OUT&page=1&size=20
TWIN-07 GET /businesses/{businessId}/stores/{storeId}/twins/{version}/months/{month}
SIM-I06 GET /internal/baseline-results?storeId=&twinVersion=
SIM-I07 POST /internal/baseline-results/retry {storeId,twinVersion}; scoped and frozen input only
TWIN-08 POST /businesses/{businessId}/stores/{storeId}/baseline/retry {twinVersion}
  200 {status:NOT_REQUESTED|PENDING|RUNNING|SUCCEEDED|FAILED,retryable:boolean}
  Scope/version validated against private SIM-I07 before exposing status; read actual result with selected-version TWIN-05.
```

`FINANCIAL_TWIN_UPDATED` keeps schemaVersion=1 and old fields. Optional `baselineCalculation` is `{userId, requestId, inputVersion:2}`. Only an explicitly requested transaction containing a frozen user-approved input set and trusted captured reserve may emit it. Existing events without it do not start a baseline job. Consumer group is separate from ACTIVE reevaluation. Authoritative reserve/model/assumption values are re-read from the referenced immutable Financial version, not accepted from the event. Input without matching scope/version/context is rejected.

Partial saves retain their trusted capture metadata but return `NOT_REQUESTED`; their normal Twin event has no `baselineCalculation`. Attach the calculation context and return `PENDING` only when monthly input readiness is true. This applies to explicit later builds as well. Retrying an immutable incomplete input is not a way to fill missing evidence; the user must confirm/update a new version.

SIM-I06 with no stored row returns200 `NOT_REQUESTED,retryable:false`, requested private scope/version,
explicit null calculation identity/results (`asOf,inputVersion,assumptionVersion,modelVersion,engineVersion,minimumReserveAmount,monthly,monthlyRisk,daily,dailyRisk`) and `limitations:[]`, without a Financial call or mutation. This means no Simulation row yet, not proof that Financial never requested calculation. Gateway composes `PENDING` when that Financial Twin has ready monthly input and frozen explicit calculation context but the Simulation row is not delivered yet; partial/contextless remains `NOT_REQUESTED`. Polling is bounded and a delivery delay is not a fabricated failure. Absent/incomplete retry returns `TWIN_NOT_READY`; PENDING/RUNNING/SUCCEEDED retry is a no-op returning current state; only FAILED is requeued after frozen identity validation.

The baseline worker binds event identity and reserve to its frozen baseline context. Do not impose that original requester's identity or reserve on ordinary card/Optimization runs: those retain the authorized Job's own captured requester/reserve per `simulation-job-contract.md` §접수 and `TwinSnapshotPort`. Both use the same frozen Financial ledger, but each result records its own run context. Strict schema2 validation must not accidentally make a store's approved Twin usable only by its original approver. No lookup replaces a captured reserve during retry.

`ApprovedBaselineAssumptions` domain input is a complete replacement set, not a PATCH or a concatenation of old rows:

```text
schemaVersion: 1
effectiveFrom/effectiveTo: LocalDate (whole calendar months; must cover current month + 11)
revenue: {sourceScope:POS_ONLY, acceptedPartialHistory:boolean,
          monthlyGrowthRate:BigDecimal|null, seasonality:Map<Integer,BigDecimal>,
          confirmedClosedDates:List<LocalDate>,
          currentDay:{date:LocalDate,remainingRevenue:long}|null}
costs: List<Cost>
  Cost = {id:string, category:string, driver:FIXED|REVENUE,
          amount:Long|null, rate:BigDecimal|null, effectiveFrom/effectiveTo:LocalDate,
          replacesRecurringPatternId:string|null,
          paymentDay:int, paymentMonthOffset:int, currentMonthPayment:UNKNOWN|PAID|PENDING,
          cashTreatment:SEPARATE_PAYMENT|WITHHELD_FROM_REVENUE}
receipts: List<ReceiptTerm>
  ReceiptTerm = {id:string, share:BigDecimal, delayDays:int, feeRate:BigDecimal}
otherPayments: List<Payment>
  Payment = {id:string, category:LOAN|TAX|OTHER, amount:long, dueDate:LocalDate,
             state:UNKNOWN|PAID|PENDING, replacesSourceKey:string|null}
confirmations: {operatingCosts:UNKNOWN|CONFIRMED|NONE,
                receipts:UNKNOWN|CONFIRMED|NONE,
                debtPayments:UNKNOWN|CONFIRMED|NONE,
                taxPayments:UNKNOWN|CONFIRMED|NONE,
                otherPayments:UNKNOWN|CONFIRMED|NONE,
                cashScope:UNKNOWN|CONFIRMED,
                reconciliation:UNKNOWN|CONFIRMED}
taxReserveAmount:Long|null
```

IDs are client-stable local references, max 64 safe ASCII chars, unique within a set; never internal DB IDs. Dates have ISO form. Cost/fee rates and channel shares are 0..1. Seasonality retains the existing nonnegative multiplier semantics (1 is unchanged, values above 1 permitted), not a percentage/rate; reject numeric output overflow. Growth is greater than -1 and at most 1, current base month exponent 0, next month exponent 1. Nonnegative money <= JS safe integer, paymentDay 1..31 clamped to month end, month offset 0..12, delayDays 0..366. All collection sizes <= 366; reject unknown enums and contradictory amount/rate/none/list combinations. For `WITHHELD_FROM_REVENUE`, category must be COMMISSION and revenue driver; the sum of rates must equal the explicitly weighted receipt fee rate; generate no second cash OUT. Missing/replaced recurring links and reconciliation conflicts do not become ready by checkbox.

Task 1 may split focused domain helper files without changing wire meaning. Task 2 adds immutable metadata `{approvedByUserId,confirmedAt,assumptionVersion,minimumReserveAmount}` from trusted server state. `approvedByUserId` names the approving actor; the separate nullable `userId` is the explicit calculation requester, not the same field. No client `source=USER_APPROVED` shortcut. The new write requires baselineAssumptions; old REVIEW-only write scaffold without it gets an explicit 422 missing-confirmation response, not fabricated payment terms. Legacy top-level fields are optional consistency aliases: GROWTH has positive growth, DECLINE negative, FLAT=0, and legacy seasonality[].revenueRate maps to multiplier=1+rate. If both forms are sent they must agree; top-level materialCostRate matches the applicable MATERIAL_COST revenue rates. Omitted aliases do not override a null growth (system model selection). Document this evolution; existing persisted schema1 reads remain unchanged.

Financial does not own scenario storage. `affectedScenarioIds:null` means not enumerated, never no affected plans; `rerunRequired:true` instructs explicit recalculation. Existing scenario version comparison marks stale against the new Twin. No automatic reevaluation/activation or cross-service DB reads. Revise the REVIEW scaffold's array-only field description accordingly rather than returning a false empty list.

## Task 1: 승인 가정·현금 일정 도메인과 계약

**Files:**
- Create: `docs/api-spec/baseline-completion.md` (wire, numeric/time validation, readiness and omissions).
- Create: `backend/financial-service/src/main/java/com/ssafy/apseogage/financial/twin/domain/ApprovedBaselineAssumptions.java`.
- Create: same directory `ApprovedBaselineProjector.java`, `ApprovedBaselineProjection.java`.
- Modify: same directory `RevenueForecaster.java` (expose the selected forecast's date-level predictions without duplicating its model selection).
- Test: matching `src/test/java/.../twin/domain/ApprovedBaselineProjectorTest.java` and existing `RevenueForecasterTest.java`.

**Interfaces:**
- Consumes existing `BaselineInput` and `RevenueForecaster` plus the exact assumption set above.
- Produces `ApprovedBaselineProjector.project(BaselineInput input, ApprovedBaselineAssumptions assumptions)` returning `ApprovedBaselineProjection` with `BaselineProjection projection`, `List<FutureCash> futureCash`, `Readiness readiness`.
- `FutureCash(String sourceKey, LocalDate dueDate, String direction, long amount, String category)` is explicitly remaining at frozen asOf, not a timestamp fabricated for a past payment.
- `Readiness(boolean monthly,boolean daily,List<String> limitations)` is separate from `ForecastBasis.dataQuality`. Preserve observation INCOMPLETE for accepted partial history.

- [ ] Write RED tests around literal fixtures: all UNKNOWN => monthly/daily false; confirmed zero vs null; one known account and prior daily POS 1,000/day, fixed rent 2,000, material rate .3 => future 30-day month revenue 30,000, variable 9,000, contribution 21,000, operating cost 11,000. Do not derive expected values through production helpers.
```java
assertThat(result.projection().profitability().get(1).contributionMargin()).isEqualTo(21_000L);
assertThat(result.futureCash().stream().filter(f -> f.sourceKey().startsWith("cost:rent:")).count()).isEqualTo(12);
assertThat(result.readiness().monthly()).isTrue();
```
- [ ] Run `./gradlew.bat :financial-service:test --tests '*ApprovedBaselineProjectorTest' --offline --no-daemon --max-workers=2` and record expected missing behavior. Use the checked Java21/ASCII init environment from §Verification.
- [ ] Implement validation and projection with existing model selection. Emit each remaining forecast sales day through explicitly approved shares/lag/fees, with deterministic largest-remainder allocation preserving the daily gross amount. User growth replaces system trend by applying the approved growth to RECENT_LEVEL; never multiply both trends. Keep historical validation of the underlying model separate from an unvalidated override.
```text
futureReceipt = allocatedDailyGross - HALF_UP(allocatedDailyGross * feeRate)
variableCost(month) = HALF_UP(forecastGross(month) * cost.rate)
contribution = forecastGross - variableCost
operatingCost = variableCost + fixedOperatingCost
```
- [ ] Generate separate-payment costs once per component/accrual month, on approved shifted/clamped date. Current-month PAID is already in balance and generates no remaining payment; PENDING requires dueDate >= asOf local date. UNKNOWN or overdue unresolved payment prevents ready. Past accrual with future receipt uses existing unmatched expected source once; do not recreate from observed revenue. Existing future schedules are included once; explicit replacement resolves the same source rather than adds it. Unlinked confirmed recurring costs must prevent ready, not silently disappear. Reject contradictory no-debt with observed positive debt at integration boundary. No automatic tax/amortization.
- [ ] Do not fabricate absent sales history or turn missing dates into closed 0. Only explicit confirmedClosedDates may add a USER_APPROVED closed-day assumption; do not rewrite observed `complete`. Actual known POS rows on claimed closed dates conflict. Accepted partial data retains LOW limitations. Missing training data, cash balance, source coverage or reconciliation remains blocked. No all-channel aggregation from POS + delivery.
- [ ] Accepted partial history is not a confirmation of zero remaining revenue today. For missing/incomplete current-day coverage, require `revenue.currentDay` matching asOf local date to set today's remaining prediction (0 allowed); otherwise monthly/daily readiness false with CURRENT_DAY_REMAINDER_UNCONFIRMED, preserving partial projection. A past-date override is not carried into a new day's Twin. A confirmed closed day with no contradicting actual may explicitly supply the equivalent zero. Preserve schema1 forecast behavior.
- [ ] Keep all future ledger rows, including dates after month 12; annotate outside-horizon payments. Build monthly aggregates from same rows. Rows already included in frozen current cash are excluded; month-start identity uses observed MTD only. Daily readiness needs dated full ledger; when unavailable daily is absent, never safe. Unsupported partial-month cost periods block instead of prorating.
- [ ] Unreplaced UNMATCHED ScheduledCash OUT plus generated cost payments, without source relation, prevents both readiness axes with CASH_OUTFLOW_RELATION_UNCONFIRMED. Same date/amount does not prove duplication or independence. Explicit Payment replacement removes the original scheduled row; costs NONE + independent OTHER may remain executable. Do not silently assume a future reader has resolved this.
- [ ] Add RED→GREEN tests for fees withheld once, duplicated schedule conflicts, .5 won rounding, month rollover/Feb leap, date==asOf pending/paid, current actual not added twice, missing account, unsupported periods, empty NONE, replacement and preserved observation quality. Run focused suites and self-review; write report, no commit.

## Task 2: Financial 원자 가정 저장·동결 입력·FIN-I01

**Files:**
- Create: `backend/financial-service/src/main/resources/db/migration/V19__approved_baseline_inputs.sql` (recheck number first).
- Create: `.../twin/infrastructure/TwinAssumptionRepository.java`, `.../twin/application/TwinAssumptionService.java`, `.../twin/presentation/TwinAssumptionController.java`.
- Modify: `TwinVersionWriter`, `TwinBaselineWriter`, `TwinBaselineRepository`, `TwinInputStateReader`, `TwinSnapshotService`, `TwinSnapshotResponse`, `TwinViewService`, existing `TwinBuildService/Worker/Repository` in existing twin packages.
- Test: `.../twin/ApprovedBaselineStorageTest.java`, `.../twin/TwinAssumptionHttpTest.java`, existing version/baseline/migration tests.
- Docs: `docs/api-spec/internal/twin-public.md`, `docs/api-spec/internal/financial.md`, `docs/event-contract.md`.

**Interfaces:**
- Consumes Task 1 projector and wire. `TwinAssumptionService.save(TwinScope scope,long actorId,long expectedVersion,UUID idempotencyKey,long minimumReserveAmount,ApprovedBaselineAssumptions assumptions,String requestId)` returns frozen version/readiness and assumptions.
- Exposes FIN-I28 and schema2 FIN-I01 additions: `approvedBaseline {inputVersion:2, assumptions, assumptionVersion, userId, requestId, minimumReserveAmount, readiness, futureCash}`. Keep existing FIN-I01 fields and schema1 reads.
- Emits optional baselineCalculation only for this explicit approved save, then Task3 reads FIN-I01.

- [ ] Write/execute RED integration tests: HTTP If-Match conflict, valid save+replay, changed body same key, 2 concurrent writers, forced outbox failure all rollback, replay after Auth reserve differs returns first response.
```java
assertThat(second.twinVersion()).isEqualTo(first.twinVersion());
assertThat(rows("financial.financial_twin_version")).isEqualTo(before + 1);
assertThat(rows("financial.outbox_event")).isEqualTo(outboxBefore + 1);
```
- [ ] Add immutable one-set-per-version JSON storage and idempotency request hash in Financial ownership, schema2 baseline constraint alongside1. No prior migration edit/backfilled invented inputs. Place save, version lock/comparison, capture, projector, replay and outbox inside existing REQUIRES_NEW retry closure; introduce a typed capture context overload, not outer transactional prewrites. Preserve old create/refresh public signatures and behavior. Auto capture may copy latest approved set, but must not invent actor-triggered event context.
- [ ] Existing explicit TWIN_BUILD can inherit an already approved set. Persist optional trusted reserve/requester context at first build acceptance (new nullable columns; legacy jobs remain contextless), then worker passes it to typed capture. This allows later user-requested fresh analysis to calculate using inherited assumptions without forcing unnecessary resave. No approved set => current partial path. Automatic refresh cannot gain an explicit calculation context. Preserve original approving actor/time separately from this calculation's requester.
- [ ] If an inherited set no longer covers the moving12month horizon, do not fail the whole build/refresh. Freeze that old set unchanged for history/editing, retain current observation evidence and a SYSTEM partial forecast, schema2 readiness false with APPROVAL_PERIOD_EXPIRED, empty executable futureCash, and no calculation event. Never silently extend dates or apply expired approval-derived growth/cost/payment/tax-reserve values to make a result known. An explicit NEW approval must still fail400 for inadequate coverage against actual capture asOf inside the transaction; distinguish new/inherited input explicitly, not by reason string alone. Test next-month inheritance and rejected new invalid-period save.
- [ ] Normalize hashing: stable property/order canonicalization, amounts/rates exact; exclude newly fetched reserve/requestId from replay conflict comparison after the original key matches actor/scope/input. Same user key cannot replay another actor's response. Persist first response metadata. Version mismatch evaluated after exact replay check.
- [ ] Input change detection hashes the selected assumption content, not copied version IDs/timestamps or every historical set. Record the new version's fingerprint after its approved set is selected; repeated refresh on identical source/set must not produce endless new versions. A deliberate changed set must generate ASSUMPTION_CHANGE once.
- [ ] Serialize schema2 plus original data-quality evidence, trusted context/reserve, and input readiness. TWIN public Financial response exposes readiness/assumptions without internal user IDs/source DB IDs. Unconfirmed states are persistable partial inputs but `userConfirmed=false` invalid. No positive-debt NONE or unmatched replacement reference allowed. Domain failures map safe 400/422, not stack traces.
- [ ] Replace the domain projection's schema marker assumptionVersion with the canonical frozen set hash before persistence/transport. Keep that exact version in public forecastBasis, FIN-I01 and engine input identity. Fill diagnostic remainingFixedCost only from confirmed unpaid FIXED operating payments due in current month; taxReserve is the separately confirmed reserve, not a tax payment or Auth minimum reserve. availableCash = known currentCash - known remainingFixedCost - known taxReserve, else null. Preserve observed historical aggregates/coverage.
- [ ] Never assume the reader has resolved a source relationship absent from the schema. Pending ScheduledCash OUT alongside generated costs without explicit/proven relation prevents readiness (CASH_OUTFLOW_RELATION_UNCONFIRMED); equal date/amount is not identity. Keep partial evidence and explain the remaining reconciliation requirement rather than inventing a match.
- [ ] Public replacement references cannot use current `event_<PK>`/`flow_<PK>` identifiers. Freeze existing source `cash_flow_event.public_id` on newly captured cash-flow rows in the new migration and use that opaque `cfe_` identity in schema2 input/scheduled evidence. Preserve absent identity in old snapshots; no live join to backfill old metadata. Task5 adds display metadata to this same frozen identity. Public missing IDs remain null. Check source-known cutoff <=asOf when constructing observation/projection evidence.
- [ ] Add regression tests for schema1 unchanged, changing old live source doesn't change stored snapshot, next set replaces previous, refresh copies only current set, parser number strictness, actual/reserve provenance. Run focused storage/version/http/migration suites and record outputs. No commit.

## Task 3: Simulation 명시적 기본 예상 비동기 계산

**Files:**
- Create: `backend/simulation-service/src/main/resources/db/migration/V25__baseline_calculation.sql` (recheck number).
- Create under `.../simulation/baseline/`: `BaselineCalculationService`, `BaselineCalculationRepository`, `BaselineCalculationWorker`, `BaselineTwinUpdatedListener`, `InternalBaselineController` in application/infrastructure/presentation packages.
- Modify: `engine/infrastructure/RestTwinSnapshotClient.java`, `MonthlyBaselineInputAdapter.java`; focused new `ApprovedBaselineInputAdapter.java`; existing projection port only where necessary.
- Test: `.../baseline/BaselineCalculationTest.java`, `.../baseline/BaselineCalculationHttpTest.java`, `.../engine/infrastructure/ApprovedBaselineInputAdapterTest.java`.
- Docs: `docs/api-spec/internal/simulation.md`, `docs/event-contract.md`.

**Interfaces:**
- Consumes FIN-I01 approvedBaseline and optional event context from Task2. Calls existing engine `runMonthly`/`runDaily`, no card/scenario stand-in.
- SIM-I06 returns version-scoped `businessId, storeId, status, retryable, asOf, twinVersion, inputVersion, assumptionVersion, modelVersion, engineVersion, minimumReserveAmount, monthly, monthlyRisk, daily|null, dailyRisk|null, limitations`. Those private numeric scope IDs are checked against the trusted request by Gateway and never copied into public response IDs.
- SIM-I07 accepts exact scope/version, verifies Financial's frozen original context via authenticated internal request, requeues failed calculation; no mutation on GET.

- [ ] Write/run RED for old event ignored, disabled ACTIVE flag still baseline accepted, duplicate event one row/result, malformed scope/version rejected, first failure persists FAILED, restart leased RUNNING recovery and owner fencing, retry identical frozen input.
- [ ] Persist baseline job/results keyed by business/store/Twin with immutable input identity. Listener only registers on normal Kafka-enabled config, separate group; use existing envelope/schema guard/dedup conventions. Durable queue row + worker claim, retry lease and stale-owner update fencing; duplicate Kafka never overwrites a succeeded result. Do not hold DB transaction across Financial HTTP or engine execution.
```text
accept event -> PENDING persisted
claim PENDING/expired RUNNING -> RUNNING + owner/lease
fetch frozen input once -> validate scope/context/hash -> engine
fenced write -> SUCCEEDED result OR FAILED sanitized error/retryable
```
- [ ] New strict adapter validates ledger nonnegative integer rows, unique source keys, dates, 12 month aggregate sums, MTD identity and input readiness independently of actual observation INCOMPLETE. Pass identical remaining dated ledger to daily/monthly; preserve schema1 path. Confirmed reserve0 does not mean missing reserve. If daily is unavailable store null, not fabricated safe result; card execution must clearly reject unsupported resolution until sufficient input, not silently run old repeated flows.
- [ ] Validate new baseline result money fields after engine computation before publishing SUCCEEDED: individual safe inputs can accumulate beyond JavaScript's exact integer range. Signed balances/margins may be negative but their magnitude must remain <=9,007,199,254,740,991; do not round/clamp, serialize lossy numbers, or mark an unusable result ready. Preserve the existing engine's rules and original schema1 callers.
- [ ] Use gold case asOf Sep17 current10000, observedIn3000/out1000, remaining Sep20 OUT12000, Sep30 IN5000: daily minimum -2000, Sep end3000; monthly minimum cannot be used as daily. Wrong version, fields, decimal won, incorrectly including post-horizon cash in12month sums, and fee duplicate are negative tests. Valid delayed rows after month12 remain in frozen input with their limitation and are excluded from current result buckets, not rejected or discarded from stored input. Run affected engine/job/reevaluation/baseline suites, migration preservation and report. No commit.

## Task 4: Gateway 승인 저장·계산 결과 합성·재시도

**Files:**
- Modify `backend/gateway-api/src/main/java/.../twin/{TwinGatewayController,TwinResponses}.java`, existing `TwinClient`, `RestTwinClient`.
- Create `.../twin/BaselineCalculationClient.java`, `RestBaselineCalculationClient.java`, request validators as focused files.
- Test existing twin MVC/HTTP decoder/OpenAPI suites; add `.../twin/BaselineCompletionGatewayTest.java`.
- Docs `docs/api-spec/endpoints/twin.md`, `docs/api-spec/twin-public-partial.md`, baseline completion contract.

**Interfaces:** Task2 FIN-I28 and Financial readiness; Task3 SIM-I06/07; public TWIN02/03 readiness and TWIN04/TWIN05/TWIN08.

- [ ] RED tests for authenticated scoped PUT, If-Match/UUID validation, trusted Auth reserve sent, client reserve/actor forbidden; same-version response composition, downstream malformed/mismatched data => sanitized unavailable (no false ready).
- [ ] Existing manual POST /twins also captures current Auth reserve in its private acceptance payload; first idempotent acceptance owns the frozen value. Public request still cannot set it. Partial first analysis stays partial until assumptions exist; explicit later analysis can use copied assumptions.
- [ ] Separate Financial partial decoder from complete result decoder. Compose readiness only when matching scope/version/asOf/assumption/model/reserve and successful required calculations. Missing RUNNING/FAILED result returns existing partial values plus explicit status; do not discard known real data. Each non-null nested amount must be exact integer, arrays horizon-checked. No GET starts/retries jobs.
- [ ] Financial ready explicit capture plus SIM-I06 no-row NOT_REQUESTED is delivery-pending: expose PENDING while preserving partial known data. Partial/contextless Financial input remains NOT_REQUESTED. Test outbox delivery delay without GET writes, bounded client polling and delayed-state messaging.
- [ ] TWIN-02/03 public `simulationReady` must use the same selected-version input/result eligibility as TWIN-05, not remain the Financial partial placeholder. Existing useTwin.ts requires both Twin and baseline flags before plan entry. Preserve that same-version safety gate; test completed input permits entry and pending/failed/mismatched still blocks. If extra Financial baseline data is needed for composition, fetch the explicit selected version, never latest implicitly or through DB access.
- [ ] Historical GET compares Simulation reserve with that Twin's frozen Financial reserve, not today's Auth settings. Test an Auth setting change after a successful baseline: old values/result stay readable and unchanged. New explicit save/build captures current settings; retry preserves first capture. Keep current settings display distinct from frozen result basis.
```java
assertThat(body.at("/simulationReady").booleanValue()).isFalse(); // PENDING; public HTTP body has no data envelope
assertThat(body.at("/monthlyRisk").isNull()).isTrue();
```
- [ ] Preserve include daily/monthly semantics, public-only identifiers, ETag, safe errors, scope/staleness and null. Set minimumGoalMargin null. Add explicit retry public POST and response polling contract. Run targeted Gateway tests and real OpenAPI generation; do not hand-edit generated FE types. No commit.
- [ ] TWIN-02/03/05 GET must return the current representation with Cache-Control:no-store even when If-None-Match matches the numeric Twin version: asynchronous calculation/readiness can change without a new version. Retain the numeric ETag as the existing optimistic-edit token and preserve If-Match write validation; these routes do not provide conditional GET caching. Keep the change scoped to Twin composition, not a global cache policy.

## Task 5: 동결 월별 근거 조회

**Files:**
- Create next available Financial migration `V20__frozen_twin_cash_display.sql` after recheck.
- Create Financial twin `TwinMonthDetailRepository`, `TwinMonthDetailService`, `TwinMonthDetailController` (existing layer directories).
- Modify `TwinRepository.copyCashFlows` to freeze masked display only on new versions, using source public ID frozen by Task2; old identity-only backfill must not fetch current names. No new unapproved ID prefix.
- Modify Gateway twin client/controller/responses for TWIN07.
- Tests `TwinMonthDetailTest`, `TwinMonthDetailGatewayTest`; docs internal twin/public endpoint.

**Interfaces:** FIN-I29/TWIN07 returns `{twinVersion,month,asOf,dataStatus,summary:{cashIn,cashOut,netCashFlow,transactionCount},page,size,totalElements,totalPages,items:[{id,date,direction,amount,category,displayName|null}]}`.

`items[].id` is the frozen `cfe_` identity or null for old snapshots without that metadata. Do not fabricate an ID or look up current source rows. Sort occurred_at DESC, source_public_id ASC NULLS LAST, then the frozen row's private primary key as a deterministic final tie-breaker; that private key is never returned. The read-only UI must tolerate absent old identity without adding edit/link actions.

- [ ] RED snapshot test: capture IN3000 and OUT1000, change original merchant/name/category/amount after capture; whole/month/page totals remain 3000/1000/2000/2. OUT filter totalElements1 does not change whole summary.
- [ ] Query only frozen OBSERVED affects_cash <=asOf excluding INTERNAL_TRANSFER, with date window KST. Stable occurred_at DESC, public id ASC tie order; page1.., size1..100; invalid month/scope/version rejected. Empty incomplete month retains zero observed totals + INCOMPLETE, never proves completeness. No current TX01 join. Escape/mask metadata with existing masking utility before freeze; unknown old display null.
- [ ] Real DB paging all rows sum equals corresponding diagnostic, repeat paging ties, concurrent new source rows cannot change old detail; Gateway rejects internal IDs and filters malformed values. Run focused suites. No commit.

## Task 6: 기존 화면에 확인 모달·준비 상태·월별 상세 연결

**Files:**
- Modify `frontend/src/features/twin/{api,model,useTwin,TwinReport,TwinDiagnostics,twin.module.css,twin.test}.*` following actual extensions.
- Create `frontend/src/features/twin/TwinAssumptionsDialog.tsx`, `TwinMonthDetail.tsx` and corresponding test files.
- Keep form-state/decimal serialization and section rendering focused: small helper modules under `features/twin` are permitted when needed instead of one monolithic dialog. A narrow optional successful-response decoder hook in `shared/api/client.ts`/exports is permitted if needed to preserve approved decimal lexemes, while all existing auth/retry/error behavior and unrelated callers remain unchanged. Do not duplicate financial calculations in the browser.
- Modify `frontend/src/app/prototype/PrototypeV7App.tsx` and month-detail routing only; preserve preview rendering in `pages/ui/diagnostics.tsx`.
- Preserve verified Develop's selected-store pagination behavior when touching useTwin: the current base lacks businessApi.listAll(signal). Reuse the narrow existing pagination helper from verified Develop in `frontend/src/features/business/api.ts` and its scoped useTwin call/test; do not transplant unrelated onboarding/AI/settings implementation or perform a Git merge.
- Regenerate `frontend/src/shared/api/schema.d.ts` from actual Gateway OpenAPI.
- Docs `docs/PROTOTYPE_FINAL_ALIGNMENT.md` approved modal/read-only evidence exception.

**Interfaces:** shared authenticated API client, public TWIN04/05/07/08, frozen selection existing selection.ts.

- [ ] RED rendering/request tests: button opens modal in existing report; UNKNOWN stays blank; explicit NONE; exact values/rates/dates payload; loading/double submit prevention; 409/500 keeps draft; store switch ignores stale success; saved Twin selected and status PENDING does not say ready.
- [ ] Save transport retry reuses the same Idempotency-Key, expected version and unchanged payload after an unknown/error response. A materially edited payload gets a new key; never silently retry a version conflict against a newer version or discard the draft. Cover response-loss/error then retry and a scope switch while a save is in flight.
- [ ] Percentage input preserves the accepted decimal text on the wire: e.g.12.3% must send0.123, not a binary-division artifact such as0.12300000000000001. Validate supported input precision and reject unsupported precision visibly rather than silently rounding; distinguish empty input from0. Reopening an existing assumption must not silently change its rate merely by saving the dialog.
- [ ] Implement progressive sections with existing design-system modal, keyboard/focus/escape/labels; display missing groups first. Show system forecast and partial-source warning; entry costs and payment terms separate. Server-confirmed minimum reserve read-only, link existing settings if change needed. No defaults that confirm missing costs/debt/tax. Resume current assumption set via frozen response. Poll current result boundedly, timeout != failure; explicit retry uses POST.
- [ ] TWIN-08 returns only `{status,retryable}`; retain the request's scope/Twin version, discard stale response after selection changes, and fetch that same version with TWIN-05 for actual results. Do not interpret retry acceptance as a newly completed calculation.
- [ ] Selected Twin/result refresh and bounded polling use no-store requests and consume the current response body; a matching numeric Twin edit token must not keep a previous PENDING representation after SUCCEEDED. Keep unrelated API caching unchanged.
```typescript
expect(screen.getByText('계산 중')).toBeInTheDocument();
expect(screen.queryByText('계산 준비 완료')).not.toBeInTheDocument();
expect(screen.getByLabelText('월 고정 금액')).toHaveValue('2000'); // survives save error
```
- [ ] MonthDetail keeps four summary boxes, ALL/IN/OUT tabs, columns, paging/back. Frozen rows are read-only; show incomplete and unavailable names plainly. No preview values on failed live fetch. Route carries selected version/month, cannot silently swap latest.
- [ ] Run focused Twin tests, all FE tests, tsc/lint/build. Inspect browser actual layout against final prototype and responsive input/modal. Runtime-unverified vs stub tests separately report. No commit.

## Task 7: 전체 통합·문서 대조·최종 검증

**Files:**
- Update editable `docs/CURRENT_STATE.md`, `docs/FINANCIAL_SIMULATION_POLICY.md`, affected `docs/requirements/FR-TWIN.md`, `docs/요구사항 정의서.md`, `docs/ERD.sql`, `docs/schema-ownership.md`, API README.
- Update existing `docs/reviews/2026-09-17-baseline-completion-verification.md`; preserve its recorded Task1–5 evidence and distinguish new results.
- Add focused real-path integration fixture/test under existing backend integration test pattern; do not use production credentials or external finance writes.
- A test-only launcher/fixture under Financial test sources/resources and a narrow dedicated verification task in `backend/financial-service/build.gradle` are permitted if needed to start the independent Auth/Gateway/Financial/Simulation boot artifacts. Use bootJar task dependencies/explicit paths, not cross-service production dependencies. Keep external-write tests excluded, avoid running the expensive dedicated fixture again in every focused/default unit test invocation, and fail clearly if zero E2E tests execute. All infrastructure and seeded records must be owned ephemeral test resources; shared dev scripts/.env/containers are out of scope.

**Interfaces:** whole chain of Tasks1–6, actual authenticated HTTP/Kafka paths.

- [ ] Compare every changed contract to generated OpenAPI/event fields/migrations; maintain requirements only where approved behavior extends them, not broad rewrites. Recount only affected schema tables from actual DDL; Excel counterpart only if an actively maintained one is actually found.
- [ ] Add/run real-path fixture for user authentication/scope -> assumptions save -> new Twin/outbox -> Kafka -> Simulation -> polling -> one card calculation -> frozen month detail. Record components actually running, transport doubles and unavailable parts separately. Capture no tokens/raw account data in report.
- [ ] Run module full tests+bootJar once after scoped fixes, migration checksums and git diff --check. Task6 owns one full frontend tests/type/lint/build pass; Task7 may retain that exact evidence if no frontend/generated-contract inputs changed afterward, otherwise rerun affected checks after integration fixes. Do not rerun unchanged suites merely to regenerate evidence. Any unrelated baseline failure reported rather than weakened. Docker start allowed for tests only, no repair/delete/reset without new authority.
- [ ] Independent task reviews then whole-branch review, fix supported issues with RED→GREEN. Summarize verified coverage and residual gaps; do not claim deploy/merge/ready acceptance from tests alone. Leave files uncommitted and unpushed.

## Verification environment

```powershell
$env:JAVA_HOME='C:/Users/SSAFY/Desktop/특화프로젝트/.codex-tmp/be231-java21/jdk-21.0.12.1+1'
./gradlew.bat :financial-service:test --tests '*ApprovedBaselineProjectorTest' --offline --no-daemon --max-workers=2 --console=plain -I 'C:/Users/SSAFY/Desktop/특화프로젝트/reviews/be259-baseline.init.gradle'
```

Existing init script redirects build outputs to `C:/Users/SSAFY/AppData/Local/Temp/codex-be259-baseline/<module>/build`; permission escalation may be necessary for the existing Gradle cache. Run no two Gradle invocations against the same build directories concurrently. Docker executable is `C:/Users/SSAFY/AppData/Local/Programs/DockerDesktop/resources/bin/docker.exe`; failed sandbox execution is not proof Docker is broken. Use actual test XML counts, not prior verification numbers. Node executable is bundled `C:/Users/SSAFY/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/bin/node.exe`.
