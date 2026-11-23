# Held-card storage and twelve-month analysis implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development. Execute task-by-task with independent spec/quality review. Do not commit: user authorized workspace implementation only.

**Goal:** Persist educational-provider held-card evidence, connect existing UI, and calculate an explicitly test-data-based twelve-month baseline through ordinary Import/Twin/Simulation paths.

**Architecture:** Financial owns card connection, evidence, import provenance and frozen Twin inputs. Gateway delegates authenticated business/store context; Simulation consumes immutable inputs through existing APIs/events. No new service, automatic Twin refresh or result seeding.

**Tech Stack:** Java 21, Spring Boot/JDBC/PostgreSQL/Flyway, React/TypeScript/Vitest, Node test-data utility.

**Spec:** [approved detailed design](2026-09-18-held-card-storage-analysis-design.md), approved by user on 2026-09-18.

## Global Constraints

- Work only in `.worktrees/test-finance-collection`; preserve preceding uncommitted provider adapter/coverage work.
- No commit, push, remote merge, deployment, shared DB migration, secret output, or deletion.
- RAW 카드번호·CVC·userKey는 DB/파일/로그/공개 응답에 저장하지 않는다.
- `HELD_CARD` is not `CARD_SETTLEMENT`, a cash account, or a Simulation decision card.
- Source coverage remains UNKNOWN when provider completeness is unproven; requested range is not acquired history.
- Card approval is not cash outflow; no automatic sum of approval/bill/bank debit into forecast costs.
- Reuse existing UI layout and API client. No sample fallback on live errors, no new main menu.
- REAL/MOCK is transport; TEST_FIXTURE/EDUCATIONAL_PROVIDER/USER_FILE/UNKNOWN is provenance. Never relabel a mock as real.
- Leave API REVIEW status; record explicit user approval as this implementation's scope, not team-wide READY approval.
- Test locally without external writes. Shared deployment/browser acceptance requires feature deployment and stays separate.

## Execution and tests

Project root is `C:/Users/SSAFY/Desktop/특화프로젝트/S15P21A308/.worktrees/test-finance-collection`.
Use ASCII junction root `C:/Users/SSAFY/AppData/Local/Temp/codex-finance-tests-20260918-a30f` for Gradle (Unicode test-worker path issue); the root wrapper is not under `backend/`.
Set JAVA_HOME to `C:/Users/SSAFY/Desktop/특화프로젝트/.codex-tmp/be231-java21/jdk-21.0.12.1+1`.
Run one Gradle process at a time with `./gradlew.bat -g C:/Users/SSAFY/.gradle --offline --no-daemon` and targeted tasks.
Do not reset Docker volumes or repair migrations when a test fails.

## Task 1: Financial card connection, durable collection and public HTTP

**Files:**
- Create `backend/financial-service/src/main/java/com/ssafy/apseogage/financial/heldcard/{application,domain,infrastructure,presentation}/` focused classes: HeldCardConnectionService, HeldCardConnectionRepository, HeldCardSelectionService, HeldCardStoredQueryService, HeldCardEvidenceWriter, HeldCardCollector, HeldCardController, HeldCardResponses.
- Create `backend/financial-service/src/main/resources/db/migration/V28__held_card_evidence.sql` only after rechecking next free Financial version.
- Modify `datasource/domain/SourceKind.java`, `datasource/application/DataSourceAssembler.java`, `datasource/application/DataSourceDisconnectService.java`, source naming/loaders as needed, `sync/application/SyncJobWorker.java` and `SyncJobIntake.java` under Financial main Java package.
- Create Gateway `datasource/HeldCardGatewayController.java`, `RestHeldCardClient.java`, `HeldCardResponses.java` under `backend/gateway-api/src/main/java/com/ssafy/apseogage/gateway/`.
- Tests: Financial `heldcard/HeldCardConnectionTest.java`, `HeldCardCollectionTest.java`, `HeldCardControllerTest.java`; Gateway `datasource/HeldCardGatewayControllerTest.java`.
- Docs: `docs/api-spec/endpoints/held-card.md`, endpoint registry, DS/SYNC notes, `docs/ERD.sql`, `docs/schema-ownership.md`.

