# 세션 복원 · 토큰 재발급 (AUTH-05) 프론트 구현

작성일: 2026-09-14

Jira: S15P21A308-434 (Sprint 1)

근거 Requirement:
- FR-AUTH-003 — 시스템은 로그인 갱신·로그아웃·만료와 제공자 연결 해제를 처리해야 한다
- NFR-008 — Refresh Token은 암호화 저장하며 모든 Token 원문을 로그에 남기지 않아야 한다

관련 API:
- AUTH-05 (`POST /api/v1/auth/token/refresh`) — 호출만 한다. 계약 변경 없음

관련 Event:
- 없음

이전 Spec:
- `docs/specs/2026-09-13-local-auth-screens-fe001-1.md` (세션 저장 도입)
- `docs/specs/2026-09-13-identity-management-fe023.md` (마이페이지·본인인증)

요구사항과 차이:
- 없음. FR-AUTH-003이 이미 요구하는 "갱신·만료 처리"의 **미구현분 보완**이다. 새 요구사항을 만들지 않는다

API 변경 여부:
- **문서만 있음.** `docs/api-spec/endpoints/auth.md`의 AUTH-05 상세 표가 실제 응답과 다르다 (아래 「API 영향」). 서버 동작은 바꾸지 않는다

Event Contract 변경 여부:
- 없음

---

## 목표

로그인한 사용자가 **새로고침하거나 Access Token 30분이 지나도 로그인 상태를 유지**한다.

현재는 둘 다에서 로그인이 풀린다. `refreshToken`을 저장까지 해 두고 한 번도 읽지 않기 때문이다
(`frontend/src/features/auth/session.ts:66` 주석이 "복원은 앱 셸(FE-002)이 한다"로 미뤄 둔 상태).

## 구현 범위

1. **AUTH-05 호출 추가** — `authApi.refresh(refreshToken)`
2. **기동 시 세션 복원** — 저장된 `refreshToken`으로 AUTH-05를 1회 호출해 메모리 세션을 채운다
3. **401 → 재발급 → 원 요청 재시도** — 보호 API가 401이면 자동으로 한 번 복구한다
4. **재발급 single-flight** — 동시에 여러 건이 필요해도 AUTH-05는 1회만 부른다
5. **재발급 실패 시 세션 정리** — 저장소까지 비우고 비로그인 상태로 되돌린다
6. AUTH-05 상세 표 정정 + OQ 2건 기록

## 제외 범위

- **PortOne redirect 모드(모바일 브라우저) 미처리.** 폰 브라우저는 페이지가 통째로 PASS로 넘어갔다
  쿼리스트링을 달고 돌아오는데 그것을 읽는 코드가 없어 모바일 가입·계정 연결이 완료되지 않는다.
  **모바일 화면은 고려하지 않기로 결정했다 (2026-09-14, 사용자 결정).** 폰 브라우저 지원이 범위에
  들어오면 별도 티켓으로 연다. 이 Spec은 PC 브라우저만 대상으로 한다
- 로그아웃 시 React Query 캐시·선택 사업장 미정리 (MEDIUM, 별도 티켓)
- 소셜 버튼 데모 경로 (MEDIUM, 별도 티켓)
- **탭 간 세션 동기화.** 아래 「예외 상황」의 알려진 한계로 남긴다
- AUTH-06(`/users/me`) 신설. Gateway에 없고 이 작업에 필요하지 않다 (아래 「핵심 설계」 3)

## 핵심 설계

### 1. 계층 경계 — `shared`는 `features`를 모른다

`shared/api/client.ts`는 이미 `setAccessTokenProvider(() => string | null)`로 **함수를 주입받아**
`features/auth`를 import하지 않는다. 재발급도 **같은 패턴을 확장**한다.

```
setUnauthorizedRetry(handler: (() => Promise<boolean>) | null)
```

- `client.ts`는 401을 만나면 등록된 handler를 부르고, `true`면 요청을 **한 번만** 재시도한다
- 재발급 로직·토큰·저장소는 전부 `features/auth`에 남는다. `client.ts`는 여전히
  "토큰을 저장하거나 스스로 재발급하지 않는다" — 언제 다시 시도할지만 위임받는다
