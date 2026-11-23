# Gateway 자체 인증 공개 라우팅 (AUTH-01 · 03 · 05 · 07 · 13 · 14)

작성일: 2026-09-13

Jira: S15P21A308-431 (BE-002-4)

근거 Requirement:
- FR-AUTH-001
- FR-AUTH-002
- FR-AUTH-003
- FR-AUTH-012
- NFR-008
- NFR-011

관련 API:
- `AUTH-01` 이메일 중복 확인 — `GET /api/v1/auth/email-availability`
- `AUTH-03` 이메일 로그인 — `POST /api/v1/auth/login`
- `AUTH-05` 토큰 재발급 — `POST /api/v1/auth/token/refresh`
- `AUTH-07` 로그아웃 — `POST /api/v1/auth/logout`
- `AUTH-13` 재설정 메일 요청 — `POST /api/v1/auth/password-reset-requests`
- `AUTH-14` 재설정 확정 — `POST /api/v1/auth/password-resets`
- Internal `AUTH-I02`·`I04`~`I08` — 이미 있다 (S15P21A308-331). 소비자만 생긴다.

관련 Event:
- 없음

이전 Spec:
- [2026-09-09-gateway-jwt-boundary.md](2026-09-09-gateway-jwt-boundary.md) — 회원가입만 라우팅하고
  "회원가입 외 Auth 라우팅"을 제외 범위로 남겼다. 이 Spec이 그 후속이다.
- [2026-09-09-local-auth-foundation.md](2026-09-09-local-auth-foundation.md) — Auth Internal 구현.

선행 의존성:
- 없음. Auth Internal 6개와 `GatewayAuthenticationFilter` allowlist가 모두 `Develop`에 있다.

요구사항과 차이:
- 없음. 계약에 이미 `READY`인 경로를 Gateway가 **비로소 노출**하는 작업이다.
- `429 RATE_LIMITED`(AUTH-01·03·13)는 Auth의 Redis 제한(S15P21A308-230 이후)이라 이번에
  구현되지 않는다. 명세에는 계약대로 적는다 — Gateway는 Auth 응답을 보존만 한다.

API 변경 여부:
- 공개 계약 변경 없음. gateway-api `openapi.json`에 6개 경로가 추가되고 프론트
  `schema.d.ts`를 재생성한다 (contract job).

Event Contract 변경 여부:
- 없음

## 목표

프론트가 이메일 로그인·토큰 재발급·로그아웃·이메일 중복 확인·비밀번호 재설정을 호출할 수
있게 한다. 지금은 `signup`·`social/login` 두 경로만 Gateway에 있어 **로그인 자체가 불가능**하다.
FE-001-1(S15P21A308-334)의 선행 작업이다.

## 구현 범위

- `AuthServiceClient`·`RestAuthServiceClient`에 전달 메서드 6개
- `AuthGatewayController`에 핸들러 6개 + 명세용 스키마 record
- `AuthGatewayControllerTest` 확장, `schema.d.ts` 재생성, `internal/auth.md` 소비자 표기

## 제외 범위

- 인증 필요 경로의 `X-User-Id` 전달 — 로그아웃은 인증 필요 경로지만 Auth가 본문의
  `refreshToken`으로 대상을 정하므로 헤더가 필요 없다 (`SessionController` 주석).
  **알려진 한계**: Gateway가 검증한 JWT 주체를 Auth에 넘기지 않으므로, 남의 Refresh Token을
  가진 사용자가 그 세션을 끊을 수 있다. 권한 상승은 아니다 — 남의 Refresh Token을 가졌다면 공개
  `token/refresh`로 세션 탈취가 이미 가능하다. 소유자 검사는 Auth `SessionService.close`에
  `X-User-Id` 비교를 넣어야 하므로 BE-040 보안 하드닝 범위다.
- 계약 AUTH-07의 "Access Token(Redis Cache) 무효화". Access Token은 무상태 JWT라 만료(30분)까지
  유효하다 — 비밀번호 재설정과 같은 기존 한계(S15P21A308-230 이후). 명세 설명에 그대로 적었다.
- 요청 제한(429), 메일 발송(S15P21A308-416), AUTH-06 내 정보 조회.

## 핵심 설계

기존 `signup`·`social/login`과 **같은 규칙**이다. 새 규칙을 만들지 않는다.

| 규칙 | 근거 |
| --- | --- |
| 본문을 파싱하지 않고 문자열로 전달 | 검증 규칙은 Auth 소유. 두 곳에 두면 오류 상세가 어긋난다 |
| `consumes = application/json` 강제 | `text/plain`을 JSON이라고 Auth에 넘기지 않는다 |
| 내부 헤더는 `X-Request-Id`·`X-Internal-Caller`만 | 클라이언트 헤더를 복사하지 않는다 (OQ-013) |
| 응답은 상태·Content-Type·본문 보존 + `no-store` | 토큰이 든 응답을 캐시에 남기지 않는다 (공통규약 §2) |
| 명세는 손으로 붙인다 | `String → String` 시그니처를 springdoc이 그대로 적으면 프론트 타입이 "문자열"이 된다 |

`AUTH-01`의 `email`은 쿼리스트링이다. **URI 템플릿 변수**(`?email={email}`)로 넘긴다. 미리 URL
인코딩해 문자열에 이어붙이면 `RestClient`가 템플릿을 다시 인코딩해 `%2B`가 `%252B`로 깨진다 —
테스트(`emailAvailabilityEncodesQueryAndSendsNoBody`)로 잡아 고쳤다. 변수는 한 번만 엄격히
인코딩되므로 `+`·`&`·`#`·`{`가 든 값도 쿼리를 깨지 못한다.

`AUTH-13`은 계정 존재 여부를 숨기기 위해 항상 같은 `202`다. Gateway는 `Location`을 합성하지
않고 Auth 응답을 그대로 내보낸다 — 응답 시간 패딩도 Auth가 한다.

`AUTH-07`·`AUTH-14`는 `204`다. 본문 없는 응답도 `preserve`가 그대로 통과시킨다.

로그인 응답 스키마는 `SignupResponse`와 모양이 같지만 `LoginResponse`로 따로 둔다 —
`isNewUser`가 항상 `false`고, 하나로 합치면 프론트 타입의 설명이 한쪽에 틀린다
(`SocialLoginResponse`를 따로 둔 것과 같은 이유).

## API 영향

공개 계약 변경 없음. `internal/auth.md`의 `AUTH-I02`·`I04`~`I08` 절에 "Gateway 라우팅 완료"를 적는다.

## DB 영향

없음.

## Event 영향

없음.

## 예외 상황

- Auth 호출 실패 → `503 SERVICE_UNAVAILABLE` (기존 `forward`).
- 401/410/409 등 Auth의 계약 오류는 상태·본문 그대로.
- 비JSON `Content-Type` → `400 VALIDATION_ERROR`, Auth를 부르지 않는다.

## 테스트 기준

| 테스트 | 확인하는 것 |
| --- | --- |
| `AuthGatewayControllerTest` | 6경로가 올바른 클라이언트 메서드로 전달되고, `X-Request-Id`·`no-store`·상태(200/202/204/401/410) 보존, 비JSON 거절 |
| `RestAuthServiceClientTest` | `email` 쿼리 인코딩, 내부 경로·헤더 |
| `OpenApiSpecTest` → `schema.d.ts` | 6경로가 명세에 있고 프론트 타입 재생성 diff 0 |
