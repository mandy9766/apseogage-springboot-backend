# S15P21A308-240 / BE-009 Import 구현 계획

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox syntax for tracking.

**Goal:** 날짜 없는 쿠팡이츠 명세를 원본과 함께 저장하고 기존 화면에서 인증된 공개 Import 경로로 완료 결과를 조회한다.

**Architecture:** Gateway → Auth 권한 확인 → Financial API의 검증/접수 → 기존 Financial Outbox/Sync Topic → Financial Batch 저장을 사용한다. Private S3와 Financial 소유 DB를 사용하며 저장 완료는 현금흐름 반영과 분리한다.

**Tech Stack:** Java 21, Spring Boot 4/Jackson 3, PostgreSQL/Flyway, Kafka, Private S3/MinIO, React/TypeScript.

**Spec:** [사용자가 구현을 승인한 저장·완료 계약](2026-09-14-delivery-statement-storage-contract-be009.md).

## Global Constraints

- S15P21A308-240 / BE-009, FR-DATA-009·010·011, FR-NORM-001·003, BR-001·002.
- 사용자 2026-09-14 `구현해줘`로 위 구체 계약의 구현 승인. 팀 전체 READY나 배포 승인을 의미하지 않는다.
- 현재 240 브랜치/기존 worktree 유지. 커밋·푸시·병합 금지. 기존 변경 13개 문서와 root 418/ai.zip 보존.
- 고정 `docs/아키텍쳐_v2.html` 수정 금지. 프로토타입 배치·스타일 99% 유지.
- 원본 bytes 20 MiB, 데이터 10,000행, 검증 유효기간 1시간. 기존 파서/자원 제한 재사용.
- 명세 저장은 `createdEvents=0`, `cashFlowStatus=NOT_APPLIED`, 기간 둘 다 NULL. 날짜 추정/필수 입력 금지.
- `SUCCEEDED`는 행·결과·Job·processed_event의 동일 DB commit 이후만. 실패를 성공/0원으로 대체하지 않는다.
- 새 Migration만 추가. 원본 S3 I/O는 업무 저장 트랜잭션 밖. 재실행은 고정된 원본/해석/정책 사용.
- 테스트 먼저 실패를 관찰하고 구현한다. 실제 외부 계정/운영 데이터에 쓰는 테스트는 실행하지 않는다.

### Task 1: Financial 원본·검증·접수·Batch·조회

**Files:**
- Create under `backend/financial-service/src/main/java/com/ssafy/apseogage/financial/importfile/{application,domain,infrastructure,presentation}/`: `DeliveryImportService`, `DeliveryImportWorker`, `DeliveryImportRepository`, `ImportObjectStorage`, S3 adapter, Kafka listener, internal controller and focused DTOs.
- Create `backend/financial-service/src/main/resources/db/migration/V6__delivery_statement_import.sql`.
- Modify Financial `build.gradle`, `application.yml`/batch profile as required; mirrored `common/api/PublicId.java` and `common/error/ErrorCode.java` in all five services only for approved validation prefix/errors (keep parity).
- Tests under Financial `importfile/`, including real PostgreSQL transaction/replay tests and HTTP-bound storage adapter tests.