**Interfaces:**
Consumes existing `HeldCardQueryService.list(long)`, `transactions(long,String,LocalDate,LocalDate)` and `bills(long,String,YearMonth,YearMonth)`; existing `InternalContext`, authenticated Gateway scope, `ProviderBusinessBinding.Identity(publicId,createdAt)`.
Produces these public JSON contracts, all through Gateway with selected store header as existing DS APIs:

```typescript
type HeldCardCandidate = {
  selectionToken: string; expiresAt: string; issuerName: string;
  cardName: string; numberMasked: string; withdrawalWeekday: number;
  connectedSourceId: string | null; connectionStatus: string | null;
};
type HeldCardCandidates = { cards: HeldCardCandidate[]; provenance: 'EDUCATIONAL_PROVIDER' };
type HeldCardConnectRequest = { selectionToken: string };
type HeldCardConnection = { dataSourceId: string; type: 'HELD_CARD'; nextAction: 'INITIAL_SYNC' };
type HeldCardTransaction = {
  transactionId: string; date: string; time: string; merchantName: string;
  categoryName: string; amount: number; status: string; billed: boolean;
  paymentStatus: string;
};
type HeldCardBill = {
  month: string; week: number; billingDate: string; totalAmount: number;
  status: string; paymentDate: string | null; paymentTime: string | null;
};
type HeldCardPage<T> = {
  dataSourceId: string; items: T[]; page: number; size: number; totalElements: number;
  provenance: 'EDUCATIONAL_PROVIDER'; coverageStatus: 'UNKNOWN'; analysisApplied: false;
};
```

Paths match design §6. Assign fresh `HC-01`..`HC-05` if registry confirms no existing HC prefix; never use CARD-*.
Queries: transactions optional `from`/`to` ISO dates, page default0, size default20/max100; bills optional from/to YYYY-MM, same page convention. Stable date/time/provider ID and month/week sorting. Page inputs bounded nonnegative. Omitted dates mean stored history, not a provider call.
Provider card HMAC stays internal. Selection tokens are 32 random bytes base64url, SHA256 stored, 10-minute TTL. Identity generation is persisted binding publicId + createdAt; no new imaginary binding version. Use idempotency receipt per user/business/operation/key and include store/source/token hash in request digest. Replay same completed request before candidate expiry; different payload409. No raw candidate token in receipts.
Connection creates REAL SSAFY_FINANCE `data_source` using binding credentialRef; no mock fallback. Require store for new connection. Same card under business/provider is unique even disconnected; reconnect explicitly targets same source and same store with a fresh candidate.
Add six tables described by design with same-schema FKs/unique indexes. Evidence DTOs may be JSONB with explicit stable key columns; revision payload contains allowlisted port fields only. Revisions store canonical projection hash, not claimed provider raw hash. SourceRecord has namespaced stable external ID (`held-card:transaction:...`, `held-card:bill:...`), no bank-normalizer invocation.
Worker selects held-card before cash branch, chunks transaction31days/bills12months, renews lease between calls, preserves accepted job range. Requery original range (at most36months) on incremental to catch changes, not only latest bank watermark. Persist only while lease/source binding active; source disconnected or changed during provider call means no new evidence. Preserve partial successes and failure slices; no empty-success on unsupported mock mode. Never claim full observed coverage.

