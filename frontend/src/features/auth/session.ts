import { create } from 'zustand'
import { ApiError, setAccessTokenProvider, setSessionGenerationProvider, setUnauthorizedRetry } from '@/shared/api'
import { authApi } from './api'
import { claimRefreshToken, withRefreshLock } from './refresh-coordination'

export interface SessionUser {
  userId: string
  email: string | null
  nickname: string
}

export interface SessionTokens {
  accessToken: string
  refreshToken: string
  user: SessionUser
}

interface SessionState {
  accessToken: string | null
  refreshToken: string | null
  user: SessionUser | null
  /** 이 세션을 어디에 저장하고 있는가. 재발급이 저장 위치를 바꾸지 않게 하려고 들고 있는다 */
  keep: boolean
  /** @param keep "로그인 상태 유지" — 켜면 localStorage, 끄면 sessionStorage 에 refreshToken 을 둔다 */
  signIn: (tokens: SessionTokens, keep: boolean) => void
  clear: () => void
}

/** 두 저장소 중 한쪽만 쓴다. 저장할 때 다른 쪽을 지워 옛 세션이 되살아나지 않게 한다. */
export const SESSION_STORAGE_KEY = 'apseogage.session'

interface PersistedSession {
  refreshToken: string
  user: SessionUser
}

function storageOrNull(pick: () => Storage): Storage | null {
  try {
    return pick()
  } catch {
    return null // 프라이빗 모드·차단 — 세션은 메모리에만 남고 화면은 계속 간다
  }
}

function persist(session: PersistedSession, keep: boolean) {
  const target = storageOrNull(() => (keep ? window.localStorage : window.sessionStorage))
  const other = storageOrNull(() => (keep ? window.sessionStorage : window.localStorage))
  try {
    other?.removeItem(SESSION_STORAGE_KEY)
    target?.setItem(SESSION_STORAGE_KEY, JSON.stringify(session))
  } catch {
    /* 용량·차단. 메모리 세션은 이미 설정됐다. */
  }
}

/**
 * 저장된 세션을 읽는다. **어느 저장소에 있었는지도 같이 돌려준다** — 재발급 뒤 같은 곳에
 * 다시 써야 "로그인 상태 유지 안 함"이 rotation 한 번에 "유지함"으로 승격되지 않는다.
 *
 * `localStorage` 를 먼저 본다. `persist` 가 한쪽에만 쓰고 다른 쪽을 지우므로 둘 다 있는
 * 경우는 없지만, 있더라도 "유지함"이 우선인 편이 사용자 의도에 가깝다.
 */
export function readPersisted(): { session: PersistedSession; keep: boolean } | null {
  for (const keep of [true, false]) {
    const storage = storageOrNull(() => (keep ? window.localStorage : window.sessionStorage))
    let raw: string | null = null
    try {
      raw = storage?.getItem(SESSION_STORAGE_KEY) ?? null
    } catch {
      continue
    }
    if (raw == null) continue
    try {
      const parsed: unknown = JSON.parse(raw)
      if (parsed && typeof parsed === 'object'
        && 'refreshToken' in parsed && typeof parsed.refreshToken === 'string'
        && 'user' in parsed && parsed.user != null && typeof parsed.user === 'object') {
        return { session: parsed as PersistedSession, keep }
      }
    } catch {
      /* 아래에서 지운다 */
    }
    // 우리가 쓴 모양이 아니다. 매번 같은 실패를 반복하지 않도록 지운다.
    try {
      storage?.removeItem(SESSION_STORAGE_KEY)
    } catch {
      /* ignore */
    }
  }
  return null
}

function forget() {
  for (const pick of [() => window.localStorage, () => window.sessionStorage]) {
    try {
      storageOrNull(pick)?.removeItem(SESSION_STORAGE_KEY)
    } catch {
      /* ignore */
    }
  }
}

/**
 * 로그인 세션 (FR-AUTH-003).
 *
 * accessToken 은 **메모리에만** 둔다 — 30분 무상태 JWT 라 저장소에 있으면 XSS 한 번에 바로 쓸 수 있다.
 * 새로고침 뒤 복원은 저장된 refreshToken 으로 {@link restoreSession} 이 한다.
 */
// 같은 사용자로 다시 로그인해도 이전 비동기 요청과는 다른 세션이다.
let sessionGeneration = 0
export const getSessionGeneration = () => sessionGeneration

export const useSession = create<SessionState>((set) => ({
  accessToken: null,
  refreshToken: null,
  user: null,
  keep: false,
  signIn: (tokens, keep) => {
    sessionGeneration += 1
    persist({ refreshToken: tokens.refreshToken, user: tokens.user }, keep)
    set({ accessToken: tokens.accessToken, refreshToken: tokens.refreshToken, user: tokens.user, keep })
  },
  clear: () => {
    sessionGeneration += 1
    forget()
    set({ accessToken: null, refreshToken: null, user: null, keep: false })
  },
}))

