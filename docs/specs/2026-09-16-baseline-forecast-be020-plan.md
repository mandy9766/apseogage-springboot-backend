# BE-020 기본 예상 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 실제 Financial Twin에 불변 12개월 기본 예상과 분석 자료를 저장하고 FIN-I01의 월별 소비를 연결한다.

**Architecture:** Financial이 매출·비용·현금 입력을 계산/고정한다. Simulation은 준비된 월별 입력을 검증해 기존 엔진으로 전달하고 다시 예측하지 않는다. 공개 위험 조립/최초 분석 응답의 미합의 부분은 설계 §8 경계를 지킨다.

**Tech Stack:** Java 21, Spring Boot/JdbcClient, Jackson 3, PostgreSQL/Flyway, JUnit 5/Testcontainers.

**Spec:** [승인한 설계](2026-09-16-baseline-forecast-be020.md), 사용자 구현 승인 2026-09-16.

## Global Constraints

- 작업 위치: `S15P21A308/.worktrees/be259-baseline`, 기준 `aaf60572`. 기존 #418 작업을 수정하지 않는다.
- 2026-09-16 추가 승인: 작업 보존용 로컬 커밋 후 최신 Develop(`#267` 포함)을 로컬 병합한다. 완료·공개용 커밋/푸시·MR·Jira 쓰기는 별도 승인 없이 하지 않는다. 리뷰는 기준 Develop 대비 전체 작업 diff와 추가 파일을 포함한다.
- #267의 V14와 `source_type` 추가를 보존한다. #259는 다음 빈 번호를 사용하고, 기존 멱등 키·잠금·REQUIRES_NEW 재시도·Outbox와 같은 트랜잭션에서 기본 예상을 저장한다. 자동 Twin 갱신/재평가는 기본 비활성으로 유지한다.
- 시간대 `Asia/Seoul`, 기준월 포함 정확히 12개월. `asOf`는 저장된 Instant이며 조회 시각으로 교체하지 않는다.
- 금액은 원 단위 정수, BigDecimal HALF_UP과 정확 합산. 모르는 금액은 0원이 아니라 INCOMPLETE다.
- Financial만 financial 스키마를 읽는다. 공개 프런트는 Gateway를 통하며 서비스 경계·고정 아키텍처를 바꾸지 않는다.
- 같은 Twin 버전은 불변. 새 모델/가정은 새 버전, 레거시 결과를 현재 원본으로 backfill하지 않는다.
- 먼저 실패 테스트를 실행한다. 기능이 없어 컴파일되지 않는 최초 단계와 실제 assertion RED를 구분해 기록한다.
- 모든 구현 테스트는 Java 21, 기존 Gradle 캐시와 로컬 ASCII buildDirectory init script로 실행한다. 비밀값을 출력하지 않는다.
- 기본 명령: worktree 루트에서 `./gradlew.bat <focused tasks> --offline --no-daemon --max-workers=2 --console=plain -I C:/Users/SSAFY/Desktop/특화프로젝트/reviews/be259-baseline.init.gradle`.
- JAVA_HOME=`C:/Users/SSAFY/Desktop/특화프로젝트/.codex-tmp/be231-java21/jdk-21.0.12.1+1`, GRADLE_USER_HOME=`C:/Users/SSAFY/.gradle`.

## Task 1: 결정론적인 순수 매출 예측기

**Files:**
- Create: `backend/financial-service/src/main/java/com/ssafy/apseogage/financial/twin/domain/RevenueForecaster.java`
- Create: `backend/financial-service/src/test/java/com/ssafy/apseogage/financial/twin/RevenueForecasterTest.java`

**Interfaces:**
- Consumes: `Instant asOf`, `List<RevenueForecaster.SalesDay>`, `Map<Integer,BigDecimal> approvedSeasonality`.
- Produces: `RevenueForecaster.Forecast forecast(Instant asOf, List<SalesDay> days, Map<Integer,BigDecimal> approvedSeasonality)`.
- `SalesDay(LocalDate date, long revenue, boolean complete, boolean open, Instant knownAt)`; complete는 해당 날짜 집계가 완전하다는 근거이며 단순 행 존재가 아니다. knownAt은 당시 관측 가능 시각이다.
- `RevenueMonth(YearMonth month, long revenue, long actualRevenue, long remainingRevenue)`; 실제 당월 누적과 잔여를 분리한다.
- `Forecast`는 `months`, `modelVersion`, `model`, `confidence`, `limitations`, 학습 범위와 검증 결과를 노출한다. List는 불변이며 자료 자체가 없으면 months는 빈 배열+사유다.
- 결과 타입의 추가 세부 record 이름은 구현자가 책임지고 보고서에 확정 서명을 남긴다. 외부 공개 API 타입으로 직접 노출하지 않는다.

