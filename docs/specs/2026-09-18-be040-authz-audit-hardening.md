# 복수 사업장 권한·개인정보 마스킹·감사 보안 하드닝 (BE-040)

작성일: 2026-09-18

Jira: S15P21A308-319 (BE-040) · S15P21A308-356 (BE-040-1) · S15P21A308-357 (BE-040-2)

근거 Requirement:
- FR-AUTH-003 (만료·해지된 자격증명으로 민감 요청을 수행할 수 없다)
- FR-AUTH-005 (사업장 선택) · FR-AUTH-006 (최소 유지 희망 잔액)
- NFR-006 (계좌번호 원문 미저장) · NFR-007 (사업장 격리) · NFR-008 (원문 미노출)
- NFR-011 (Gateway Ownership · 권한 캐시 유일 writer) · NFR-032 (CI Keyed Hash)
- BR-033

관련 API:
- `AUTH-07` 로그아웃 · `AUTH-05` 재발급 · `AUTH-12` 로그인 수단 해제 · `AUTH-14` 비밀번호 재설정 확정
- `AUTH-I01` 권한 조회 (Internal)

관련 Event:
- 없음. **Auth 는 Kafka Producer 를 갖지 않는다** (CLAUDE.md §5). 권한 회수는 동기 Redis 삭제다.

이전 Spec:
- [2026-09-11-business-authz-and-permission-cache.md](2026-09-11-business-authz-and-permission-cache.md) — 권한 캐시 정본. 키는 `edge:perm:{userPublicId}`
- [2026-09-09-gateway-jwt-boundary.md](2026-09-09-gateway-jwt-boundary.md)

---

## 왜 이 Spec 이 있는가

BE-040 의 두 하위 티켓(356·357)은 설명이 상위 완료 기준을 참조만 하고 있어 **무엇을 만들어야 하는지가 비어 있다.** 상위 BE-040 의 완료 기준은 하나다.

> 타 사업장 ID 추측·전환 경합·직접 객체 참조 공격에서 데이터 접근이 차단된다.
> 비밀번호·Token·CI·원본 계좌번호를 로그에 남기지 않는다.

구현에 앞서 **현재 코드가 이미 어디까지 와 있는지** 조사했다. 기반은 대부분 서 있고, 남은 것은 아래 §갭 목록뿐이다. 이 Spec 은 그 갭만 범위로 잡는다.

---

## 현재 상태 (2026-09-18 조사)

이미 구현되어 동작하는 것 — **다시 만들지 않는다.**

| 항목 | 위치 |
| --- | --- |
| `/api/**` 기본 차단 + 화이트리스트, RS256 로컬 검증 | `gateway-api/.../auth/web/GatewayAuthenticationFilter.java` |
| 외부 `X-User-Id` 스푸핑 차단 (헤더 화이트리스트 조립) | 같은 파일 · 고정 테스트 `auth/web/ContextHeaderSpoofingTest.java` |
| Ownership 판정 (`access(businessId)`) | `gateway/auth/application/PermissionLookup.java` · `UserPermissions.java` |
| businessId 를 받는 Gateway Controller **19개 전부** 권한 확인 호출 | 각 Controller 의 private `scope(...)` |
| 권한 캐시 read (DB fallback 없음) | `gateway/auth/infrastructure/CachingPermissionLookup.java` |
| 권한 캐시 write/evict (Auth 단독 writer) | `auth-service/.../business/infrastructure/RedisPermissionCacheWriter.java` |
| fail-closed — Auth 장애 시 `503`, 통과 없음 | `CachingPermissionLookup.of()` |
| 사업장·매장 변경 시 캐시 무효화 | `BusinessService.java:137` · `StoreService.java:82` (`afterCommit`) |
| CI 를 HMAC Keyed Hash 로만 저장 (NFR-032) | `auth-service/.../auth/domain/ProtectedCi.java` |
| 계좌번호 원문 미저장 (NFR-006) | `financial` 스키마는 `account_number_masked` 만 보관 |
| 외부 LLM 전송 전 리댁션 | `ai/ai-service/app/llm/redaction.py` · `prompts.py` 6개 경로 |
| 요청 형식 오류에 입력값·필드 경로를 되비치지 않음 | `ai/ai-service/app/main.py` `on_request_invalid` |

---

## 갭 목록

### BE-040-1 (S15P21A308-356) — 권한·문맥 검증

