# 소셜 로그인 (AUTH-04)

작성일: 2026-09-11

Jira: S15P21A308-332 (BE-002-2)

근거 Requirement:
- FR-AUTH-001
- FR-AUTH-008
- BR-024
- BR-025
- BR-026

관련 API:
- `AUTH-04` 소셜 로그인 — `POST /api/v1/auth/social/login`
- `AUTH-I09` 소셜 로그인 (신규 Internal) — `POST /internal/auth/social/login`

관련 Event:
- 없음

이전 Spec:
- [2026-09-09-local-auth-foundation.md](2026-09-09-local-auth-foundation.md)
- [2026-09-09-gateway-jwt-boundary.md](2026-09-09-gateway-jwt-boundary.md)

선행 의존성:
- 이 브랜치는 `S15P21A308-228`(Gateway JWT·경계) 위에 얹는다. 공개 경로
  `POST /api/v1/auth/social/login`을 Auth로 넘기려면 228이 만든
  `AuthGatewayController`·`AuthServiceClient`·인증 필터 allowlist가 필요하다.
  **MR 순서는 228 → 332다.**
- 세션 발급은 `SessionService.open(AppUser)`를 그대로 쓴다. 331이 만들었고
  주석에 이미 "소셜 로그인(AUTH-04)도 같은 세션을 연다"고 적혀 있다.

요구사항과 차이:
- 계약의 `user.businessId`·`onboardingStep`은 Auth가 채우지 않는다. 331이 정한
  `SessionResponse`와 같다 — 대표 사업장은 `S15P21A308-333`이, 온보딩 단계는
  Financial Service 연동이 채우고 Gateway가 공개 응답을 완성한다
  ([internal/auth.md](../api-spec/internal/auth.md) §공개 계약과 다른 점).
- `SOCIAL_PROVIDER_UNAVAILABLE`(502)이 `endpoints/auth.md`에는 있으나
  [공통 규약](../api-spec/common.md) §8.3 표에 빠져 있다. 이 작업에서 추가한다.

API 변경 여부:
- `AUTH-04`를 `REVIEW` → `READY`로 올린다.
- Internal `AUTH-I09`를 추가한다. `AUTH-I02`~`I08`과 같은 규칙이다 —
  `X-Request-Id`·`X-Internal-Caller: gateway`만 받고 문맥 헤더는 받지 않는다.

Event Contract 변경 여부:
- 없음

## 목표

토스·카카오 인가 코드로 자체 로그인과 **같은 형식의** 서비스 Token을 발급한다 (FR-AUTH-001).
`(provider, providerUserId)`가 한 내부 사용자에 대응하고, 어떤 수단으로 로그인해도 같은
`usr_` 공개 ID를 돌려준다 (FR-AUTH-008).

## 구현 범위

- `POST /internal/auth/social/login` Controller와 요청 검증
- 최초 로그인 시 `AppUser` + `AuthIdentity(provider, providerUserId)` 생성
- 이미 연결된 수단이면 기존 사용자로 세션을 열고 `lastLoginAt` 갱신
- 제공자 인가 코드 교환·사용자 조회 Client와 provider별 설정
- 제공자 실패를 계약의 `401`·`502`로 나누는 오류 변환
- Gateway 공개 경로 라우팅과 인증 필터 allowlist 확인
- 단위·계약·동시성 테스트

## 제외 범위

- **계정 병합.** 이메일·이름이 같아도 기존 계정에 붙이지 않는다. 병합은 CI 본인인증을
  거치는 `S15P21A308-243`(AUTH-08~10) 범위다 (BR-025·026).
- 로그인 수단 조회·해제 (`AUTH-11`·`12`) — 243.
- 대표 사업장·`onboardingStep` 채우기 — 333과 Financial 연동.
- Redis 기반 요청 제한(`RATE_LIMITED`) — `S15P21A308-230`.
- 실제 제공자 Client ID/Secret 발급과 연동 시연. 설정 키만 정의하고 값은 넣지 않는다.

## 핵심 설계

### 제공자 Client를 설정으로 분리한다

토스·카카오는 OAuth2 authorization code 교환이라는 **같은 절차**를 쓰고 다른 것은
엔드포인트 URL과 사용자 응답의 필드 이름뿐이다. 그래서 제공자마다 클래스를 만들지 않고
하나의 Client가 provider별 설정을 읽는다.

```
apseogage.social.providers.KAKAO.token-uri
apseogage.social.providers.KAKAO.user-info-uri
apseogage.social.providers.KAKAO.user-id-path      # 예: id
apseogage.social.providers.KAKAO.email-path        # 예: kakao_account/email
apseogage.social.providers.KAKAO.nickname-path     # 예: properties/nickname
apseogage.social.providers.KAKAO.client-id / client-secret
```

이유가 둘 있다.

1. **토스 엔드포인트를 확인할 수 없다.** 확인하지 못한 URL을 코드에 박으면 그 값이
   사실인 것처럼 남는다. 설정으로 두면 값을 아는 사람이 채운다.
2. 제공자가 늘어도 클래스가 늘지 않는다. 지금 제공자는 2개고 차이는 문자열 6개다.

`spring-boot-starter-oauth2-client`를 쓰지 않는다. Spring Security 전체가 따라 들어오는데
이 프로젝트는 Gateway에서 인증 필터를 직접 만들어 쓴다 (228). 필터 체인이 두 벌이 된다.

### Client ID/Secret은 코드·Git에 두지 않는다

