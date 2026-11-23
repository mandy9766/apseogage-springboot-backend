/// <reference types="node" />
import { webcrypto } from 'node:crypto'
import { waitFor } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { apiFetch } from '@/shared/api'
import { SESSION_STORAGE_KEY, refreshSession, restoreSession, useSession } from '../session'

/**
 * 세션 복원 · 토큰 재발급 (S15P21A308-434 · FR-AUTH-003).
 *
 * Spec: docs/specs/2026-09-14-session-restore-token-refresh.md
 */

const USER = { userId: 'usr_1', email: 'owner@example.com', nickname: '김사장' }

function persisted(refreshToken: string) {
  return JSON.stringify({ refreshToken, user: USER })
}

/** AUTH-05 응답은 토큰 4필드뿐이다 — `user` 가 없다. */
function issued(suffix: string) {
  return Response.json({
    accessToken: `access-${suffix}`,
    refreshToken: `refresh-${suffix}`,
    tokenType: 'Bearer',
    expiresIn: 1800,
  })
}

function unauthorized(code: string) {
  return Response.json({ code, message: '로그인이 만료되었습니다.', requestId: 'req-1' }, { status: 401 })
}

beforeEach(() => {
  vi.stubGlobal('crypto', webcrypto)
  vi.stubGlobal('navigator', { locks: { request: (_name: string, callback: () => Promise<boolean>) => callback() } })
  localStorage.clear()
  sessionStorage.clear()
  useSession.getState().clear()
})

afterEach(() => vi.unstubAllGlobals())

describe('재발급 중 로그인 세션 전환', () => {
  function signIn(user = USER, suffix = 'old') {
    useSession.getState().signIn({
      accessToken: `access-${suffix}`, refreshToken: `refresh-${suffix}`, user,
    }, true)
  }

  function pendingResponse() {
    let resolve!: (response: Response) => void
    const promise = new Promise<Response>((done) => { resolve = done })
    return { promise, resolve }
  }

  it.each(['logout', 'same-user-login', 'other-user-login'] as const)(
    '%s 이후 이전 재발급 성공이 세션과 저장소를 바꾸지 않는다', async (transition) => {
      signIn()
      const pending = pendingResponse()
      vi.stubGlobal('fetch', vi.fn().mockReturnValue(pending.promise))
      const refresh = refreshSession()
      await waitFor(() => expect(fetch).toHaveBeenCalled())
      useSession.getState().clear()
      if (transition !== 'logout') {
        signIn(transition === 'other-user-login' ? { ...USER, userId: 'usr_2' } : USER, 'next')
      }
      const expectedState = useSession.getState()
      const expectedStorage = localStorage.getItem(SESSION_STORAGE_KEY)

      pending.resolve(issued('late'))

      await expect(refresh).resolves.toBe(false)
      expect(useSession.getState()).toEqual(expectedState)
      expect(localStorage.getItem(SESSION_STORAGE_KEY)).toBe(expectedStorage)
    },
  )

  it('이전 재발급의 401이 새 로그인 세션을 지우지 않는다', async () => {
    signIn()
    const pending = pendingResponse()
    vi.stubGlobal('fetch', vi.fn().mockReturnValue(pending.promise))
    const refresh = refreshSession()
    await waitFor(() => expect(fetch).toHaveBeenCalled())
    signIn({ ...USER, userId: 'usr_2' }, 'next')
    pending.resolve(unauthorized('REFRESH_TOKEN_INVALID'))

    await expect(refresh).resolves.toBe(false)
    expect(useSession.getState().accessToken).toBe('access-next')
    expect(JSON.parse(localStorage.getItem(SESSION_STORAGE_KEY)!).refreshToken).toBe('refresh-next')
  })

  it('새 세션은 이전 재발급을 공유하지 않고 이전 완료도 새 single-flight를 해제하지 않는다', async () => {
    signIn()
    const old = pendingResponse()
    const next = pendingResponse()
    const fetchMock = vi.fn().mockReturnValueOnce(old.promise).mockReturnValue(next.promise)
    vi.stubGlobal('fetch', fetchMock)
    const oldRefresh = refreshSession()
    await waitFor(() => expect(fetch).toHaveBeenCalled())
    signIn({ ...USER, userId: 'usr_2' }, 'next')
    const newRefresh = refreshSession()
    old.resolve(issued('late'))
    await oldRefresh
    const concurrentRefresh = refreshSession()
    await waitFor(() => expect(fetchMock).toHaveBeenCalledTimes(2))
    next.resolve(issued('next-rotated'))

    expect(newRefresh).not.toBe(oldRefresh)
    expect(concurrentRefresh).toBe(newRefresh)
    expect(fetchMock).toHaveBeenCalledTimes(2)
    expect(JSON.parse(fetchMock.mock.calls[1]![1].body)).toEqual({ refreshToken: 'refresh-next' })
    await expect(newRefresh).resolves.toBe(true)
    await concurrentRefresh
    expect(useSession.getState().user?.userId).toBe('usr_2')
    expect(useSession.getState().accessToken).toBe('access-next-rotated')
  })
})

