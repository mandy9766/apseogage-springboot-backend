# S15P21A308-290 / BE-045 Notification Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development task-by-task.
> No automatic commit/push; user authorized implementation only. Preserve dirty 411 documents.

**Goal:** Authenticated business/user-scoped in-app alert list/detail/read/preferences, real reevaluation alert persistence, and existing frontend integration.
**Architecture:** Kafka → Notification-owned PostgreSQL/Redis → internal REST → authenticated Gateway → existing React prototype.
**Tech Stack:** Java 21, Spring Boot 4.0.8/Jackson 3, PostgreSQL 17.11/Flyway, Kafka, Redis, React/TypeScript/Vitest.
**Spec:** [Approved A/B/C](2026-09-15-notification-internal-contract.md), [internal API](../api-spec/internal/notification.md).

## Global Constraints

- User approved A/B/C on 2026-09-15. Contracts may be finalized for these operations, not falsely marked runtime-tested.
- Worktree: `C:/Users/SSAFY/Desktop/특화프로젝트/S15P21A308/.worktrees/be-card-scenario`.
- Branch: `feature/be-notification-alerts-S15P21A308-290`, base `66d14ab`. Existing 411 changes travel intact.
- Scope: S15P21A308-411 + S15P21A308-290 / BE-045, FR-ALERT-001~011; Push and user threshold editing are Stretch and unsupported inputs must fail.
- Never edit fixed architecture or applied V1 migrations; no cross-schema queries, private frontend calls, new Auth/Redis permission edges or fake success.
- Use `tools.jackson` for Jackson 3; annotation packages remain `com.fasterxml.jackson.annotation`.
- Public IDs only in response; request context is positive internal user/business IDs, caller gateway, UUID requestId.
- Preserve prototype layout at 99%, including removed plan/normal buttons staying removed. Existing sample scenarios can stay explicitly sample; authenticated alert flows must use real public API and show failures.
- Gateway's existing Auth permission cache policy applies. Receipt storage is not in-app disclosure. Future membership revoke/rejoin/Push workflows require eligibility synchronization; no new membership workflow is added here.
- Writes after consent withdrawal must not create receipts: serialize with preference row locks. Stored past alerts remain visible under current Gateway permission.
- Baseline/touched regression tests run freshly; do not reuse BE-010 counts. No commits, pushes, MR actions, development Jira status changes or agent-created nested agents.

## Contract fixed for all tasks

Six methods/routes are the table in NOTI-I01~03. All bodies use JSON. User/business scope comes only from Gateway-derived headers.

List: `{content: Alert[], page:{number,size,totalElements,totalPages}, unreadCount}`; filters severity/type comma lists and read bool, page>=0,size1..100,sort createdAt asc/desc only. Stable timestamp/id order; unreadCount ignores filters.

Alert: `{alertId,type,severity,title,body,previousValue?,currentValue?,changeRate?,causeEventIds:[],relatedRef:{type,id,available:boolean|null}|null,dedupKey,read,createdAt}`. previous/current optional display values are `{label,amount}` (integer KRW); preserve all three metrics in changes/source snapshots.
Detail is Alert plus `{detector:object|null,evidence:[{label,amount}],twinVersion:number|null,changes:[{metric,before,after,unit}],appliedRule:{version,conditions:[{metric,operator,value,unit}]}}`.
Explicit nulls must survive global NON_NULL serialization where contractual; detector is null for reevaluation. Preserve all source metric values and provide no manufactured Financial statistical metadata.

Preferences: `{autoReevaluationEnabled,inAppAlertEnabled,pushEnabled:false,thresholds:{salesDropWarning:-0.15,salesDropCritical:null,materialCostRatioRiseWarning:0.03,settlementDelayDaysWarning:1,recurringCostRiseWarning:0.05,scenarioCashDropWarning:-0.30,cooldownMinutes:1440},updatedAt:string|null}`.
Missing preference returns false/false/false and updatedAt null, without a DB write. PUT requires two booleans, optional push=false, rejects true/custom thresholds/unknown fields. Response adds appliedFrom NEXT_DETECTION. Same values preserve updatedAt and no extra change audit.
PATCH accepts only `{read:true}`, repeats safely and returns `{alertId,read:true,unreadCount}`. POST read-all accepts no body/{}/before offset timestamp, reads createdAt<cutoff, response `{updatedCount,unreadCount}`, preserves first readAt. No mutation retries.

Initial policy version `notification-default-v1`. changes metric/unit: VERDICT/VERDICT, MINIMUM_MONTH_END_BALANCE/KRW, CASH_GAP/MONTH.
Applied conditions use metric VERDICT/CASH_GAP/MINIMUM_MONTH_END_BALANCE; operator CHANGED_TO/APPEARED/MOVED_EARLIER/RELATIVE_DROP_AT_LEAST; value is destination verdict, month, or 0.30 respectively; unit VERDICT/MONTH/RATIO.
Risk worsening: new Cash Gap or earlier Cash Gap month or new CASH_GAP verdict → CRITICAL; new RESERVE_BREACH or >=30% drop from positive previous minimumMonthEndBalance → WARNING. Improvement alone does not alert. For previous<=0 never divide. One alert per source scenario/Twin dedup key; highest severity and all actual changes.
Alert type SCENARIO_RISK_CHANGED; relatedRef is current public result ID, availability null. Cooldown key recipient+business+type+scenario; persisted PG receipt time protects restart/Redis loss, Redis caches committed cooldown only. No severity bypass. CauseEventIds=[] unless domain sources supplied. REPLAY never posts.