- [ ] Step 1: Add DB-backed failing tests with mocked read-only HeldCardPort and real services. Representative assertions:
```java
assertThat(secondConnection.dataSourceId()).isEqualTo(firstConnection.dataSourceId());
assertThat(jdbc.queryForObject("select count(*) from financial.held_card_link", Long.class)).isEqualTo(1L);
assertThat(jdbc.queryForObject("select count(*) from financial.cash_flow_event", Long.class)).isZero();
```
Test expiry, wrong user/business/store, replay after expiry, same key different payload, concurrent tokens same card, disconnect/reconnect source retention, provider identity change, missing provider mode. Test two purchases 12000+18000 persist total30000, duplicate rerun unchanged, cancellation updates same row plus revision, empty bills, partial failures, lease loss/disconnect during call. Add real Gateway authorization/route tests.
- [ ] Step 2: Run `:financial-service:test --tests '*HeldCard*'` and capture RED caused by missing classes/behavior, not unrelated environment failure.
- [ ] Step 3: Implement DTO/SQL/repositories/application/controller/worker above. Use transaction callback around DB-only consume/write and unique/advisory lock pattern already in repo. Protocol shape:
```java
// No external IO while holding transaction locks.
var currentCards = query.list(businessId);
return transaction.execute(status -> repository.consumeAndConnect(command, currentCards, clock.instant()));
```
Keep existing source/lease state checks inside DB transaction. No catch-and-continue within aborted PostgreSQL transaction.
- [ ] Step 4: Run targeted tests, datasource/sync regressions, ArchitectureRulesTest and migration tests. Update only table-count expectations when new table presence is asserted. Record actual counts.
- [ ] Step 5: Document contract and write task report (no commit). Review this deliverable before dependent UI.

## Task 2: Import provenance, immutable analysis evidence and deterministic dataset

**Files:**
- Create Financial `importfile/domain/ImportProvenance.java`, `twin/domain/DataProvenance.java` and next free migration `V29__import_analysis_provenance.sql` (recheck after Task1).
- Modify Financial `importfile/application/DeliveryImportService.java`, `importfile/infrastructure/DeliveryImportRepository.java`, `importfile/presentation/InternalDeliveryImportController.java`, response classes; Gateway `importfile/DeliveryImportGatewayController.java`, `RestDeliveryImportClient.java`, `ImportResponses.java`.
- Modify Financial `twin/infrastructure/BaselineInputReader.java`, `twin/application/TwinVersionWriter.java`, frozen baseline DTO/serializer and Twin response metadata; Simulation `baseline/application/BaselineFrozenInput.java` and corresponding result metadata (not engine arithmetic).
- Create `scripts/test-finance/pos-fixture.mjs`, `pos-fixture.test.mjs`; update tool README.
- Tests Financial `importfile/ImportProvenanceTest.java`, `twin/BaselineProvenanceTest.java`; Simulation baseline serialization tests.
- Docs IMP/TWIN/baseline-completion, FR-DATA-021 clarification, FR-TWIN and design §7 mapping.

