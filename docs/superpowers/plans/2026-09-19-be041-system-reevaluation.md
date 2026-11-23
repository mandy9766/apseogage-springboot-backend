# BE-041 System Reevaluation Implementation Plan

> **For agentic workers:** Use superpowers:subagent-driven-development or superpowers:executing-plans task-by-task. No commits without the user's separate request.

**Goal:** Execute and recover ACTIVE automatic reevaluation without impersonating a user.
**Architecture:** Existing Kafka Consumer and Simulation Job/Outbox/Worker; narrowly scoped Financial internal system read. Preserve private service boundaries and frozen snapshots.
**Tech Stack:** Spring Boot, Java 21, PostgreSQL, Kafka, JUnit, Docker.
**Spec:** docs/specs/2026-09-19-be041-system-reevaluation.md

## Global Constraints
- S15P21A308-289 / BE-041; FR-RES-021, FR-ALERT-001·002, NFR-003·024.
- Automatic execution defaults off; no production activation, Git publishing, or schema ownership changes.

## Task 1 — authenticated system snapshot read
Files: Financial `twin/presentation/SystemTwinSnapshotController.java` and tests; Simulation `engine/application/TwinSnapshotPort.java`, `engine/infrastructure/RestTwinSnapshotClient.java`, `run/application/SimulationJobWorker.java`, adapter tests and test stub.
- [x] Add failing tests for absent/wrong/short token, wrong caller, invalid scope, and valid scoped read; assert user route still requires user context.
- [x] Add `fetchSystemProjectionInputs(long businessId,long storeId,long twinVersion,Money reserve,String requestId)` (default throws) to the port; implement dedicated HTTP request with token and no user header; share response normalization.
- [x] Dispatch system read only for persisted REEVALUATION/TWIN_UPDATED without actor. Run targeted Financial/Simulation tests.

## Task 2 — atomic acceptance and ordering
Files: Simulation `reevaluation/application/TwinUpdatedReevaluation.java`, `run/infrastructure/SimulationJobRepository.java`, `reevaluation/TwinUpdatedReevaluationTest.java`.
- [x] Add real PostgreSQL regression tests: force acceptance exception, verify no processed event/partial cancellation, remove fault and redeliver same event successfully; deliver newer then older version and assert one newest queued Job.
- [x] Execute claim/lookup/cancel/intake inside `transaction.executeWithoutResult`; acquire per-business transaction advisory lock before claim; check existing auto Job version for same store before accepting stale events. Remove swallowed acceptance failures.
- [x] Scope cancellation to store, preserve running/user jobs; require positive exact integer payload identifiers. Run full consumer regression.

## Task 3 — runtime and documentation
Files: `docker-compose.prod.yml`, `.env.example`, `docs/api-spec/internal/financial.md`, `docs/event-contract.md`, `docs/verification/2026-09-19-be041-auto-reevaluation.md`, `docs/CURRENT_STATE.md`; Financial `e2e/BaselineE2eTest.java`.
- [x] Wire token/opt-in envs to appropriate services without enabling defaults.
- [x] Extend actual Docker E2E with ACTIVE plus new approved Twin, real Kafka/system HTTP/Worker/result/notification evidence; preserve manual paths and synthetic fixtures.
- [x] Run affected service checks, inspect diff and request independent review; record actual counts and runtime limits, activation/rollback guidance. No production activation.
