# 복수 사업장 조회·선택·인가와 권한 캐시 (BIZ-01~04 · AUTH-I01)

작성일: 2026-09-11

Jira: S15P21A308-333 (BE-002-3) · S15P21A308-230 (INF-010, 권한 캐시 부분)

근거 Requirement:
- FR-AUTH-004 (사업장 생성)
- FR-AUTH-005 (사업장 선택)
- FR-AUTH-006 (최소 유지 희망 잔액)
- NFR-007 (사업장 격리)
- NFR-011 (Gateway Ownership · 권한 캐시 유일 writer)
- NFR-019 (Redis 허용 용도)
- BR-022 (Redis 가 날아가도 영속 업무 데이터는 보존)

관련 API:
- `BIZ-01`~`BIZ-04` — `/api/v1/businesses`
- `AUTH-I01` 권한 조회 (Internal) — `GET /internal/auth/users/{userId}/permissions`
- `BIZ-I01`~`BIZ-I04` (Internal) — `/internal/businesses`

관련 Event:
- 없음. **Auth 는 Kafka Producer 를 갖지 않는다** (CLAUDE.md §5).

이전 Spec:
- [2026-09-09-gateway-jwt-boundary.md](2026-09-09-gateway-jwt-boundary.md)
- [2026-09-11-social-login-auth04.md](2026-09-11-social-login-auth04.md)

선행 의존성:
- 이 브랜치는 `S15P21A308-332` 위에 얹고, 332 는 `228` 위에 있다.
  **MR 순서는 228 → 332 → 333 이다.**
- 228 이 만든 `GatewayAuthenticationFilter` 가 검증한 사용자를
  `USER_ID_ATTRIBUTE` 로 남긴다. 228 이 미뤄둔 **`X-User-Id` 전달을 여기서 채운다.**

요구사항과 차이:
- `S15P21A308-230`(Redis 캐시)을 단독으로 하지 않고 이 작업에 합쳤다. 230 이 적은 캐시
  6종 중 **auth 파트에서 지금 소비자가 있는 것은 권한 캐시 하나**뿐이다. Refresh Token 과
  회원가입 멱등성은 이미 PostgreSQL 에 있고(V2·V3), 외부 API Token 은 Financial,
  Dedup/Cooldown 은 Notification 소관이다. 소비자 없는 캐시 계층을 먼저 만들면 실제로
  붙일 때 규약이 어긋난다.
- `twinVersion`(BIZ-01·02·03 응답)을 Auth 가 채우지 못한다. Financial 의 Twin 상태를
  봐야 한다 — 계약이 `null`(미생성)을 허용하므로 그 연동이 들어올 때까지 비워 둔다.
  `onboardingStep`(AUTH-03)과 같은 처리다.

API 변경 여부:
- `BIZ-01`~`04` 를 `REVIEW` → `READY` 로 올린다.
- `AUTH-I01` 을 **미작성 → `READY`** 로 확정한다.
- `BIZ-04` 응답의 페이지 형식을 공통규약 §4 로 맞춘다 (아래 §문서 충돌).

Event Contract 변경 여부:
- 없음

## 목표

사용자가 복수 사업장을 만들고 선택할 수 있게 하고 (FR-AUTH-004·005),
**Gateway 가 모든 사업장 요청에서 Ownership 을 실제로 판정하게 한다** (NFR-011).

## 구현 범위

- `BIZ-01` 생성 (멱등성·대표 사업장·소유자 권한을 한 트랜잭션에서)
- `BIZ-02` 조회 · `BIZ-03` 수정(`If-Match`/`ETag`) · `BIZ-04` 목록
- `AUTH-I01` 권한 조회와 **Auth 가 쓰는** Redis 권한 캐시
- Gateway 의 read-only 캐시 조회와 Ownership 판정, `X-User-Id` 전달
- `V4` 마이그레이션 (`opened_on`·`version`·`business_idempotency`·활성 멤버십 인덱스)