**Interfaces:**
Upload optional multipart `provenance` JSON string with `{kind:'USER_FILE'|'TEST_FIXTURE',datasetVersion?:string,manifestHash?:string}`. Default USER_FILE is a user-supplied file, not certified real data. TEST_FIXTURE requires version nonblank<=100 and lowercase64hex manifestHash. Existing imports without metadata remain UNKNOWN. Freeze additive `dataProvenance` into new baseline input/output, preserve absent historical fields as UNKNOWN:
```typescript
type DataProvenance = {
  kinds: Array<'USER_FILE'|'TEST_FIXTURE'|'EDUCATIONAL_PROVIDER'|'UNKNOWN'>;
  testDataBased: boolean;
  datasets: Array<{datasetVersion:string;manifestHash:string}>;
};
```
Same file/body cannot switch provenance on replay. Existing source uniqueness must not coalesce test and user provenance then label both real. Store per-import metadata, read POS origin through source_record.import_file_id (or verified actual equivalent), include metadata in frozen input hash. Exclusion/time/business/store conditions must match used POS observations, not all imports in DB.
Held-card evidence is reference-only, not automatic financial calculation. Freeze reference summary at Twin build with opaque revision-bound references and `HELD_CARD_RECONCILIATION_UNCONFIRMED` when noncancelled unpaid evidence exists. This is a warning, not a readiness bypass or fabricated payment schedule. Existing confirmed payment assumptions remain required. Extend existing Payment with optional `heldCardEvidenceKey`, `replacesCostOccurrence:{costId,accrualMonth}` and `heldCardPaymentTreatment:'REPLACES_COST_OCCURRENCE'|'ADDITIONAL_OBLIGATION'` (absent=null). Preserve old constructor/wire compatibility. Linked card payments require OTHER/PENDING, same business/store frozen evidence, one evidence key once, no simultaneous `replacesSourceKey`, amount equal to evidence, and explicit user due date. Either replace one active SEPARATE_PAYMENT cost occurrence at exactly equal amount OR explicitly select ADDITIONAL_OBLIGATION (outside all approved operating-cost cash amounts), never both. Replacement retains accrual cost and suppresses only that one future cash row; its confirmed due date resolves the target occurrence's unknown/default-past payment schedule, not unrelated blockers. Missing/paid/withheld/different-amount occurrence is rejected on new approval and stays unresolved on inherited approval rather than silently emitting both. A source cannot mix BILL and TRANSACTION evidence references in a single assumption set while provider lacks a reliable membership relation. Unbilled pending approvals may be referenced; cancelled/paid/billed transactions cannot be used as additional unbilled obligation. No inferred bank matching: user reconciliation and explicit payment state remain required; no real issued bills exist yet. Surface the safe optional linkage in existing assumption modal, not free-text guessing of internal keys.
Dataset function exported `generatePosFixture({asOfDate,version,seed}) -> {csv,manifest}`; asOfDate ISOdate, UTC-independent calendar arithmetic for KST date, previous12complete months and current elapsed dates. Use standard POS parser header/amount conventions from source: 영업일자,결제수단,총매출금액,취소금액,환불금액,순매출금액,주문건수,영업여부; omit merchant store code (public importer binds selected store). Manifest stable row IDs include datasetversion/date/channel; do not add an unsupported transaction-ID CSV column. Manifest lists asOfDate,timezoneAsia/Seoul,schemaVersion,seed,range,sha256(csv),TEST_FIXTURE. No credentials or fixed publicbusinessIDs. CLI writes only user-provided output dir when explicitly invoked, defaults preview summary; do not call shared upload automatically.

- [ ] Step 1: Add failing tests proving provenance frozen after later imports and legacy unknown kept; same bytes/different provenance rejected, mixed inputs retain TEST_FIXTURE. Add deterministic fixture tests:
```js
assert.deepEqual(generatePosFixture(input), generatePosFixture(input));
assert.ok(rows.every(row => row.date <= input.asOfDate));
assert.equal(new Set(priorMonthKeys).size, 12);
```
- [ ] Step 2: Run `node --test scripts/test-finance/pos-fixture.test.mjs` and focused Financial tests to establish RED.
- [ ] Step 3: Implement additive metadata propagation through actual serialized stored input/output; not lookup of current metadata when reading old result. Reuse existing Import validation/idempotency. Fixture uses documented standard file format, no direct DB writes or result injection.
- [ ] Step 4: Run parser roundtrip+Import integration, Twin freeze+Simulation baseline tests; assert same dataset reupload does not increase sales sum/count, twelve consecutive forecast months with exact version IDs.
- [ ] Step 5: Update scoped contracts/reports and submit independent review (no commit).

## Task 3: Existing card UI and test-data analysis labels

**Files:**
- Create `frontend/src/features/held-cards/api.ts`, `HeldCardHistory.tsx`, `held-cards.test.tsx`.
- Modify `frontend/src/pages/ui/onboarding.tsx`, existing data source detail entry in `frontend/src/pages/ui/mypage.tsx`, `frontend/src/features/data-sources/api.ts`.
- Modify `frontend/src/features/importfile/api.ts`, `useDeliveryImport.ts`, existing import form; Twin API types/components presenting baseline and assumptions; generated schema only via existing generation task.
- Tests existing onboarding/mypage/importfile/Twin tests and new held-cards tests. Docs `PROTOTYPE_FINAL_ALIGNMENT.md` data/safety exception only.

**Interfaces:** consumes Task1 JSON exactly and Task2 provenance frozen metadata. Use existing `apiFetch` style and Idempotency-Key stable until operation intent changes. Selected business/store context changes invalidate pending responses and selection tokens.