**G1. 로그아웃이 Access Token 을 무효화하지 못한다.**
Access Token 은 무상태 JWT 라 로그아웃 후에도 만료(최대 30분)까지 유효하다. Refresh Token 만 폐기된다.
근거: `docs/api-spec/endpoints/auth.md` — "`AUTH-07` 의 'Access Token(Redis Cache) 무효화'는 아직 없다 … `S15P21A308-230` 이후 하드닝".
Gateway 에 폐기 목록·세션 버전 등 어떤 무효화 장치도 없음을 확인했다. **FR-AUTH-003 위반이며 이 티켓의 본체다.**

**G2. 권한 캐시 무효화가 일부 경로에서 빠져 있다.**
CLAUDE.md 는 `BUSINESS_MEMBER 변경 · 로그아웃 · 제공자 연결 해제` 세 경우에 즉시 삭제를 요구한다. 현재 `evict` 호출은 사업장·매장 변경 두 곳뿐이다.
- `auth/application/SessionService.java` — 로그아웃(`close`)·전체 종료(`closeAll`) 모두 `PermissionCacheWriter` 를 주입받지 않는다
- `auth/application/IdentityLinkService.java` — 연결 해제 시 무효화 없음
- `auth/application/PasswordResetService.java` — 주석이 스스로 "아직 하지 않았다"고 명시. 당시 대기하던 Redis 작업(`S15P21A308-230`)은 이미 들어왔다

**G3. 하위 리소스 소속 검증(IDOR) — 조사 결과 취약점 없음.**
Gateway 는 `businessId` 에 대한 호출자의 권한만 보고, 경로에 실린 `scenarioId`·`alertId`·`dataSourceId` 등이 그 사업장 소속인지는 도메인 서비스에 위임되어 있다. **위임받은 쪽이 실제로 검증하고 있음을 확인했다** — 조회 쿼리의 `WHERE` 절에 `business_id` 가 들어가 있어 애초에 남의 행이 나오지 않는다.

| 대상 | 스코핑 |
| --- | --- |
| `scenarioId` | `JdbcScenarioRepository.read()` — `WHERE s.business_id AND s.store_id AND s.public_id` |
| `alertId` | `AlertRepository` `SCOPED` 상수 — `WHERE r.user_id AND a.business_id` (수신자까지 더 좁다) |
| `resultId` · `jobId` · `backtestId` · `optimizationRunId` | 전부 `business_id` 조건 포함 |
| `dataSourceId` · `transactionId` · `importId` · `twinVersion` · `accountId` · `ruleId` | 전부 `business_id`(+`store_id`) 조건 포함 |
| `storeId` · `authIdentityId` | 소유자 조건으로 조회 |

내부 PK 를 받는 메서드들은 스코핑된 조회로 이미 해석된 id 를 넘겨받는 *resolve-then-use* 형태라 범위를 물려받는다. 미소유 자원은 `403` 이 아니라 `404` 로 나간다 (공통 규약 §2).

**따라서 G3 은 구멍을 막는 일이 아니라 불변식을 고정하는 일로 바뀐다.** 실제 위험은 둘이다.
- `financial/pattern/infrastructure/RecurringPatternRepository.java:22` 의 `findByPublicId(String)` 은 **스코핑이 없고 호출처가 0건인 죽은 메서드**다. 바로 아래 형제 `findByPublicIdForUpdate` 의 javadoc 이 "읽은 뒤에 소유를 확인하면 남의 행에 잠금을 걸 수 있다"며 `businessId` 를 쿼리에 넣은 이유를 길게 설명한다. 그 설명을 무력화하는 메서드가 옆에 남아 있다.
- 일부 Repository 가 `JpaRepository` 를 상속해 **스코핑 없는 `findById` 가 자동으로 딸려온다.** 반대로 `DataSourceRepository` 는 `Repository<…>` 만 상속하고 그 이유를 javadoc 으로 적어 두었다 — 규칙이 코드가 아니라 관습으로만 있다.

**G4. 완료 기준이 요구하는 공격 시나리오 테스트가 없다.**
"ID 추측 · 전환 경합 · 직접 객체 참조" 를 재현하는 테스트가 한 건도 없다. G3 조사로 *지금은* 막혀 있음을 확인했지만, **테스트가 없으면 다음 변경에서 열려도 아무도 모른다.** 완료 기준을 테스트로 고정한다.

**G5. 인가 불변식이 관습으로만 있고 재발 방지 장치가 없다.**
두 곳 모두 규칙이 코드로 강제되지 않는다.
- Gateway: 권한 검사가 Controller 19개의 private `scope()` 에 복붙되어 있어 새 Controller 가 `access(...)` 를 빠뜨려도 잡히지 않는다.
- Repository: 스코핑 없는 조회를 막는 규칙이 없다 (§G3).

각 서비스 `ArchitectureRulesTest` 에 Ownership 관련 규칙이 한 건도 없다.

