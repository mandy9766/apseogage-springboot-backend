# S15P21A308-290 / BE-045 anomaly alerts implementation plan

> Use superpowers:subagent-driven-development; execute tasks with failing tests first. No commit/push authorized.

**Goal:** Implement approved deterministic Financial detections, atomic Outbox, Notification receipts and existing public UI.
**Architecture:** Existing Financial Twin transaction and outbox; Notification owns receipts and consent; no cross-schema SQL.
**Tech stack:** Java21/Spring/JDBC/PostgreSQL/Kafka/React.
**Spec:** docs/specs/2026-09-19-be290-anomaly-alerts.md (approved 2026-09-19)

## Tasks
- [x] Financial policy domain: 7 approved rules, boundaries/insufficient data tests, integer-safe arithmetic.
- [x] Financial snapshot reader/writer: same-scope inputs, immutable evidence, unique detection and Outbox in Twin transaction; migration only if required.
- [x] Notification strict event consumer: validate payload, preserve typed evidence, dedup/consent/cooldown/replay, existing APIs and UI.
- [x] End-to-end: real DB sources → normal Twin → actual Kafka → public alert list/detail; existing risk regressions.
- [x] Update requirements/API/event/ERD/verification/current state and independent review.

## Coordination
Only one Gradle invocation in worktree at a time. Financial parent and Notification delegate own separate paths.
437 type settings not yet in Develop; preserve legacy consent, honor optional persisted type map when present and verify full-map migration coexistence.
No new provider integrations, no direct internal calls from FE, no fake successes, no shared deploy.