## Task 1: Notification persistence, operations and risk consumer

**Files:** Own only `backend/notification-service/**` (excluding unchanged V1). Create `alert/{application,domain,infrastructure,presentation}` units, `preference/` units or a cohesive alert DTO module; keep HTTP validation apart from event policy and SQL.
Add `V2__notification_alert_receipts.sql`, update service-only tests/migration expectations/config. Parent updates docs/ERD afterward from final DDL.
**Consumes:** existing EventEnvelope, IdempotencyGuard, Clock, ErrorCode, RequestIdFilter, PostgresTestSupport; approved contract above.
**Produces:** 6 `/internal` HTTP routes and persisted SCENARIO_RISK_CHANGED processing with DTOs matching above. Report exact DDL/table count and properties.

- [x] Baseline: run `:notification-service:test` with existing Java21/Docker before production edits. Then add focused policy/API/DB tests and observe expected failures.
- [x] New migration retains old global preference rows as legacy (business_id null) without applying them to businesses. Add business-scoped unique key after dropping old user-only unique. Alert recipient `(alert_id,user_id)` stores read/read_at and posting timestamp, joins through alert.business_id. Add source snapshots and configuration/preference/read/create history under notification schema. Existing is_read remains legacy, never used for per-user responses.
- [x] Persist default policy row/version and immutable change history. Load operating thresholds from DB (not a fixed DTO only); preserve applied snapshot on alert. Provide an audited service-level configuration update method for trusted operators, no new public admin API. Prevent silent config history omission.
- [x] Implement tests first for no implicit consent, per-business settings, other-user/business isolation, unknown body fields, string booleans, malformed context, duplicate read, read-all cutoff, non-filtered unread count. Example:
```java
assertThat(service.preferences(7L, 31L).inAppAlertEnabled()).isFalse();
service.updatePreferences(7L, 31L, true, true);
assertThat(service.preferences(7L, 32L).inAppAlertEnabled()).isFalse();
```
  Use public HTTP tests rather than depending on these illustrative service method names. Prefer PostgreSQL-backed integration tests via existing support.
- [x] Add fail-closed internal header filter for only these paths, preserving RequestId. Reject unknown body/query values with 400, internal context 401, absent/foreign alert 404. DTOs never expose PKs.
- [x] Extend EventProcessor after guard, reuse LIVE/REPLAY behavior and guard atomicity. Unsupported ANOMALY_DETECTED detailed producer remains out of scope; preserve its existing transport-count behavior explicitly without inventing alerts.
- [x] Risk policy tests: SAFE→CASH_GAP CRITICAL, RESERVE_BREACH→CASH_GAP CRITICAL, SAFE→RESERVE_BREACH WARNING, .30 inclusive drop, .2999 no drop, prior<=0 no division, recovery none, Cash Gap earlier vs later, max severity and consistent dedup.
- [x] Receipt posting locks preference row and checks consent again in same transaction. Replayed events/different envelope UUID same dedup/no recipients/same cooldown don't create extra user alerts. Never automatically backfill old suppressed events after consent.
- [x] PG transaction locks serialize same recipient/type/scenario cooldown; Redis updated only after commit. Cache failure cannot roll back already committed alerts or lose cooldown correctness. Test rollback then retry and Redis miss/failure.
- [x] Run touched unit/API/Postgres/consumer/migration/ArchUnit tests, then service test+bootJar. Report test commands/counts and any runtime limits. Do not run Gradle concurrently with parent's shared checks without coordination.

## Task 2: Gateway authenticated six-operation transport

**Files:** `backend/gateway-api/.../notification/NotificationGatewayController.java`, `RestNotificationClient.java`, `NotificationResponses.java`, service config, `notification/NotificationGatewayTest.java`; exact ALERT_NOT_FOUND addition to all five common ErrorCode enum copies and NOTIFICATION_INTERNAL_BASE_URL forwarding in local/prod Compose.
**Consumes:** Task1 DTO contract (wire only; no cross-module imports), GatewayUserContext/UserPermissions existing auth path.
**Produces:** ALT-01~06 under `/api/v1/businesses/{businessId}`, OpenAPI schemas for frontend generation.

