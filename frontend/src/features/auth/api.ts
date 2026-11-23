import { apiFetch, type components } from '@/shared/api'

/**
 * 자체 인증 API 호출 (AUTH-01·02·03·13·14).
 *
 * 타입은 Gateway OpenAPI 에서 생성된 `schema.d.ts` 를 그대로 쓴다. 손으로 DTO 를 만들면
 * contract job 이 잡아내는 드리프트를 여기서 다시 만든다.
 */
type Schemas = components['schemas']

export type LoginRequest = Schemas['LoginRequest']
export type LoginResponse = Schemas['LoginResponse']
export type SignupRequest = Schemas['SignupRequest']
export type SignupResponse = Schemas['SignupResponse']
export type EmailAvailabilityResponse = Schemas['EmailAvailabilityResponse']
export type PasswordResetConfirmRequest = Schemas['PasswordResetConfirmRequest']
export type RefreshTokenResponse = Schemas['RefreshTokenResponse']
export type SocialLoginRequest = Schemas['SocialLoginRequest']
export type SocialLoginResponse = Schemas['SocialLoginResponse']

function json(body: unknown, headers?: Record<string, string>): RequestInit {
  return { method: 'POST', body: JSON.stringify(body), headers }
}

export const authApi = {
  emailAvailability: (email: string) =>
    apiFetch<EmailAvailabilityResponse>(`/auth/email-availability?email=${encodeURIComponent(email)}`),

  /** 같은 시도의 재전송은 같은 키여야 계정이 둘 생기지 않는다 — 키 수명은 호출자가 관리한다. */
  signup: (body: SignupRequest, idempotencyKey: string) =>
    apiFetch<SignupResponse>('/auth/signup', json(body, { 'Idempotency-Key': idempotencyKey })),

  login: (body: LoginRequest) => apiFetch<LoginResponse>('/auth/login', json(body)),

  /**
   * AUTH-04 소셜 로그인. 제공자 인가 코드를 넘기면 자체 로그인과 **같은 형식의** 토큰이 온다
   * (FR-AUTH-001). `client_secret` 을 쓰는 토큰 교환은 Auth 서비스가 하고 화면은 코드만 넘긴다.
   *
   * `redirectUri` 는 인가 코드를 받은 바로 그 주소여야 한다 — 제공자가 대조한다.
   */
  socialLogin: (body: SocialLoginRequest) =>
    apiFetch<SocialLoginResponse>('/auth/social/login', json(body)),

  /**
   * AUTH-05 토큰 재발급. **응답에 `user` 가 없다** — 토큰 4필드뿐이라 사용자 정보는 호출자가
   * 들고 있어야 한다 (AUTH-06 `/users/me` 는 Gateway 에 아직 없다).
   *
   * Rotation 이라 응답의 `refreshToken` 도 새 값이고 **이전 값은 즉시 폐기된다.** 받은 값을
   * 저장하지 않으면 다음 재발급이 실패한다.
   *
   * `skipAuthRetry` — 이 요청이 401 이어도 다시 재발급을 시도하지 않는다. 무한 루프가 된다.
   */
  refresh: (refreshToken: string) =>
    apiFetch<RefreshTokenResponse>('/auth/token/refresh', {
      ...json({ refreshToken }),
      skipAuthRetry: true,
    }),

  /** 계정이 있든 없든 202 다. 응답 본문으로 가입 여부를 알 수 없고, 알려고 하지도 않는다. */
  /**
   * 202. `resetToken` 은 서버가 테스트 모드일 때만 온다 — 메일 발송(S15P21A308-416)이
   * 붙으면 사라진다. 운영 응답에는 없는 필드라 optional 이다.
   */
  requestPasswordReset: (email: string) =>
    apiFetch<{ resetToken?: string | null }>('/auth/password-reset-requests', json({ email })),

  /** 204. 성공하면 그 계정의 기존 세션이 모두 끊긴다. */
  confirmPasswordReset: (body: PasswordResetConfirmRequest) =>
    apiFetch<void>('/auth/password-resets', json(body)),

  /**
   * AUTH-07. 204. 본문의 refreshToken 이 폐기 대상이다 — Access Token 은 무상태 JWT 라 만료까지 유효하다
   * (`endpoints/auth.md` 2026-09-13 주석). 그래서 화면은 성공·실패와 무관하게 메모리 세션을 지운다.
   */
  logout: (refreshToken: string) => apiFetch<void>('/auth/logout', json({ refreshToken })),
}
