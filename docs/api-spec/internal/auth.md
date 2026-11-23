# Internal — Auth Service

> 2026-09-14 BE-009 사용자 승인 구현 추가: AUTH-I01의 private `BusinessAccess`에
> `internalBusinessId: Long` 및 `internalStoreIds: Map<공개 매장 ID, Long>`를 추가했다.
> Auth 소유 core 엔티티의 숫자 PK를 사용하며 ACTIVE 멤버십·ACTIVE 사업장·ACTIVE 매장만 포함한다.
> 기존 공개 `businessId`·`storeIds`는 유지하고 BIZ 공개 응답에는 숫자 매핑을 추가하지 않는다.
> Gateway는 JWT 사용자로 받은 권한의 공개 ID를 대조한 뒤 이 매핑으로 내부 헤더를 생성한다.
> 클라이언트의 `X-User-Id`·`X-Business-Id`·`X-Store-Id`는 이 경로의 신뢰 입력이 아니다.
> 숫자 매핑이 빠진 이전 Redis 값은 miss로 취급해 Auth를 다시 호출한다. Gateway는 캐시를 쓰거나
> core DB를 조회하지 않으며 새 Auth 응답에도 매핑이 없으면 숫자 호출 없이 503으로 차단한다.
> Import Job은 private wrapper의 숫자 매장 ID를 허용 매장 매핑과 대조한 뒤 공개 Job만 반환한다.
> 재시도 쓰기는 반드시 Job 조회와 매장 권한 확인 이후에 실행한다.
> 이 추가 필드의 사용자 구현 승인과 팀 전체 소비자 READY·공유 환경 배포 확인은 구분한다.

