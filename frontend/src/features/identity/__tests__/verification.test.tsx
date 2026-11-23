import { cleanup, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { App } from '@/app/App'
import { AppProviders } from '@/app/providers'
import { queryClient } from '@/app/providers/query-client'
import { useSession } from '@/features/auth'
import { browserIdentityVerifier, setIdentityVerifier, type VerificationOutcome } from '../portone'

/**
 * FE-023 본인인증 → 계정 합치기 (AUTH-08·09·10).
 *
 * 실제 PortOne 인증 창은 사람이 휴대폰 번호를 넣어야 해 자동화할 수 없다. SDK 경계를
 * `setIdentityVerifier` 로 갈아끼우고, **그 뒤의 판정과 화면 처리**만 검증한다.
 */

function at(url: string) {
  window.history.replaceState(null, '', url)
  return render(<AppProviders><App /></AppProviders>)
}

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
const identities = () => Response.json({ identities: [local], identityVerified: false })

const started = () => Response.json({
  identityVerificationId: 'iv_01JT3K9', storeId: 'store-4a2b', channelKey: 'channel-key-9f1c',
  status: 'READY', expiresAt: '2026-09-13T22:00:00+09:00',
}, { status: 201 })

const verifiedLinkable = () => Response.json({
  identityVerificationId: 'iv_01JT3K9', status: 'VERIFIED', verifiedAt: '2026-09-13T21:00:00+09:00',
  linkable: true,
  linkCandidate: { userId: 'usr_other', maskedEmail: 'oth***@example.com', providers: ['KAKAO'] },
  linkExpiresAt: '2026-09-13T21:10:00+09:00',
})

const verifiedAlone = () => Response.json({
  identityVerificationId: 'iv_01JT3K9', status: 'VERIFIED', linkable: false, linkCandidate: null,
  linkExpiresAt: '2026-09-13T21:10:00+09:00',
})

const linked = () => Response.json({
  userId: 'usr_other', linkedProvider: 'LOCAL', identities: [local],
  accessToken: 'new-access', refreshToken: 'new-refresh', linkedAt: '2026-09-13T21:01:00+09:00',
})

function verifierReturning(outcome: VerificationOutcome) {
  const spy = vi.fn(async () => outcome)
  setIdentityVerifier(spy)
  return spy
}

beforeEach(() => {
  useSession.getState().signIn(
    { accessToken: 'old-access', refreshToken: 'old-refresh', user: { userId: 'usr_me', email: 'own@example.com', nickname: '김사장' } },
    true,
  )
})

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
  setIdentityVerifier(browserIdentityVerifier)
  queryClient.clear()
  useSession.getState().clear()
  window.history.replaceState(null, '', '/')
})