**Interfaces:**
- Uses `CoupangEatsStatementParser.parse(byte[])`, existing InternalContextResolver/Clock/OutboxAppender/Topics/EventEnvelope.
- `POST /internal/imports/validate`: numeric trusted X-User-Id/X-Business-Id/X-Store-Id plus X-Internal-Caller and requestId; multipart file/importType/platform; IMP-01 body.
- `POST /internal/imports`: same scope; Idempotency-Key UUID, `{validationId,errorRowPolicy}`; 202 new/200 replay, `{jobId,type:"IMPORT",status}`.
- `GET /internal/imports/{importId}`: same full scope; IMP-03 response with explicit nullable periods/processedAt.
- `GET /internal/import-jobs/{jobId}`: user/business internal context, returns **private** `{storeId: internal numeric ID, job: JOB-01 body}` so Gateway can check the authorized store before unwrapping.
- `POST /internal/import-jobs/{jobId}/retry`: same scope; failed retryable job only, new Outbox for fixed input/policy, bounded retries. Private wrapper as above with job acceptance; no changed row policy in retry.
- Event payload exactly `{jobId,jobType:"IMPORT",importId,storeId}` on existing FINANCIAL_SYNC_REQUESTED; envelope businessId. Do not expose S3/raw data.
- `ImportObjectStorage`: `put(byte[] bytes, String sha256)` returns immutable object location; `read(String location)` returns bounded bytes; no mock fallback in production. Configuration uses existing S3_BUCKET_NAME/S3_ENDPOINT/S3_PATH_STYLE_ACCESS and AWS credential provider conventions, precise additional env names documented in report.

- [x] Write transaction test before implementation. Core assertions:
  ```java
  assertThat(validation.validRows()).isEqualTo(1);
  assertThat(statementCount()).isZero(); // validate alone
  assertThat(acceptAgainSameKey().jobId()).isEqualTo(accepted.jobId());
  processAcceptedEventTwice();
  assertThat(statementCount()).isEqualTo(1);
  assertThat(cashFlowCount()).isZero();
  assertThat(result.status()).isEqualTo("SUCCEEDED");
  assertThat(result.cashFlowStatus()).isEqualTo("NOT_APPLIED");
  assertThat(result.periodFrom()).isNull();
  ```
- [x] Run selected new test; record missing implementation failure. Use known Java 21 runtime with UTF-8 compilation init script.
- [x] Implement V6 metadata additions and `delivery_statement_row` with scoped FK/uniques/checks. Register file datasource without pretending API-connected status. Serialize deterministic parser result digest; reject whole-file structural errors and zero-valid execution. Apply ABORT/SKIP counts and original SHA comparison. Use row-fingerprint length framing, file lock and durable idempotency request hash.
- [x] Implement storage/validation/intake/worker/query and internal HTTP, batch-only listener. Use existing Outbox and processed_event. Only successful final transaction updates 100/completed; preserve success if post-commit acknowledgement fails. Replay completed events harmlessly; reject wrong envelope scope before writes; failed job retries fixed input.
- [x] Verify tests for cross-tenant/store 404, same key different body409, duplicate file409, expiry acceptance, zero valid422, SKIP/ABORT, S3 unavailable/hash mismatch, transaction rollback, concurrent replay, unknown event variants, nullable public fields, bounded reads and no raw errors/logs. Report exact selected test results and interface deviations. Do not commit.

### Task 2: Auth ID mapping and Gateway public transport

**Files:**
- Modify Auth business permission source/BusinessAccess and associated contract tests; Gateway UserPermissions/permission cache consumer.
- Create Gateway `importfile/` controller, Financial client and authorization adapter; job controller for JOB-01/JOB-03 Import branch if none exists; add tests under gateway test importfile/auth.
- Modify `docs/api-spec/internal/auth.md` for additive private mapping; controller maintains import internal contract notes separately.

**Interfaces:**
- Consumes Task1 internal paths and public IMP-01~03/JOB-01 shapes.
- Add `Long internalBusinessId` and `Map<String,Long> internalStoreIds` to Auth private BusinessAccess, populated from Auth-owned entities after active membership/active store checks. Preserve old public fields. Never forward these to public BIZ responses.
- Gateway obtains current authorized user from JWT attribute + permission lookup, resolves path public IDs only against Auth mapping, and builds internal headers itself. An older cache entry lacking IDs refreshes from Auth or fails closed; never parse a ULID as numeric or query core DB.
- Public POST `/api/v1/businesses/{businessId}/stores/{storeId}/imports/validate`, POST same `/imports`, GET same `/imports/{importId}`; JOB GET/POST retry `/api/v1/businesses/{businessId}/jobs/{jobId}`.
- Job private numeric store must be in authorized mapping before returning unwrapped body. Financial 404 must not disclose internal body or be transformed into fake result. Preserve any already existing Simulation Job route without duplicate Spring mappings.

