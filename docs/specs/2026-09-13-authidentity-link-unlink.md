# AuthIdentity 계정 연결·조회·해제 (AUTH-10 · AUTH-11 · AUTH-12)

작성일: 2026-09-13

Jira: S15P21A308-428 (BE-046-2)

근거 Requirement:
- FR-AUTH-003
- FR-AUTH-008
- FR-AUTH-009
- FR-AUTH-010
- FR-AUTH-011
- NFR-008
- NFR-032
- BR-025
- BR-026

관련 API:
- `AUTH-10` 계정 연결 — `POST /api/v1/auth/identities/link`
- `AUTH-11` 연결된 로그인 수단 조회 — `GET /api/v1/auth/identities`
- `AUTH-12` 로그인 수단 해제 — `DELETE /api/v1/auth/identities/{authIdentityId}`
- `AUTH-I12`·`I13`·`I14` (신규 Internal) — 같은 경로를 `/internal/auth/identities` 아래에

관련 Event:
- 없음

이전 Spec:
- [2026-09-11-portone-identity-verification.md](2026-09-11-portone-identity-verification.md) — AUTH-08·09.
  이 Spec은 그것이 Redis에 남긴 `VERIFIED` 기록을 **소비**한다.
- [2026-09-11-social-login-auth04.md](2026-09-11-social-login-auth04.md)

선행 의존성:
- `S15P21A308-427`(AUTH-08·09) 병합. `PendingVerificationStore`의 `VERIFIED` 기록과
  `candidateUserId`가 이 작업의 유일한 서버 측 근거다 (FR-AUTH-007).

요구사항과 차이:
- **해제는 행 삭제다.** DDL은 `link_status = UNLINKED`를 예고하지만 소프트 상태로 두면
  `UNIQUE(provider, provider_user_id)` 때문에 해제한 이메일로 다시 가입할 수 없고, 해제한
  카카오 계정으로 다시 로그인하면 `openExisting`이 그 행을 찾아 **해제 전 사용자로 로그인**
  시킨다 (link_status를 보지 않는다). 행을 지우면 두 문제가 코드 없이 사라진다.
  그래서 AUTH-11 목록의 `status`는 항상 `ACTIVE`고, AUTH-12 응답의 `status: UNLINKED`는
  "이 요청으로 해제됐다"는 뜻이다.
- **감사 이력을 `core.audit_log`에 넣지 않는다.** `business_id NOT NULL`이라 계정 단위
  이벤트를 담을 수 없다. 연결은 `auth_identity.linked_by = CI_MERGE`·`linked_at`이 곧 기록이고,
  해제는 requestId가 붙은 INFO 로그다. 계정 단위 감사 테이블은 OQ로 남긴다.
- **`Idempotency-Key` 재요청은 토큰을 재전송하지 않는다.** 성공한 연결은 `VERIFIED` 기록을
  지우므로 재요청은 `404 VERIFICATION_NOT_FOUND`다. "새 자원을 만들지 않는다"는 지켜진다 —
  로그인 수단은 한 번만 옮겨진다. 토큰 응답을 재전송하려면 Redis에 토큰을 남겨야 하고
  NFR-008이 그것을 금지한다. 재시도한 클라이언트는 연결된 수단으로 로그인하면 된다.
- `AUTH-10` §3에 없는 두 코드를 준다. `409 VERIFICATION_NOT_COMPLETED`(기록이 `READY`인 채
  연결 요청)는 AUTH-09와 같은 코드고, `404 IDENTITY_NOT_FOUND`는 호출자에게 옮길 수단이 없을 때
  (이미 옮긴 뒤의 재요청)다. 계약 문서에 함께 추가했다.

API 변경 여부:
- `AUTH-10`·`AUTH-11`·`AUTH-12`를 `REVIEW` → `READY`.
- Internal `AUTH-I12`·`I13`·`I14` 추가. `X-User-Id` 필수 (공통규약 §13.2).
- `ErrorCode` 신규 5개: `USER_NOT_FOUND`(404) · `IDENTITY_NOT_FOUND`(404) ·
  `ALREADY_LINKED`(409) · `CONSENT_REQUIRED`(422) · `VERIFICATION_EXPIRED`(422).

Event Contract 변경 여부:
- 없음

## 목표

AUTH-09가 "이 사람은 저 계정의 주인과 같다"고 판정한 뒤, **사용자가 동의한 경우에만**
로그인 수단을 그 계정으로 옮긴다 (BR-025). 옮긴 뒤에는 어느 수단으로 로그인해도 같은
내부 사용자다 (FR-AUTH-008). 반대로 수단을 떼어낼 때는 재인증을 거치고 마지막 하나는
남긴다 (FR-AUTH-003·011).

## 구현 범위

- Auth: `IdentityLinkService`(연결·조회·해제), `IdentityController`(Internal 3개),
  `AuthIdentity.moveTo`, Repository 질의 3개, `PendingVerificationStore.delete`.