describe('기동 시 세션 복원', () => {
  it('저장분이 있으면 AUTH-05 를 한 번 불러 세션을 되살린다', async () => {
    localStorage.setItem(SESSION_STORAGE_KEY, persisted('refresh-old'))
    const fetchMock = vi.fn().mockResolvedValue(issued('new'))
    vi.stubGlobal('fetch', fetchMock)

    await expect(restoreSession()).resolves.toBe(true)

    expect(fetchMock).toHaveBeenCalledTimes(1)
    const [url, init] = fetchMock.mock.calls[0]!
    expect(url).toBe('/api/v1/auth/token/refresh')
    expect(JSON.parse(init.body)).toEqual({ refreshToken: 'refresh-old' })

    const state = useSession.getState()
    expect(state.accessToken).toBe('access-new')
    expect(state.user).toEqual(USER)
  })

  it('Rotation 된 새 refreshToken 을 저장소에 다시 쓴다', async () => {
    localStorage.setItem(SESSION_STORAGE_KEY, persisted('refresh-old'))
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(issued('new')))

    await restoreSession()

    expect(JSON.parse(localStorage.getItem(SESSION_STORAGE_KEY)!).refreshToken).toBe('refresh-new')
  })

  it('"유지 안 함"으로 로그인한 세션은 재발급 뒤에도 sessionStorage 에 남는다', async () => {
    sessionStorage.setItem(SESSION_STORAGE_KEY, persisted('refresh-old'))
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(issued('new')))

    await restoreSession()

    expect(JSON.parse(sessionStorage.getItem(SESSION_STORAGE_KEY)!).refreshToken).toBe('refresh-new')
    expect(localStorage.getItem(SESSION_STORAGE_KEY)).toBeNull()
  })

  it('저장분이 없으면 서버를 부르지 않는다', async () => {
    const fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)

    await expect(restoreSession()).resolves.toBe(false)

    expect(fetchMock).not.toHaveBeenCalled()
  })

  it('저장된 값이 깨져 있으면 지우고 비로그인으로 넘어간다', async () => {
    localStorage.setItem(SESSION_STORAGE_KEY, '{ 이건 JSON 이 아니다')
    const fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)

    await expect(restoreSession()).resolves.toBe(false)

    expect(fetchMock).not.toHaveBeenCalled()
    expect(localStorage.getItem(SESSION_STORAGE_KEY)).toBeNull()
  })
})

describe('재발급 실패', () => {
  it('401 이면 세션과 저장소를 모두 비운다', async () => {
    localStorage.setItem(SESSION_STORAGE_KEY, persisted('refresh-dead'))
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(unauthorized('REFRESH_TOKEN_EXPIRED')))

    await expect(restoreSession()).resolves.toBe(false)

    expect(localStorage.getItem(SESSION_STORAGE_KEY)).toBeNull()
    expect(sessionStorage.getItem(SESSION_STORAGE_KEY)).toBeNull()
    expect(useSession.getState().accessToken).toBeNull()
  })

  it('5xx 면 저장분을 지우지 않는다 — 서버 장애로 14일짜리 로그인을 버리지 않는다', async () => {
    localStorage.setItem(SESSION_STORAGE_KEY, persisted('refresh-old'))
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(
      Response.json({ code: 'SERVICE_UNAVAILABLE', message: '', requestId: 'r' }, { status: 503 }),
    ))

    await expect(restoreSession()).resolves.toBe(false)

    expect(localStorage.getItem(SESSION_STORAGE_KEY)).not.toBeNull()
  })
})

describe('보호 API 401 복구', () => {
  it('재발급 뒤 원 요청을 새 토큰으로 한 번 재시도한다', async () => {
    localStorage.setItem(SESSION_STORAGE_KEY, persisted('refresh-old'))
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(unauthorized('UNAUTHORIZED'))
      .mockResolvedValueOnce(issued('new'))
      .mockResolvedValueOnce(Response.json({ ok: true }))
    vi.stubGlobal('fetch', fetchMock)

    await expect(apiFetch('/businesses')).resolves.toEqual({ ok: true })

    expect(fetchMock).toHaveBeenCalledTimes(3)
    expect(fetchMock.mock.calls[1]![0]).toBe('/api/v1/auth/token/refresh')
    const retried = new Headers(fetchMock.mock.calls[2]![1].headers)
    expect(retried.get('Authorization')).toBe('Bearer access-new')
  })

  it('동시에 401 을 맞아도 AUTH-05 는 한 번만 부른다 (Rotation 경합 방지)', async () => {
    localStorage.setItem(SESSION_STORAGE_KEY, persisted('refresh-old'))
    let refreshCalls = 0
    const fetchMock = vi.fn((url: string) => {
      if (url.endsWith('/auth/token/refresh')) {
        refreshCalls += 1
        return Promise.resolve(issued('new'))
      }
      return Promise.resolve(
        useSession.getState().accessToken == null
          ? unauthorized('UNAUTHORIZED')
          : Response.json({ ok: true }),
      )
    })
    vi.stubGlobal('fetch', fetchMock)

    await Promise.all([apiFetch('/a'), apiFetch('/b'), apiFetch('/c')])

    expect(refreshCalls).toBe(1)
  })

  it('재시도 후에도 401 이면 오류를 그대로 던진다', async () => {
    localStorage.setItem(SESSION_STORAGE_KEY, persisted('refresh-old'))
    const fetchMock = vi.fn((url: string) =>
      Promise.resolve(url.endsWith('/auth/token/refresh') ? issued('new') : unauthorized('UNAUTHORIZED')))
    vi.stubGlobal('fetch', fetchMock)

    await expect(apiFetch('/businesses')).rejects.toMatchObject({ status: 401 })
    // 원 요청 → 재발급 → 재시도. 재시도는 한 번뿐이다.
    expect(fetchMock).toHaveBeenCalledTimes(3)
  })

  it('재발급 요청 자신의 401 은 다시 재발급을 부르지 않는다 (무한 루프 방지)', async () => {
    localStorage.setItem(SESSION_STORAGE_KEY, persisted('refresh-dead'))
    const fetchMock = vi.fn().mockResolvedValue(unauthorized('REFRESH_TOKEN_INVALID'))
    vi.stubGlobal('fetch', fetchMock)

    await expect(refreshSession()).resolves.toBe(false)

    expect(fetchMock).toHaveBeenCalledTimes(1)
  })
})