- [x] Write transport tests first using existing Gateway test server pattern. Assert no caller-supplied identity forwarding, actual user/business mapping, no store scope leakage, six exact method/path/body/query mappings.
- [x] Implement typed DTO decoding and validation. Use Java HttpClient with connect/request timeouts bounded by 2s total (one GET retry only if budget remains; no POST/PATCH/PUT retries). Error-code allowlist; 404→ALERT_NOT_FOUND, internal401/5xx/malformedpayload→503, validation→400, no raw upstream messages.
- [x] Enforce business ownership before any HTTP, unknown request fields/types rejected. Response IDs/required fields/enums/counts/timestamps must be valid; explicit nulls per contract retained.
- [x] Add existing ALT public ALERT_NOT_FOUND 404 to the five parity-owned ErrorCode copies if absent; verify common parity. Forward the already documented NOTIFICATION_INTERNAL_BASE_URL into both Compose Gateway environments and use localhost:NOTIFICATION_PORT for IDE local config. Preserve ports/topology/service ownership.
- [x] Run focused Gateway tests, OpenAPI generation test and bootJar; no Notification module DTO imports.

## Task 3: Existing frontend API integration

**Files:** `frontend/src/features/alerts/{api,model,useAlerts,index}.ts[x]`, focused tests; existing `pages/ui/alerts.tsx`, `pages/ui/shell.tsx`, `pages/ui/diagnostics.tsx`, `app/prototype/PrototypeV7App.tsx` and `app/App.tsx` only if required by current routing; generated OpenAPI type file as actual project convention.
**Consumes:** Task2 public ALT routes, existing authenticated API client/useBusiness. Parent reads current routing and current prototype before this task.
**Produces:** real alert bell/list/detail/read and existing MyPage notification consent controls, preserving visual structure.

- [x] Write Vitest tests first for loading/empty/error/retry, read failure preserves unread state, same-user other-business reset, stale result ignored, detail source values/no fabricated metadata, settings save/failure/no initial consent.
- [x] Shared provider/hooks scope cache to user/business; AbortSignal on scope changes; controls use existing API client. Explicit sample scenarios stay sample. Authenticated failure cannot fall back to LF_DATA.
- [x] Map importance WARNING/CRITICAL to important filter; INFO reference. Preserve panel widths/layout, wire existing buttons, do not restore removed plan/normal buttons. Detail lookup uses clicked alertId, no fixed demo detail. Safe target routing must handle null availability and target 404.
- [x] Current active page is FirstDashboard in diagnostics.tsx, whose `평소와 다른 점` section is a two-column card grid (gap16,padding26), not the unused legacy AlertCenter. Connect this actual page and bell, preserving its summary positions/card layout. No invented timeseries/bands or active-duration amounts when source has none; show source comparison/unknown in the existing space. The other diagnosis summary/cashflow remains explicitly sample.
- [x] Clicking the bell alert passes its actual ID into the existing diagnosis alert area; show actual detail within the existing card/detail area, not the old removed plan/normal actions or a redesigned standalone page. Align unread count in bell, summary/list and read actions.
- [x] Verified Develop66d14ab has no Gateway SIM-02/RES/SCN/transaction detail routes. Do not invent or implement those unrelated routes or navigate to a sample result. Show explicit target-unavailable/not-yet-connected text; a reusable optional target adapter must treat null/false availability and 404 safely when that public route is later available. Record this concrete deep-link dependency instead of claiming completed result navigation.
- [x] MyPage exact enabled mappings: current `저장한 계획이 위험해질 때` row becomes `활성 계획 재평가 알림` => autoReevaluationEnabled, `앱 알림` => inAppAlertEnabled. Keep unsupported per-type toggles and Push/Kakao/email/threshold edits disabled with accurate reasons, not one boolean falsely governing all switches. Show actual default cooldown and save failure.
- [x] Wire current MyPage disabled notification controls to GET/PUT only after business selected, no fake pending success. Preserve other unconnected sections (DS) and teammate business-switch implementation.
- [x] Run focused tests then frontend full tests/typecheck/lint/build. Generate types from real built Gateway OpenAPI; validate generated parity.

## Task 4: Integration, documentation and review

**Files:** approved public/internal ALT, Spec/OQ/Event enum/ERD/schema ownership/CURRENT_STATE and verification report. Temporary integration harness outside repository under task .codex-tmp only.

- [x] Parent records user approval and OQ-050/051 decisions, aligns API fields/readiness and exact DDL ownership without altering frozen specs/history.
- [x] Build/start task-owned local Notification/Auth/Gateway + isolated PG/Redis/Kafka; preserve any existing user containers/processes. No production DB or external finance writes.
- [x] Through valid JWT/Gateway create explicit preferences, publish valid synthetic SCENARIO_RISK_CHANGED into task Kafka, observe real list/detail/read/settings responses. Assert second user/business isolation, duplicate/cooldown/withdrawal/replay and 503 on unavailable Notification. UI receives actual public responses.
- [x] Browser verify existing bell/list/detail/consent and failure; save screenshots only if useful. Fixture-backed local live HTTP is not deployed production integration.
- [x] Independent task code reviews and final whole-diff review; address important findings. Run required regression checks for final edits and record exact evidence, warnings, missing Financial producer/Push scope.
- [x] Update 411 progress to contract-approved but awaiting MR; preserve currently Done 290 status. No commit/push/MR until explicit user request.
