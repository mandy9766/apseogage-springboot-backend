import { useMutation } from '@tanstack/react-query'
import { ApiError } from '@/shared/api'
import { authApi, type SocialLoginResponse } from './api'
import { useSession } from './session'
import { PROVIDER_LABELS, SOCIAL_PROVIDERS, socialEnabled, type SocialProvider } from './socialProviders'

/**
 * 소셜 로그인 (AUTH-04 · FE-001-2).
 *
 * 두 조각이다 — 제공자로 **나가는** 것과, 인가 코드를 달고 **돌아온** 것을 처리하는 것.
 * 그 사이에 페이지가 통째로 바뀌므로 무엇을 하던 중이었는지는 `sessionStorage` 가 들고 있는다.
 *
 * **판정은 서버(AUTH-04)가 한다.** 제공자가 돌려준 코드만으로 로그인된 것으로 보지 않는다.
 */

/** 나갈 때 남기는 것. 탭 안에서만 유효해야 하므로 `localStorage` 가 아니다 */
const PENDING_KEY = 'apseogage.social.pending'

interface PendingSocialLogin {
  provider: SocialProvider
  /** CSRF 대조값. 돌아온 `state` 와 같아야 한다 */
  state: string
  redirectUri: string
}

function sessionStorageOrNull(): Storage | null {
  try {
    return window.sessionStorage
  } catch {
    return null // 프라이빗 모드·차단
  }
}

/** 나갈 때 저장한 것을 **꺼내면서 지운다.** 한 번 쓴 `state` 를 재사용하지 않는다 */
function takePending(): PendingSocialLogin | null {
  const storage = sessionStorageOrNull()
  let raw: string | null = null
  try {
    raw = storage?.getItem(PENDING_KEY) ?? null
    storage?.removeItem(PENDING_KEY)
  } catch {
    return null
  }
  if (raw == null) return null
  try {
    const parsed: unknown = JSON.parse(raw)
    if (parsed && typeof parsed === 'object'
      && 'provider' in parsed && typeof parsed.provider === 'string'
      && 'state' in parsed && typeof parsed.state === 'string'
      && 'redirectUri' in parsed && typeof parsed.redirectUri === 'string') {
      return parsed as PendingSocialLogin
    }
  } catch {
    /* 우리가 쓴 모양이 아니다 */
  }
  return null
}

/** 로그인을 시작할 수 없는 이유. `null` 이면 시작할 수 있다 */
export function socialBlockedReason(provider: SocialProvider): string | null {
  if (!socialEnabled(provider)) return `${PROVIDER_LABELS[provider]} 로그인은 준비 중이에요.`
  // `state` 를 저장할 수 없으면 돌아왔을 때 대조할 수가 없다. 대조 없이 진행하는 것은
  // CSRF 방어를 끄는 것이라 시작하지 않는다.
  if (sessionStorageOrNull() == null) return '브라우저 저장소가 막혀 있어 소셜 로그인을 쓸 수 없어요.'
  return null
}

/**
 * 제공자 인증 페이지로 보낸다. 이 함수가 돌아온 뒤 페이지는 곧 사라진다.
 *
 * @returns 시작하지 못한 이유. `null` 이면 이동했다.
 */
export function startSocialLogin(provider: SocialProvider): string | null {
  const blocked = socialBlockedReason(provider)
  if (blocked) return blocked

  const config = SOCIAL_PROVIDERS[provider]
  const state = crypto.randomUUID()
  const pending: PendingSocialLogin = { provider, state, redirectUri: config.redirectUri }
  try {
    sessionStorageOrNull()?.setItem(PENDING_KEY, JSON.stringify(pending))
  } catch {
    return '브라우저 저장소가 막혀 있어 소셜 로그인을 쓸 수 없어요.'
  }

  const url = new URL(config.authorizeUri)
  url.searchParams.set('response_type', 'code')
  url.searchParams.set('client_id', config.clientId)
  url.searchParams.set('redirect_uri', config.redirectUri)
  url.searchParams.set('state', state)
  window.location.assign(url.toString())
  return null
}

/** 콜백에서 읽어낸 것. 화면이 무엇을 보여줄지는 이것으로 갈린다 */
export type SocialCallback =
  | { kind: 'none' }
  | { kind: 'cancelled' }
  | { kind: 'rejected'; message: string }
  | { kind: 'code'; provider: SocialProvider; code: string; redirectUri: string }