/**
 * 보호 API 호출에 Bearer 를 싣는다. 여기가 유일한 등록 지점이다 — 화면마다 헤더를 만들면
 * 한 곳만 빠져도 "로그인이 필요합니다"(401)가 난다. 토큰은 메모리의 현재 값을 요청 순간에 읽는다.
 */
setAccessTokenProvider(() => useSession.getState().accessToken)

/**
 * 진행 중인 재발급. **동시에 두 번 부르지 않기 위한 것이다.**
 *
 * AUTH-05 는 Rotation 이라 성공하면 이전 refreshToken 이 즉시 폐기된다. 화면이 보호 API 를
 * 여러 개 동시에 쏘다 만료를 만나면 그 요청들이 각자 재발급을 부르는데, 그러면 **첫 성공이
 * 나머지의 토큰을 죽여** 정상 사용자가 로그아웃된다. 그래서 하나만 돌리고 결과를 나눠 쓴다.
 */
let inFlight: { generation: number; promise: Promise<boolean> } | null = null

/**
 * 저장된 refreshToken 으로 Access Token 을 다시 받는다.
 *
 * @returns 세션이 쓸 수 있는 상태가 됐는가. `false` 면 호출자는 재시도하지 않는다.
 */
export function refreshSession(): Promise<boolean> {
  const generation = sessionGeneration
  if (inFlight?.generation === generation) return inFlight.promise
  const promise = withRefreshLock(() => runRefresh(generation)).finally(() => {
    // 이전 세션의 완료가 새 세션의 진행 중 요청을 지우면 중복 rotation이 발생한다.
    if (inFlight?.promise === promise) inFlight = null
  })
  inFlight = { generation, promise }
  return promise
}

async function runRefresh(generation: number): Promise<boolean> {
  if (generation !== sessionGeneration) return false
  const state = useSession.getState()
  // 저장분을 **먼저** 본다. "로그인 상태 유지"는 localStorage 라 탭끼리 공유되는데, 다른 탭이
  // 먼저 rotation 하면 이 탭의 메모리 값은 이미 소비된 토큰이다. 그걸로 재발급하면 서버가
  // 탈취(재사용)로 보고 이 사용자의 세션을 전부 끊는다 (Spec 2026-09-14 §3-A). 저장분은
  // 매 signIn 마다 갱신되므로 항상 가장 최신 값이다. 저장분이 없을 때만 메모리로 간다.
  const stored = readPersisted()
  if (state.keep && !stored) return false
  if (state.user && stored && state.user.userId !== stored.session.user.userId) return false
  const refreshToken = stored?.session.refreshToken ?? state.refreshToken
  const user = stored?.session.user ?? state.user
  const keep = stored != null ? stored.keep : state.keep
  if (refreshToken == null || user == null) return false

  if (!(await claimRefreshToken(refreshToken)) || generation !== sessionGeneration) return false

  try {
    const issued = await authApi.refresh(refreshToken)
    if (generation !== sessionGeneration) return false
    if (stored && readPersisted()?.session.refreshToken !== refreshToken) return false
    // Rotation 이라 새 refreshToken 을 반드시 저장한다. AUTH-05 응답에는 user 가 없으므로
    // 들고 있던 값을 그대로 쓴다 (Spec 2026-09-14 §핵심 설계 3).
    // Rotation stays inside the same login boundary; only signIn/clear advance its generation.
    persist({ refreshToken: issued.refreshToken, user }, keep)
    useSession.setState({ accessToken: issued.accessToken, refreshToken: issued.refreshToken, user, keep })
    return true
  } catch (error) {
    if (generation !== sessionGeneration) return false
    if (stored && readPersisted()?.session.refreshToken !== refreshToken) return false
    // 만료·폐기된 토큰이다. 다시 로그인하는 수밖에 없으니 저장분까지 지운다.
    if (error instanceof ApiError && error.status === 401) {
      useSession.getState().clear()
      return false
    }
    // 서버 장애·네트워크 오류. **세션을 버리지 않는다** — 14일짜리 로그인을 5xx 로 날리지 않는다.
    return false
  }
}

/**
 * 앱 기동 시 1회. 저장된 세션이 있으면 되살린다.
 *
 * @returns 복원했는가. 저장분이 없으면 서버를 부르지 않고 곧바로 `false` 다.
 */
export function restoreSession(): Promise<boolean> {
  if (useSession.getState().accessToken != null) return Promise.resolve(true)
  if (readPersisted() == null) return Promise.resolve(false)
  return refreshSession()
}

/**
 * 보호 API 가 401 일 때 클라이언트가 부르는 자리. 여기가 유일한 등록 지점이다.
 * 재발급 요청 자신은 `skipAuthRetry` 라 여기로 돌아오지 않는다.
 */
setUnauthorizedRetry(refreshSession)
setSessionGenerationProvider(getSessionGeneration)
