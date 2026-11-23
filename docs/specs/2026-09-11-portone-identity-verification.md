# PortOne 본인인증 시작·서버 검증 (AUTH-08 · AUTH-09)

작성일: 2026-09-11

Jira: S15P21A308-427 (BE-046-1)

근거 Requirement:
- FR-AUTH-007
- FR-AUTH-009
- FR-AUTH-010
- NFR-032
- BR-024
- BR-025
- BR-026

관련 API:
- `AUTH-08` 본인인증 시작 — `POST /api/v1/auth/identity-verifications`
- `AUTH-09` 본인인증 결과 검증 — `POST /api/v1/auth/identity-verifications/{id}/verify`
- `AUTH-I10` 본인인증 시작 (신규 Internal) — `POST /internal/auth/identity-verifications`
- `AUTH-I11` 본인인증 결과 검증 (신규 Internal) — `POST /internal/auth/identity-verifications/{id}/verify`

관련 Event:
- 없음

이전 Spec:
- [2026-09-11-social-login-auth04.md](2026-09-11-social-login-auth04.md)
- [2026-09-11-business-authz-and-permission-cache.md](2026-09-11-business-authz-and-permission-cache.md)
- [2026-09-09-gateway-jwt-boundary.md](2026-09-09-gateway-jwt-boundary.md)

선행 의존성:
- `S15P21A308-333`이 만든 `PermissionLookup`·`X-User-Id` 전달 경로가 필요하다.
  AUTH-08·09는 **인증이 필요한** 첫 `/auth/**` 경로라 Gateway가 JWT `sub`(`usr_`)를
  내부 숫자 ID로 바꿔 넘겨야 한다.
- BE-046의 나머지(AUTH-10~12 계정 연결·조회·해제)는 `S15P21A308-428`이다.
  **MR 순서는 427 → 428이다.**

요구사항과 차이:
- `endpoints/auth.md`의 AUTH-08 §2 `Location` 예시가 `/api/v1/businesses/biz_...`로
  적혀 있다. **사업장 URI라 이 자원과 무관하다** — 다른 엔드포인트에서 복사된 오기다.
  본인인증 자원에는 조회(GET) 계약이 없으므로 `Location`은 이어지는 검증 경로
  `/api/v1/auth/identity-verifications/{id}/verify`를 가리킨다. 계약 문서를 함께 고친다.
- PortOne 공개 문서는 조회 응답 `status` 중 `VERIFIED`만 명시한다. 나머지 값을
  추측해 나열하지 않고 **`VERIFIED`가 아니면 전부 실패**로 닫는다 (§핵심 설계).

API 변경 여부:
- `AUTH-08`·`AUTH-09`를 `REVIEW` → `READY`로 올린다.
- Internal `AUTH-I10`·`AUTH-I11`을 추가한다. `AUTH-I01`과 같이 **`X-User-Id`를
  필수로 받는다** — 로그인 후 호출이라 사용자 문맥이 있다 (공통규약 §13.2).

Event Contract 변경 여부:
- 없음

## 목표

서로 다른 로그인 수단을 연결하기 **직전 단계**까지를 만든다. PortOne V2 본인인증을
시작하고(AUTH-08), 서버가 PortOne에 직접 조회해 `VERIFIED`와 CI를 확인한다(AUTH-09).
Client가 보내온 결과는 신뢰하지 않는다 (FR-AUTH-007).

CI가 같은 기존 계정이 있으면 **연결 후보를 알려주기만** 한다. 실제 연결은 사용자의
명시적 동의를 받는 AUTH-10에서 일어난다 (BR-025).

## 구현 범위

- `POST /internal/auth/identity-verifications` — 인증 식별자 발급, SDK 호출 정보 반환
- `POST /internal/auth/identity-verifications/{id}/verify` — PortOne 서버 조회·CI 확인
- CI 보호 비교값(`ProtectedCi`) 생성과 `core.user_identity` 저장
- CI가 같은 **다른** 사용자 탐색과 마스킹 요약(`linkCandidate`) 구성
- PortOne REST Client와 설정(`storeId`·`channelKey`·API Secret·CI pepper)
- 진행 중 인증의 Redis 저장과 `Idempotency-Key` 처리
- 신규 오류 코드 3개와 Gateway 라우팅 2개
- 단위·계약·영속성 테스트

