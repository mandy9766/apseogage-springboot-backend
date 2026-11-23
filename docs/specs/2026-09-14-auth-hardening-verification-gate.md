# 인증 하드닝 — 본인인증 서버 강제 · 로그인 실패 제한 · Refresh 재사용 감지

작성일: 2026-09-14

Jira: S15P21A308-435 (Sprint 1)

근거 Requirement:
- FR-AUTH-001 — 인수조건 "…**미인증 사용자는 사업 데이터에 접근할 수 없다**"
- FR-AUTH-003 — 만료·해지된 자격증명으로 민감 요청을 수행할 수 없다
- FR-AUTH-009 — 계정 연결은 CI 일치와 명시적 동의를 모두 충족해야 한다
- BR-024 — CI 는 PortOne 이 확인한다
- NFR-006 · NFR-032 — JWT 본문은 암호화되지 않으므로 개인정보를 넣지 않는다
- NFR-008 — Token 원문을 로그에 남기지 않는다

관련 API:
- `AUTH-03` 로그인 — 상태 표에 `429 RATE_LIMITED` 추가 (호출 형식 변경 없음)
- `AUTH-05` 재발급 — 동작 강화 (계약 변경 없음)
- 공통규약 §8.2 — `403 IDENTITY_VERIFICATION_REQUIRED` 신설

관련 Event:
- 없음

이전 Spec:
- `docs/specs/2026-09-09-local-auth-foundation.md` (세션·Rotation 도입)
- `docs/specs/2026-09-09-gateway-jwt-boundary.md` (Gateway 검증 경계)
- `docs/specs/2026-09-11-portone-identity-verification.md` (CI 확인)
- `docs/specs/2026-09-14-session-restore-token-refresh.md` (FE 재발급 single-flight — 이번 FE 변경이 그 위에 얹힌다)

요구사항과 차이:
- 없음. 셋 다 이미 요구된 것을 서버에서 지키게 하는 보완이다

API 변경 여부:
- **문서만.** 공통규약 §8.2 에 코드 1개 추가, AUTH-03 상태 표에 429 추가. 요청·응답 형식은 그대로

Event Contract 변경 여부:
- 없음

---

## 목표

인증 영역에서 **서버가 막지 않아 생긴 구멍 3개**를 닫는다. 셋 다 화면·클라이언트 선의에 의존하고
있었고, API 를 직접 부르면 우회된다.

| # | 구멍 | 지금 | 뒤 |
|---|---|---|---|
| 1 | 본인인증 없이 사업 데이터 API 호출 가능 | 화면만 막음 | Gateway 가 403 |
| 2 | 로그인 무차별 대입 무방비 | 제한 없음 | 계정별 실패 5회 → 15분 429 |
| 3 | 탈취된 Refresh Token 이 먼저 쓰이면 정상 사용자만 밀림 | 단순 거절 | 재사용 감지 시 **그 사용자 세션 전부 폐기** |

## 구현 범위

### 1. 본인인증 서버 강제
- Auth: Access Token 에 `iv`(boolean) claim 추가. 값 = AUTH-11 과 **같은 조회**(`user_identity` TYPE_CI 존재)
- Gateway: claim 파싱. `iv=false` 또는 **claim 없음**이면 `/api/v1/auth/**` 외 경로에 `403 IDENTITY_VERIFICATION_REQUIRED`
- FE: `403 IDENTITY_VERIFICATION_REQUIRED` 를 받으면 **1회 재발급 후 재시도** (434 의 `refreshSession` 재사용)
- 공통규약 §8.2 에 코드 등록

### 2. 로그인 실패 제한 (AUTH-03)
- 계정(정규화 이메일 해시) 단위 실패 카운터. Redis, 15분 TTL
- 5회 도달 시 남은 창 동안 `429 RATE_LIMITED`. 성공하면 카운터 삭제
- **존재하지 않는 이메일도 같은 규칙** — 응답 차이로 가입 여부를 알 수 없게 유지
- AUTH-03 상태 표에 429 추가

