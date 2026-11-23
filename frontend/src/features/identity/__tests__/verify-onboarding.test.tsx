import { cleanup, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { App } from '@/app/App'
import { AppProviders } from '@/app/providers'
import { queryClient } from '@/app/providers/query-client'
import { useSession } from '@/features/auth'
import { browserIdentityVerifier, setIdentityVerifier, type VerificationOutcome } from '../portone'

/**
 * FE-023 가입·로그인 직후 본인인증 화면 (`#verify` · `#verify-login`). 사업장을 만들기 **전**에
 * 최초 1회 인증하고, 같은 사람의 다른 계정을 합칠 기회를 준다. 실제 PortOne 창은 자동화할 수 없어
 * SDK 경계를 갈아끼운다. 화면은 마운트 때 AUTH-11 을 먼저 부르므로 스텁 첫 응답은 항상 그것이다.
 */

function at(url: string) {
  window.history.replaceState(null, '', url)
  return render(<AppProviders><App /></AppProviders>)
}

function stubFetch(...responses: Array<Response | Error>) {
  const fetchMock = vi.fn()
  for (const r of responses) {
    if (r instanceof Error) fetchMock.mockRejectedValueOnce(r)
    else fetchMock.mockResolvedValueOnce(r)
  }
  vi.stubGlobal('fetch', fetchMock)
  return fetchMock
}

const local = { authIdentityId: 'aid_local', provider: 'LOCAL', maskedIdentifier: 'me***@example.com', status: 'ACTIVE' }
/** 이 계정의 수단·인증 여부 (AUTH-11). 기본은 이메일 하나, 미인증. */
const me = (verified = false) => Response.json({ identities: [local], identityVerified: verified })

const started = () => Response.json({
  identityVerificationId: 'iv_01', storeId: 'store-x', channelKey: 'channel-key-x',
  status: 'READY', expiresAt: '2026-09-13T22:00:00+09:00',
}, { status: 201 })
/** 같은 사람의 카카오 계정 — 내 이메일과 겹치지 않아 합칠 수 있다. */
const verifiedLinkable = () => Response.json({
  identityVerificationId: 'iv_01', status: 'VERIFIED', linkable: true,
  linkCandidate: { userId: 'usr_other', maskedEmail: 'oth***@example.com', providers: ['KAKAO'] },
  linkExpiresAt: '2026-09-13T21:10:00+09:00',
})
/** 같은 사람의 이메일 계정 — 내 방식과 겹쳐 합칠 수 없다 (테스트 채널 CI 상황). */
const verifiedClash = () => Response.json({
  identityVerificationId: 'iv_01', status: 'VERIFIED', linkable: true,
  linkCandidate: { userId: 'usr_other', maskedEmail: 'por***@example.com', providers: ['LOCAL'] },
  linkExpiresAt: '2026-09-13T21:10:00+09:00',
})
const verifiedAlone = () => Response.json({
  identityVerificationId: 'iv_01', status: 'VERIFIED', linkable: false, linkCandidate: null,
  linkExpiresAt: '2026-09-13T21:10:00+09:00',
})
const linked = () => Response.json({
  userId: 'usr_other', linkedProvider: 'LOCAL', identities: [],
  accessToken: 'new-access', refreshToken: 'new-refresh', linkedAt: '2026-09-13T21:01:00+09:00',
})

function verifierReturning(outcome: VerificationOutcome) {
  setIdentityVerifier(vi.fn(async () => outcome))
}

async function clickVerify(user: ReturnType<typeof userEvent.setup>) {
  const button = await screen.findByRole('button', { name: /휴대폰 본인인증하기/ })
  await waitFor(() => expect(button).toBeEnabled())
  await user.click(button)
}

beforeEach(() => {
  useSession.getState().signIn(
    { accessToken: 'old-access', refreshToken: 'old-refresh', user: { userId: 'usr_me', email: 'me@example.com', nickname: '김사장' } },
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

describe('/#verify 가입 직후 본인인증', () => {
  it('건너뛰기가 없다 — 본인인증은 최초 1회 필수다', async () => {
    const fetchMock = stubFetch(me())
    at('/#verify')

    expect(await screen.findByRole('button', { name: /휴대폰 본인인증하기/ })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '나중에 할게요' })).not.toBeInTheDocument()
    // 마운트 때 내 수단·인증 여부(AUTH-11)만 읽는다. 인증은 누르기 전엔 시작하지 않는다.
    expect(fetchMock).toHaveBeenCalledTimes(1)
    expect(fetchMock.mock.calls[0]![0]).toBe('/api/v1/auth/identities')
  })

  it('합칠 계정이 없으면 완료 모달을 보이고 계속하기로 사업장 등록에 간다', async () => {
    stubFetch(me(), started(), verifiedAlone())
    verifierReturning({ done: true })
    const user = userEvent.setup()
    at('/#verify')

    await clickVerify(user)
    await screen.findByRole('dialog', { name: '본인인증을 마쳤어요' })
    await user.click(screen.getByRole('button', { name: /계속하기/ }))
    await waitFor(() => expect(window.location.hash).toBe('#guide'))
  })

  it('같은 사람의 계정을 찾으면 동의 전에는 합치기가 눌리지 않는다 (FR-AUTH-009)', async () => {
    const fetchMock = stubFetch(me(), started(), verifiedLinkable())
    verifierReturning({ done: true })
    const user = userEvent.setup()
    at('/#verify')

    await clickVerify(user)
    await screen.findByRole('dialog', { name: '같은 분이 만든 계정을 찾았어요' })
    expect(screen.getByText(/oth\*\*\*@example\.com/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /계정 합치고 계속하기/ })).toBeDisabled()
    expect(fetchMock).toHaveBeenCalledTimes(3)
  })

  it('동의하고 합치면 AUTH-10 → 새 토큰으로 세션 교체 → 사업장 등록으로 간다', async () => {
    const fetchMock = stubFetch(me(), started(), verifiedLinkable(), linked())
    verifierReturning({ done: true })
    const user = userEvent.setup()
    at('/#verify')

    await clickVerify(user)
    await screen.findByRole('dialog', { name: '같은 분이 만든 계정을 찾았어요' })
    await user.click(screen.getByText(/두 계정을 하나로 합치는 데 동의해요/))
    await user.click(screen.getByRole('button', { name: /계정 합치고 계속하기/ }))

    await waitFor(() => expect(window.location.hash).toBe('#guide'))
    expect(useSession.getState().accessToken).toBe('new-access')
    const [url, init] = fetchMock.mock.calls[3]!
    expect(url).toBe('/api/v1/auth/identities/link')
    expect(JSON.parse((init as RequestInit).body as string))
      .toEqual({ identityVerificationId: 'iv_01', targetUserId: 'usr_other', consent: true })
  })

  it('합치지 않고 따로 쓰기를 고르면 연결 없이 사업장 등록으로 간다', async () => {
    const fetchMock = stubFetch(me(), started(), verifiedLinkable())
    verifierReturning({ done: true })
    const user = userEvent.setup()
    at('/#verify')

    await clickVerify(user)
    await screen.findByRole('dialog', { name: '같은 분이 만든 계정을 찾았어요' })
    await user.click(screen.getByRole('button', { name: '합치지 않고 따로 쓸게요' }))

    await waitFor(() => expect(window.location.hash).toBe('#guide'))
    const urls = fetchMock.mock.calls.map(([url]) => url as string)
    expect(urls).not.toContain('/api/v1/auth/identities/link')
    expect(useSession.getState().accessToken).toBe('old-access')
  })

  it('창을 닫으면 그 자리에 취소 문구를 보이고 서버 검증은 부르지 않는다', async () => {
    const fetchMock = stubFetch(me(), started())
    verifierReturning({ done: false, reason: 'CANCELLED' })
    const user = userEvent.setup()
    at('/#verify')

    await clickVerify(user)
    expect(await screen.findByRole('alert')).toHaveTextContent('본인인증을 취소했어요')
    expect(fetchMock).toHaveBeenCalledTimes(2)
    expect(window.location.hash).toBe('#verify')
  })
})

describe('/#verify 같은 방식 충돌', () => {
  it('후보 계정에 내 로그인 방식이 이미 있으면 합치기 대신 기존 계정 로그인을 안내한다', async () => {
    const fetchMock = stubFetch(me(), started(), verifiedClash())
    verifierReturning({ done: true })
    const user = userEvent.setup()
    at('/#verify')

    await clickVerify(user)
    await screen.findByRole('dialog', { name: '이미 같은 방식으로 만든 계정이 있어요' })
    expect(screen.getByText(/por\*\*\*@example\.com/)).toBeInTheDocument()
    expect(screen.getByText(/이메일 로그인이 이미 연결돼 있어요/)).toBeInTheDocument()
    // 죽은 합치기 버튼을 두지 않는다.
    expect(screen.queryByRole('button', { name: /계정 합치고 계속하기/ })).not.toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: '기존 계정으로 로그인하기' }))
    await waitFor(() => expect(window.location.hash).toBe('#login'))
    const urls = fetchMock.mock.calls.map(([url]) => url as string)
    expect(urls).not.toContain('/api/v1/auth/identities/link')
  })

  it('충돌 안내에서 비밀번호 재설정으로 바로 갈 수 있다', async () => {
    stubFetch(me(), started(), verifiedClash())
    verifierReturning({ done: true })
    const user = userEvent.setup()
    at('/#verify')

    await clickVerify(user)
    await screen.findByRole('dialog', { name: '이미 같은 방식으로 만든 계정이 있어요' })
    await user.click(screen.getByRole('button', { name: /비밀번호를 잊으셨나요\? 재설정하기/ }))

    await waitFor(() => expect(window.location.hash).toBe('#reset'))
  })

  it('서버가 409 ALREADY_LINKED 로 거절해도 같은 안내로 바꾼다', async () => {
    stubFetch(me(), started(), verifiedLinkable(), Response.json(
      { code: 'ALREADY_LINKED', message: '이미 연결된 로그인 수단입니다.', requestId: 'r' }, { status: 409 }))
    verifierReturning({ done: true })
    const user = userEvent.setup()
    at('/#verify')

    await clickVerify(user)
    await screen.findByRole('dialog', { name: '같은 분이 만든 계정을 찾았어요' })
    await user.click(screen.getByText(/두 계정을 하나로 합치는 데 동의해요/))
    await user.click(screen.getByRole('button', { name: /계정 합치고 계속하기/ }))

    await screen.findByRole('dialog', { name: '이미 같은 방식으로 만든 계정이 있어요' })
    expect(screen.getByRole('button', { name: '기존 계정으로 로그인하기' })).toBeInTheDocument()
    expect(useSession.getState().accessToken).toBe('old-access')
  })
})