## 제외 범위

- **계정 연결 수행** (`AUTH-10`), 로그인 수단 조회·해제 (`AUTH-11`·`12`) — `S15P21A308-428`.
- `VERIFICATION_EXPIRED`(422) 오류 코드 — AUTH-10 계약에만 있다. 428에서 추가한다.
- `AUTH-06` 내 정보 조회의 `identityVerified` 필드 노출 — 그 엔드포인트 자체가 아직 없다.
- 연결·해제 감사 이력(`core.audit_log`) — 428에서 기록할 사건이 생긴다.
- 실제 PortOne 상점 발급과 연동 시연. **설정 키만 정의하고 값은 넣지 않는다** (CLAUDE.md §9).
- 본인인증 UX (`FE-023` · `S15P21A308-251`).

## 핵심 설계

### 진행 중인 인증은 Redis, 확인된 CI는 DB

`core.user_identity`(V1)가 이 자원의 컬럼을 이미 갖고 있다 — `identity_hash`,
`verification_status`, `identity_verification_id`, `expires_at`, `verified_at`.
그런데 **`identity_hash`가 `NOT NULL`이다.** AUTH-08 시점에는 사용자가 아직 인증을
시작하지도 않아 CI가 없다. 빈 문자열로 채우면 `identity_hash`로 계정을 찾는 질의가
"CI 없는 행들"을 서로 같은 사람으로 묶는다 — 이 기능이 막아야 할 바로 그 사고다.

그래서 두 단계를 저장소로 나눈다.

| 단계 | 저장소 | 키 / 행 | 수명 |
| --- | --- | --- | --- |
| 발급(`READY`) | Redis | `auth:iv:{identityVerificationId}` | 10분 TTL |
| 멱등성 | Redis | `auth:iv:idem:{userId}:{key}` → `iv_...` | 10분 TTL |
| 확인된 CI(`VERIFIED`) | PostgreSQL | `core.user_identity` 1행 | 영구 |

이 분리는 편의가 아니라 **수명이 실제로 다르기 때문**이다. 발급 기록은 10분 뒤 의미가
없고(계약이 정한 만료), 확인된 CI는 다음 사람이 연결을 시도할 때 비교 대상이 되어야
하므로 영구다. 중간에 이탈한 인증이 DB에 쓰레기 행으로 남지도 않는다.
Migration을 추가하지 않는다.

**검증 결과도 같은 Redis 기록에 남긴다.** AUTH-09가 성공하면 `auth:iv:{id}`를
`{status: VERIFIED, verifiedAt, candidateUserId}`로 덮고 TTL을 **검증 시점 + 10분**으로
다시 건다 — 응답의 `linkExpiresAt`과 실제 만료가 같아진다. 이 기록이 **AUTH-10(428)이
믿을 서버 측 근거**다. 없으면 계정 연결은 PortOne을 다시 묻거나 클라이언트를 믿어야 하고,
후자는 FR-AUTH-007이 금지한다. 이미 `VERIFIED`인 식별자를 다시 검증하면 PortOne을 부르지
않고 저장된 결과를 준다.

**같은 `Idempotency-Key`에 다른 `purpose`가 오면 `409 IDEMPOTENCY_KEY_REUSED`**다
(공통규약 §9). 기존 자원을 돌려주면 클라이언트는 자기가 보낸 purpose로 발급됐다고 믿는다.
`BusinessService`·`LocalAuthService`와 같은 규칙이다.

Redis 장애는 **fail-closed**다. 발급 기록을 못 남기면 검증할 수 없으므로 `503`으로
끊는다. 권한 캐시(`RedisPermissionCacheWriter`)가 Redis 장애를 무시하고 넘어가는 것과
반대인데, 저쪽은 캐시라 DB에 정답이 있고 여기는 **Redis가 유일한 기록**이기 때문이다.

### CI는 HMAC으로 보호한 비교값만 저장한다

`ProtectedCi.of(ci, pepper)` = `HMAC-SHA256(ci, pepper)`의 hex 64자.

평문 SHA-256이 아닌 이유는 **다른 곳에서 유출된 같은 CI의 해시와 대조되는 것**을 막기
위해서다. CI는 사람마다 고유하고 평생 바뀌지 않아 서비스 간 결합 키가 된다. pepper가
서버에만 있으면 이 DB의 값은 이 서비스 밖에서 아무 의미가 없다.