## 제외 범위

- 매장 등록·수정. `core.store` 는 **읽기만** 한다 — `BIZ-04` 의 `primaryStoreId` 는
  계약이 `null`(미등록)을 허용한다.
- 사업장 멤버 초대·권한 위임. `business_member` 를 만드는 경로는 `BIZ-01` 뿐이다.
- `twinVersion`·`onboardingStep` 채우기 — Financial 연동.
- 230 의 나머지 캐시 4종 (외부 API Token · 단기 Job 상태 · Dedup/Cooldown · 요청 제한).
  각 소비 이슈에서 붙인다.
- `RATE_LIMITED` 요청 제한.

## 핵심 설계

### `AUTH-I01` 의 미결정 4건을 확정한다

내부 계약 문서가 열어둔 항목들이다.

| 결정할 것 | 정한 값 | 이유 |
|---|---|---|
| 응답 형태 | **사용자 전체 권한을 한 번에** | 용도가 캐시 채우기다. 단건이면 `BIZ-04` 목록에서 사업장 수만큼 호출된다. 자영업자의 사업장 수는 한 자릿수라 응답이 커질 위험이 낮다 |
| TTL·무효화 | **TTL 5분 + Auth 가 권한 변경 커밋 직후 직접 삭제** | Auth 는 Kafka Producer 를 가질 수 없다 (CLAUDE.md §5). 유일 writer 가 직접 지우는 것이 유일한 즉시 무효화 수단이고, TTL 은 그것이 실패했을 때의 상한이다 |
| `X-User-Id` 없이 부르는가 | **그렇다.** `userId` 를 경로에 담는다 | 사용자 문맥 자체가 조회 대상이다 (§13.3) |
| `minimumReserveAmount` 전달 | **권한 응답에 포함** | 사업장당 정수 하나다. Gateway 는 어차피 그 사업장 권한을 확인하므로 왕복이 늘지 않는다. **서버가 가진 값**이며 Client 값이나 0원 기본값을 쓰지 않는다 |

### 캐시 무효화를 커밋 뒤에 한다

트랜잭션 안에서 지우면, 커밋 전에 들어온 조회가 **아직 옛 권한**으로 캐시를 다시 채운다.
그러면 새 사업장이 TTL 동안 보이지 않는다. `TransactionSynchronization.afterCommit` 을 쓴다.

지우기(delete)라서 롤백돼도 안전하다 — 캐시가 비면 다음 조회가 DB 에서 다시 만든다.
위험한 방향은 커밋 전에 **채우는** 것이다.

### Gateway 는 캐시에 쓰지 않는다

miss 여도 Gateway 가 직접 채우지 않는다. 채우는 것도 Auth 가 한다 (`AUTH-I01` 호출이
조회하면서 캐시를 채운다). Gateway 가 채우면 writer 가 둘이 되고, 권한이 바뀔 때 누가
지워야 하는지가 사라진다.

### 실패 경로

| 상황 | 동작 |
|---|---|
| 캐시 hit | Auth 를 부르지 않는다 |
| 캐시 miss | Auth Internal REST (**타임아웃 1초**, §13.5) |
| Redis 장애 | miss 와 같게 다룬다 — 느려질 뿐 Auth 가 답한다 |
| 캐시 값이 깨짐 | miss 로 다룬다. 캐시 내용 때문에 인증 경로가 막히면 고치는 동안 전체가 죽는다 |
| Redis·Auth 동시 장애 | **fail-closed.** `503` 이고 요청을 통과시키지 않는다 |
| **어느 경우에도** | **DB 로 fallback 하지 않는다.** Gateway 는 DB 커넥션이 없다 |

### `X-User-Id` 는 내부 숫자 ID 다