- Gateway: `IdentityGatewayController`(공개 3개, 본문 전달만), `AuthServiceClient` 3개.
- 문서: `endpoints/auth.md` 상태, `internal/auth.md` 절 추가.

## 제외 범위

- 호출자 계정의 **사업장·데이터 이동**. 완료 기준이 "사업 데이터가 잘못 병합되지 않는다"다.
  옮기지 않으면 잘못 병합될 수 없다. 사업장이 있는 계정끼리 합치는 UX는 FE-023·BE-040.
- 해제 시 외부 Access Token Cache 삭제 (NFR-031). 그런 캐시가 아직 없다.
- 계정 단위 감사 테이블 (OQ).
- `AUTH-06` `identityVerified` — 이 Spec의 `AUTH-11`이 같은 값을 준다. AUTH-06은 별도.

## 핵심 설계

### 연결은 "옮기기"다

호출자(방금 소셜 가입한 U1)가 본인인증을 했고, CI 행의 주인이 U2다. AUTH-10은
**U1의 LINKED 수단 전부를 U2로 옮긴다.** 보통 하나다 (U1은 그 수단으로 막 생긴 계정).

| 검사 | 실패 시 |
| --- | --- |
| `consent == true` | `422 CONSENT_REQUIRED` — 가장 먼저. Redis도 보지 않는다 |
| Redis 기록이 있고 호출자의 것 | `404 VERIFICATION_NOT_FOUND` (남의 것도 404, 공통규약 §2) |
| 기록이 `VERIFIED` | `409 VERIFICATION_NOT_COMPLETED` |
| `now < expiresAt` | `422 VERIFICATION_EXPIRED` |
| `targetUserId == candidateUserId` | `409 CI_MISMATCH` — 후보가 없어도(`null`) 같은 코드. "그 계정은 이 CI의 주인이 아니다" |
| 대상 사용자가 존재하고 `ACTIVE` | `404 USER_NOT_FOUND` |
| 대상에 같은 provider가 없다 | `409 ALREADY_LINKED` — `UNIQUE(app_user_id, provider)`가 최종 방어 |

`targetUserId`를 클라이언트가 보내지만 **판정 근거는 서버가 저장한 `candidateUserId`**다.
클라이언트가 다른 `usr_`를 넣으면 CI가 다른 계정이므로 `CI_MISMATCH`다 — 이메일이 같아도,
이름이 같아도 그렇다 (BR-026).

### 두 사용자를 잠근다

호출자와 대상을 `findByIdForUpdate`로 **내부 PK 오름차순**으로 잠근다. 세션 발급·비밀번호
변경이 모두 `app_user` 행을 잠금점으로 쓰므로 (AppUserRepository 주석) 같은 규칙을 따른다.
순서를 고정하지 않으면 U1→U2와 U2→U1 연결이 동시에 오면 교착이다.

### 옮긴 뒤

- `AuthIdentity.moveTo(target, verifiedAt, now)`: `user`, `linkedAt = now`, `verifiedAt = AUTH-09 인증 시각`,
  `linkedBy = CI_MERGE`. 이것이 "CI 확인을 거쳐 붙인 수단"이라는 기록이다.
- 호출자 Refresh 세션 전부 종료 (`SessionService.closeAll`). 호출자 계정은 로그인 수단이 없으니
  그 세션이 살아 있을 이유가 없다. **Access Token 은 무상태 JWT 라 만료(최대 30분)까지 유효하다** —
  비밀번호 재설정과 같은 알려진 한계다 (S15P21A308-230 이후 하드닝).
- 대상 사용자 기준 새 세션 (`SessionService.open`). 응답의 `accessToken`·`refreshToken`이다.
- Redis `VERIFIED` 기록 삭제. 한 번의 본인인증으로 한 번만 연결한다.
- `businessId`: 대상의 대표 사업장(`is_primary`) 공개 ID. 없으면 `null` — 계약이 선택이다.

호출자 계정(U1)의 `status`는 바꾸지 않는다. 사업장이 있었다면 그대로 남는다 (§제외 범위).

### 조회

호출자의 `AuthIdentity` 전부. `removable`은 **수단이 2개 이상일 때만** `true`.
`identityVerified`는 `core.user_identity`에 이 사용자의 `CI` 행이 있는가다.
`maskedIdentifier`: LOCAL은 `EmailAddress.mask(이메일)`, 소셜은 제공자 사용자 ID 앞 2자 +
`***@kakao`처럼 제공자명. 소셜 ID는 숫자라 노출 위험이 낮지만 규약을 하나로 둔다.

### 해제

| 검사 | 실패 시 |
| --- | --- |
| `aid_` 형식 | `400 VALIDATION_ERROR` |
| 호출자의 수단 | `404 IDENTITY_NOT_FOUND` (남의 것도 404) |
| 재인증 성공 | `401 REAUTH_REQUIRED` |
| 남는 수단이 1개 이상 | `409 LAST_IDENTITY_NOT_REMOVABLE` |

