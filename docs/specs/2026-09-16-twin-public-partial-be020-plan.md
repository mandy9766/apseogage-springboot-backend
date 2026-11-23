# BE-020 공개 부분 결과 연결 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development. Steps use checkbox syntax. One implementer at a time; controller handles docs and integration checks. No worker commits/pushes.

**Goal:** 승인한 영속 최초 분석·부분 결과·기존 화면을 연결한 뒤 기존 #259 MR 브랜치에 발행한다.

**Architecture:** Financial owns durable TWIN_BUILD jobs and frozen Twin projections. Gateway authenticates and maps public identifiers. Frontend displays partial results honestly; no replacement forecast engine.

**Tech Stack:** Java 21 / Spring Boot / JdbcClient / PostgreSQL / Kafka Outbox; React / TypeScript / TanStack Query / Vitest.

**Spec:** [승인 설계](2026-09-16-twin-public-partial-be020.md)

## Global Constraints

- Preserve `docs/아키텍쳐_v2.html`; frontend keeps the final prototype layout.
- Preserve Develop V1~V16, BE-019 idempotency/REQUIRES_NEW and immutable Snapshot semantics. Authorized Develop integration moves only unmerged feature baseline/job migrations to V17/V18.
- Automatic Twin refresh and AUTOMATIC_REEVALUATION_ENABLED remain false.
- Missing money is null/INCOMPLETE, never zero or demo data; public simulationReady remains false without a complete engine result.
- No private API calls from browsers, raw internal PK exposure, unrelated edits, new MR, merge, deploy, or force push.
- Scope is existing feature/be-baseline-forecast-S15P21A308-259 worktree. Controller alone commits/pushes after verification.

## Shared transport interfaces

Internal prefix `/internal/twin-builds` uses authenticated `InternalContext` and numeric headers.
POST `/internal/twin-builds` accepts `{reason,baseDate?}` and UUID key, returns status 202/200 with
`{jobId,type:"TWIN_BUILD",status,retryOfJobId?}`. GET `/internal/twin-builds/jobs/{jobId}` returns
`{storeId,job:{jobId,type,status,stage,progressPercent,retryable,errorCode,errorMessage,resultRef,retryOfJobId}}`.
`resultRef` after success is `{twinVersion:number}` (no internal PK). POST same path + `/retry` returns
`{storeId,job:{jobId,type,status,retryOfJobId}}`, 202/200. GET `/internal/twin-builds/current-job` scoped store
returns wrapper or JOB_NOT_FOUND; this supports safe server restoration.
GET `/internal/twin-views/current`, `/internal/twin-views/versions/{version}` returns approved TWIN view,
GET `/internal/twin-views/baseline?twinVersion=&include=` returns approved baseline view. Numeric scope fields
must not be included in public projection. Gateway adds public businessId/storeId.

Public routes are existing TWIN-01~03/05; latest job restore uses
GET `/api/v1/businesses/{businessId}/stores/{storeId}/twins/build-job` (TWIN-01 companion, no new business operation).
Shared JOB-01/03 retain current IMPORT behavior and add TWIN_BUILD fallback only on JOB_NOT_FOUND, never on 5xx.

### Task 1: Financial durable build and public-safe projections

Files: create `twin/application/TwinBuildService.java`, `TwinBuildWorker.java`, `TwinViewService.java`;
`twin/infrastructure/TwinBuildRepository.java`, `TwinBuildListener.java`; `twin/presentation/TwinBuildController.java`,
`TwinViewController.java`; new Financial V18 migration. Add focused domain/HTTP/DB tests in matching test packages.
Modify Financial ErrorCode, PublicId, application profiles and migration test expectations only as needed.

Interfaces: implements the shared internal routes above; consumes existing TwinVersionWriter.create(scope,reason,key)
and stored BaselineProjection. Keeps implementation in Financial; no Gateway/FE edits.

- [x] Add failing real DB/HTTP intake test: `assertThat(second.jobId()).isEqualTo(first.jobId());`;
  assert one job/outbox for same UUID, 409 changed request, 409 active other key, 422 unconfirmed candidates.
- [x] Run focused `:financial-service:test --tests '*TwinBuild*'` and record missing behavior RED.
- [x] Implement repository SQL unique scope/idempotency, separate active-scope constraint, request hash,
  persisted generation key/eventId, worker lease/token fencing, safe recovery and original-input retry.
  Use existing writer's immutable capture; never put different target scopes behind same key.