BCrypt가 아니라 HMAC인 이유는 `SecretToken`과 같다 — **결정적이어야 조회에 쓸 수 있다.**
CI 비교는 "같은 사람인가"를 찾는 질의이지 비밀번호 검증이 아니다.

pepper는 `CI_HASH_SECRET` 환경변수로만 들어온다 — `.env.example`에 이미 있던 이름이다.
새 이름을 만들면 운영자가 채워둔 값이 아무 일도 하지 않는다. yml 키는 PortOne 설정이
아니라 `apseogage.auth.identity.ci-pepper`다: 본인인증 제공자를 바꿔도 저장된 비교값은
이 키가 지켜야 하므로 수명이 다르다.

비어 있거나 **32바이트보다 짧으면** 기동은 막지 않고 **호출 시점에 `502`**다 — 소셜
제공자 미설정과 같은 판단이다 (한쪽 연동이 안 끝났다고 서비스 전체가 못 뜨면 안 된다).
32바이트는 HMAC-SHA256 출력 길이다. 그보다 짧은 키는 "다른 곳의 해시와 대조되지
않는다"는 목적을 지키지 못한다.

CI 원문은 `PortOneClient`가 돌려주는 값에서 `ProtectedCi`로 바뀐 뒤 **어디에도 남지
않는다.** 로그·응답·예외 메시지 어디에도 CI와 보호값 모두 넣지 않는다 (NFR-032).

### `identityVerificationId`는 우리가 만든다

PortOne V2는 가맹점이 생성한 식별자를 SDK 호출에 그대로 쓴다 (PortOne 개발자 문서
"본인인증 V2"). PortOne이 발급해주는 값이 아니므로 AUTH-08은 PortOne을 호출하지 않는다 —
`storeId`·`channelKey`를 설정에서 읽어 돌려주고 우리 쪽 기록만 남긴다.

식별자는 `PublicId.Prefix.IDENTITY_VERIFICATION`(`iv_`)을 쓴다. 이미 정의돼 있다.

AUTH-08이 PortOne을 부르지 않으므로 계약의 `502 PORTONE_UNAVAILABLE`은 **설정이 없는
경우**(`storeId`·`channelKey`·API Secret 미설정)에 난다. 계약 문구 "계약·채널 접근 불가"와
같은 뜻이다.

### `VERIFIED`가 아니면 전부 실패로 닫는다

PortOne 조회 응답의 `status`를 우리 계약의 세 값으로 좁힌다.

| PortOne | 우리 응답 | 근거 |
| --- | --- | --- |
| `VERIFIED` | `200` + `status: VERIFIED` | 인증 완료 |
| `READY` | `409 VERIFICATION_NOT_COMPLETED` | 사용자가 아직 안 마쳤다. 다시 시도할 수 있다 |
| 그 외 전부 | `422 VERIFICATION_FAILED` | 실패·취소·만료. 연결하지 않고 기존 로그인 유지 |
| 호출 자체 실패 | `502 PORTONE_UNAVAILABLE` | 사용자가 할 수 있는 게 없다 |

문서가 명시하지 않은 상태값을 추측해 나열하지 않는다. **모르는 값은 성공이 아니다** —
allowlist로 닫으면 PortOne이 상태를 추가해도 계정이 잘못 연결되지 않는다.

`VERIFIED`인데 `verifiedCustomer.ci`가 없으면 그것도 `422`다. CI 없이는 이 절차의
목적을 달성할 수 없고, 빈 CI를 저장하면 서로 다른 사람이 같은 값으로 묶인다.

### 남의 인증 식별자는 `404`다

Redis 기록의 `userId`가 호출자와 다르면 `403`이 아니라 `404 VERIFICATION_NOT_FOUND`다.
`403`은 그 식별자가 존재한다는 것을 알려준다 (공통규약 §2). 만료·오타·타인 소유를
하나로 합친다.

### `linkCandidate`는 알려주기만 한다

`identity_hash`로 찾은 행의 주인이 **내가 아니면** 그 사람이 후보다 (§데이터).
`linkable: true`와 함께 공개 ID·마스킹 이메일·그 계정의 로그인 수단 목록을 준다.