**G6. 죽은 스캐폴딩과 사실과 다른 문서.**
`gateway-api/.../gateway/ownership/` 은 `README.md` 만 있고 하위 4개 디렉터리가 전부 비어 있다. 그 README 는 **폐기된 키 형식(`authz:{userId}:{businessId}`)** 을 아직 기술한다. 정본은 `edge:perm:{userPublicId}` 다.

### BE-040-2 (S15P21A308-357) — 마스킹·감사 로그

**G7. 감사 로그가 통째로 미구현이다.**
`core.audit_log` 테이블은 `V1__init_core.sql:75-86` 에 있으나 이를 참조하는 Java 코드가 **0줄**이다. Entity·Repository·Service 어느 것도 없다.

**G8. 오류 응답 마스킹이 이름 기반이라 이메일·전화번호가 새어 나간다.**
5개 서비스의 `GlobalExceptionHandler.masked(field, value)` 가 `password|secret|token|account|ci` 부분 일치로만 가린다. 거부된 **이메일·전화번호 값이 `400` 본문에 그대로** 담긴다 (NFR-008).

**G9. 마스킹이 전부 수동이고 공유되지 않는다.**
쓸 만한 유틸(`MaskingRules` — 계좌·사업자번호·연락처·이름)이 `financial-service` 안에만 있어 다른 서비스가 쓸 수 없다. 로그 계층의 자동 리댁션 장치(logback converter 등)는 없고, `logback*.xml` 자체가 어느 서비스에도 없다.

**G10. 로그에 행위자가 없다.**
MDC 에 `requestId` 는 있으나 `userId` 가 없다. 사고 추적 시 "누가" 를 알 수 없다.

---

## 설계 결정

### D1. Access Token 무효화 — 세션 무효화 시각 비교 (G1)

폐기 목록(jti denylist)을 새로 만들지 않는다. **이미 모든 요청이 읽는 권한 캐시에 한 필드를 얹는다.**

- `core.app_user` 에 `sessions_invalidated_at TIMESTAMPTZ NULL` 을 추가한다 (Flyway 신규 버전).
- 로그아웃·전체 종료·비밀번호 재설정·연결 해제 시 이 값을 `now()` 로 올린다.
- `AUTH-I01` 권한 응답과 권한 캐시 payload 에 `sessionsInvalidatedAt` 을 싣는다.
- Gateway 는 Access Token 의 `iat` 가 이 값보다 이르면 `401` 로 거절한다.

이 설계를 고르는 이유:
- **추가 Redis 왕복이 없다.** Gateway 는 이미 매 요청 권한 캐시를 읽는다.
- **캐시가 비어도 정확하다.** 값이 DB 에 있어 miss 시 Auth 조회로 그대로 따라온다 — 폐기 목록은 Redis 가 날아가면 폐기 사실도 함께 사라진다 (BR-022 위반).
- 키를 늘리지 않아 `edge:perm:*` ACL 분리(후속 과제)의 대상이 그대로 하나다.

대안과 기각 사유:
- *jti denylist*: 토큰 수만큼 키가 늘고 Redis 유실 시 폐기가 풀린다.
- *Access TTL 단축(30분→5분)*: 재발급 부하만 늘고 즉시성은 여전히 없다. 채택하지 않는다.

### D2. 감사 로그 대상과 스키마 (G7)

현재 테이블은 `business_id BIGINT NOT NULL` 이다. **로그인·로그아웃·비밀번호 재설정처럼 사업장이 없는 사건을 기록할 수 없다.** 감사의 핵심 대상이 바로 그 인증 사건이므로 컬럼을 `NULL` 허용으로 바꾼다 (Flyway 신규 버전. 적용된 마이그레이션은 수정하지 않는다).

기록 대상 (1차):
| action | target_type | business_id |
| --- | --- | --- |
| `LOGIN_SUCCEEDED` · `LOGIN_FAILED` · `LOGOUT` | `USER` | NULL |
| `PASSWORD_RESET_CONFIRMED` | `USER` | NULL |
| `IDENTITY_LINKED` · `IDENTITY_UNLINKED` | `AUTH_IDENTITY` | NULL |
| `BUSINESS_MEMBER_CHANGED` · `BUSINESS_UPDATED` | `BUSINESS` | 값 있음 |
| `OWNERSHIP_DENIED` | `BUSINESS` | 값 있음 |

`before_data`·`after_data` 에 **원문 개인정보를 넣지 않는다.** 저장 전 §D3 의 공통 마스킹을 통과시키고, 비밀번호·Token·CI 는 필드 자체를 제외한다.

### D3. 마스킹 공용화 (G8·G9)

