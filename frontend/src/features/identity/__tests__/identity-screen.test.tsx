import { useSession } from '@/features/auth'
import { cleanup, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { App } from '@/app/App'
import { AppProviders } from '@/app/providers'
import { queryClient } from '@/app/providers/query-client'

/**
 * FE-023 마이페이지 '로그인 수단'이 AUTH-11·12 를 실제로 부르고 결과대로 움직이는가.
 * 서버는 fetch 스텁이다 — 판정은 서버가 하므로 "응답을 화면이 어떻게 다루는가"만 본다.
 *
 * 같은 화면의 계좌·카드 구획에도 '해제' 버튼이 있고 탭 이름도 '연결'이라, 조회는 전부
 * `로그인 수단` 그룹 안으로 좁힌다.
 */

function at(url: string) {
  window.history.replaceState(null, '', url)
  return render(<AppProviders><App /></AppProviders>)
}

/** 로그인 수단 구획. 화면이 준 접근성 이름으로 찾는다. */
function section() {
  return within(screen.getByRole('group', { name: '로그인 수단' }))
}

/**
 * 순서대로 답하는 fetch 스텁.
 *
 * FE-002·FE-022 이후 앱 셸과 마이페이지가 사업장 목록(BIZ-04)도 읽는다. 그 호출은 이
 * 테스트의 관심사가 아니므로 **큐 밖에서** 빈 목록으로 답한다 — 큐에 섞이면 로그인 수단
 * 응답을 사업장 호출이 먼저 가져가고, 호출 순서·횟수 단언도 어긋난다.
 */
const EMPTY_BUSINESSES = () => Response.json({
  content: [], page: { number: 0, size: 20, totalElements: 0, totalPages: 0, hasNext: false },
})

function stubFetch(...responses: Array<Response | Error>) {
  const fetchMock = vi.fn()
  for (const r of responses) {
    if (r instanceof Error) fetchMock.mockRejectedValueOnce(r)
    else fetchMock.mockResolvedValueOnce(r)
  }
  vi.stubGlobal('fetch', vi.fn((input: RequestInfo | URL, init?: RequestInit) => {
    const url = String(typeof input === 'string' ? input : input instanceof URL ? input : input.url)
    if (url.includes('/businesses')) return Promise.resolve(EMPTY_BUSINESSES())
    return fetchMock(input, init)
  }))
  return fetchMock
}

const local = { authIdentityId: 'aid_local', provider: 'LOCAL', maskedIdentifier: 'own***@example.com', status: 'ACTIVE' }
const kakao = { authIdentityId: 'aid_kakao', provider: 'KAKAO', maskedIdentifier: 'ka***카카오', status: 'ACTIVE' }

const linked = (verified = true) => Response.json({ identities: [local, kakao], identityVerified: verified })
const onlyLocal = () => Response.json({ identities: [local], identityVerified: true })

beforeEach(() => useSession.getState().signIn({ accessToken: 'a', refreshToken: 'r', user: { userId: 'A', email: null, nickname: 'A' } }, false))

afterEach(() => {
  useSession.getState().clear()
  cleanup()
  vi.unstubAllGlobals()
  queryClient.clear()
  window.history.replaceState(null, '', '/')
})

describe('/#mypage 로그인 수단', () => {
  it('데모 값이 아니라 AUTH-11 이 준 마스킹 식별자를 보여준다', async () => {
    stubFetch(linked())
    at('/#mypage')

    await waitFor(() => expect(section().getByText('own***@example.com')).toBeInTheDocument())
    expect(section().getByText('ka***카카오')).toBeInTheDocument()
    // 프로토타입 데모 값이 남아 있으면 안 된다.
    expect(screen.queryByText('chulsoo.kim@example.com')).not.toBeInTheDocument()
    expect(screen.queryByText('kakao_8842****')).not.toBeInTheDocument()
  })

  it('본인인증 줄은 여부만 반영하고 날짜를 만들지 않는다', async () => {
    stubFetch(linked(false))
    at('/#mypage')

    await waitFor(() => expect(screen.getByText('미완료')).toBeInTheDocument())
    expect(screen.queryByText(/2026\.08\.24/)).not.toBeInTheDocument()
  })

  it('연결 안 된 제공자에 가짜 연결 버튼을 두지 않는다 — 합치기는 본인인증이 시작점이다', async () => {
    stubFetch(onlyLocal())
    at('/#mypage')

    await waitFor(() => expect(section().getByText('카카오')).toBeInTheDocument())
    // AUTH-10 은 제공자를 골라 붙이는 게 아니라 CI 가 같은 계정을 합치는 것이다.
    expect(section().queryByRole('button', { name: '연결' })).not.toBeInTheDocument()
    expect(section().getByRole('button', { name: '본인인증' })).toBeInTheDocument()
  })

  it('해제는 비밀번호 재인증을 거쳐 AUTH-12 로 나가고 목록을 다시 읽는다', async () => {
    const fetchMock = stubFetch(
      linked(),
      Response.json({ authIdentityId: 'aid_kakao', provider: 'KAKAO', status: 'UNLINKED', remainingIdentities: 1 }),
      onlyLocal(),
    )
    const user = userEvent.setup()
    at('/#mypage')

    await waitFor(() => expect(section().getByText('ka***카카오')).toBeInTheDocument())
    // 카카오 줄의 해제 — LOCAL 이 먼저라 두 번째다.
    await user.click(section().getAllByRole('button', { name: '해제' })[1]!)

    await user.type(section().getByLabelText('현재 비밀번호'), 'Example!2026')
    await user.click(section().getByRole('button', { name: '카카오 해제 확인' }))

    await waitFor(() => expect(section().queryByText('ka***카카오')).not.toBeInTheDocument())
    const [url, init] = fetchMock.mock.calls[1]!
    expect(url).toBe('/api/v1/auth/identities/aid_kakao')
    expect((init as RequestInit).method).toBe('DELETE')
    expect(JSON.parse((init as RequestInit).body as string))
      .toEqual({ reauth: { type: 'PASSWORD', password: 'Example!2026' } })
  })

  it('재인증이 틀리면 그 자리에 이유를 적고 목록은 그대로다', async () => {
    stubFetch(
      linked(),
      Response.json({ code: 'REAUTH_REQUIRED', message: '비밀번호가 올바르지 않습니다.', requestId: 'r' }, { status: 401 }),
    )
    const user = userEvent.setup()
    at('/#mypage')

    await waitFor(() => expect(section().getByText('ka***카카오')).toBeInTheDocument())
    await user.click(section().getAllByRole('button', { name: '해제' })[1]!)
    await user.type(section().getByLabelText('현재 비밀번호'), 'wrong-password')
    await user.click(section().getByRole('button', { name: '카카오 해제 확인' }))

    expect(await section().findByRole('alert')).toHaveTextContent('비밀번호가 올바르지 않습니다.')
    expect(section().getByText('ka***카카오')).toBeInTheDocument()
  })

  it('마지막 하나만 남으면 비밀번호를 묻지 않고 이유를 먼저 말한다', async () => {
    stubFetch(onlyLocal())
    const user = userEvent.setup()
    at('/#mypage')

    await waitFor(() => expect(section().getByText('own***@example.com')).toBeInTheDocument())
    await user.click(section().getByRole('button', { name: '해제' }))

    expect(section().getByText('마지막 로그인 수단이라 해제할 수 없어요.')).toBeInTheDocument()
    expect(section().queryByLabelText('현재 비밀번호')).not.toBeInTheDocument()
  })

  it('목록을 못 불러오면 그 사실을 말하고 데모 값으로 채우지 않는다', async () => {
    stubFetch(new TypeError('Failed to fetch'))
    at('/#mypage')

    await waitFor(() => expect(section().getByText('로그인 수단을 불러오지 못했어요')).toBeInTheDocument())
    expect(screen.queryByText('chulsoo.kim@example.com')).not.toBeInTheDocument()
  })
})