CI 원문·해시는 물론이고 **이메일 원문도 주지 않는다.** 마스킹은 앞 3자만 남기되
**최소 1자는 반드시 가린다** (`own***@example.com`, `k***@naver.com`). 로컬부가 3자
이하일 때 있는 만큼 다 보여주면 마스킹이 아니라 원문이다 — 타인의 이메일이다. 없으면 `linkable: false`에 `200`이다 — 후보가 없는 것은 오류가
아니라 "이 CI로는 처음 온 사람"이라는 정상 결과다.

이 응답을 받고도 **아무것도 연결되지 않는다.** 연결은 사용자가 동의를 담아 AUTH-10을
부를 때만 일어난다 (BR-025). `linkExpiresAt`(10분)은 그 동의의 유효 시간이다.

### Gateway 사용자 판정을 한 곳으로 모은다

AUTH-08·09는 사업장을 지목하지 않는 **인증 필요** 경로다. `BusinessGatewayController`의
`internalUserId(request)`가 하는 일과 정확히 같다 — JWT가 남긴 `usr_`로 권한을 조회해
내부 숫자 ID를 얻고, 없으면 `401`.

같은 판정을 두 벌로 두지 않는다. 한쪽만 `internalUserId()`의 `null` 검사를 빠뜨리면
`X-User-Id` 없이 Auth로 내려가 엉뚱한 `400`이 난다. `GatewayUserContext` 컴포넌트로
빼고 두 Controller가 함께 쓴다. 사업장 Ownership 판정(`ownedUserId`)은 사업장 경로에만
필요하므로 `BusinessGatewayController`에 남긴다.

## 데이터

기존 테이블만 쓴다. **Migration 없음.**

### CI 한 개는 사람 한 명이고 행도 하나다

V1 DDL에 `UNIQUE (identity_type, identity_hash)`가 걸려 있고, 컬럼 주석이 그것을
**"계정 통합 키"**라고 못박는다 (요구사항 v1.5 §7.1). 사용자당 1행이 아니라 **CI당 1행**이다.

그래서 검증은 세 갈래다.

| 조회 결과 | 하는 일 | 후보 |
| --- | --- | --- |
| 그 CI의 행이 없다 | 이 사용자의 행을 만든다 | 없음 (이 CI로는 처음) |
| 이미 이 사용자의 행이다 | 인증 기록만 갱신한다 | 없음 (자기 자신은 후보가 아니다) |
| 다른 사용자의 행이다 | **아무것도 쓰지 않는다** | 그 계정 |

세 번째에서 쓰지 않는 것이 핵심이다. 후보를 알려주면서 행까지 만들면 같은 CI가 두
사람에게 붙고, 그것이 곧 **동의 없는 계정 병합**이다 (BR-025). 애초에 UNIQUE 제약이
막기도 한다 — DB가 이 규칙의 최종 방어선이다.

### `core.user_identity` 한 행의 내용

| 컬럼 | 값 |
| --- | --- |
| `identity_type` | `CI` |
| `identity_hash` | `ProtectedCi` (HMAC-SHA256 hex 64자) |
| `verification_provider` | `PORTONE` |
| `verification_status` | `VERIFIED` |
| `identity_verification_id` | 그 검증을 통과시킨 `iv_...` |
| `verified_at` | PortOne이 준 인증 완료 시각 |
| `verification_request_id` | 검증 요청의 `requestId` (NFR-024 추적) |
| `expires_at` | `null` — 확인된 CI는 만료되지 않는다 |

같은 사용자가 다시 인증하면 **새 행을 만들지 않고 기존 행을 갱신**한다.

같은 CI로 **동시에** 두 검증이 들어오면 — 더블클릭한 같은 사용자든, 같은 사람의 두
계정이든 — 둘 다 "행 없음"을 보고 만들려 하고 UNIQUE가 하나를 거절한다. 거절된 쪽은
**오류가 아니라 한 번 다시 읽는다.** 두 번째 시도는 결정적으로 "내 것"(갱신) 또는 "남의
것"(후보) 분기에 떨어진다. `SocialAuthService.createOrJoinRace`와 같은 판단이며, catch는
트랜잭션 **밖**(`IdentityVerificationService`)에 둔다 — 안에서 잡으면 rollback-only라
재조회가 안 된다. **잘못 병합되는 경우는 없다** — 제약이 그것을 막는 것이 목적이다.