- 등록 지점은 `session.ts` 한 곳이다. 화면마다 붙이지 않는다 (Bearer 주입과 같은 이유)

### 2. Rotation 경합 — single-flight가 필수다

Gateway javadoc이 명시한다: *"Rotation 이라 응답의 `refreshToken` 도 새 값이고 이전 값은 즉시 폐기된다."*

대시보드가 보호 API 5건을 동시에 쏘고 Access Token이 만료됐다고 하자. 5건이 각자 AUTH-05를 부르면
첫 성공이 나머지 4건의 refresh token을 폐기시켜 **정상 사용자가 로그아웃된다.**

→ 진행 중인 재발급 promise를 모듈 스코프에 하나만 두고 공유한다. 완료 시 `null`로 되돌린다.

```
let inFlight: Promise<boolean> | null = null
function refreshOnce(): Promise<boolean> {
  inFlight ??= doRefresh().finally(() => { inFlight = null })
  return inFlight
}
```

### 3. 복원 시 사용자 정보는 저장분을 쓴다

- **AUTH-05 응답에 `user`가 없다.** `RefreshTokenResponse`는 `accessToken`·`refreshToken`·
  `tokenType`·`expiresIn` 4필드뿐이다 (`frontend/src/shared/api/schema.d.ts:555-577`)
- **AUTH-06(`/users/me`)은 Gateway에 구현되어 있지 않다.** `schema.d.ts`에 그 경로가 없다
- → `session.ts`가 이미 `{ refreshToken, user }`를 함께 저장하고 있으므로 **저장된 `user`를 그대로 쓴다.**
  없는 API에 의존하지 않고, 값을 지어내지도 않는다

### 4. 저장 위치는 로그인 때 고른 곳을 유지한다

`persist()`는 "로그인 상태 유지" 여부로 `localStorage` / `sessionStorage` 중 한 곳만 쓰고 다른 쪽을 지운다.
복원은 **어느 쪽에서 읽었는지 기억했다가 재발급 후 같은 곳에 다시 쓴다.** 그러지 않으면 rotation 한 번에
"유지 안 함"이 "유지함"으로 승격된다.

### 5. accessToken은 계속 메모리에만

기존 결정을 유지한다 — 30분 무상태 JWT라 저장소에 있으면 XSS 한 번에 바로 쓸 수 있다.
저장소에 내려가는 것은 `refreshToken`과 `user`뿐이며, 이는 251에서 이미 정해진 것이다.

### 6. 재발급 경로 자체는 재시도 대상이 아니다

AUTH-05가 401이면 그것을 다시 재발급으로 잡으면 무한 루프다. 재발급 요청은 handler를 거치지 않고
직접 `apiFetch`를 부르되, 재시도 플래그로 제외한다. 재시도는 **요청당 1회**로 못박는다.

### 7. 복원 완료 전 게이팅

복원이 끝나기 전에 보호 화면이 렌더되면 401을 한 번 맞고 로그인 화면으로 튀었다가 되돌아온다.
`useSessionRestore()`가 `restoring: boolean`을 내주고, 앱 셸이 `restoring` 동안 화면을 잡아 둔다.
저장분이 없으면 즉시 `false`다 — 비로그인 사용자에게 지연을 주지 않는다.

## API 영향

**서버 계약 변경 없음.** AUTH-05는 이미 구현·`READY`이고 Gateway 공개 라우트다
(`GatewayAuthenticationFilter:83`의 인증 예외 목록에 등재).

**문서 1건 정정** — `docs/api-spec/endpoints/auth.md`

같은 파일 안에서 충돌한다:

| 위치 | 내용 |
|---|---|
| 상세 명세 표 + 예시 JSON | `user.userId`·`user.nickname`·`user.businessId`·`onboardingStep`을 **필수**로 기재 |
| 같은 파일 64~65행 (2026-09-11 주석) | "**AUTH-05 응답에 `user.*`가 없다. 재발급은 토큰 4필드만 준다**" |