- [ ] Step 1: Failing UI tests for real candidate, empty/error/retry, connect→SYNC Job→stored history, stale response after business switch, disconnect/reconnect, no FIN_CARDS/timer fallback. Assertions:
```tsx
expect(screen.queryByText('샘플 카드')).not.toBeInTheDocument();
expect(await screen.findByText('30,000원')).toBeInTheDocument();
expect(screen.getByText(/테스트 자료 기반/)).toBeVisible();
```
- [ ] Step 2: Run new Vitest file and affected existing tests; record RED.
- [ ] Step 3: Wire current cardpick without new layout/menu. Render stored approval/bill separately from cash, loading/empty/unissued/unavailable states. Keep unknown dates blank with explanation. Expose history through existing modal. Imported test files show explicit provenance before confirm and results keep label after refresh. Existing assumption modal allows user to confirm payment facts; never silently auto-confirm UNKNOWN.
- [ ] Step 4: Run targeted tests, `npm run typecheck`, changed-file lint and build. Compare current component layout to authoritative downloaded offline prototype for relevant cardpick/modal; record unavailable pixel verification honestly.
- [ ] Step 5: Save report and task review; no commit.

## Task 4: Integrated verification and documentation handoff

**Files:** extend `backend/financial-service/src/test/java/com/ssafy/apseogage/financial/e2e/BaselineE2eTest.java` or create adjacent `HeldCardBaselineE2eTest.java`; `docs/verification/2026-09-18-held-card-storage-analysis.md`, `docs/CURRENT_STATE.md`.
**Interfaces:** exercise actual HTTP/Gateway/Financial/Simulation or existing isolated test harness, explicit local provider stub not claimed live provider. Stored card readback12000+18000; POS fixture normal Import; explicit assumptions; real engine result with12months and same frozen provenance/version on reread.

Harness inspection: existing `BaselineE2eTest` forces mock and directly seeds financial rows, so those paths do not prove normal collection/import. Add a separate property-gated mode with loopback SSAFY read stub (`/member/search` and three held-card query routes), real adapter transport pointed only at loopback, and a private MinIO Testcontainer for `S3ImportObjectStorage`. Create identity-only provider binding after authenticated business creation; do not insert card, import, Twin or result rows. Reuse authenticated HTTP, job polling and jar startup helpers. No live provider credentials or purchase calls. Financial API and batch must share the isolated storage and provider configuration.

Current-cash preparation must also use the normal public bank path: bank-accounts → bank-account-verifications → verification verify → data-sources BANK_ACCOUNT/REAL → INITIAL sync. Extend loopback provider with account-list, openAccountAuth, checkAuthCode and transaction-history endpoints using the existing FinancialAccountPortContractTest fixture contract. The synthetic verification deposit is local-stub only; never call the live provider. One VERIFIED account with provider balance is sufficient for currentCash; do not fabricate historical cash completeness. Historical cashCoverage stays INCOMPLETE, and explicit test assumptions confirm cashScope/reconciliation without changing readiness logic. Fixture transaction rows must match the requested slice (empty slices are valid), not repeat today's row for every historical range.

- [ ] Step 1: Extend existing E2E fixture with test held-card source and provenance through application APIs; write assertions on persisted records, unchanged bank cash and results. Example:
```java
assertThat(result.months()).hasSize(12);
assertThat(reloaded.twinVersionId()).isEqualTo(result.twinVersionId());
assertThat(reloaded.dataProvenance().testDataBased()).isTrue();
```
- [ ] Step 2: Execute focused E2E then covering financial/gateway/simulation suites serially, frontend tests/typecheck/build, Node provider+POS utility tests, `git diff --check`.
- [ ] Step 3: Independent whole-change review with task ledger, fix covered failures and reverify. Do not rerun unbounded workloads or call actual payment writes.
- [ ] Step 4: Record local tests separately from educational-provider adapter calls and shared deployment. No shared feature is claimed available without deployment; user can authorize deployment after code review/publishing. Preserve original mock business and all preparation journals.
- [ ] Step 5: Handoff implemented paths, exact test totals and remaining deployment/real-bill limitations, no fabricated completeness or QA100% claim.
