import { useRef } from 'react'
import { useMutation } from '@tanstack/react-query'
import { create } from 'zustand'
import { ApiError } from '@/shared/api'
import { authApi, type LoginResponse, type SignupResponse } from './api'
import { useSession } from './session'

/** 화면이 그대로 표시할 실패 정보. 비밀번호·토큰 값은 절대 들어가지 않는다 (NFR-008). */
export interface AuthFailure {
  /** 폼 아래 한 줄. 필드 오류만 있으면 빈 문자열 */
  message: string
  /** `details[].field` 별 문구. 해당 입력 아래에 표시한다 */
  fields: Record<string, string>
}

const RETRY_LATER = '잠시 후 다시 시도해 주세요.'

/**
 * `ApiError` → 사용자 문구. 서버 `message` 는 사용자 노출용으로 작성돼 있어(`ErrorCode` 주석) 그대로 쓴다.
 * 서버가 무엇이 틀렸는지 구분하지 않는 것(`INVALID_CREDENTIALS`)을 여기서 구분해 주지 않는다.
 */
export function authFailure(error: unknown): AuthFailure {
  if (!(error instanceof ApiError)) {
    return { message: RETRY_LATER, fields: {} }
  }
  const fields: Record<string, string> = {}
  for (const detail of [...(error.body.details ?? []), ...(error.body.fieldErrors ?? [])]) {
    if (detail.field && !fields[detail.field]) fields[detail.field] = detail.reason
  }
  if (error.status >= 500 || error.body.code === 'UNKNOWN') {
    return { message: RETRY_LATER, fields }
  }
  // 이미 가입된 이메일은 이메일 입력 아래에 보인다 — 어느 값이 문제인지 자리가 말해 준다.
  if (error.body.code === 'EMAIL_ALREADY_EXISTS' && !fields.email) {
    return { message: '', fields: { ...fields, email: error.body.message } }
  }
  // 필드 오류가 있으면 폼 아래 문구는 중복이라 생략한다.
  return { message: Object.keys(fields).length ? '' : error.body.message, fields }
}

export interface LoginInput {
  email: string
  password: string
  keep: boolean
}

export function useLogin() {
  const signIn = useSession((s) => s.signIn)
  return useMutation({
    mutationFn: async ({ email, password, keep }: LoginInput): Promise<LoginResponse> => {
      const res = await authApi.login({ email, password })
      signIn({ accessToken: res.accessToken, refreshToken: res.refreshToken, user: res.user }, keep)
      return res
    },
  })
}

export interface SignupInput {
  email: string
  password: string
  nickname: string
  termsAgreed: boolean
  /**
   * 가입 전 본인인증(AUTH-15·16)에서 `VERIFIED` 된 식별자. 계약상 **선택**이라 없어도 가입은
   * 되지만, 화면은 인증을 마쳐야 제출을 허용한다 — 서버는 이 값이 있을 때만 CI 행을 만든다.
   */
  identityVerificationId?: string
}

/**
 * 회원가입. `Idempotency-Key` 는 **한 시도가 끝날 때까지** 유지한다 — 네트워크 실패 뒤 재시도가 같은 키여야
 * 계정이 둘 생기지 않는다. 성공하거나 서버가 계약 오류(4xx)로 답하면 다음 시도는 새 키다.
 */
export function useSignup() {
  const signIn = useSession((s) => s.signIn)
  const key = useRef<string | null>(null)
  return useMutation({
    mutationFn: async (input: SignupInput): Promise<SignupResponse> => {
      key.current ??= crypto.randomUUID()
      try {
        const res = await authApi.signup(input, key.current)
        key.current = null
        // 가입 직후는 항상 "로그인 상태 유지" 다 — 온보딩이 이어진다.
        signIn({ accessToken: res.accessToken, refreshToken: res.refreshToken, user: res.user }, true)
        return res
      } catch (error) {
        if (error instanceof ApiError && error.status < 500) key.current = null
        throw error
      }
    },
  })
}