CLAUDE.md §1 우선순위로 판정하면 코드가 주석 편이다 (`RefreshTokenResponse` 4필드).
**상세 표가 갱신 누락**이므로 표와 예시 JSON에서 `user.*`·`onboardingStep`을 제거한다.
코드보다 **먼저** 고친다 (SDD §22).

## DB 영향

없음. 프론트 전용 변경이다.

## Event 영향

없음.

## 예외 상황

| 상황 | 처리 |
|---|---|
| 저장분 없음 | 복원하지 않고 비로그인. AUTH-05를 부르지 않는다 |
| `REFRESH_TOKEN_EXPIRED` / `REFRESH_TOKEN_INVALID` (401) | 세션·저장소 정리 후 로그인 화면. 재시도하지 않는다 |
| AUTH-05가 5xx·네트워크 오류 | 세션을 **지우지 않는다.** 서버 장애로 14일짜리 로그인을 버리지 않는다. 복원은 실패로 끝내고 다음 시도에 맡긴다 |
| 저장소 차단(프라이빗 모드) | `storageOrNull`이 이미 `null`을 준다. 복원할 것이 없는 정상 경로로 다룬다 |
| 저장된 JSON이 깨짐 | 파싱 실패를 "저장분 없음"으로 취급하고 해당 키를 지운다 |
| 재발급 성공했는데 원 요청이 다시 401 | 재시도는 1회뿐이다. 두 번째 401은 그대로 호출자에게 던진다 |
| **탭 A가 rotation → 탭 B의 토큰이 폐기됨** | **막지 않는다.** 탭 B는 다음 401에서 재발급에 실패해 로그아웃된다. BroadcastChannel 동기화는 이 티켓 대비 과하다 — **알려진 한계로 기록한다** |

## 테스트 기준

`frontend`에서 실행한다.

```
npx vitest run
npx tsc --noEmit
```

### 정상 흐름
- 저장분 있음 → 기동 시 AUTH-05 **1회** → 세션에 새 accessToken·user가 채워진다
- 재발급 응답의 **새 refreshToken이 저장소에 다시 기록**된다 (rotation 반영)
- 보호 API 401 → 재발급 → **원 요청이 새 토큰으로 재시도되어 성공**한다
- "유지 안 함"으로 로그인한 세션은 재발급 후에도 `sessionStorage`에 남는다 (localStorage로 승격되지 않는다)

### 실패 흐름
- 저장분 없음 → AUTH-05를 부르지 않고 비로그인
- 재발급 401 → 세션·`localStorage`·`sessionStorage` 모두 비워진다
- 재발급 5xx → **세션 저장분을 지우지 않는다**
- 재시도 후에도 401 → 호출자에게 `ApiError`가 그대로 전달된다

### Edge Case
- **동시 401 3건 → AUTH-05 호출 1회** (single-flight). 3건 모두 재시도되어 성공한다
- AUTH-05 경로 자체의 401은 재발급을 트리거하지 않는다 (무한 루프 방지)
- 저장소 접근이 예외를 던져도 화면이 죽지 않고 비로그인으로 진행한다
- 저장된 JSON이 깨졌을 때 예외 없이 비로그인으로 진행하고 키를 지운다
- 복원 중에는 `restoring`이 `true`이고, 저장분이 없으면 즉시 `false`다

### 회귀
- 기존 vitest 503건이 모두 통과한다 (`bearer.test.ts`·`auth-screens.test.tsx`·`client.test.ts` 포함)

## 열린 질문 (OQ 기록 대상)

1. **AUTH-05 상세 표와 주석의 불일치** — 이 Spec에서 표를 코드에 맞춰 정정한다. 담당자 확인 필요
2. **AUTH-12 이후 세션 계약 부재** — 지금 로그인에 쓴 수단을 해제했을 때 세션이 어떻게 되는지
   계약이 없다 (`auth.md` 74~76행). 이 티켓 범위 밖이며 기존 결정(세션을 임의로 끊지 않음)을 유지한다