공통규약 §13.2 가 그렇게 정했다. Gateway 는 DB 가 없어 `usr_` 공개 ID 를 숫자로 바꿀 수
없으므로 **권한 응답에 `internalUserId` 를 같이 싣는다.** 그것 하나 때문에 매 요청 Auth 를
한 번 더 부르지 않기 위해서다. 이 값은 **내부 헤더에만** 쓰고 공개 응답에 넣지 않는다 (§5).

### 판정을 두 겹으로 한다

Gateway 가 Ownership 을 판정하고, **Auth 도 사업장 접근 권한을 스스로 다시 확인한다.**
한쪽 판정이 틀려도 남의 사업장이 나가지 않는다. 두 곳 다 없는 사업장과 남의 사업장을
구분하지 않고 `404` 다 (§2) — `403` 은 그 사업장의 존재를 알려준다.

### 사업장 생성 멱등성은 Redis 가 아니라 DB 다

멱등성 키는 Redis 허용 용도지만 (NFR-019), 그것이 날아가면 여기서는 **사업장이 하나 더
만들어진다.** 영속 업무 데이터의 중복이다 (BR-022). 회원가입(`core.signup_idempotency`,
V3)과 같은 이유로 같은 방식을 쓴다.

### 최초 사업장 동시 생성

`business_one_primary_uq` 는 `(owner_user_id) WHERE is_primary` 부분 UNIQUE 다. 같은
사용자의 최초 생성 두 건이 동시에 오면 둘 다 "대표 없음"을 보고 함께 걸린다. 그래서
`app_user` 행을 먼저 잠가 직렬화한다 — 자체 가입이 이미 쓰는 잠금점이다.

## API 영향

- `BIZ-01`~`04` 가 Gateway 공개 명세에 추가된다. 모두 **인증 필요** 경로다
  (`GatewayAuthenticationFilter` 의 allowlist 에 넣지 않는다).
- Gateway 는 회원가입·소셜 로그인과 같이 **본문을 파싱하지 않고** 전달한다.
- `BIZ-02`·`03` 응답의 `ETag` 를 Gateway 가 보존한다. 없으면 클라이언트가 `If-Match` 에
  넣을 값을 얻지 못한다.

### 문서 충돌 — `BIZ-04` 페이지 형식

`biz.md` 의 `BIZ-04` 예시는 `{"content":[...],"page":0,"size":20,...}` 로 평평한데,
[공통 규약 §4](../api-spec/common.md) 는 `{"content":[...],"page":{...}}` 로 감싼다.
**공통 규약을 따른다.** 근거가 셋이다 — `biz.md` 스스로 "공통 규칙은 공통 규약을 따른다"고
적었고, 공통 규약이 공통 관심사의 정본이며, Gateway 의 `PageResponse` 가 이미 §4 로
구현돼 있다. `biz.md` 예시를 고친다.

## DB 영향

`V4__add_business_opened_on_and_version.sql`:

| 변경 | 이유 |
|---|---|
| `core.business.opened_on DATE NULL` | `BIZ-01` 요청·`BIZ-02` 응답의 `openedOn` 에 대응하는 컬럼이 없었다. `store.opened_at`(매장 오픈)과 다른 값이다 |
| `core.business.version BIGINT NOT NULL DEFAULT 0` | `BIZ-03` 의 `If-Match`/`ETag`. JPA `@Version` |
| `core.business_idempotency` 테이블 | `BIZ-01` 중복 실행 방지 |
| `business_member_active_lookup` 부분 인덱스 | `BIZ-04` 가 활성 멤버십만 본다. 해제된 행이 쌓여도 느려지지 않게 |

둘 다 NULL 허용 또는 기본값이 있는 추가라 **백필이 필요 없다.** 파괴적 변경이 없다.

## Event 영향

없다.

## 예외 상황

- 없거나 타 사업장 → `404 RESOURCE_NOT_FOUND`
- `If-Match` 불일치 → `409 VERSION_CONFLICT`
- `If-Match` 형식 오류 → `400 VALIDATION_ERROR` (불일치가 아니다 — `409` 를 주면
  클라이언트가 재조회 후 같은 잘못된 값을 다시 보낸다)