describe('본인인증 claim 이 낡은 토큰 (403 IDENTITY_VERIFICATION_REQUIRED)', () => {
  function verificationRequired() {
    return Response.json(
      { code: 'IDENTITY_VERIFICATION_REQUIRED', message: '본인인증을 먼저 완료해 주세요.', requestId: 'req-1' },
      { status: 403 },
    )
  }

  it('재발급 뒤 원 요청을 한 번 재시도한다 — 방금 인증을 마친 토큰·배포 전 토큰이 이것으로 풀린다', async () => {
    localStorage.setItem(SESSION_STORAGE_KEY, persisted('refresh-old'))
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(verificationRequired())
      .mockResolvedValueOnce(issued('verified'))
      .mockResolvedValueOnce(Response.json({ ok: true }))
    vi.stubGlobal('fetch', fetchMock)

    await expect(apiFetch('/businesses')).resolves.toEqual({ ok: true })

    expect(fetchMock.mock.calls[1]![0]).toBe('/api/v1/auth/token/refresh')
    expect(new Headers(fetchMock.mock.calls[2]![1].headers).get('Authorization')).toBe('Bearer access-verified')
  })

  it('재발급 후에도 403 이면 진짜 미인증이다 — 더 시도하지 않고 그대로 던진다', async () => {
    localStorage.setItem(SESSION_STORAGE_KEY, persisted('refresh-old'))
    const fetchMock = vi.fn((url: string) =>
      Promise.resolve(url.endsWith('/auth/token/refresh') ? issued('new') : verificationRequired()))
    vi.stubGlobal('fetch', fetchMock)

    await expect(apiFetch('/businesses')).rejects.toMatchObject({
      status: 403, body: { code: 'IDENTITY_VERIFICATION_REQUIRED' },
    })
    expect(fetchMock).toHaveBeenCalledTimes(3)
  })

  it('다른 403 (FORBIDDEN_BUSINESS) 은 재발급하지 않는다', async () => {
    localStorage.setItem(SESSION_STORAGE_KEY, persisted('refresh-old'))
    const fetchMock = vi.fn().mockResolvedValue(Response.json(
      { code: 'FORBIDDEN_BUSINESS', message: '권한 없음', requestId: 'r' }, { status: 403 }))
    vi.stubGlobal('fetch', fetchMock)

    await expect(apiFetch('/businesses')).rejects.toMatchObject({ status: 403 })
    expect(fetchMock).toHaveBeenCalledTimes(1)
  })
})

describe('멀티탭 — 다른 탭이 먼저 rotation 한 뒤', () => {
  it('메모리의 옛 refreshToken 이 아니라 저장분(최신)으로 재발급한다 — 재사용 감지로 전 세션이 끊기지 않게', async () => {
    // 이 탭: refresh-A 로 로그인 상태 유지 (localStorage 공유)
    useSession.getState().signIn(
      { accessToken: 'access-A', refreshToken: 'refresh-A', user: USER }, true)
    // 다른 탭이 rotation 해 저장분만 refresh-B 로 바뀌었다. 이 탭의 메모리는 여전히 refresh-A.
    localStorage.setItem(SESSION_STORAGE_KEY, persisted('refresh-B'))
    const fetchMock = vi.fn().mockResolvedValue(issued('C'))
    vi.stubGlobal('fetch', fetchMock)

    await expect(refreshSession()).resolves.toBe(true)

    expect(JSON.parse(fetchMock.mock.calls[0]![1].body)).toEqual({ refreshToken: 'refresh-B' })
    expect(useSession.getState().refreshToken).toBe('refresh-C')
  })
})