### 3. Refresh Token 재사용 감지 (AUTH-05)
- `usedAt != null` 인 토큰이 다시 오면 **탈취 신호**로 보고 그 사용자의 살아 있는 세션을 전부 끊은 뒤 `401 REFRESH_TOKEN_INVALID`
- 로그아웃으로 `revokedAt` 만 있는 토큰은 탈취가 아니라 늦은 클라이언트다 — 기존처럼 거절만

### 함께 들어온 것 (433 브랜치 cherry-pick — 로컬에만 있어 유실 직전이었다)
- 테스트 완화 플래그 2개를 운영 프로파일에서 고정 false, compose 전달 제거
- OI-041 정정(미검증), AUTH-02 계약 보완

## 제외 범위

- **소셜 계정 생성 시점 변경** (본인인증 후 생성). 인증 흐름 전체를 건드린다. #1 이 들어가면 고아 계정에 데이터가 쌓이는 것은 막히므로 재평가한다
- AUTH-15 rate limit (IP 단위 — Nginx 또는 Gateway 몫, 별건)
- `refresh_token` 정리 배치 (무한 증가 — 별건)
- 가입 전 멱등키 전역 버킷, `consumeSignupVerification` 트랜잭션 경계 (별건)
- **본인인증 403 후에도 미인증이면 화면을 인증 페이지로 보내는 라우팅.** 로그인 직후 화면이 이미 강제하므로 API 직접 호출자에게만 남는 경우다. FE 는 `ApiError` 를 그대로 전달한다
- IP 단위 로그인 제한. Auth 는 클라이언트 IP 를 받지 않는다 — Nginx `limit_req` 몫

## 핵심 설계

### 1-A. 판정 기준은 Auth 가, 집행은 Gateway 가

Gateway 는 DB 커넥션이 없다(CLAUDE.md §5). 본인인증 여부를 알 방법은 (a) Auth 에 물어보기,
(b) Redis 권한 캐시, (c) **서명된 claim**. (a)(b)는 요청마다 의존성이 붙고 Redis·Auth 동시 장애가
fail-closed 로 인증 전체를 멈춘다. (c)는 **이미 검증하는 서명 안에 들어가 추가 의존성이 0**이다.
대가는 최대 30분 staleness 이고, 1-C 가 그것을 없앤다.

`iv` 는 boolean 이라 개인정보가 아니다 (NFR-006). 이메일·CI 와 달리 사람을 식별하지 않는다.

### 1-B. 차단 규칙은 "인증 전에는 `/auth/**` 만" — 나열이 아니라 반전

막을 경로를 고르면 새 API 마다 빠뜨린다. **기본 차단, `/api/v1/auth/**` 만 허용**으로 뒤집는다.
본인인증에 필요한 AUTH-08~12 와 재발급·로그아웃이 전부 `/auth/**` 아래라 자물쇠를 안에서
잠그는 일이 없다. 공개 경로(`isPublic`)는 지금처럼 이 판정 앞에서 빠진다.

### 1-C. claim 이 없으면 미인증 — 그리고 FE 가 403 에 1회 재발급

배포 전 발급된 토큰에는 `iv` 가 없다. 이걸 통과시키면 30분간 구멍이고, 막으면 **이미 인증한
사용자가 30분간 403** 을 맞는다 — 재인증해도 안 풀린다(이미 인증돼 있으니까).

해법: FE 가 `403 IDENTITY_VERIFICATION_REQUIRED` 를 받으면 **재발급 1회 후 재시도**한다.
재발급은 DB 를 다시 읽어 claim 을 만들므로 새 토큰은 `iv=true` 다.

```
배포 직전 토큰 / 방금 인증 마침 → 403 → 재발급(iv=true) → 재시도 성공
진짜 미인증                      → 403 → 재발급해도 false → 두 번째 403 → 호출자에게 전달
```

