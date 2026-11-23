import { cleanup, render, screen, waitFor } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { App } from '@/app/App'
import { AppProviders } from '@/app/providers'
import { queryClient } from '@/app/providers/query-client'
import { useSession } from '../session'
import { SOCIAL_PROVIDERS } from '../socialProviders'

/**
 * 소셜 로그인 콜백 → 본인인증 화면까지 (S15P21A308-335).
 *
 * 카카오는 CI 를 주지 않으므로 로그인 뒤 PortOne 본인인증이 이어져야 한다 (BR-024).
 * 그 이어짐이 실제로 성립하는지 화면을 띄워 확인한다 — 콜백만 단위 테스트하면
 * "로그인은 됐는데 본인인증 화면이 안 뜨는" 경우를 못 잡는다.
 */

const CALLBACK_PATH = '/oauth/callback'
const original = { ...SOCIAL_PROVIDERS.KAKAO }

/** AUTH-04 응답. `isNewUser` 로 첫 로그인인지 갈린다 */
function socialLogin(isNewUser: boolean) {
  return Response.json({
    accessToken: 'social-access', refreshToken: 'social-refresh', tokenType: 'Bearer', expiresIn: 1800,
    isNewUser,
    user: { userId: 'usr_kakao', nickname: '김사장', email: null, businessId: null },
    linkedProviders: ['KAKAO'], onboardingStep: 'CREATE_BUSINESS',
  })
}

/** AUTH-11 — 이 계정의 본인인증 여부 */
const identities = (verified: boolean) => Response.json({
  identities: [{ authIdentityId: 'aid_k', provider: 'KAKAO', maskedIdentifier: '카카오', status: 'ACTIVE' }],
  identityVerified: verified,
})

function atCallback(search: string) {
  window.history.replaceState(null, '', CALLBACK_PATH + search)
  return render(<AppProviders><App /></AppProviders>)
}

function stubFetch(...responses: Response[]) {
  const fetchMock = vi.fn()
  for (const r of responses) fetchMock.mockResolvedValueOnce(r)
  vi.stubGlobal('fetch', fetchMock)
  return fetchMock
}

function pending(state: string) {
  sessionStorage.setItem('apseogage.social.pending', JSON.stringify({
    provider: 'KAKAO', state, redirectUri: `http://localhost:5173${CALLBACK_PATH}`,
  }))
}

beforeEach(() => {
  localStorage.clear()
  sessionStorage.clear()
  useSession.getState().clear()
  Object.assign(SOCIAL_PROVIDERS.KAKAO, {
    authorizeUri: 'https://kauth.kakao.com/oauth/authorize',
    clientId: 'kakao-client-id',
    redirectUri: `http://localhost:5173${CALLBACK_PATH}`,
  })
})

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
  queryClient.clear()
  useSession.getState().clear()
  Object.assign(SOCIAL_PROVIDERS.KAKAO, original)
  window.history.replaceState(null, '', '/')
})

describe('카카오 로그인 → PortOne 본인인증', () => {
  it('첫 로그인이면 본인인증 화면이 뜨고 건너뛸 수 없다', async () => {
    pending('st-1')
    const fetchMock = stubFetch(socialLogin(true), identities(false))

    atCallback('?code=AC_1&state=st-1')

    expect(await screen.findByText('본인인증을 해주세요')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '나중에 할게요' })).not.toBeInTheDocument()

    // AUTH-04 로 세션을 먼저 열고, 그 토큰으로 AUTH-11 을 읽는다.
    // 화면 제목은 query effect보다 먼저 나타날 수 있으므로 실제 요청까지 기다린다.
    await waitFor(() => expect(fetchMock.mock.calls.map(([url]) => url as string))
      .toEqual(['/api/v1/auth/social/login', '/api/v1/auth/identities']))
    expect(useSession.getState().accessToken).toBe('social-access')
    expect(window.location.hash).toBe('#verify')
  })

  it('본인인증 요청에 로그인으로 받은 Bearer 가 실린다', async () => {
    pending('st-1')
    const fetchMock = stubFetch(socialLogin(true), identities(false))

    atCallback('?code=AC_1&state=st-1')
    await screen.findByText('본인인증을 해주세요')

    // 제목 렌더링과 AUTH-11 query 실행은 별개다. 요청과 헤더를 함께 기다린다.
    await waitFor(() => {
      const identitiesCall = fetchMock.mock.calls.find(([url]) => url === '/api/v1/auth/identities')
      expect(identitiesCall).toBeDefined()
      expect(new Headers(identitiesCall?.[1]?.headers).get('Authorization')).toBe('Bearer social-access')
    })
  })

  it('이미 본인인증한 계정은 묻지 않고 사업장 등록으로 통과한다', async () => {
    pending('st-1')
    stubFetch(socialLogin(false), identities(true))

    atCallback('?code=AC_1&state=st-1')

    await waitFor(() => expect(window.location.hash).toBe('#guide'))
  })

  it('AUTH-04 요청 본문이 계약대로 나간다', async () => {
    pending('st-1')
    const fetchMock = stubFetch(socialLogin(true), identities(false))

    atCallback('?code=AC_1&state=st-1')
    await screen.findByText('본인인증을 해주세요')

    expect(JSON.parse(fetchMock.mock.calls[0]![1].body)).toEqual({
      provider: 'KAKAO',
      authorizationCode: 'AC_1',
      redirectUri: `http://localhost:5173${CALLBACK_PATH}`,
    })
  })

  it('콜백 처리 직후 주소에서 인가 코드가 사라진다', async () => {
    pending('st-1')
    stubFetch(socialLogin(true), identities(false))

    atCallback('?code=AC_1&state=st-1')
    await screen.findByText('본인인증을 해주세요')

    expect(window.location.search).toBe('')
    expect(window.location.pathname).toBe('/')
  })

  it('state 가 어긋나면 로그인 화면으로 돌려보내고 서버를 부르지 않는다', async () => {
    pending('st-1')
    const fetchMock = stubFetch()

    atCallback('?code=AC_1&state=공격자')

    await waitFor(() => expect(window.location.hash).toBe('#login'))
    expect(fetchMock).not.toHaveBeenCalled()
    expect(useSession.getState().accessToken).toBeNull()
  })

  it('제공자 장애면 로그인 화면에서 다른 로그인 방식을 안내한다', async () => {
    pending('st-1')
    stubFetch(Response.json(
      { code: 'SOCIAL_PROVIDER_UNAVAILABLE', message: '제공자 장애', requestId: 'r' }, { status: 502 }))

    atCallback('?code=AC_1&state=st-1')

    expect(await screen.findByText(/이메일로 로그인해 주세요/)).toBeInTheDocument()
    expect(window.location.hash).toBe('#login')
  })
})