- [x] **1. 테스트 작성:** 독립적으로 계산한 평탄 매출 골든·빈 자료·당월 중복·윤년·실제 0/누락·정렬 결정론·overflow를 작성했다.

```java
var at = Instant.parse("2026-09-01T00:00:00Z");
// 8월의 완전한 영업일이 매일 100원. 9월 1일 현재 실제 매출 없음.
var result = new RevenueForecaster().forecast(at, augustHundredEachDay(), Map.of());
assertThat(result.months()).hasSize(12);
assertThat(result.months().getFirst().month()).isEqualTo(YearMonth.of(2026, 9));
assertThat(result.months().getFirst().revenue()).isEqualTo(3000L);
assertThat(result.months().getLast().month()).isEqualTo(YearMonth.of(2027, 8));
```

- [x] **2. RED:** `:financial-service:test --tests '*RevenueForecasterTest'` 실행. 없는 구현 때문에 실패함을 기록하고, 타입 골격 후 실제 값이 잘못된 assertion RED도 확인했다.
- [x] **3. 구현:** 설계 §4.2의 56일 최근 수준 / 8주 요일 / 감쇠 추세 후보를 분리해 구현했다. 미래/늦게 알려진 자료를 검증 학습에 사용하지 않고 동일 검증 월 MAE로 선택한다. WAPE 분모는 실제값 절댓값 합계다.

```java
// 회계 실적은 원본 보존, 전망만 비음수. 비율은 BigDecimal, 최종 원 단위에서 HALF_UP.
long fullMonth = Math.addExact(actualRevenue, remainingRevenue);
// 부족한 비교 검증은 검증된 승자가 아니라 recent-level fallback으로 보고한다.
```

- [x] **4. 추가 RED/GREEN:** 실제 요일 패턴 선택, 추세 감쇠, 공통 fold 미충족, 사후 관측 누출 방지, 승인 계절 가정, 당일 완전/불완전 자료, 같은 입력 반복을 검증했다.
- [x] **5. 검증/인계:** 집중 26개 테스트 및 독립 리뷰·보완 재검토를 통과했다. 보고서에 변경 파일·RED/GREEN·공개 Java 서명을 기록했다.

## Task 2: 동결 입력·비용/현금 조립·분석 저장·FIN-I01 제공

**Files:**
- Create under `backend/financial-service/src/main/java/com/ssafy/apseogage/financial/twin/`: `application/TwinBaselineWriter.java`, `domain/BaselineProjection.java`, `domain/BaselineAssembler.java`, `infrastructure/TwinBaselineRepository.java`, `infrastructure/BaselineInputReader.java`.
- Modify: `application/TwinVersionWriter.java`, `application/TwinSnapshotService.java`, `infrastructure/TwinRepository.java`, `infrastructure/TwinSnapshotReader.java`, `presentation/TwinSnapshotResponse.java` in the same package.
- Create: next free `backend/financial-service/src/main/resources/db/migration/V*__freeze_twin_baseline.sql` after exact remote/local collision check.
- Test: `twin/BaselineAssemblerTest.java`, `twin/TwinBaselineIntegrationTest.java`, existing affected Twin/migration tests.
- Docs: `docs/api-spec/internal/financial.md`, `docs/api-spec/financial-calculation.md`, `docs/ERD.sql`, `docs/schema-ownership.md` only affected sections.

**Interfaces:**
- Consumes Task 1's RevenueForecaster and existing TwinSnapshotReader.MonthToDate/RecurringFlow/ExpectedFlow plus scope/version/asOf.
- Produces immutable `BaselineProjection` stored per twinVersionId; Snapshot exposes forecastBasis, monthlyBaseline, costComponents, baselineOperatingExpenseMonthly when present.
- Wire `TwinBaselineWriter.create(twinVersionId, scope, asOf, generationReason)` inside existing version creation transaction after cash/pattern copies.
- Repository `find(twinVersionId)` only reads frozen JSON and returns Optional; no live joins during baseline GET.
- Row transport names exactly as Spec §6: month/revenue/cost/cashIn/cashOut/remainingCashIn/remainingCashOut/dataStatus/confidence/assumptions. Status has revenue/cost/cash string values AVAILABLE/INCOMPLETE.

- [x] **1. RED persistence test:** create known POS/confirmed patterns, generate Twin, expect stored 12 month revenue and no fabricated unknown cost; mutate source then assert old response unchanged.

```java
var created = writer.create(scope, "INITIAL_SYNC");
var first = service.find(scope.businessId(), scope.storeId(), created.versionNo()).orElseThrow();
assertThat(first.monthlyBaseline()).hasSize(12);
assertThat(first.monthlyBaseline().getFirst().dataStatus().cost()).isEqualTo("INCOMPLETE");
// SQL fixture changes original sale; response for the old version must still equal first.
```