- 같은 `Idempotency-Key` 에 다른 본문 → `409 IDEMPOTENCY_KEY_REUSED`
- 변경 필드를 하나도 보내지 않음 → `400 VALIDATION_ERROR`
- `minimumReserveAmount < 0` → `400` (DDL 의 `business_reserve_ck` 보다 먼저 막는다)
- JWT 는 유효한데 Auth 가 모르는 사용자 → `401` (탈퇴 후 Token 이 남은 경우)

## 테스트 기준

- 첫 사업장이 대표가 되고 `OWNER` 권한이 함께 생긴다
- 두 번째 사업장이 대표를 덮어쓰지 않는다
- 같은 `Idempotency-Key` 재요청이 새 사업장을 만들지 않는다 / 다른 본문이면 `409`
- 타 사용자의 사업장은 `404` 이고 목록에도 없다
- 수정이 `If-Match` 를 요구하고 버전이 오른다 / 오래된 값은 `409`
- 첫 사업장 **동시 생성 2건**이 대표 제약에 함께 걸리지 않는다
- 권한 조회가 역할·`minimumReserveAmount`(원 단위 정수)를 함께 준다
- 조회하면 캐시가 채워지고 **TTL 이 걸려 있다**
- 사업장을 만들면 그 사용자의 캐시가 지워진다
- 캐시에 남는 JSON 이 Gateway 계약대로이고 **개인정보가 없다**
- 캐시 hit 면 Auth 를 부르지 않는다 / Gateway 는 캐시에 쓰지 않는다
- **Redis 가 죽어도 Auth 로 답한다** / **둘 다 죽으면 `503` 이고 통과시키지 않는다**
- Gateway 가 타 사업장을 `404` 로 막고 **Auth 를 부르지 않는다**
- `ETag` 가 Gateway 를 지나도 보존된다
- Auth·Gateway `ArchitectureRulesTest` 와 두 모듈 전체 테스트가 통과한다

## 리뷰 반영 (2026-09-11)

머지 전 검토에서 나온 것들이다. 코드와 이 Spec 양쪽에 반영했다.

### 이미 머지된 Spec 의 결정을 놓친 것

[2026-09-07-auth-service-split.md](2026-09-07-auth-service-split.md) §권한 캐시가 변수
이름(`OWNERSHIP_CACHE_TTL_SECONDS`)·키 형식·무효화 시점을 **이미 확정했고**, compose 가
그 변수를 auth-service·gateway-api 양쪽에 전달까지 하고 있었다. 그것을 확인하지 않고
`PERMISSION_CACHE_TTL_SECONDS` 를 새로 만들어, 운영자가 문서대로 바꾼 값이 아무 일도
하지 않는 상태였다. **기존 이름으로 되돌렸다.**

키 형식은 다르게 간다. 이전 Spec 은 `authz:{userId}:{businessId}`(사업장 단건)이고
이번 구현은 `edge:perm:{userId}`(사용자 전체)다 — 근거는 위 §핵심 설계의 "응답 형태"
항목이다. **이전 결정을 이 Spec 이 supersede 한다**는 것을 여기 명시한다.

### 계약을 충족하지 않은 채 READY 로 올린 것

| 항목 | 문제 | 조치 |
|---|---|---|
| `BIZ-01` `Location` | 계약이 헤더·검증항목으로 요구하는데 어느 계층도 만들지 않았다 | Auth 가 공개 URI 를 만들고 Gateway 가 보존한다. 합성하지 않는다 |
| `BIZ-03` 응답 | `BusinessResponse` 를 재사용해 `appliedFrom`·`updatedAt` 이 빠지고 계약에 없는 `createdAt`·`twinVersion` 이 나갔다 | `BusinessUpdateResponse` 를 따로 뒀다 |
| `BIZ-02`·`03` 404 | 계약은 `BUSINESS_NOT_FOUND`, 구현은 `RESOURCE_NOT_FOUND` | 공통규약 §8.2 의 표준 코드를 쓰므로 **계약 문서를 정정했다** |

