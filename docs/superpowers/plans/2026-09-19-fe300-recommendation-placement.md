# FE-010 Recommendation Placement Implementation Plan

> Use superpowers:subagent-driven-development for independent implementation and review. No commits/push/merges without separate user request.

**Goal:** Connect the existing two recommendation controls to actual server search and atomic approval.
**Architecture:** Gateway authorization → Simulation CARD-06 / OPT-02 → existing Job → CARD-07. No new calculator, DB migration or private browser route.
**Tech Stack:** Java 21/Spring, PostgreSQL, React/TypeScript, Vitest, Docker.
**Spec:** docs/specs/2026-09-19-fe300-recommendation-placement.md. User approved additive approval contract on 2026-09-19.

## Constraints
Preserve UI layout and manual editing; only persist user-approved results. Preserve existing response fields. Scope all result reads by business and store. No inferred approval versions or execution months. Preserve 247 work.

## Task 1: Server approval material
- [x] Add Simulation regression assertions for candidate source/operatingPolicy/full placements from frozen inputs, multi-occurrence spacing, pinned cards and wrong store.
- [x] Extend OptimizationResultController and its repository/read assembler additively; expose `approval {source, operatingPolicy, moves}` on each plans[] item. Match CARD-07 request without expectedScenarioVersion (root source supplies it). Existing records supply scope and snapshot values; no migration.
- [x] Run targeted Simulation tests only after coordinating Gradle ownership with root. Review task output.

## Task 2: Public API and live editor
- [x] Add Gateway OPT-02 scoped GET using existing CardGatewayController/client authorization patterns; preserve allowed public errors and OpenAPI.
- [x] Add frontend typed adapter + tests for 200 synchronous preview, 202/reused Job, completed result, INFEASIBLE and version conflict. UI consumes approval objects from server, never reconstructs persisted source values.
- [x] Add isolated recommendation state to LiveScenarioEditor, pass actions/status into existing SimPlace recommendation controls. Save nothing during search. Confirm before CARD-07 approval, invalidate old candidate on edits/scope/version changes, refresh actual draft/Preview after approval.
- [x] Run focused Gateway + frontend tests, type/lint/build.

## Task 3: Integration and handoff
- [x] Extend existing BaselineE2eTest for public recommendation lookup and approval, preserved original until selection and wrong-store isolation.
- [x] Align card.md/opt.md/OpenAPI/prototype exception/current state and verification docs with observed behavior.
- [x] Run sequential relevant service tests and Docker E2E; independent final review. Leave uncommitted.
