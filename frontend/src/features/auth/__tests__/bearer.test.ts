import { afterEach, describe, expect, it, vi } from 'vitest'
import { apiFetch } from '@/shared/api'
import { useSession } from '../session'

/**
 * 로그인하면 이후 모든 API 호출에 Bearer 가 붙는다. 이 한 곳이 빠지면 인증 필요 경로가 전부
 * 401("로그인이 필요합니다")이다 — 가입 직후 본인인증 화면에서 실제로 났던 오류다.
 */

const ok = () => Response.json({})

afterEach(() => {
  vi.unstubAllGlobals()
  useSession.getState().clear()
})

function sentAuthorization(fetchMock: ReturnType<typeof vi.fn>) {
  const [, init] = fetchMock.mock.calls[0]!
  return new Headers((init as RequestInit).headers).get('Authorization')
}

describe('Bearer 전파', () => {
  it('로그인 전에는 Authorization 이 없다 — 공개 화면은 토큰 없이 부른다', async () => {
    const fetchMock = vi.fn().mockResolvedValue(ok())
    vi.stubGlobal('fetch', fetchMock)

    await apiFetch('/auth/email-availability?email=a%40b.c')

    expect(sentAuthorization(fetchMock)).toBeNull()
  })

  it('로그인하면 메모리의 accessToken 이 Bearer 로 붙는다', async () => {
    const fetchMock = vi.fn().mockResolvedValue(ok())
    vi.stubGlobal('fetch', fetchMock)
    useSession.getState().signIn(
      { accessToken: 'access-jwt', refreshToken: 'refresh', user: { userId: 'usr_1', email: null, nickname: '김사장' } },
      false,
    )

    await apiFetch('/auth/identity-verifications', { method: 'POST', body: '{}' })

    expect(sentAuthorization(fetchMock)).toBe('Bearer access-jwt')
  })

  it('로그아웃하면 다음 호출부터 다시 없다', async () => {
    const fetchMock = vi.fn().mockResolvedValue(ok())
    vi.stubGlobal('fetch', fetchMock)
    useSession.getState().signIn(
      { accessToken: 'access-jwt', refreshToken: 'refresh', user: { userId: 'usr_1', email: null, nickname: '김사장' } },
      false,
    )
    useSession.getState().clear()

    await apiFetch('/businesses')

    expect(sentAuthorization(fetchMock)).toBeNull()
  })

  it('호출자가 직접 넘긴 Authorization 은 덮어쓰지 않는다', async () => {
    const fetchMock = vi.fn().mockResolvedValue(ok())
    vi.stubGlobal('fetch', fetchMock)
    useSession.getState().signIn(
      { accessToken: 'access-jwt', refreshToken: 'refresh', user: { userId: 'usr_1', email: null, nickname: '김사장' } },
      false,
    )

    await apiFetch('/x', { headers: { Authorization: 'Bearer explicit' } })

    expect(sentAuthorization(fetchMock)).toBe('Bearer explicit')
  })
})