434 가 만든 `refreshSession()` single-flight 를 그대로 쓴다. 새 장치를 만들지 않는다.
**같은 이유로 "방금 본인인증을 마쳤는데 30분간 막힘"(§실패 시나리오 3)도 사라진다.**

### 1-D. 배포 순서 — Auth 먼저

Gateway 를 먼저 올리면 claim 없는 토큰을 전부 막는다(1-C 로 FE 가 복구하긴 하지만 재발급이
아직 옛 Auth 라 `iv` 가 안 붙어 계속 403). **Auth → Gateway → FE** 순서다.

### 2-A. 실패 카운터는 Redis, 키에 이메일 원문을 넣지 않는다

`auth:login:fail:{sha256(정규화 이메일) 앞 32자}`, TTL 15분. redis-cache Skill §4 "키에
개인정보를 넣지 않는다"를 지킨다. 임계 5회. 로그인 성공 시 삭제.

- **Redis 장애 시 fail-open.** 로그인 자체를 막는 것이 무차별 대입보다 큰 피해다. `warn` 로그를
  남기고 카운터 없이 진행한다 — 알려진 트레이드오프로 기록
- 429 는 **비밀번호 검사 전에** 낸다. 잠긴 계정에 대해 해시 비교를 하지 않아 CPU 소모도 막는다
- 미존재 이메일도 같은 키 규칙으로 카운트한다 — 429 가 나는 조건이 존재 여부와 무관해야
  계정 열거 수단이 되지 않는다

### 3-A. 재사용 감지는 `usedAt` 만 본다

`isConsumed()` 는 `usedAt ∨ revokedAt` 이다. 둘을 구분한다:

| 상태 | 뜻 | 처리 |
|---|---|---|
| `usedAt != null` | rotation 으로 이미 교체된 토큰이 **다시** 왔다. 두 클라이언트가 같은 토큰을 들고 있었다 = 탈취 | **사용자 세션 전부 폐기** + 401 |
| `revokedAt != null` 만 | 로그아웃한 토큰을 늦게 보낸 클라이언트 | 기존처럼 401 |

### 3-B. 폐기가 예외와 함께 롤백되지 않아야 한다

`rotate` 는 `@Transactional` 이고 폐기 직후 401 을 던진다. 그대로면 폐기가 롤백된다.
`RefreshTokenReusedException`(BusinessException 하위)을 두고
`@Transactional(noRollbackFor = RefreshTokenReusedException.class)` 로 그 예외만 커밋한다.
다른 실패 경로는 쓰기 전에 던지므로 영향 없다. `closeAll` 은 이미 잡은 사용자 잠금 안에서 호출한다
— 새 트랜잭션을 열면 같은 행을 다시 잠그려다 자기 자신과 교착한다.

## API 영향

- 공통규약 `docs/api-spec/common.md` §8.2 표: `| 403 | IDENTITY_VERIFICATION_REQUIRED | 본인인증 전 | 재발급 후 1회 재시도, 여전히 403 이면 본인인증 화면 |`
- `docs/api-spec/endpoints/auth.md` AUTH-03 §3 Status: `| 429 | RATE_LIMITED · 실패 5회, 15분 |`
- 요청·응답 본문 변경 없음. JWT 는 클라이언트에게 불투명 문자열이다

## DB 영향

없음. `core.refresh_token` 의 기존 `used_at`·`revoked_at` 만 읽고 쓴다. Migration 없음.

## Event 영향

없음.

## 예외 상황