- [x] Write failing Auth mapping test and Gateway request test verifying client-supplied X-Business-Id/X-Store-Id are ignored, inaccessible store404, no downstream call on rejection.
- [x] Run selected tests, observe failure, implement additive mapping with cache compatibility and authorization.
- [x] Implement multipart bytes forwarding with generated boundary and server byte limits, requestId/idempotency propagation, precise upstream error mapping, timeout503, and public Location using actual accepted jobId. JSON errors parsed structurally, no substring matching.
- [x] Verify new/replay status, nullable results, job store rejection, unauthenticated401, unavailable503, no numeric IDs in public bodies, and existing Auth/Gateway regression tests. Do not commit.

### Task 3: Existing delivery-file UI integration

**Files:**
- Modify `frontend/src/pages/ui/onboarding.tsx` only delivery file behavior; shared API transport only if FormData support absent.
- Create `frontend/src/features/importfile/` adapter/hook and tests; reuse existing auth session and job infrastructure.
- Relevant current frontend tests under `frontend/src/app/prototype/connection-flow.test.tsx` and feature tests.

**Interfaces:**
- Consumes Task2 public authenticated IMP/JOB paths using current public business/store selection.
- Keep File objects in transient state, validation/job IDs and minimal scope-scoped recovery metadata in appropriate existing session storage. Never persist file bytes/raw amounts/token.
- Validation with row errors requires explicit SKIP/ABORT user choice in existing file status area. Whole-file errors/0-valid never proceed. Network uncertain intake retry uses same Idempotency-Key.
- Poll persisted Job, fetch IMP-03 on IMPORT resultRef. SUCCEEDED text exactly: `파일은 저장했어요. 현금흐름에는 아직 반영하지 않았어요.`

- [x] Read final prototype delivery area and current frontend/auth/client. Write failing upload flow test: actual FormData File, current scope, acceptance and Job result followed by saved-but-not-applied copy.
- [x] Run selected test and observe failure; implement adapter/hook and minimal existing-area wiring. Disable unsupported delivery platform formats with an accurate explanation; never submit them as Coupang.
- [x] Test validation error/partial choice, request failure no success, same-key retry, reload recovery, scope switch/late response suppression, unauthenticated/missing store states and file removal. Keep layout/style unchanged except mandatory status/error controls in current file area.
- [x] Run frontend tests/typecheck/lint/build and compare delivery area with original. Do not commit.

### Task 4: Integration verification and documentation

**Files:** Existing 13 dirty task documents plus `docs/ERD.sql`, internal Financial mapping and environment/compose config needed by the implemented storage path. Do not modify fixed architecture or old merged specs.

- [x] Wire existing local MinIO credentials/endpoint and production IAM role config to Financial API/Batch without embedding credentials. Verify compose parses; do not deploy production.
- [x] Update ERD and ownership count from actual additions, Event producer/consumer meaning, API implementation/readiness notes, requirements and newest CURRENT_STATE evidence. Document public UI status separately from actual runtime verification.
- [x] Run scoped tests first, then relevant backend suites/bootJar and frontend checks once after fixes. Inspect diff for raw-data exposure/ownership/atomicity; dispatch independent reviewer and address concrete findings.
- [x] Exercise real local HTTP through Gateway/Auth/Financial/Batch with synthetic original and isolated test storage/DB if environment allows. Record actual runtime dependencies if unavailable; test doubles do not establish live integration.
- [x] Verify root preservation snapshot and ai.zip, `git diff --check`, current branch/HEAD. Report uncommitted implementation and evidence; no automatic publish.

최종 실행·리뷰·실제 브라우저 증거는 [검증 기록](../reviews/2026-09-14-delivery-import-verification.md)을 따른다.