describe('/#mypage 본인인증', () => {
  it('시작 → SDK → 서버 검증 순서로 부르고 SDK 에 서버가 준 키를 넘긴다', async () => {
    const fetchMock = stubFetch(identities(), started(), verifiedAlone())
    const sdk = verifierReturning({ done: true })
    const user = userEvent.setup()
    at('/#mypage')

    await waitFor(() => expect(section().getByRole('button', { name: '본인인증' })).toBeInTheDocument())
    await user.click(section().getByRole('button', { name: '본인인증' }))

    await waitFor(() => expect(section().getByText(/합칠 다른 계정은 없었어요/)).toBeInTheDocument())
    // 키를 번들에 박지 않는다 — 서버 응답의 값을 그대로 넘긴다.
    expect(sdk).toHaveBeenCalledWith({
      identityVerificationId: 'iv_01JT3K9', storeId: 'store-4a2b', channelKey: 'channel-key-9f1c',
    })
    expect(fetchMock.mock.calls[1]![0]).toBe('/api/v1/auth/identity-verifications')
    expect(fetchMock.mock.calls[2]![0]).toBe('/api/v1/auth/identity-verifications/iv_01JT3K9/verify')
  })

  it('사용자가 창을 닫으면 서버 검증을 부르지 않는다 — 취소는 오류가 아니다', async () => {
    const fetchMock = stubFetch(identities(), started())
    verifierReturning({ done: false, reason: 'CANCELLED' })
    const user = userEvent.setup()
    at('/#mypage')

    await waitFor(() => expect(section().getByRole('button', { name: '본인인증' })).toBeInTheDocument())
    await user.click(section().getByRole('button', { name: '본인인증' }))

    expect(await section().findByRole('alert')).toHaveTextContent('본인인증을 취소했어요')
    // 목록 + 시작 두 번뿐. 검증(AUTH-09)은 나가지 않았다.
    expect(fetchMock).toHaveBeenCalledTimes(2)
  })

  it('인증에 실패하면 그 사실을 말하고 합치기 화면을 열지 않는다', async () => {
    stubFetch(identities(), started())
    verifierReturning({ done: false, reason: 'FAILED', message: '인증에 실패했어요.' })
    const user = userEvent.setup()
    at('/#mypage')

    await waitFor(() => expect(section().getByRole('button', { name: '본인인증' })).toBeInTheDocument())
    await user.click(section().getByRole('button', { name: '본인인증' }))

    expect(await section().findByRole('alert')).toHaveTextContent('인증에 실패했어요.')
    expect(section().queryByText('같은 분이 만든 계정을 찾았어요')).not.toBeInTheDocument()
  })

  it('서버가 실패로 판정하면(422) SDK 가 성공이어도 합치지 않는다', async () => {
    stubFetch(identities(), started(), Response.json(
      { code: 'VERIFICATION_FAILED', message: '본인인증이 완료되지 않았습니다.', requestId: 'r' }, { status: 422 }))
    verifierReturning({ done: true })
    const user = userEvent.setup()
    at('/#mypage')

    await waitFor(() => expect(section().getByRole('button', { name: '본인인증' })).toBeInTheDocument())
    await user.click(section().getByRole('button', { name: '본인인증' }))

    expect(await section().findByRole('alert')).toHaveTextContent('본인인증이 완료되지 않았습니다.')
    expect(section().queryByText('같은 분이 만든 계정을 찾았어요')).not.toBeInTheDocument()
  })

  it('합칠 계정을 찾아도 동의 전에는 합치기 버튼이 눌리지 않는다', async () => {
    const fetchMock = stubFetch(identities(), started(), verifiedLinkable())
    verifierReturning({ done: true })
    const user = userEvent.setup()
    at('/#mypage')

    await waitFor(() => expect(section().getByRole('button', { name: '본인인증' })).toBeInTheDocument())
    await user.click(section().getByRole('button', { name: '본인인증' }))

    await waitFor(() => expect(section().getByText('같은 분이 만든 계정을 찾았어요')).toBeInTheDocument())
    expect(section().getByText(/oth\*\*\*@example\.com/)).toBeInTheDocument()
    // 동의는 미리 켜져 있지 않다 (FR-AUTH-009).
    expect(section().getByRole('button', { name: '계정 합치기' })).toBeDisabled()
    await user.click(section().getByRole('button', { name: '계정 합치기' }))
    expect(fetchMock).toHaveBeenCalledTimes(3)
  })

  it('동의하면 AUTH-10 을 부르고 재발급 토큰으로 세션을 바꾼다', async () => {
    const fetchMock = stubFetch(identities(), started(), verifiedLinkable(), linked(), identities())
    verifierReturning({ done: true })
    const user = userEvent.setup()
    at('/#mypage')

    await waitFor(() => expect(section().getByRole('button', { name: '본인인증' })).toBeInTheDocument())
    await user.click(section().getByRole('button', { name: '본인인증' }))
    await waitFor(() => expect(section().getByText('같은 분이 만든 계정을 찾았어요')).toBeInTheDocument())

    await user.click(section().getByText(/두 계정을 하나로 합치는 데 동의해요/))
    await user.click(section().getByRole('button', { name: '계정 합치기' }))

    await waitFor(() => expect(useSession.getState().accessToken).toBe('new-access'))
    const [url, init] = fetchMock.mock.calls[3]!
    expect(url).toBe('/api/v1/auth/identities/link')
    expect(JSON.parse((init as RequestInit).body as string)).toEqual({
      identityVerificationId: 'iv_01JT3K9', targetUserId: 'usr_other', consent: true,
    })
    expect(new Headers((init as RequestInit).headers).get('Idempotency-Key')).toMatch(/^[0-9a-f-]{36}$/)
    // 합치기 화면은 닫힌다.
    await waitFor(() => expect(section().queryByText('같은 분이 만든 계정을 찾았어요')).not.toBeInTheDocument())
  })

  it('CI 가 다르면(409) 합치지 않고 이유를 말한다', async () => {
    stubFetch(identities(), started(), verifiedLinkable(), Response.json(
      { code: 'CI_MISMATCH', message: '본인인증 정보가 달라 계정을 합칠 수 없습니다.', requestId: 'r' }, { status: 409 }))
    verifierReturning({ done: true })
    const user = userEvent.setup()
    at('/#mypage')

    await waitFor(() => expect(section().getByRole('button', { name: '본인인증' })).toBeInTheDocument())
    await user.click(section().getByRole('button', { name: '본인인증' }))
    await waitFor(() => expect(section().getByText('같은 분이 만든 계정을 찾았어요')).toBeInTheDocument())
    await user.click(section().getByText(/두 계정을 하나로 합치는 데 동의해요/))
    await user.click(section().getByRole('button', { name: '계정 합치기' }))

    expect(await section().findByRole('alert')).toHaveTextContent('본인인증 정보가 달라')
    // 세션은 그대로다 — 남의 계정으로 바뀌지 않는다.
    expect(useSession.getState().accessToken).toBe('old-access')
  })

  it('제공자 줄에 가짜 연결 버튼을 두지 않는다', async () => {
    stubFetch(identities())
    at('/#mypage')

    await waitFor(() => expect(section().getByText('카카오')).toBeInTheDocument())
    expect(section().queryByRole('button', { name: '연결' })).not.toBeInTheDocument()
    // 연결 안 된 제공자 줄에는 같은 안내를 단다.
    expect(section().getAllByText(/본인인증으로 합칠 수 있어요/)).toHaveLength(1)
  })
})