- [x] Add tests for crash after writer success before job completion, late obsolete worker,
  failed completion rollback, retry only FAILED/retryable with a stable original generation key.
- [x] Implement controllers/projection: `assertThat(body.at("/monthly/0/cashIn").isNull()).isTrue();`
  and `assertThat(body.path("simulationReady").asBoolean()).isFalse();` with a real partial fixture.
  Baseline GET must preserve 12 distinct months, fixed IDs and null risk. Old versions do not query current data.
- [x] Add V17→V18 data-preservation and migration structure tests. Run focused tests and Financial full suite once.
- [x] Self-review and report exact routes/DTO fixture, RED/GREEN evidence and modified files. No commit.

### Task 2: Gateway public Twin and shared Job routing

Files: create `gateway/twin/TwinGatewayController.java`, `RestTwinClient.java`, `TwinResponses.java` and tests;
modify `importfile/DeliveryImportGatewayController.java` or extract shared Job controller without duplicate mappings;
update ErrorCode/OpenAPI test artifacts. Preserve existing imports and ownership checks.

Interfaces: consumes Task 1 HTTP routes. Produces public TWIN-01~03/05, build-job and JOB-01/03.

- [x] Add failing MVC test for authenticated TWIN intake 202 and public Location; fail unknown store 404 before transport.
- [x] Add transport test using real local stub HTTP for context headers, error mapping, empty/invalid response fail-closed.
- [x] Implement strict path/version/include/reason validation, allowlisted JSON shape (no raw internal records),
  public ID scope augmentation and ETag from twinVersion. Preserve 200 idempotent replay status.
- [x] Add Job dispatch tests: IMPORT success unchanged, JOB_NOT_FOUND falls back to Twin;
  500 does not fall through; unauthorized original job store prevents retry.
- [x] Run focused Gateway tests then full Gateway tests/OpenAPI export. Report red/green plus shared public DTO fixture.

### Task 3: Existing prototype real analysis and partial views

Files: create `frontend/src/features/twin/{api.ts,model.ts,useTwin.ts,TwinAnalysis.tsx,TwinReport.tsx}` and tests;
modify only integration seams in `pages/ui/onboarding.tsx`, `diagnostics.tsx`, dashboard and plan-entry controls
required to remove live demo fallback. Use existing shared auth/business client and Job UI where suitable.

Interfaces: consumes public Task 2 routes and response fields; selected business/store drives all query keys.
Keep public baseline `monthly[].revenue` distinct from cash metrics. No frontend financial engine.

- [x] Failing tests intercept shared HTTP client; partial fixture renders revenue and 자료 부족, not cash zero.
  `expect(screen.getByRole('button',{name:/시뮬레이션/})).toBeDisabled()` when simulationReady=false.
- [x] Test intake is explicit, stable UUID on retry/reload, server Job restore, timeout is not job failure,
  401/404/5xx never produce demo results; old-scope responses cannot overwrite new scope.
- [x] Implement real analysis/report/diagnosis integration at existing rendered entry points, not unused demo routes.
  Restore only identifiers, no financial payload/tokens in browser storage; scope by authenticated user too.
- [x] Maintain original sections/styles and disclose missing risk/available cash/ACTIVE result in their positions.
  No random timers/percentages for actual requests. Test all directly reachable simulation entrances in touched views.
- [x] Run focused Vitest, all frontend tests, tsc and build; report rendered routes, evidence and remaining runtime limits.

### Task 4: Integrated verification and publishing

Controller maintains API TWIN/JOB/internal Financial, Event, ERD/schema ownership, CURRENT_STATE and review record.

- [x] Inspect task review findings and resolve concrete gaps via original implementer before integration.
- [x] Run Financial, Gateway, Simulation suites and bootJar from same source with Docker; FE test/typecheck/build.
- [x] Validate exact public JSON fixtures against FE mappings and exercise local/test HTTP when available (stub/MVC/DB; deployed authenticated E2E remains unrun).
- [x] Review entire follow-up diff. Read commit-push conventions, fetch again and compare remote work.
- [x] Stage reviewed task paths only, commit `[S15P21A308-259] feat: 최초 분석과 부분 기본 예상 화면 연결`,
  push same feature branch, verify remote SHA; prepare one complete MR body Markdown. No MR create/merge.

Publication evidence: implementation `567b434d` pushed to the existing MR !148 branch; remote SHA verified.
Follow-up publication record is documentation-only. Full #259 acceptance and authenticated E2E remain incomplete.