| 상황 | 처리 |
|---|---|
| 배포 직후 옛 토큰 (claim 없음) | 403 → FE 재발급 → 통과 (1-C) |
| 본인인증 직후 | 403 → FE 재발급 → 통과 (1-C) |
| 미인증 사용자가 `/auth/**` 호출 | 통과 — 인증하러 가는 길 |
| 미인증 사용자가 그 외 호출 | 403 `IDENTITY_VERIFICATION_REQUIRED` |
| 공개 경로 | 판정 전 통과, 영향 없음 |
| Redis 다운 중 로그인 | 카운터 없이 진행 + warn (fail-open, 2-A) |
| 잠긴 계정에 맞는 비밀번호 | 429. 비밀번호 검사하지 않는다 |
| 로그인 성공 | 카운터 삭제 |
| `usedAt` 토큰 재사용 | 전 세션 폐기 커밋 + 401 (3-B) |
| `revokedAt` 토큰 재사용 | 401 만 |
| 재발급 자체가 403? | 없다 — `/auth/token/refresh` 는 공개 경로 |

## 테스트 기준

```
cd backend && ./gradlew :auth-service:test :gateway-api:test
cd frontend && npx vitest run && npx tsc --noEmit
```

### 정상 흐름
- CI 있는 사용자 토큰 `iv=true`, 없으면 `false` (JwtProvider·SessionService)
- 재발급 시 최신 상태로 `iv` 재계산
- `iv=true` 토큰 → 보호 경로 통과, 사용자 ID·인증 여부가 요청 attribute 에 남는다
- 로그인 실패 4회 후 성공 → 카운터 삭제, 통과
- FE: 403 `IDENTITY_VERIFICATION_REQUIRED` → AUTH-05 1회 → 원 요청 재시도 성공

### 실패 흐름
- `iv=false` 토큰 → `/businesses` 403, `/auth/identities` 통과
- **claim 없는 토큰** → 403 (배포 전 토큰 재현)
- 실패 5회 → 6번째 429, 맞는 비밀번호여도 429, 해시 비교 미수행
- 미존재 이메일 5회 → 6번째도 429 (존재 여부와 무관)
- `usedAt` 토큰 재사용 → 그 사용자의 다른 live 세션이 전부 revoke 되고 **커밋된다**, 401
- `revokedAt` 토큰 → 401 만, 다른 세션 무사
- FE: 재발급 후에도 403 → 두 번 재시도하지 않고 ApiError 전달

### Edge Case
- 공개 경로 8개 + AUTH-15 는 `iv` 와 무관하게 통과 (기존 테스트 유지)
- Redis 예외 시 로그인 진행 (fail-open)
- 카운터 TTL 15분 설정 확인

### 회귀
- auth-service·gateway-api 기존 테스트 전부 통과
- frontend 538건 통과

## 열린 질문

1. **IP 단위 제한 부재** — 계정별 제한만으로는 여러 계정을 훑는 공격(password spraying)을 막지 못한다. Nginx `limit_req` 가 맞는 자리다. 별건
2. **`refresh_token` 무한 증가** — rotation 마다 행이 남는다. 정리 배치 별건
3. **Redis fail-open 트레이드오프** — 운영에서 Redis 가 자주 죽으면 재검토
4. **계정 잠금이 DoS 수단이 된다** — 이메일만 알면 틀린 비밀번호 5회로 그 사용자를 15분간 잠글 수 있고, 맞는 비밀번호도 429 다. 무차별 대입 방어와 맞바꾼 것으로 받아들인다. 피해 신고가 잦으면 잠금 시 이메일 알림 또는 CAPTCHA 전환을 검토한다

## 구현 후 정정 (2026-09-14 리뷰)

- **멀티탭 회귀**: "로그인 상태 유지"는 localStorage 를 탭이 공유하는데 `runRefresh` 가 메모리 토큰을 우선해, 다른 탭이 먼저 rotation 하면 이 탭이 소비된 토큰으로 재발급 → §3-A 가 탈취로 판정해 **전 세션 폐기**. 저장분 우선으로 고쳤다
- **카운터 TTL 누락**: INCR 뒤 EXPIRE 가 첫 실패에만 걸려, 그 사이 Redis 가 끊기면 TTL 없는 키 = 영구 잠금. 실패마다 EXPIRE 로 고쳤다 (잠긴 뒤 시도는 `isBlocked` 에서 끊겨 창이 늘지 않는다)