### 정정한 동작

- **같은 키 동시 요청이 409 였다.** 멱등성 조회가 사용자 행 잠금 **밖**에 있어, 진 쪽은
  "없음"을 본 뒤 사업장을 또 만들고 PK 충돌로 `IDEMPOTENCY_KEY_REUSED` 를 받았다.
  본문이 같은데 "다른 본문 재사용" 코드를 주는 것이라 계약 위반이다. 조회를 잠금 안으로
  옮겨 순차 재요청과 같은 `200` 을 준다.
- **멱등성 키가 사용자 스코프가 아니었다.** 키는 클라이언트가 정하는 값이라, 남의 키와
  겹치고 본문 해시까지 맞으면 그 사람의 사업장이 반환된다. PK 를
  `(user_id, idempotency_key)` 로 바꿨다.
- **`BIZ-03` 이 캐시를 지우지 않았다.** 바꾸는 `name`·`minimumReserveAmount` 가 캐시된
  `BusinessAccess` 에 들어 있다. 후자는 Simulation 접수가 쓰는 금액 판정값이라
  최대 TTL 동안 틀린 값이 남는다.
- **Gateway 의 권한 조회에 `X-Request-Id` 가 없었다.** Auth 의
  `InternalRequestHeaderFilter` 가 그것을 필수로 요구해 401 → fail-closed →
  **`BIZ-01`~`04` 전부가 모든 배포에서 503** 이고 캐시는 영원히 비어 있었다.
  테스트 3개가 각각 이 구간을 비켜가 잡히지 않았다.
- **`BIZ-04` 에 `ORDER BY` 가 없었다.** PostgreSQL 은 정렬 없는 쿼리의 행 순서를
  보장하지 않아 페이지 경계에서 중복·누락이 난다. `businessMemberId` 를 정렬 키로 뒀다.
- **`list()` 가 N+1 이었다.** 행마다 대표 매장을 조회해 `size=100` 이면 100 쿼리다.
  `PermissionService.accessesOf` 와 같은 방식으로 한 번에 읽는다.
- **부분 인덱스를 뺐다.** `(user_id, business_id) WHERE status='ACTIVE'` 는 PG 17 실측에서
  generic plan 으로 넘어가면 쓰이지 않는다 — `status` 가 파라미터 바인딩이라 플래너가
  술어를 증명하지 못한다. `UNIQUE(business_id, user_id)` 때문에 사용자당 행 수도 수십 개라
  `fk_lookup_31` 로 충분하다. 쓰이지 않는 인덱스는 쓰기 비용만 남긴다.
- **`spring.data.redis.timeout` 을 1초로 뒀다.** Lettuce 기본값이 60초라, 권한 조회가
  읽기 트랜잭션 안에서 그만큼 기다리면 DB 커넥션 8개가 함께 묶인다.

### 후속 티켓으로 넘긴 것

- 내부 신뢰 경계가 `X-Internal-Caller: gateway` 고정 문자열 하나다. mTLS 또는 서비스별
  내부 토큰은 아키텍처 결정 사안이라 `open-questions.md` 대상이다.
- Redis 가 서비스 7개 공유 비밀번호 하나로 뜬다. `edge:perm:*` 에 대한 ACL 분리가 필요하다.
- Flyway `lock_timeout` 미설정. 이 V4 는 실측 7ms 라 지금 문제가 아니지만 앞으로의
  모든 DDL 에 공통으로 걸리는 보험이다.
- `PermissionService.permissionsOf` 가 읽기 트랜잭션 안에서 Redis 에 쓴다. 타임아웃 1초로
  노출 창을 좁혔으나 근본적으로는 트랜잭션 밖으로 빼야 한다.