## 오류 코드

신규 3개를 `ErrorCode`에 추가한다.

| 코드 | 상태 | 의미 |
| --- | --- | --- |
| `VERIFICATION_NOT_FOUND` | 404 | 없거나·만료됐거나·남의 것 |
| `VERIFICATION_NOT_COMPLETED` | 409 | 사용자가 아직 인증을 마치지 않았다 |
| `PORTONE_UNAVAILABLE` | 502 | PortOne 장애·타임아웃·미설정 |

기존 `VERIFICATION_FAILED`(422)·`CI_MISMATCH`(409)는 그대로 쓴다.

## 테스트

| 테스트 | 확인하는 것 |
| --- | --- |
| `ProtectedCiTest` | 같은 CI·pepper → 같은 값 / pepper가 다르면 다른 값 / `toString`에 값이 없다 |
| `IdentityVerificationServiceTest` | PortOne 상태 4분기, CI 없는 `VERIFIED`는 422, 남의 식별자는 404, 후보 없음은 `linkable: false` + 200 |
| `IdentityVerificationPersistenceTest` | (Testcontainers PostgreSQL·Redis) CI 행 저장, 재검증이 행을 늘리지 않음, 다른 사용자의 같은 CI가 후보로 잡히되 **그 사용자의 행은 생기지 않음**, 같은 사용자의 **다른 CI**는 갱신, 멱등성 키가 사용자별로 스코프됨, 같은 키·다른 purpose → 409, **모든 키에 10분 TTL**(`getExpire`), 검증 성공 시 `VERIFIED`로 덮고 TTL 재설정, 재조회 시 PortOne 미호출, **같은 CI 동시 검증** — 행 1개·한쪽만 후보·500 없음 |
| `RedisPendingVerificationStoreTest` | Redis 장애 시 `save`·`find`·`findByIdempotencyKey` → 503, `rememberIdempotencyKey`는 삼킴 |
| `EmailAddressTest` | 앞 3자 마스킹, 로컬부 ≤3자면 1자, 1자면 전부, 이메일 모양 아니면 `***` |
| `RestPortOneClientTest` | 4xx·5xx·타임아웃·미설정 → `PORTONE_UNAVAILABLE`, `VERIFIED`·`READY` 외 상태는 전부 실패, 응답 본문이 오류로 새지 않음 |
| `IdentityVerificationApiTest` | 응답 JSON에 `ci`·`identityHash`·숫자 ID가 없다, `linkCandidate.userId`는 `usr_`, `Location`이 공개 경로다, `X-Request-Id` 응답 헤더, 재요청은 `200`, `iv_` 형식 아니면 400, 409/502 매핑, 내부 헤더 fail-closed |
| `IdentityVerificationGatewayControllerTest` (gateway) | 내부 숫자 ID·`Idempotency-Key` 전달, `Location`·`Cache-Control: no-store` 보존, 모르는 사용자 401·Auth 미호출, 권한 조회 실패 503 |
| `GatewayAuthenticationFilterTest` (gateway) | 새 경로 2개가 Public 목록에 없어 JWT 없이 401 |
| `RestAuthServiceClientTest` (gateway) | 실제 전선에서 `X-User-Id`·`X-Internal-Caller`가 실리고 검증 요청에 본문이 없음 |
| 기존 `ArchitectureRulesTest`·`FlywayMigrationTest` | 회귀 |

실행 결과: auth-service 324개 · gateway-api 169개 전부 통과 (2026-09-12).

## PortOne 공식 스키마 대조 (2026-09-12)

`portone-io/developers.portone.io` 저장소의 `src/schema/v2.openapi.json`(공식 OpenAPI)과
구현을 대조했다. 가이드 페이지 요약이 아니라 원본이다.