- [x] **2. RED cost/cash tests:** explicit typed confirmed cost/settlement inputs can yield complete rows; missing inputs remain incomplete. Goldens: revenue100/variable35/fixed15 => contribution65/operating50; monthStart100+actual20+remaining30=>150; sale100/netSettlement97 => cash97, not194 or94.
- [x] **3. Implement storage:** version-key unique JSONB row stores the exact typed input/output/model/schema version. Add frozen source_type to copied flows if needed and retain existing legacy behavior without inventing past metadata. Do not rewrite V1..V13.

```sql
-- Exact column list follows typed implementation; the key is one immutable result per version.
CREATE TABLE financial.financial_twin_baseline (
  twin_version_id BIGINT PRIMARY KEY REFERENCES financial.financial_twin_version(twin_version_id),
  schema_version INTEGER NOT NULL,
  input_snapshot JSONB NOT NULL,
  forecast_snapshot JSONB NOT NULL,
  created_at TIMESTAMPTZ NOT NULL
);
```

- [x] **4. Implement reader/assembler:** use actual schema provenance, approved assumptions only, source-day completeness separate from row existence, explicit dedup keys. Unknown rate/lag/debt/reconciliation cannot make complete cash. Material policy/model inputs are typed and range-validated; unsupported assumption types remain limitations, not silently applied.
- [x] **5. Implement diagnostic projection:** frozen actual months/counts/cost categories/MTD. Complete finished months alone form averages. Store for real store scope only. Add nullable unknown deduction fields + availability without changing old values. Same version/type retries return the same diagnostic instead of duplicating it.

```java
Long availableCash = fixedCost == null || taxReserve == null ? null
    : Math.subtractExact(Math.subtractExact(currentCash, fixedCost), taxReserve);
```

- [x] **6. Wire immutable FIN-I01:** optional new projection fields, stable limitations, no transaction on GET that creates a version/report. Preserve existing recurring readiness and requested scope/security checks.
- [x] **7. PostgreSQL tests:** transaction rollback, immutable source/pattern/assumption, zero-vs-unknown, scope A/B/shared, legacy rows, new migration upgrade preserving existing data. Run Twin focused tests and whole Financial test suite before integration handoff.
- [x] **8. Docs/report:** update only actual implemented contract/schema and describe exact missing upstream data paths. Do not mark public risk/report routes implemented. Report interfaces and test evidence; no commit.

## Task 3: Simulation 월별 소비 계약 연결

**Files:**
- Modify: `backend/simulation-service/src/main/java/com/ssafy/apseogage/simulation/engine/infrastructure/RestTwinSnapshotClient.java`
- Modify: `backend/simulation-service/src/main/java/com/ssafy/apseogage/simulation/engine/application/TwinSnapshotPort.java`, `run/application/SimulationJobWorker.java`, `optimization/application/OperatingProfileService.java`, `card/application/ScenarioPreviewService.java` under the same Simulation package.
- Create helper beside it if needed: `MonthlyBaselineInputAdapter.java`.
- Test: `backend/simulation-service/src/test/java/com/ssafy/apseogage/simulation/engine/infrastructure/RestTwinSnapshotClientMonthlyNormalizationTest.java` and a focused new monthly-baseline contract test.
- Test: focused worker and operating-profile input propagation tests, including normal simulation and optimization paths.

**Interfaces:**
- Consumes Task 2's FIN-I01 additive fields and frozen monthToDate. No Financial package imports.
- Produces unchanged `MonthlyProjectionInput` with correct coverageThrough, and `ProjectionInputs`' additive immutable `baselineRevenue` / `baselineOperatingExpense` values for the existing goal and optimization calculations. Preserve the legacy three-argument constructor for existing callers; absent values stay unavailable, never zero-filled.

- [x] **1. RED:** use real response-shaped fixture with 12 AVAILABLE months, first month's actualIn20, remainingIn30, current120, monthStart100. Assert month-end150 using the real existing monthly engine, not a mocked port. Existing recurring/expected fixtures must not add their money again.
- [x] **2. Implement adapter:** validate exact months/order/integer types/overflow/status and total-vs-remaining equality. Build stable month aggregate IDs, coverage at last month's final day. Feed remaining cash only and full revenue goal basis.

```java
// First month invariant; subsequent rows must have remaining == total.
if (Math.addExact(actualCashIn, remainingCashIn) != cashIn) {
    throw new IllegalArgumentException("FIN-I01 월별 유입 합계가 일치하지 않습니다");
}
```