`.env.example`에 키 이름만 적고 값은 비운다 (CLAUDE.md §9). 설정이 없는 제공자로
로그인을 시도하면 기동이 아니라 **요청 시점에** `502`로 답한다 — 카카오만 발급받은
상태에서 서비스가 아예 못 뜨면 안 된다.

### 제공자 실패를 두 가지로만 나눈다

| 제공자 응답 | 계약 | 근거 |
|---|---|---|
| 4xx (인가 코드 만료·위조·redirectUri 불일치) | `401 SOCIAL_AUTH_FAILED` | 사용자가 다시 시도하면 풀린다 |
| 5xx · 타임아웃 · 연결 실패 · 설정 누락 | `502 SOCIAL_PROVIDER_UNAVAILABLE` | 사용자가 할 수 있는 게 없다. 다른 수단 안내 |
| 200인데 사용자 ID가 없음 | `502 SOCIAL_PROVIDER_UNAVAILABLE` | 빈 `providerUserId`로 Identity를 만들면 UNIQUE가 엉킨다 |

**어느 쪽이든 내부 세션을 만들지 않는다** (계약 §3). 제공자 장애를 "일단 로그인시키고
나중에 맞추기"로 처리하면 누구인지 모르는 세션이 생긴다.

### 최초 로그인 동시 요청

같은 제공자 계정으로 동시에 두 요청이 들어오면 둘 다 "없음"을 보고 사용자를 만들려 한다.
`UNIQUE(provider, provider_user_id)`(V1)가 하나를 거절하므로, 거절된 쪽은 **재조회해서
기존 사용자로 세션을 연다.** 중복 사용자를 만들지 않는다.

DB 제약을 믿고 예외를 잡는 방식이다. 미리 잠그려면 아직 없는 행을 잠가야 해서
제공자 계정 단위의 별도 잠금 테이블이 필요하다 — 제약이 이미 하는 일이다.

### 이메일이 같아도 병합하지 않는다

카카오 계정의 이메일이 기존 LOCAL 계정과 같아도 **새 사용자**를 만든다 (BR-025·026,
계약 §2 주석). 이메일은 제공자가 검증했다는 보장이 없고, 병합은 되돌리기 어렵다.
사용자가 합치려면 AUTH-08~10의 본인인증·CI 확인을 거친다 (243).

`core.app_user.email`에 UNIQUE가 없으므로 (V1) 같은 이메일의 행이 둘 생길 수 있다.
의도한 것이다 — 자체 계정의 중복 검사는 `auth_identity`의
`UNIQUE(provider, provider_user_id)`가 `LOCAL` + 이메일로 이미 막고 있다.

### 표시명·이메일이 없을 수 있다

제공자가 닉네임을 주지 않으면 `사장님`으로 둔다. `core.app_user.display_name`은
nullable이지만 `AppUser.register`가 non-null을 요구하고 화면이 표시명을 그대로 쓴다.
이메일은 계약이 `null`을 허용하므로 그대로 `null`을 넣는다.

## API 영향

- `POST /api/v1/auth/social/login`이 Gateway 공개 명세에 추가되고 인증 필터
  allowlist에 들어간다 (로그인 전 호출이므로 Token이 없다).
- Gateway는 228의 회원가입과 같은 방식으로 본문을 **역직렬화하지 않고** 전달한다.
  검증 규칙은 Auth가 소유한다.
- `Idempotency-Key`를 요구하지 않는다. 계약에 없고, 재시도해도 같은
  `(provider, providerUserId)`가 같은 사용자로 수렴한다.

## DB 영향

없다. `auth_identity`의 `provider`·`provider_user_id`와
`UNIQUE(provider, provider_user_id)`가 V1에 이미 있다.

## Event 영향

없다.

## 예외 상황

- `provider`가 `TOSS`·`KAKAO`가 아니면 (`LOCAL` 포함) `400 VALIDATION_ERROR`
- `authorizationCode`·`redirectUri` 누락 → `400 VALIDATION_ERROR`
- 제공자 인가 코드 거절 → `401 SOCIAL_AUTH_FAILED`
- 제공자 장애·타임아웃·설정 누락 → `502 SOCIAL_PROVIDER_UNAVAILABLE`
- 연결된 사용자가 `ACTIVE`가 아니면 `SessionService.open`이 `INVALID_CREDENTIALS`로 거절한다

## 테스트 기준

- 처음 보는 제공자 계정 → 사용자·Identity가 생기고 `isNewUser=true`
- 같은 제공자 계정으로 다시 로그인 → 같은 `usr_` ID, `isNewUser=false`, 사용자 수 불변
- 기존 LOCAL 계정과 **이메일이 같아도** 새 사용자가 생긴다 (병합 금지)
- 같은 제공자 계정 동시 로그인 2건 → 사용자가 하나만 생기고 둘 다 같은 ID를 받는다
- 제공자 4xx → `401 SOCIAL_AUTH_FAILED`, 사용자·Identity가 생기지 않는다
- 제공자 5xx·타임아웃 → `502 SOCIAL_PROVIDER_UNAVAILABLE`, 사용자·Identity가 생기지 않는다
- 제공자가 사용자 ID를 주지 않으면 `502`, Identity를 만들지 않는다
- 설정이 없는 제공자로 로그인하면 `502`이고 기동은 실패하지 않는다
- 미지원 provider·필수값 누락 → `400 VALIDATION_ERROR`
- 응답에 내부 PK(BIGINT)·Client Secret·제공자 Access Token이 없다
- Auth·Gateway `ArchitectureRulesTest`와 두 모듈 전체 테스트가 통과한다