/**
 * 돌아온 주소를 해석한다. **서버를 부르기 전에** 여기서 걸러낸다.
 *
 * 제공자가 `error` 와 `code` 를 함께 보내면 `error` 를 우선한다 — 실패를 성공으로 보지 않는다.
 * 저장해 둔 `state` 는 성공·실패와 무관하게 소비된다.
 */
export function readSocialCallback(search: string): SocialCallback {
  const params = new URLSearchParams(search)
  const error = params.get('error')
  const code = params.get('code')
  if (error == null && code == null) return { kind: 'none' }

  const pending = takePending()

  if (error != null) {
    // 사용자가 제공자 화면에서 그만둔 것이다. 오류가 아니라 "안 하기로 했다"이다.
    if (error === 'access_denied') return { kind: 'cancelled' }
    return { kind: 'rejected', message: '로그인을 마치지 못했어요. 다시 시도해 주세요.' }
  }

  // 여기서 막지 못하면 공격자가 자기 인가 코드를 이 브라우저에서 소비시킬 수 있다 —
  // 사용자가 공격자 계정으로 로그인된 상태가 된다.
  if (pending == null || params.get('state') !== pending.state) {
    return { kind: 'rejected', message: '로그인을 처음부터 다시 해주세요.' }
  }

  return { kind: 'code', provider: pending.provider, code: code!, redirectUri: pending.redirectUri }
}

/** 소셜 로그인 실패를 화면 문구로 바꾼다. 재시도를 권해도 되는지도 함께 판정한다 */
export interface SocialFailure {
  message: string
  /** 같은 방법으로 다시 해볼 만한가. 제공자 장애면 아무리 눌러도 같다 */
  retryable: boolean
}

export function socialFailure(error: unknown, provider: SocialProvider): SocialFailure {
  const label = PROVIDER_LABELS[provider]
  if (error instanceof ApiError) {
    // 계약이 정한 안내다 — "내부 세션을 임의 생성하지 않고 다른 로그인 방식 또는 재시도 안내"
    if (error.body.code === 'SOCIAL_PROVIDER_UNAVAILABLE') {
      return { message: `${label} 쪽 문제로 지금은 어려워요. 이메일로 로그인해 주세요.`, retryable: false }
    }
    if (error.body.code === 'SOCIAL_AUTH_FAILED') {
      return { message: `${label} 로그인을 마치지 못했어요. 다시 시도해 주세요.`, retryable: true }
    }
    if (error.status >= 500) {
      return { message: '잠시 후 다시 시도해 주세요.', retryable: true }
    }
    return { message: error.body.message, retryable: true }
  }
  return { message: '잠시 후 다시 시도해 주세요.', retryable: true }
}

/**
 * 인가 코드를 세션으로 바꾼다 (AUTH-04).
 *
 * 성공하면 자체 로그인과 같은 자리에 세션을 넣는다 — 어떤 수단으로 로그인해도 이후 흐름은
 * 하나다 (FR-AUTH-008). `keep` 은 항상 켠다: 제공자 화면을 거쳐 돌아오는 흐름이라 세션이
 * 탭에만 남으면 되돌아왔을 때 사라질 수 있다.
 *
 * **본인인증(CI)은 여기서 하지 않는다.** 카카오는 CI 를 주지 않으며, CI 는 PortOne
 * 본인인증이 확인한다 (BR-024). 로그인 뒤 `#verify` 화면이 이어받는다.
 */
export function useSocialLogin() {
  const signIn = useSession((s) => s.signIn)
  return useMutation({
    mutationFn: async (
      input: { provider: SocialProvider; code: string; redirectUri: string },
    ): Promise<SocialLoginResponse> => {
      const res = await authApi.socialLogin({
        provider: input.provider,
        authorizationCode: input.code,
        redirectUri: input.redirectUri,
      })
      // 제공자가 이메일을 주지 않으면 계약상 필드가 없다. 세션은 "없음"을 null 로 표현한다.
      signIn({
        accessToken: res.accessToken,
        refreshToken: res.refreshToken,
        user: { userId: res.user.userId, nickname: res.user.nickname, email: res.user.email ?? null },
      }, true)
      return res
    },
  })
}
