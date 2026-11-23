# 세션 버전 폐기 보완 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task.

**Goal:** 재사용 감지 후 같은 초 발급 토큰 및 오래된 Redis 캐시로 접근할 수 없게 하고 즉시 재로그인을 허용한다.
**Architecture:** Auth core DB의 단조 증가 세션 버전과 JWT sv를 비교한다. Gateway 공통 인증 필터는 매 보호 요청마다 AUTH-I17을 직접 조회하며 사업장 권한 캐시는 그대로 둔다.
**Tech Stack:** Java21, Spring Boot, JPA/PostgreSQL/Flyway, Redis, JJWT, MockMvc, Testcontainers.
**Spec:** docs/specs/2026-09-19-session-version-revocation.md

## Global Constraints

- 모든 Access 폐기 경로는 같은 app_user 행 잠금으로 직렬화한다.
- sv 정수 claim 및 GET /internal/auth/users/{userId}/session-state, userId/active/sessionVersion 응답.
- 세션 상태 조회에는 Redis나 로컬 캐시를 사용하지 않는다.
- 인증 상태 미확인은 503 SERVICE_UNAVAILABLE, 비활성/버전 불일치는 401 ACCESS_TOKEN_EXPIRED.
- 레거시 sv 누락은 401 ACCESS_TOKEN_EXPIRED로 재발급 유도, 비정상 sv는 401 UNAUTHORIZED.
- 공개 로그인/재발급 응답 DTO 및 고정 아키텍처는 변경하지 않는다.
- Auth 먼저 배포한 뒤 Gateway 배포. 실제 배포는 하지 않는다.
- 원문 토큰·실제 키·개인정보 로그 금지. 테스트 키·픽스처만 사용.
- 동일 worktree에서 다른 작업의 변경을 stage하지 않는다. 원격 push는 controller만 한다.

### Task 1: Auth 및 Gateway 세션 버전 검증과 전체 회귀

**Files**
- Auth: auth/domain/AppUser.java, auth/application/SessionService.java, auth/infrastructure/JwtProvider.java,
  auth/infrastructure/AppUserRepository.java, 필요시 SocialAccountResolver.java 등 잠금 없는 발급 경로.
- Create Auth: application SessionStateService, presentation SessionStateController 또는 기존 PermissionController 내 좁은 endpoint,
  session-state 응답 record, db/migration/V8__add_session_version.sql (번호 재확인).
- Gateway: auth/infrastructure/GatewayJwtVerifier.java, auth/web/GatewayAuthenticationFilter.java,
  auth/infrastructure/GatewayJwtConfiguration.java, auth/application/AuthServiceClient.java,
  auth/infrastructure/RestAuthServiceClient.java; session-state DTO/검증 helper는 좁은 책임으로 분리.
- GatewayUserContext.java의 시각 판정 제거/대체. UserPermissions의 더 이상 쓰지 않는 시각 비교 메서드 제거.
- Auth/Gateway 관련 단위·HTTP·DB·Redis·동시성 테스트. 기존 fixtures는 신규 claim/endpoint 계약에 맞춘다.
- Backend 밖 파일은 수정하지 않는다. 문서와 ERD는 controller가 작성한다.

**Interfaces**
- Consumes: AppUser.publicId(), status(), existing user row lock and transaction boundaries.
- Produces: AppUser.sessionVersion():long; invalidateSessions(now) increments version exactly once per invalidation.
- JWT sv is nonnegative integral long; no floating/string coercion.
- Internal response JSON example: {"userId":"usr_example","active":true,"sessionVersion":1}.
- Unknown users: matching requested userId, active=false, sessionVersion=null.
- Gateway uses 1 second Auth lookup timeout and never treats malformed/null response as valid.

- [x] Step 1: Add failing tests before production edits:
  fixed Clock same second signup/open -> rotation -> replay -> old and rotated JWT invalid;
  new login -> new sv valid; repeated invalidation increments; malformed and legacy sv behavior.
  Independently expected counters: initial0, after replay1, relogin1, next invalidation2.
- [x] Step 2: Run focused RED tests with JDK21/Gradle8.14.4 and report the actual failure.
- [x] Step 3: Implement Auth DB column, atomic locked increments and fresh locked issuance.
  Avoid stale managed JPA entity after waiting on lock; verify actual DB current version.
  New registrations must not break. All existing issuer call sites must supply real version.
- [x] Step 4: Add fresh DB-only internal endpoint and Gateway transport/validator/common filter checks.
  Test timeout/null/wrong-user/malformed response and stale Redis even when deleting it fails.
- [x] Step 5: Adapt old time-boundary tests to exercise real version gate, not remove security assertions.
  Include anonymous public bypass and protected route enforcement, no test-only production bypass.
- [x] Step 6: Verify schema upgrade from core V7 preserving users and applying version default0.
  Verify concurrent issuance/revocation ordering with deterministic synchronization rather than sleeps.
- [x] Step 7: Run Auth/Gateway full tests and bootJar once; retain honest warning/failure record.
  Command: gradle :auth-service:test :gateway-api:test :auth-service:bootJar :gateway-api:bootJar --offline --no-daemon.
- [x] Step 8: Review scoped diff, commit only backend task paths using [S15P21A308-319] fix message.
  No push, merge, new worktree or subagent dispatch. Report TDD evidence and any limits.

Runtime: use existing ASCII junction C:/Users/SSAFY/AppData/Local/Temp/codex-refresh-reuse-20260919.
JAVA_HOME=C:/Users/SSAFY/Desktop/특화프로젝트/.codex-tmp/be231-java21/jdk-21.0.12.1+1.
Gradle=C:/Users/SSAFY/.gradle/wrapper/dists/gradle-8.14.4-bin/92wwslzcyst3phie3o264zltu/gradle-8.14.4/bin/gradle.bat,
-g C:/Users/SSAFY/.gradle. Docker is working; escalation may be needed. One Gradle execution at a time.

### Task 2: 문서 정합성과 최종 인계 (controller)

- [x] AUTH-I17, JWT sv 및 폐기/재발급 정책을 기존 editable API/ERD/current-state에 반영.
- [x] 공개 OpenAPI 생성 후 프런트 schema drift 검사와 세션 재발급 회귀 실행.
- [x] Task1 독립 리뷰와 전체 브랜치 리뷰에서 중요 지적 해결.
- [x] 검증 문서를 실제 결과로 갱신. 고정 아키텍처/Event/ENGINE_VERSION 유지.
- [ ] 최신 원격 재확인 후 작업 브랜치만 push. 원격 SHA 일치 확인.
- [ ] Draft 이유가 해소됐는지 증거로 판정하고 MR 제목·본문 MD 전달. MR 생성/병합/배포 없음.
