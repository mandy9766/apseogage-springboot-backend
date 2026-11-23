import { afterEach, describe, expect, it, vi } from 'vitest'
import { apiFetch, setUnauthorizedRetry } from '@/shared/api'
import { refreshSession, useSession } from '../session'

function login(id: string) {
  useSession.getState().signIn({ accessToken: `access-${id}`, refreshToken: `refresh-${id}`,
    user: { userId: id, email: null, nickname: id } }, false)
}

afterEach(() => {
  useSession.getState().clear()
  setUnauthorizedRetry(refreshSession)
  vi.unstubAllGlobals()
})

describe('S15P21A308-251 / FE-023 요청 재시도의 로그인 경계', () => {
  it.each([401, 403])('늦은 %s 응답은 다른 계정으로 재전송되지 않는다', async (status) => {
    login('A')
    let complete!: (response: Response) => void
    const transport = vi.fn().mockImplementationOnce(() => new Promise<Response>(resolve => { complete = resolve }))
      .mockResolvedValue(Response.json({ saved: true }))
    vi.stubGlobal('fetch', transport)
    const refresh = vi.fn().mockResolvedValue(true)
    setUnauthorizedRetry(refresh)
    const request = apiFetch('/cards', { method: 'POST', body: '{}' })
    const result = expect(request).rejects.toMatchObject({ status })
    login('B')
    complete(Response.json({ code: 'IDENTITY_VERIFICATION_REQUIRED', message: 'expired' }, { status }))
    await result
    expect(transport).toHaveBeenCalledTimes(1)
    expect(refresh).not.toHaveBeenCalled()
    expect(useSession.getState().user?.userId).toBe('B')
  })

  it.each(['logout', 'same-user-login', 'other-user-login'])('갱신 대기 중 %s이면 재전송하지 않는다', async (transition) => {
    login('A')
    const transport = vi.fn().mockResolvedValueOnce(Response.json({ code: 'UNAUTHORIZED', message: 'expired' }, { status: 401 }))
      .mockResolvedValue(Response.json({ saved: true }))
    vi.stubGlobal('fetch', transport)
    setUnauthorizedRetry(async () => {
      useSession.getState().clear()
      if (transition !== 'logout') login(transition === 'same-user-login' ? 'A' : 'B')
      return true
    })
    await expect(apiFetch('/cards', { method: 'POST', body: '{}' })).rejects.toMatchObject({ status: 401 })
    expect(transport).toHaveBeenCalledTimes(1)
  })

  it('같은 로그인에서 토큰만 갱신되면 새 토큰으로 한 번 재시도한다', async () => {
    login('A')
    const transport = vi.fn().mockResolvedValueOnce(Response.json({ code: 'UNAUTHORIZED', message: 'expired' }, { status: 401 }))
      .mockResolvedValue(Response.json({ saved: true }))
    vi.stubGlobal('fetch', transport)
    setUnauthorizedRetry(async () => {
      useSession.setState({ accessToken: 'rotated-A' })
      return true
    })
    await expect(apiFetch('/cards', { method: 'POST', body: '{}' })).resolves.toEqual({ saved: true })
    expect(transport).toHaveBeenCalledTimes(2)
    expect(new Headers(transport.mock.calls[1]![1].headers).get('Authorization')).toBe('Bearer rotated-A')
  })
})