> 제공: Auth Service (**최주연**) · 소비: Gateway
>
> 호출 규약은 [`common.md` §13](../common.md#13-내부-호출-규약-internal-rest)을 따른다.

| ID | 용도 | 공개 계약 | 소비자 | 상태 |
|---|---|---|---|---|
| `AUTH-I01` | 권한 조회 (캐시 miss 채우기) | — | Gateway | `READY` |
| `AUTH-I02` | 이메일 중복 확인 | `AUTH-01` | Gateway | `READY` |
| `AUTH-I03` | 이메일 회원가입 | `AUTH-02` | Gateway | `READY` |
| `AUTH-I04` | 이메일 로그인 | `AUTH-03` | Gateway | `READY` |
| `AUTH-I05` | 토큰 재발급 | `AUTH-05` | Gateway | `READY` |
| `AUTH-I06` | 로그아웃 | `AUTH-07` | Gateway | `READY` |
| `AUTH-I07` | 재설정 메일 요청 | `AUTH-13` | Gateway | `READY` |
| `AUTH-I08` | 재설정 확정 | `AUTH-14` | Gateway | `READY` |
| `AUTH-I09` | 소셜 로그인 | `AUTH-04` | Gateway | `READY` |
| `AUTH-I10` | 본인인증 시작 | `AUTH-08` | Gateway | `READY` |
| `AUTH-I11` | 본인인증 결과 검증 | `AUTH-09` | Gateway | `READY` |
| `AUTH-I15` | 가입 전 본인인증 시작 | `AUTH-15` | Gateway | `READY` |
| `AUTH-I16` | 가입 전 본인인증 검증 | `AUTH-16` | Gateway | `READY` |
| `AUTH-I17` | 사용자 세션 버전 조회 (캐시 금지) | 보호 API 공통 인증 | Gateway | `REVIEW` · 사용자 승인 설계 |
| `BIZ-I01` | 사업장 생성 | `BIZ-01` | Gateway | `READY` |
| `BIZ-I02` | 사업장 조회 | `BIZ-02` | Gateway | `READY` |
| `BIZ-I03` | 사업장 정보 수정 | `BIZ-03` | Gateway | `READY` |
| `BIZ-I04` | 내 사업장 목록 | `BIZ-04` | Gateway | `READY` |
| [STORE-I01·02](store-onboarding.md#store-i0102--auth-등록목록) | 매장 등록·목록 | `STORE-01·02` | Gateway | S15P21A308-333 / BE-002-3 사용자 승인 구현 범위 · 팀 READY 별도 |

> `AUTH-I01`은 [S15P21A308-333](https://ssafy.atlassian.net/browse/S15P21A308-333)에서 확정했다.
> `AUTH-I02`~`I08`은 [S15P21A308-331](https://ssafy.atlassian.net/browse/S15P21A308-331)에서,
> `AUTH-I09`는 [S15P21A308-332](https://ssafy.atlassian.net/browse/S15P21A308-332)에서,
> `AUTH-I10`·`AUTH-I11`은 [S15P21A308-427](https://ssafy.atlassian.net/browse/S15P21A308-427)에서,
> `AUTH-I12`~`I14`는 [S15P21A308-428](https://ssafy.atlassian.net/browse/S15P21A308-428)에서,
> `AUTH-I15`·`AUTH-I16`은 [S15P21A308-251](https://ssafy.atlassian.net/browse/S15P21A308-251)에서 구현했다.

---

## [AUTH-I17] 사용자 세션 상태 조회

> `REVIEW` · 2026-09-19 사용자 승인 설계 · S15P21A308-319 / FR-AUTH-003.
> 팀 계약 READY·공유 배포 인수는 별도이며, 구현 여부만으로 상태를 승격하지 않는다.
> [설계와 전환 조건](../../specs/2026-09-19-session-version-revocation.md)

`GET /internal/auth/users/{userId}/session-state` — Auth 소유 `core.app_user`를 직접 읽는다.
Gateway는 모든 보호 API 요청에서 JWT 검증 후 호출하며, 사업장 권한 조회와 독립적이다.
`X-Internal-Caller: gateway`와 유효한 `X-Request-Id`가 필수다. `userId`는 검증한 JWT `sub`의
`usr_` 공개 ID이며, 사용자·사업장 문맥 헤더나 Bearer Token을 전달하지 않는다.

```json
{"userId":"usr_01JAV7K3M2Q8XZPWY4RTBCDEFG","active":true,"sessionVersion":1}
```

| 필드 | 타입 | 규칙 |
| --- | --- | --- |
| `userId` | string | 요청한 공개 사용자 ID와 정확히 일치 |
| `active` | boolean | 활성 사용자 여부 |
| `sessionVersion` | integer 또는 null | 0 이상 BIGINT 범위. 존재하는 사용자의 현재 버전, 미등록 사용자는 null |

미등록 사용자는 `200`과 요청한 `userId`, `active:false`, `sessionVersion:null`을 반환한다.
응답은 `Cache-Control: no-store`이며 Auth/Gateway 어느 쪽도 결과를 Redis 등에 캐시하지 않는다.
Gateway의 조회 제한 시간은 1초다. 응답 없음·필수 필드 누락·잘못된 타입·다른 사용자 ID·
활성 사용자의 null 버전·통신 장애는 공개 `503 SERVICE_UNAVAILABLE`로 처리한다.
정상 응답의 비활성 사용자 또는 JWT `sv`와 버전 불일치는 `401 ACCESS_TOKEN_EXPIRED`다.

Auth 마이그레이션·이 API·`sv` 발급을 먼저 배포하고 Gateway 검사를 뒤이어 배포한다.
기존 사업장 권한 캐시는 유지하지만 세션 검사 실패의 대체 근거로 사용하지 않는다.
세션 무효화 커밋 후 검사하는 요청부터 차단하며, 이미 인증을 통과한 요청을 강제 취소하지 않는다.

## [AUTH-I15] · [AUTH-I16] 가입 전 본인인증

| ID | Method | 경로 | 성공 |
|---|---|---|---|
| `AUTH-I15` | `POST` | `/internal/auth/signup-verifications` | `201` · 같은 키 재요청이면 `200` |
| `AUTH-I16` | `POST` | `/internal/auth/signup-verifications/{id}/verify` | `200` |

요청·응답 본문은 [공개 계약](../endpoints/auth.md)의 `AUTH-15`·`AUTH-16`과 같고, 아래만 다르다.

- **`X-User-Id` 를 받지 않는다.** 로그인 전에 부르는 경로라 사용자가 없다. 그래서
  `AUTH-I10`·`I11` 과 경로를 나눴다 — 한 경로를 공개로 바꾸면 로그인 상태의 계정 연결까지
  인증이 풀린다.
- 기록은 `purpose=SIGNUP` · 사용자 없음(`0`)으로 저장되며, `AUTH-I11`·`I12`·`I14`(재인증)는
  이 기록을 소비할 수 없다. 반대로 `AUTH-I16` 은 `SIGNUP` 이 아닌 기록을 거절한다.
- `AUTH-I15` 의 `Idempotency-Key` 는 사용자가 없어 **전역으로 스코프된다.** 다른 사람이 같은
  UUID 를 고르면 그 식별자를 돌려받는다 — 클라이언트가 만든 v4 UUID 라는 전제다.
- `AUTH-I15` 의 `Location` 은 공개 경로 `/api/v1/auth/signup-verifications/{id}/verify` 다.
- `AUTH-I16` 이 `linkCandidate` 를 주면 그 CI 의 주인이 이미 있다는 뜻이고, 이어지는
  `AUTH-I03` 은 `409 CI_ALREADY_REGISTERED` 로 새 계정을 만들지 않는다.

---

## [AUTH-I10] · [AUTH-I11] 본인인증

> 상태: `READY` · 구현: [S15P21A308-427](https://ssafy.atlassian.net/browse/S15P21A308-427) ·
> Spec: [PortOne 본인인증](../../specs/2026-09-11-portone-identity-verification.md)

| ID | Method | 경로 | 성공 |
|---|---|---|---|
| `AUTH-I10` | `POST` | `/internal/auth/identity-verifications` | `201` · 같은 키 재요청이면 `200` |
| `AUTH-I11` | `POST` | `/internal/auth/identity-verifications/{id}/verify` | `200` |

요청·응답 본문은 [공개 계약](../endpoints/auth.md)의 `AUTH-08`·`AUTH-09`와 같고, 아래만 다르다.

- **`X-User-Id`(내부 숫자 ID)를 필수로 받는다** (§13.2). `AUTH-I02`~`I09`와 다른 점이다 —
  로그인 <b>후</b> 호출이라 사용자 문맥이 있다. PortOne은 로그인 제공자가 아니라 이미
  로그인한 사용자가 다른 수단을 연결할 때 쓰는 본인 확인 수단이다 (BR-024).
  Gateway가 사업장 Ownership은 판정하지 않는다 — 본인인증은 계정 단위다.
- `AUTH-I10`은 Gateway가 받은 UUID 형식의 `Idempotency-Key`를 그대로 전달해야 한다.
  같은 사용자의 같은 키는 새 자원을 만들지 않는다. **키는 사용자별로 스코프된다** —
  전역이면 남이 고른 UUID와 겹쳤을 때 그 사람의 인증 식별자를 돌려받는다.
- `AUTH-I11`은 **본문이 없다.** 식별자는 경로에 있다.
- `AUTH-I10`의 `Location`은 이어지는 검증 경로
  `/api/v1/auth/identity-verifications/{id}/verify`다. Gateway는 보존만 하고 합성하지 않는다.
  공개 계약 `AUTH-08` §2의 `Location` 예시(`/api/v1/businesses/...`)는 다른 엔드포인트에서
  복사된 오기다 — 본인인증 자원에는 조회(GET) 계약이 없다.
- `identityVerificationId`는 **Auth가 만든다.** PortOne V2는 가맹점이 생성한 식별자를
  SDK 호출에 쓴다. 그래서 `AUTH-I10`은 PortOne을 호출하지 않는다.
- **CI는 어떤 응답에도 없다** (NFR-032). 원문도 보호된 비교값도 나가지 않고,
  연결 가능 여부(`linkable`)와 마스킹 요약(`linkCandidate`)만 준다.
- `AUTH-I11`은 **계정을 연결하지 않는다.** 후보를 알려줄 뿐이고, 연결은 사용자 동의를
  받는 `AUTH-10`이 한다 (BR-025 · `S15P21A308-428`).
- `AUTH-I11` 성공은 Redis 기록을 `VERIFIED`로 덮고 TTL을 검증 시점 +10분으로 다시 건다.
  **이 기록이 `AUTH-10`의 근거다.** 이미 `VERIFIED`인 식별자를 다시 검증하면 PortOne을
  부르지 않고 저장된 결과를 돌려준다.

### 오류

| ID | status | code | 상황 |
|---|---|---|---|
| `AUTH-I10` | `400` | `VALIDATION_ERROR` | 미지원 `purpose`, `Idempotency-Key` 누락·형식 오류 |
| `AUTH-I10` | `409` | `IDEMPOTENCY_KEY_REUSED` | 같은 키에 다른 `purpose` (§9) |
| `AUTH-I10` | `502` | `PORTONE_UNAVAILABLE` | 상점·채널 미설정 (계약·채널 접근 불가) |
| `AUTH-I11` | `400` | `VALIDATION_ERROR` | 식별자가 `iv_` 형식이 아님 |
| `AUTH-I11` | `404` | `VERIFICATION_NOT_FOUND` | 없거나·만료됐거나·**남의** 식별자 |
| `AUTH-I11` | `409` | `VERIFICATION_NOT_COMPLETED` | 사용자가 아직 인증을 마치지 않음 |
| `AUTH-I11` | `422` | `VERIFICATION_FAILED` | 실패·취소·만료, `VERIFIED`인데 CI 없음 |
| `AUTH-I11` | `502` | `PORTONE_UNAVAILABLE` | PortOne 장애·타임아웃·미설정, CI 보호 키 미설정 |
| 둘 다 | `503` | `SERVICE_UNAVAILABLE` | 발급 기록을 저장·조회하지 못함 (Redis 장애) |

소유자가 다른 식별자를 `403`이 아니라 `404`로 주는 것은 의도다. `403`은 그 식별자가
존재한다는 것을 알려준다 (§2).

어느 오류든 **계정을 연결하지 않고 기존 로그인 상태를 유지한다** (FR-AUTH-010).

---

## [AUTH-I12] ~ [AUTH-I14] 로그인 수단 연결·조회·해제

> 상태: `READY` · 구현: [S15P21A308-428](https://ssafy.atlassian.net/browse/S15P21A308-428) ·
> Spec: [AuthIdentity 계정 연결·해제](../../specs/2026-09-13-authidentity-link-unlink.md)

| ID | Method | 경로 | 성공 |
|---|---|---|---|
| `AUTH-I12` | `POST` | `/internal/auth/identities/link` | `200` · 대상 사용자 기준 토큰 |
| `AUTH-I13` | `GET` | `/internal/auth/identities` | `200` |
| `AUTH-I14` | `DELETE` | `/internal/auth/identities/{authIdentityId}` | `200` |

요청·응답 본문은 [공개 계약](../endpoints/auth.md)의 `AUTH-10`~`12`와 같고, 아래만 다르다.

- **`X-User-Id`(내부 숫자 ID)를 필수로 받는다** (§13.2). `AUTH-I10`·`I11`과 같다.
  사업장 Ownership은 판정하지 않는다 — 계정 단위다.
- `AUTH-I12`는 `Idempotency-Key`(UUID)를 필수로 받되 **결과를 저장하지 않는다.** 토큰이 든
  응답을 Redis에 남길 수 없다 (NFR-008). 성공은 `VERIFIED` 기록을 지우므로 재요청은 수단을
  두 번 옮기지 않고 `404 VERIFICATION_NOT_FOUND`다.
- `AUTH-I12`의 판정 근거는 클라이언트의 `targetUserId`가 아니라 **`AUTH-I11`이 Redis에 남긴
  `candidateUserId`**다. 다르면 `409 CI_MISMATCH` — 이메일·이름이 같아도 (BR-026).
- 연결은 호출자의 LINKED 수단을 대상 사용자로 **옮기는** 것이다. 호출자의 사업장·데이터는
  옮기지 않고, 호출자 세션은 모두 끊고 대상 기준 세션을 새로 연다.
- `AUTH-I14`는 DELETE지만 재인증 본문을 받는다. 본문이 없으면 `401 REAUTH_REQUIRED`.
  해제는 **행 삭제**다 — 해제한 수단으로는 로그인이 안 되고, 다시 오면 새 계정이다.
- `AUTH-I13`의 `status`는 항상 `ACTIVE`다 (해제된 행이 남지 않는다).

### 오류

| ID | status | code | 상황 |
|---|---|---|---|
| `AUTH-I12` | `400` | `VALIDATION_ERROR` | `iv_`·`usr_` 형식 오류, `Idempotency-Key` 누락 |
| `AUTH-I12` | `404` | `VERIFICATION_NOT_FOUND` | 없거나·만료됐거나·남의 본인인증, 이미 소비된 기록 |
| `AUTH-I12` | `404` | `USER_NOT_FOUND` | 대상 계정이 없거나 `ACTIVE`가 아님 |
| `AUTH-I12` | `404` | `IDENTITY_NOT_FOUND` | 옮길 수단이 없음 (이미 옮긴 뒤 재요청) |
| `AUTH-I12` | `409` | `VERIFICATION_NOT_COMPLETED` | 기록이 아직 `READY` |
| `AUTH-I12` | `409` | `CI_MISMATCH` | `targetUserId`가 저장된 후보와 다름 |
| `AUTH-I12` | `409` | `ALREADY_LINKED` | 대상에 같은 provider가 이미 있음 (`UNIQUE(app_user_id, provider)`) |
| `AUTH-I12` | `422` | `CONSENT_REQUIRED` | `consent`가 `true`가 아님 |
| `AUTH-I12` | `422` | `VERIFICATION_EXPIRED` | 검증 후 10분 경과 |
| `AUTH-I14` | `400` | `VALIDATION_ERROR` | `aid_` 형식 오류 |
| `AUTH-I14` | `401` | `REAUTH_REQUIRED` | 재인증 없음·비밀번호 불일치·LOCAL 수단 없음·본인인증이 남의 CI |
| `AUTH-I14` | `404` | `IDENTITY_NOT_FOUND` | 없거나 **남의** 수단 |
| `AUTH-I14` | `409` | `LAST_IDENTITY_NOT_REMOVABLE` | 남는 수단이 0개 |
| 전부 | `503` | `SERVICE_UNAVAILABLE` | 본인인증 기록을 조회하지 못함 (Redis 장애) |

어느 오류든 **아무것도 옮기거나 지우지 않고 호출자 로그인 상태를 유지한다** (FR-AUTH-010).

---

## [AUTH-I09] 소셜 로그인

> 상태: `READY` · 구현: [S15P21A308-332](https://ssafy.atlassian.net/browse/S15P21A308-332) ·
> Spec: [소셜 로그인](../../specs/2026-09-11-social-login-auth04.md)

| ID | Method | 경로 | 성공 |
|---|---|---|---|
| `AUTH-I09` | `POST` | `/internal/auth/social/login` | `200` (최초 로그인도 `200`) |

요청·응답 본문은 [공개 계약](../endpoints/auth.md)의 `AUTH-04`와 같고, 아래만 다르다.

- **문맥 헤더를 받지 않는다.** 로그인 전이라 사용자 문맥이 없다 (§13.3).
  `X-Request-Id`·`X-Internal-Caller: gateway`는 `AUTH-I02`~`I08`과 같이 필수다.
- **`Idempotency-Key`를 받지 않는다.** 계약에 없고, 같은 요청을 다시 보내도 같은
  `(provider, providerUserId)`가 같은 사용자로 수렴한다.
- 응답에 `user.businessId`·`onboardingStep`이 없다. `AUTH-I03`·`I04`와 같은 이유다.
- Auth가 제공자를 **서버에서** 호출해 계정을 확인한다. Client가 준 인가 코드만 믿고
  세션을 열지 않는다.

### 오류

| status | code | 상황 |
|---|---|---|
| `400` | `VALIDATION_ERROR` | 미지원 `provider`(`LOCAL` 포함), `authorizationCode`·`redirectUri` 누락 |
| `401` | `SOCIAL_AUTH_FAILED` | 제공자가 인가 코드를 거절(4xx) |
| `502` | `SOCIAL_PROVIDER_UNAVAILABLE` | 제공자 장애·타임아웃, 또는 그 제공자가 아직 미연동 |

`502`는 **그 제공자의 Client ID/Secret이 비어 있을 때도** 난다. 한쪽만 발급받은 상태에서
서비스가 아예 뜨지 못하면 안 되므로 기동을 막지 않고 요청 시점에 거절한다.

어느 오류든 **사용자·`AuthIdentity`를 만들지 않는다.**

---

## [AUTH-I02] ~ [AUTH-I08] 자체 계정 인증

> 상태: `READY` · 구현: [S15P21A308-331](https://ssafy.atlassian.net/browse/S15P21A308-331) ·
> Spec: [자체 계정 인증 기반](../../specs/2026-09-09-local-auth-foundation.md)

Gateway가 공개 `/api/v1/auth/**`를 받아 아래 경로로 넘긴다. 요청·응답 본문은
[공개 계약](../endpoints/auth.md)의 `AUTH-01`·`02`·`03`·`05`·`07`·`13`·`14`와 같다.

> Gateway 라우팅: `AUTH-I03`(회원가입)은 [S15P21A308-228](https://ssafy.atlassian.net/browse/S15P21A308-228),
> 나머지 `AUTH-I02`·`I04`~`I08`은 [S15P21A308-431](https://ssafy.atlassian.net/browse/S15P21A308-431)
> ([Spec](../../specs/2026-09-13-gateway-local-auth-routing.md))에서 연결했다. 본문은 파싱하지 않고
> 전달하며 헤더는 `X-Request-Id`·`X-Internal-Caller`만 조립한다. `AUTH-I06` 로그아웃은 공개 경로가
> JWT 필요지만 대상이 본문의 `refreshToken`이라 `X-User-Id`를 넘기지 않는다.

| ID | Method | 경로 | 성공 |
|---|---|---|---|
| `AUTH-I02` | `GET` | `/internal/auth/email-availability?email=` | `200` |
| `AUTH-I03` | `POST` | `/internal/auth/signup` | `201` · 동일 요청 재시도면 `200` |
| `AUTH-I04` | `POST` | `/internal/auth/login` | `200` |
| `AUTH-I05` | `POST` | `/internal/auth/token/refresh` | `200` |
| `AUTH-I06` | `POST` | `/internal/auth/logout` | `204` |
| `AUTH-I07` | `POST` | `/internal/auth/password-reset-requests` | `202` |
| `AUTH-I08` | `POST` | `/internal/auth/password-resets` | `204` |

### 문맥 헤더

**`X-User-Id`·`X-Business-Id`·`X-Store-Id`를 받지 않는다.** 전부 사용자 문맥이 아직 없거나
문맥 자체가 조회 대상인 호출이다 (§13.3). `X-Request-Id`·`X-Internal-Caller`는 필수다.
이 계약의 소비자는 Gateway 하나이므로 `X-Internal-Caller` 값은 `gateway`여야 한다. 누락·공백·
다른 호출자 값은 Controller에 진입시키지 않고 `401 UNAUTHORIZED`로 거절한다.

`AUTH-I03`은 Gateway가 받은 UUID 형식의 `Idempotency-Key`를 그대로 전달해야 한다.
Gateway는 헤더의 존재와 형식을 검사하고, Auth Service는 같은 키의 동시 요청을 DB에서
직렬화해 실제 사용자 중복 생성을 막는다. 같은 키와 같은 본문을 다시 보내면 기존 사용자의
새 Token 쌍을 `200`으로 반환하고, 같은 키에 다른 본문이면 `409 IDEMPOTENCY_KEY_REUSED`다.
Token 원문은 멱등성 테이블에 저장하지 않는다.
재시도에서도 현재 LOCAL 자격증명을 사용자 잠금 안에서 다시 검증한다. 가입 후 비밀번호가
변경됐거나 로그인 수단이 더 이상 유효하지 않으면 과거 가입 본문으로 새 세션을 발급하지 않고
`409 IDEMPOTENCY_KEY_REUSED`로 거절한다.

`AUTH-I06` 로그아웃은 공개 계약이 `Authorization`을 요구하지만, 끊을 대상은 본문의
`refreshToken`이 정한다. Refresh Token 자체가 그 세션의 자격증명이므로 사용자 헤더가 없어도
대상이 정해지고, Gateway는 Access Token 검증만 하고 넘긴다.
사용자 잠금 뒤 Refresh Token을 다시 조회하여 아직 미소비·미폐기·미만료일 때만 폐기와
세션 버전 증가를 수행한다. 이미 종료됐거나 없는 토큰의 재요청은 상태 변경 없이 204이며
새 로그인 세션을 보존한다. Access 주체와 Refresh 소유자 결합은 기존 계약에 추가하지 않는다.

### 공개 계약과 다른 점

- **응답에 `user.businessId`와 `onboardingStep`이 없다.** 대표 사업장은 사업장 조회·선택
  (`S15P21A308-333`)이, 온보딩 단계는 Financial Service의 데이터 연결 상태를 봐야 하므로
  그 연동이 채운다. **Gateway가 이 두 필드를 채워 공개 응답을 완성해야 한다.**
- `AUTH-I03`은 `Location`을 반환하지 않는다. 가입 직후 조회 가능한 공개 사용자 자원 URI가
  확정되지 않았기 때문이다. 존재하지 않는 사업장 URI를 만들지 않으며, 사용자 조회 API가
  확정되기 전에는 Gateway도 `Location`을 합성하지 않는다.
- `AUTH-I03`은 공개 `AUTH-02`와 같이 선택 필드 `identityVerificationId`를 받는다.
  `AUTH-I16`으로 `VERIFIED`된 `SIGNUP` 기록이어야 하며, 그 CI의 주인이 이미 있으면
  `409 CI_ALREADY_REGISTERED`다.
- `AUTH-I07`은 계정이 있든 없든 **완전히 같은 202 본문**을 준다. `Location`도 주지 않는다.
  발급된 Token 원문은 응답에 넣지 않고, 메일 발송 연동(`S15P21A308-416`)이 들어오면 그쪽으로 넘긴다.
  **그때까지 사용자는 재설정 링크를 받지 못한다.** 예외는 테스트 전용
  `expose-token-test-mode`(공개 계약 `AUTH-13` §2 각주) — 켜면 `resetToken`이 본문에 실린다.
  prod profile은 `false`로 고정한다.
- 요청 제한(`RATE_LIMITED`)은 Redis가 필요해 `S15P21A308-230` 이후다.

### 오류

공개 API와 같은 형식·같은 `ErrorCode`를 쓴다 (§13.4). Gateway는 그대로 전달한다.

---

## [AUTH-I01] 권한 조회

> 상태: `READY` · 구현: [S15P21A308-333](https://ssafy.atlassian.net/browse/S15P21A308-333) ·
> Spec: [사업장 인가와 권한 캐시](../../specs/2026-09-11-business-authz-and-permission-cache.md)

Gateway가 Ownership을 판정할 때 쓴다. **Redis 캐시 → miss면 이 호출**이며,
캐시를 채우는 것도 Auth다 — Gateway는 read-only다 (`NFR-011`).

| ID | Method | 경로 | 성공 |
|---|---|---|---|
| `AUTH-I01` | `GET` | `/internal/auth/users/{userId}/permissions` | `200` |

`{userId}`는 JWT `sub`가 준 `usr_` 공개 ID다. **문맥 헤더를 받지 않는다** —
사용자 문맥 자체가 조회 대상이다 (§13.3). `X-Internal-Caller: gateway`는 필수다.

### 응답

```json
{
  "userId": "usr_01JAV7K3M2Q8XZPWY4RTBCDEFG",
  "internalUserId": 42,
  "sessionsInvalidatedAt": "2026-09-18T09:12:03+09:00",
  "businesses": [
    {
      "businessId": "biz_01JAV8Q3M7XKPZ9WY2RTBCDEF",
      "name": "로컬카페 역삼점",
      "role": "OWNER",
      "primaryStoreId": null,
      "storeIds": [],
      "minimumReserveAmount": 3000000,
      "internalBusinessId": 31,
      "internalStoreIds": {}
    }
  ]
}
```

| 필드 | 타입 | 설명 |
|---|---|---|
| `userId` | string | 요청한 `usr_` 공개 ID |
| `internalUserId` | number 또는 null | Gateway가 `X-User-Id`에 쓸 **내부 숫자 ID** (§13.2). 모르는 사용자면 `null` |
| `sessionsInvalidatedAt` | string(offset) 또는 null | 로그아웃·비밀번호 재설정·로그인 수단 해제·Refresh 재사용 시 기록하는 무효화 시각. 호환·이력 필드이며, 세션 버전 적용 후 Access 허용 여부는 캐시된 이 시각이 아니라 AUTH-I17의 현재 버전으로 판정한다 |
| `businesses[].businessId` / `name` | string | 접근 가능한 사업장 |
| `businesses[].role` | string | `OWNER` / `MANAGER` / `MEMBER` |
| `businesses[].primaryStoreId` | string 또는 null | 대표 매장. 미등록이면 `null` |
| `businesses[].storeIds` | string[] | 그 사업장의 매장 목록 |
| `businesses[].minimumReserveAmount` | number | **서버가 가진** 최소 유지 희망 잔액 (원 단위 정수) |
| `businesses[].internalBusinessId` | number | Auth 소유 활성 사업장의 내부 숫자 PK. private 호출 전용 |
| `businesses[].internalStoreIds` | object | 허용된 활성 매장의 공개 ID → 내부 숫자 PK 매핑. 미등록이면 `{}` |

**모르는 사용자도 빈 `businesses`로 `200`이다.** `404`로 답하면 존재하는 사용자 ID를
찾는 수단이 된다. Gateway는 어느 쪽이든 통과시키지 않는다.

2026-09-19 BE-040: Refresh Token 재사용 감지도 `sessionsInvalidatedAt`을 갱신한다.
Refresh 폐기·사용자 시각은 재사용 오류에도 커밋되며, 이 경로의 캐시 삭제는 커밋 후 실행한다.
초 단위 `iat` 비교의 같은 초 허용과 캐시 삭제 실패 경계는 AUTH-I17의 사용자 승인
세션 버전 설계로 대체한다. 사업장 권한 캐시의 TTL·무효화 규칙 자체를 대체하지는 않는다.

### 확정한 결정

골격 단계에서 열려 있던 네 가지다. 근거는 [Spec](../../specs/2026-09-11-business-authz-and-permission-cache.md) §핵심 설계에 있다.

| 항목 | 확정 |
|---|---|
| 응답 형태 | **사용자 전체 권한을 한 번에.** 단건이 아니다 — 용도가 캐시 채우기다 |
| TTL·무효화 | **사업장 권한 캐시 TTL 5분**(`PERMISSION_CACHE_TTL_SECONDS`) **+ Auth가 권한 변경 커밋 직후 직접 삭제.** Auth가 유일 writer다. Access 세션 폐기는 캐시에 의존하지 않는 AUTH-I17의 버전 검사로 별도 확인한다 |
| `X-User-Id` | **받지 않는다.** `userId`를 경로에 담는다 |
| `minimumReserveAmount` | **이 응답에 포함한다.** 사업장당 정수 하나이고 Gateway가 이미 그 사업장 권한을 확인하는 지점이라 왕복이 늘지 않는다 |

### Redis 캐시 계약

Auth가 쓰고 Gateway가 읽는다. **이 키와 JSON 모양이 두 서비스의 계약이다** —
바꾸려면 양쪽을 같이 바꾼다.

| 항목 | 값 |
|---|---|
| 키 | `edge:perm:{usr_공개ID}` |
| 값 | 위 응답 JSON 그대로 |
| TTL | `PERMISSION_CACHE_TTL_SECONDS` (기본 300초) |
| writer | **Auth만** (`NFR-011`) |
| reader | Gateway (read-only) |

키에도 값에도 개인정보를 넣지 않는다. `usr_ULID`는 공개 ID다.

### 실패 경로

| 상황 | Gateway 동작 |
|---|---|
| 캐시 hit | Auth를 부르지 않는다 |
| 캐시 miss | 이 호출. **타임아웃 1초** (§13.5) |
| Redis 장애 | miss와 같게 다룬다 — 느려질 뿐 Auth가 답한다 |
| 캐시 값이 깨짐 | miss로 다룬다 |
| Redis·Auth 동시 장애 | **fail-closed.** `503`이고 요청을 통과시키지 않는다 |

**어느 경우에도 DB로 fallback하지 않는다.** Gateway는 DB 커넥션을 갖지 않는다 (CLAUDE.md §5).

---

## [BIZ-I01] ~ [BIZ-I04] 사업장

> 상태: `READY` · 구현: [S15P21A308-333](https://ssafy.atlassian.net/browse/S15P21A308-333)

Gateway가 공개 `/api/v1/businesses/**`를 받아 아래로 넘긴다. 본문은
[공개 계약](../endpoints/biz.md)의 `BIZ-01`~`04`와 같다.

| ID | Method | 경로 | 성공 |
|---|---|---|---|
| `BIZ-I01` | `POST` | `/internal/businesses` | `201` · 동일 키 재요청이면 `200` |
| `BIZ-I02` | `GET` | `/internal/businesses/{businessId}` | `200` |
| `BIZ-I03` | `PATCH` | `/internal/businesses/{businessId}` | `200` |
| `BIZ-I04` | `GET` | `/internal/businesses` | `200` |

`AUTH-I02`~`I09`와 달리 **`X-User-Id`(내부 숫자 ID)를 필수로 받는다** (§13.2).
Gateway가 판정해 넘긴 값이다.

`X-Business-Id`는 받지 않는다. 대상 사업장은 경로에 있고, **Auth는 그 사업장에 대한
접근 권한을 스스로 다시 확인한다** — 판정이 두 겹이라 Gateway 쪽이 틀려도 남의 사업장이
나가지 않는다. 접근할 수 없으면 `403`이 아니라 `404`다 (§2).

`BIZ-I02`·`I03`은 `ETag`를 준다. Gateway가 그대로 보존해야 클라이언트가 `If-Match`에
쓸 값을 얻는다.