| 항목 | 공식 스키마 | 구현 | 일치 |
| --- | --- | --- | --- |
| `GET /identity-verifications/{id}` 200 본문 | `IdentityVerification` 최상위 (래퍼 없음) | `/status`·`/verifiedCustomer/ci`·`/verifiedAt` 최상위 경로 | O |
| `status` | `READY \| VERIFIED \| FAILED` — 정확히 셋 | `VERIFIED`만 성공, `READY`만 미완료, 나머지 실패 | O |
| 인증 | `Authorization: PortOne {API 시크릿}` (`portOne` 스킴) | 동일 | O |
| `verifiedAt` | `string (date-time)` RFC 3339, `VERIFIED`에서 필수 | `OffsetDateTime.parse` | O |
| `verifiedCustomer.ci` | **선택(optional)** | 없으면 `422 VERIFICATION_FAILED` | O (아래 참조) |
| 오류 400/401/403/404 | `{type: ...}` (`UnauthorizedError` 등) — 실제 호출로 `{"type":"UNAUTHORIZED"}` 확인 | 전부 `502 PORTONE_UNAVAILABLE` | O |

**`ci`가 선택인 이유가 중요하다.** 가이드 원문(`extra/identity-verification/readme-v2`)의
PG별 제공 조건은 다음과 같다. OpenAPI 필드 주석보다 이쪽이 구체적이다.

| PG | `ci` | `di` | 비고 |
| --- | --- | --- | --- |
| 다날 휴대폰 | **계약 시 신청해야 제공** | 항상 제공 | 채널 등록에 **계약 후 다날이 준 CPID**가 필요. 공용 테스트 채널 언급 없음 |
| KCP 휴대폰 | 가맹점 설정에 따라 제공 | 항상 제공 | KCP 관리자에서 V2 연동방식 설정 필요 |
| KG이니시스 통합인증 | 카카오 제외 항상 제공. 카카오는 별도 서류 | **미제공** | PASS·토스·네이버·금융인증서 등 민간 인증서 |

즉 **어느 PG를 고르든 CI는 "기본으로 나오는 값"이 아니다.** 다날은 계약서에 CI 항목을
넣어야 하고, 이니시스는 카카오를 빼야 한다. 현재 구현은 CI가 없으면 `422`로 닫는다 —
안전하지만 사용자는 "인증에 실패했다"는 안내를 받는다.

`di`는 다르다. "해당 서비스 안에서만 사람마다 고유"하고 다날·KCP가 **계약 없이 항상**
준다. 우리 목적("이 서비스 안에서 같은 사람인가")에는 DI로도 충분하다 — CI가 필요한 건
**서비스 간** 연계일 때다. 다만 BR-024/025·FR-AUTH-007/009가 CI를 명시하므로 DI로 바꾸는
것은 요구사항 변경이고 팀 결정이다. 코드는 `PortOneClient.Verification.ci` 한 곳만
바꾸면 되도록 되어 있다.

**SDK 쪽에서 확인한 것** (`schema/browser-sdk.yml`):
- 같은 `identityVerificationId`로 여러 번 시도할 수 있고 **성공은 한 번만** 된다. 이미
  성공한 ID로 다시 열면 SDK가 `IdentityVerificationAlreadyVerified`를 준다 — 우리가 AUTH-09
  재조회 시 PortOne을 다시 묻지 않고 저장값을 돌려주는 것과 맞물린다.
- 모바일은 대부분 **redirect 방식**이다. 인증 후 `redirectUrl?identityVerificationId=…`로
  돌아오고 함수 반환값은 못 쓴다. 그래서 AUTH-08 계약의 `redirectUrl`은 서버가 보관만 하고
  FE가 SDK에 넘겨야 하며, FE는 그 쿼리에서 ID를 꺼내 AUTH-09를 불러야 한다 (FE-023 인계).
- `customer.phoneNumber`·`fullName`을 넘기면 다날 인증창에서 값이 고정된다. 우리는 넘기지
  않는다 — 서버가 아는 정보가 없고, 인증창에 미리 채워줄 이유도 없다.
- **웹훅은 본인인증을 지원하지 않는다.** V2 웹훅 타입은 `Transaction.*`·`BillingKey.*`뿐이다.
  결과는 반드시 클라이언트가 AUTH-09를 불러 서버가 조회하는 방식(현재 구현)이어야 한다.
- API 방식(`POST /identity-verifications/{id}/send` → `/confirm`)도 있다. SDK 없이 서버가
  SMS를 보내고 OTP를 확인하는 흐름인데 **주민번호 앞 7자리**를 받아야 해서 쓰지 않는다.

### 실 연동 확인 (2026-09-13)