/**
 * 로그아웃 (AUTH-07). 서버에 Refresh Token 폐기를 요청하고, **응답과 무관하게** 메모리 세션을 지운다 —
 * 서버가 죽어 있어도 이 브라우저에서는 로그아웃돼야 한다. 폐기가 실패하면 그 토큰은 만료(14일)까지
 * 살아 있으므로 오류를 삼키지 않고 호출자에게 알린다.
 */
export function useLogout() {
  const clear = useSession((s) => s.clear)
  return useMutation({
    mutationFn: async () => {
      const refreshToken = useSession.getState().refreshToken
      try {
        if (refreshToken) await authApi.logout(refreshToken)
      } finally {
        clear()
      }
    },
  })
}

/** 회원가입 이메일 blur 시 중복 확인 (AUTH-01). 조회일 뿐 가입을 막지 않는다 — 판정은 가입 요청이 한다. */
export function useEmailAvailability() {
  return useMutation({ mutationFn: (email: string) => authApi.emailAvailability(email) })
}

/**
 * 재설정 흐름은 프로토타입이 단계마다 컴포넌트를 다시 마운트하므로 입력한 이메일이 사라진다.
 * "메일을 보냈어요 … {email}" 안내와 "다시 보내기"를 위해 마지막 요청 이메일만 여기 둔다.
 */
export const useResetRequest = create<{
  email: string
  /**
   * 메일 서버를 안 붙인 로컬 환경(`expose-token-test-mode`)에서만 채워진다. 서버가 202
   * 응답에 Token 을 담아주면 화면이 "메일 보냈어요" 단계를 건너뛴다. 메모리에만 있다.
   * 운영은 이 값이 항상 null 이고, 실제 새 비밀번호 화면 진입은 메일 링크 클릭뿐이다.
   */
  token: string | null
  remember: (email: string, token?: string | null) => void
}>((set) => ({
  email: '',
  token: null,
  remember: (email, token = null) => set({ email, token }),
}))

export function useRequestPasswordReset() {
  const remember = useResetRequest((s) => s.remember)
  return useMutation({
    mutationFn: async (email: string) => {
      const accepted = await authApi.requestPasswordReset(email)
      const token = typeof accepted?.resetToken === 'string' ? accepted.resetToken : null
      remember(email, token)
      return token
    },
  })
}

export function useConfirmPasswordReset() {
  return useMutation({
    mutationFn: (input: { token: string; newPassword: string }) => authApi.confirmPasswordReset(input),
  })
}

/**
 * 메일 링크의 재설정 토큰(S15P21A308-452, `PasswordResetMailSender`가 보내는 링크와 형식을
 * 맞춘다). 링크 형식은 `/?token=…#reset-new` 다 — 해시에 쿼리를 붙이면 프로토타입의
 * 화면 판정(`#reset-new` 정확 일치)이 깨진다.
 */
export function resetTokenFromLocation(search = window.location.search): string | null {
  const token = new URLSearchParams(search).get('token')
  return token && token.trim() ? token.trim() : null
}

/**
 * 토큰을 읽은 뒤 주소창에서 지운다. 일회용 토큰이 히스토리·공유 PC·Referer 에 남을 이유가 없다 (NFR-008).
 * 값은 호출한 컴포넌트의 state 에만 있다.
 */
export function takeResetTokenFromLocation(): string | null {
  const token = resetTokenFromLocation()
  if (token) {
    try {
      window.history.replaceState(null, '', window.location.pathname + window.location.hash)
    } catch {
      /* 히스토리 API 차단 — 읽은 값은 그대로 쓴다 */
    }
  }
  return token
}

/** 서버 비밀번호 정책(8~64자 · 영문·숫자·특수문자 중 2종 이상)의 화면 안내. 판정은 서버가 한다. */
export function passwordRules(password: string, confirm?: string): Array<[string, boolean]> {
  const kinds = [/[a-zA-Z]/, /[0-9]/, /[^a-zA-Z0-9]/].filter((re) => re.test(password)).length
  const rules: Array<[string, boolean]> = [
    ['8자 이상 64자 이하', password.length >= 8 && password.length <= 64],
    ['영문·숫자·특수문자 중 2종 이상', kinds >= 2],
  ]
  if (confirm !== undefined) rules.push(['두 번 입력한 값이 같음', !!password && password === confirm])
  return rules
}