재인증 두 가지:
- `PASSWORD`: 호출자의 LOCAL 수단이 있고 `passwordEncoder.matches`. LOCAL이 없으면 실패 —
  비밀번호가 없는 계정은 이 방식을 쓸 수 없다.
- `IDENTITY_VERIFICATION`: Redis 기록이 호출자의 것·`VERIFIED`·만료 전·`purpose = IDENTITY_CONFIRM`·
  **`candidateUserId == null`**·**`ownCiConfirmed == true`**.
  후보가 있다는 것은 CI가 다른 사람 것이라는 뜻이다 — 남의 본인인증으로 내 수단을 지울 수 없다.
  `ownCiConfirmed`는 AUTH-09가 **CI를 기록하기 전에** "이미 이 사용자의 CI 행과 같은가"를 판정해
  Redis에 남긴 값이다. 없으면 이런 우회가 열린다: 세션을 탈취한 공격자가 **자기 휴대폰**으로
  인증하면 AUTH-09는 계정의 CI를 공격자 값으로 덮어쓰고 후보도 없다 — 그 인증이 재인증으로
  통과해 피해자의 수단을 지울 수 있다. "처음 등록하는 CI"는 본인 확인이 아니다.
  성공하면 기록을 지운다 — 마지막-수단 검사를 통과한 뒤에. 먼저 지우면 409를 받은 사용자가
  본인인증을 다시 해야 한다 (Redis는 롤백되지 않는다).

재인증을 마지막-수단 검사보다 먼저 한다. "재인증 후에만 연결 상태를 변경한다"(FR-AUTH-011)의
순서 그대로다.

해제는 `delete`다 (§요구사항과 차이). 해제한 수단의 세션은 끊지 않는다 — 세션은 사용자에
속하고 사용자는 그대로다. 비밀번호 수단(LOCAL)을 지우면 `password_hash`도 함께 사라진다.

## API 영향

`endpoints/auth.md` AUTH-10·11·12 → `READY`. `internal/auth.md`에 `AUTH-I12`~`I14`.

Gateway는 세 경로 모두 인증 필요 (allowlist에 없음). 사업장 Ownership은 판정하지 않는다 —
계정 단위다. 본문은 파싱하지 않고 전달한다. `AUTH-10` 응답은 토큰이 들어 `Cache-Control: no-store`.

## DB 영향

Migration 없음. 기존 컬럼·제약만 쓴다.

| 제약 | 역할 |
| --- | --- |
| `auth_identity_user_provider_uq (app_user_id, provider)` | 대상에 같은 provider가 있으면 옮기지 못한다 → `ALREADY_LINKED` |
| `auth_identity_provider_identity_uq (provider, provider_user_id)` | 옮기기는 이 값을 바꾸지 않으므로 영향 없음 |

## Event 영향

없음. Auth는 Kafka를 갖지 않는다.

## 예외 상황

- Redis 장애: `PendingVerificationStore`가 `503`. 연결·재인증 모두 fail-closed.
- 옮기는 중 `DataIntegrityViolationException`(사전 검사와 커밋 사이 경합): `ALREADY_LINKED`.
- 대상 사용자가 `ACTIVE`가 아니면 `USER_NOT_FOUND`. 정지·탈퇴 계정에 수단을 붙이지 않는다.
- 어느 오류든 **아무것도 옮기지 않고 호출자 로그인 상태를 유지한다** (FR-AUTH-010).

## 테스트 기준

| 테스트 | 확인하는 것 |
| --- | --- |
| `IdentityLinkServiceTest` | 위 두 표의 분기 전부. 성공 시 `moveTo`·`closeAll`·`open`·`delete` 호출 |
| `IdentityApiTest` | 상태 코드·본문 모양. `identities[*]`에 내부 PK·CI·비밀번호 해시가 없다 |
| `IdentityLinkPersistenceTest` | 실 DB: 옮긴 뒤 소셜 로그인이 대상 사용자 세션을 연다(FR-AUTH-008) · 같은 provider면 `ALREADY_LINKED` · 해제 뒤 그 수단으로 로그인 불가 · 마지막 수단 차단 |
| `IdentityGatewayControllerTest` | `X-User-Id` 전달, `no-store`, 응답 보존 |

## 미결

- 계정 단위 감사 테이블. `audit_log`는 사업장 스코프다. BE-040 보안 하드닝에서 정한다.
- 연결 후 호출자 계정(U1)의 처리. 로그인 수단이 없는 `ACTIVE` 사용자로 남는다. 사업장이
  있었다면 접근 불가 상태다. FE-023이 "사업장이 있는 계정은 연결 전 안내"로 막거나 BE-040이
  정리 규칙을 정한다.
- 해제 시 외부 Access Token Cache 삭제 (NFR-031) — 캐시가 생길 때.