콘솔에서 확인한 사실: **다날 본인인증은 테스트 모드에 모듈이 없다** (결제 모듈 목록에
휴대폰결제·일반결제만). **KG이니시스 통합인증 V2는 테스트 모드에 있고, 공용 테스트
상점(MID `MIiasTest`)이 자동으로 채워진다.** 계약 없이 갈 수 있는 길은 이니시스뿐이다.

이니시스 통합인증 테스트 채널 + 실제 휴대폰(PASS)으로 Gateway → Auth → PortOne 전 구간을
돌렸다.

| 단계 | 결과 |
| --- | --- |
| AUTH-08 (Gateway 경유) | `201`, `Location`·`Cache-Control: no-store`, `.env`의 storeId·channelKey 그대로 |
| SDK `requestIdentityVerification` (`bypass.inicisUnified.flgFixedUser: "N"`) | `code` 없이 반환 — 인증 성공 |
| AUTH-09 | `200 VERIFIED`, `verifiedAt`은 PortOne 값(우리 호출보다 이른 시각), `linkable: false` |
| `core.user_identity` | `CI · PORTONE · VERIFIED`, `identity_hash` hex 64자, `expires_at` null |
| Redis `auth:iv:{id}` | `status: VERIFIED`, TTL 582초 (검증 시점 +10분으로 재설정됨) |
| 재조회 | 같은 `verifiedAt`·`linkExpiresAt`, PortOne 재호출 없음 |
| 응답 누출 | `ci`·`hash` 키 0건 |

**테스트 모드에서도 CI가 실값으로 온다** — 없었으면 `422`였다.

`linkable: true` 경로도 같은 날 실물로 확인했다. **같은 휴대폰·같은 PASS로 두 번째 계정을
인증**한 결과:

| 확인 | 결과 |
| --- | --- |
| AUTH-09 응답 | `linkable: true`, `linkCandidate.userId` = 첫 계정의 `usr_`, `maskedEmail` = `por***@example.com`, `providers` = `["LOCAL"]` |
| `core.user_identity` | **행 1개 그대로** — 두 번째 계정의 CI 행은 생기지 않았다 (BR-025) |
| Redis 기록 | `status: VERIFIED`, `candidateUserId` = 첫 계정 — 428이 읽을 값 |

즉 "다른 계정으로 로그인했는데 같은 사람"을 실제 PortOne으로 잡아내고, **동의 전에는
아무것도 합치지 않는다**는 것까지 실물에서 성립한다. 428은 이 Redis 기록의
`candidateUserId`와 요청의 `targetUserId`가 같은지만 보면 된다.

## 미결

- **운영 전환 시 PG 결정.** 테스트는 이니시스 공용 상점으로 됐지만 실연동은 이니시스 계약이
  필요하다. 다날은 계약 + CI 항목 신청이 별도다. 어느 쪽이든 사업자 계약이라 팀·컨설턴트
  결정 사항이며, 코드는 PG를 구분하지 않으므로 채널 값만 바뀐다.
- **카카오 인증 차단.** 이니시스에서 카카오는 CI를 주지 않는다. FE-023이 `directAgency`로
  PASS 고정하거나 "카카오로는 계정 연결이 안 됩니다"를 안내해야 한다.
- FE-023 인계 2건: (1) `bypass.inicisUnified.flgFixedUser`는 필수 — 미리 채우지 않으면
  `"N"`. (2) 모바일 redirect 복귀 시 쿼리의 `identityVerificationId`로 AUTH-09 호출.
- PortOne 상점·채널·API Secret은 각자 `.env`에 둔다. `.env.example`은 빈칸이고,
  로컬은 `scripts/dev.sh`·`dev.ps1`이 `CI_HASH_SECRET`만 자동 생성한다.
- ~~`isVerified()`가 Redis JSON에 함께 직렬화되는 노이즈~~ — `@JsonIgnore`로 해결됨 (678db16).
  428은 이 기록에 `ownCiConfirmed`를 추가했다 — 재인증 우회 차단 근거
  (Spec [2026-09-13-authidentity-link-unlink.md](2026-09-13-authidentity-link-unlink.md) §해제).
- `AUTH-06`의 `identityVerified` 필드. 그 엔드포인트가 생길 때 `core.user_identity`의
  `VERIFIED` 행 존재 여부로 채운다.