- [x] **3. RED/GREEN boundaries:** absent payload retains current not-ready path; wrong version/baseMonth/12 count/duplicates/fractions/null/negative cash or cash INCOMPLETE rejected. Revenue/cost availability is separate: unavailable denominators stay null, not zero; no extra whole-cash rejection solely for a missing goal denominator. Actual first-day asOf and overflow covered. No error raw-value/PII leak.
- [x] **3b. Frozen reconciliation boundary:** Task2 returns MATCHED/UNMATCHED/UNKNOWN from stored evidence. Daily normalization preserves MATCHED exclusion and UNMATCHED behavior but rejects UNKNOWN/missing/unsupported status; never count unknown as confirmed unpaid. Test this additive transport boundary separately from monthly aggregate readiness.
- [x] **3c. User-requested default-off:** `FinancialTwinUpdatedListener`는 공용 Kafka 설정만으로 켜지지 않게 별도 `apseogage.reevaluation.automatic.enabled`의 명시적 true를 요구한다. 미설정/false 및 Kafka false는 비활성, 일반 Job Listener는 기존대로임을 context 테스트한다. Financial refresh false, 기존 actor 검증, 이벤트/Outbox는 유지한다.
- [x] **3a. Connect actual consumers:** replace the current null baseline arguments in `SimulationJobWorker` simulation/optimization/winner/persistence, `OperatingProfileService` evaluation/Track A/persistence, and `ScenarioPreviewService` baseline/plan with the same frozen projection values. Add propagation regression tests; do not change the card algorithm, monthly goal formula, Auth minimum-reserve policy, or Job intake ownership.
- [x] **4. Verify:** daily tests unchanged, monthly and MonthlyGoals tests pass, forecast-required worker regression checked. Run whole Simulation tests and build with its existing migration/context fixtures.
- [x] **5. Report:** exact consumer semantics/tests, no new risk engine/card algorithm/remote actions.

## Task 4: 공개 연결 가능성 확인·문서 정합성·최종 검증

**Files:**
- Review: existing Financial/Gateway Twin/report controllers, `frontend/src/pages/ui/onboarding.tsx`, `diagnostics.tsx`, `features/dashboard`, current public contract and prototype alignment.
- Modify after evidence: existing public adapter/frontend only if a complete approved response and route exist; keep 99% approved visual layout.
- Update: current Spec status, `docs/CURRENT_STATE.md`, `docs/api-spec/endpoints/twin.md` implementation notes, `docs/reviews/2026-09-16-baseline-forecast-verification.md`.

**Interfaces:**
- Consume Tasks 1–3 output and Spec §8 public contract gates; do not assign new API IDs or make fake result IDs.
- Produce precise implementation/remaining dependencies/test evidence handoff.

- [x] **1. Read current public code and contracts:** Develop e159b2e2의 Financial 내부 Controller, Gateway AI-15, TWIN-05 필수 위험/최소 유지 잔액과 프런트 샘플 경로를 대조했다. 상세 경로는 검증 기록 참조.
- [ ] **2. If available, add API/FE mapping failing test — 적용 조건 미충족:** 공개 Twin route/위험 조립 경로가 없어 프런트 연결하지 않았다. 기존 공통 클라이언트·인증 경계를 우회하지 않는다.
- [x] **3. Otherwise honor gate:** 공개 계약은 REVIEW를 유지하고, 같은 Twin의 Simulation 위험 결과·Auth 설정·최초 분석 응답 조립이 남은 의존성임을 기록했다. #259 전체 Done 또는 화면 실연동 완료로 표시하지 않는다.
- [x] **4. Verify all runnable work:** Financial 1,661 + Simulation 1,572 = 3,233 tests, 두 bootJar, migration/계약 경계 및 whitespace/로컬 링크 확인. `--rerun-tasks` 새 XML 합산, 실패·오류·생략 0. 공개/외부 E2E 미실행은 검증 기록에 구분한다.
- [x] **5. Review:** 작업별 Spec/품질 리뷰와 신규 파일을 포함한 전체 리뷰 승인. Financial 두 경계 보완 RED/GREEN·재리뷰, 최종 FIN-I01 문구 수정·재검토 완료. 남은 Financial 가독성 Minor와 원천/공개 연동 조건은 검증 문서에 명시했다.
- [x] **6. Handoff:** 최초 인계에서는 승인한 로컬 보존/통합 커밋만 유지하고 이후 변경은 미커밋으로 보존했다. 검증 기록에 실제 DB/HTTP fixture와 미실행 E2E, 입력/공개 경로 조건, 변경 문서를 구분했다. 후속 사용자 요청으로 #259 변경 및 검증 문서의 커밋·푸시만 추가 승인됐다. 발행 전 재검증 결과를 남기며 MR 생성/병합·배포·#259 전체 완료를 선언하지 않는다.