- `MaskingRules` 를 5개 서비스가 함께 쓸 수 있는 자리로 옮기는 것은 **이 티켓에서 하지 않는다** — 공통 모듈이 없고, 모듈을 새로 만드는 것은 서비스 경계 결정이라 별도 승인이 필요하다 (CLAUDE.md §5).
- 대신 `GlobalExceptionHandler.masked` 의 민감 필드 목록에 `email`·`phone`·`contact`·`mobile` 을 추가한다. 5개 서비스에 같은 수정을 넣는다(이미 복붙된 코드라 한 곳만 고치면 어긋난다).
- 자동 로그 리댁션(logback converter)은 **범위 밖**이다. 지금의 유출 경로는 오류 응답이지 로그 패턴이 아니며, 없는 위험에 장치를 먼저 만들지 않는다.

---

## 구현 범위

**S15P21A308-356 (BE-040-1)**
1. G2 — 로그아웃·연결 해제·비밀번호 재설정에 권한 캐시 무효화 추가
2. G1 — D1 의 세션 무효화 시각 (Flyway · Auth · `AUTH-I01` · 권한 캐시 payload · Gateway 검증)
3. G3 — 죽은 무스코핑 `RecurringPatternRepository.findByPublicId(String)` 삭제
4. G4 — 공격 시나리오 테스트 (ID 추측 · 전환 경합 · IDOR · 로그아웃 후 접근)
5. G5 — ArchUnit 규칙 1건: businessId 를 경로에 받는 Gateway Controller 는 `UserPermissions.access(...)` 를 호출한다

   **Repository 쪽 규칙은 넣지 않는다.** 처음에는 "스코핑 없는 조회를 금지" 를 함께 세우려 했으나,
   기계적 규칙이 *사용자가 URL 로 준 id* 와 *워커가 Kafka 메시지에서 받은 id* 를 구분하지 못한다.
   전자만 위험한데 후자도 같이 걸린다 (`SimulationJobRepository.findByPublicId` 가 그 예다).
   금지하려면 13개 Repository 가 `JpaRepository` 상속을 버리거나 예외 표식을 달아야 하는데,
   §G3 조사에서 **실제로 뚫리는 곳이 없음을 확인했다.** 없는 위험에 장치를 먼저 만들지 않는다
   (CLAUDE.md §8). 대신 죽은 무스코핑 메서드를 지우고(§4), 그 자리에 왜 두지 않는지 주석을 남긴다.
6. G6 — 죽은 `gateway/ownership/` 정리, README 의 폐기된 키 형식 삭제

**S15P21A308-357 (BE-040-2)** — 356 머지 후
7. G7 — `audit_log` 컬럼 NULL 허용 마이그레이션 + Entity·Repository·기록 지점
8. G8 — 오류 응답 마스킹에 이메일·전화번호 추가 (5개 서비스)
**G10 은 이 티켓에서 빼고 별도로 다룬다.** 추적의 본체는 §G7 의 감사 로그가 DB 에
남기는 기록이고, MDC 의 `userId` 는 그 위에 얹는 편의다. 범위도 다르다 — Gateway 가
검증 직후 넣어 Internal 호출로 전파해야 해서 5개 서비스의 필터·클라이언트를 건드린다.
감사 로그와 묶으면 리뷰 단위가 커지고, 둘의 실패 양상도 서로 무관하다.

## 범위 밖

- **기기별 세션(`deviceId`)** — `core.refresh_token` 에 기기 컬럼이 필요하다. 문서상 BE-040 범위지만 세션 모델 변경이라 분리한다.
- **Refresh Token 재사용 탐지 폐기** — `ERD.sql` 이 BE-040 으로 적어 두었으나 D1 과 독립이고, 탐지 정책 결정이 선행이라 분리한다.
- 로그 자동 리댁션 장치, `MaskingRules` 공통 모듈화 (§D3)
- `edge:perm:*` Redis ACL 분리, `X-Internal-Caller` 고정 문자열 대체 — 이전 Spec 이 후속으로 넘긴 것

## 검증

- 공격 시나리오 테스트가 **실패에서 성공으로 바뀌는 것**으로 완료를 판정한다. 먼저 뚫리는 것을 테스트로 고정한 뒤 막는다.
- 로그아웃 직후 같은 Access Token 으로 사업장 API 호출 → `401`
- 타 사업장 자원 접근은 `403` 이 아니라 `404` (공통 규약 §2 — 존재를 알려주지 않는다)
- 권한 캐시 무효화: 변경 직후 Gateway 가 새 권한으로 판정하는지 (TTL 을 기다리지 않는다)
- `./gradlew :auth-service:test :gateway-api:test` 및 각 서비스 ArchUnit 통과