describe('/#verify-login 로그인 후 확인', () => {
  it('이미 본인인증한 계정은 묻지 않고 바로 사업장으로 통과한다', async () => {
    const fetchMock = stubFetch(me(true))
    at('/#verify-login')

    await waitFor(() => expect(window.location.hash).toBe('#guide'))
    // 인증 시작(AUTH-08)은 나가지 않았다.
    const urls = fetchMock.mock.calls.map(([url]) => url as string)
    expect(urls).not.toContain('/api/v1/auth/identity-verifications')
  })

  it('아직 인증하지 않은 계정에는 최초 1회 안내를 보이고 건너뛸 수 없다', async () => {
    stubFetch(me(false))
    at('/#verify-login')

    expect(await screen.findByText('본인인증이 필요해요')).toBeInTheDocument()
    expect(screen.getByText(/최초 1회만 하면 돼요/)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '나중에 할게요' })).not.toBeInTheDocument()
    expect(window.location.hash).toBe('#verify-login')
  })
})

describe('/#verify 모달·로딩', () => {
  it('인증 중에는 3D 장면이 있는 닫을 수 없는 모달이 뜨고, 뒤 화면은 남아 있다', async () => {
    let release!: (o: VerificationOutcome) => void
    stubFetch(me(), started(), verifiedAlone())
    setIdentityVerifier(() => new Promise<VerificationOutcome>((r) => { release = r }))
    const user = userEvent.setup()
    at('/#verify')

    await clickVerify(user)

    await screen.findByRole('dialog', { name: '본인인증을 진행하고 있어요' })
    expect(screen.getByRole('status')).toHaveTextContent('열린 인증 창에서')
    expect(screen.getByText('본인인증을 해주세요')).toBeInTheDocument()

    release({ done: true })
    await screen.findByRole('dialog', { name: '본인인증을 마쳤어요' })
  })
})
