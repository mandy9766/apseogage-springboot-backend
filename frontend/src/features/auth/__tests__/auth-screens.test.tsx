import { cleanup, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { App } from '@/app/App'
import { AppProviders } from '@/app/providers'
import { queryClient } from '@/app/providers/query-client'
import { SESSION_STORAGE_KEY, useSession } from '../session'
import { useResetRequest } from '../useLocalAuth'
import { browserIdentityVerifier, setIdentityVerifier } from '@/features/identity'

/**
 * 프로토타입 화면(LoginScreen·SignupScreen·ResetPassword)이 실제 API 를 부르고 결과대로 움직이는가.
 * 서버는 fetch 스텁이다 — 판정은 서버가 하므로 여기서는 "응답을 화면이 어떻게 다루는가"만 본다.
 */

const session = {
  accessToken: 'access-jwt', refreshToken: 'refresh-opaque', tokenType: 'Bearer', expiresIn: 1800, isNewUser: false,
  user: { userId: 'usr_01JAV7K3M2Q8XZPWY4RTBCDEFG', email: 'owner@example.com', nickname: '김사장' },
  linkedProviders: ['LOCAL'],
}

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

/** AUTH-15 시작 → AUTH-16 검증(합칠 계정 없음). 가입 폼이 인증을 마치는 데 필요한 두 응답이다. */
function signupVerified() {
  return [
    Response.json({
      identityVerificationId: 'iv_01', storeId: 'store-x', channelKey: 'channel-key-x',
      status: 'READY', expiresAt: '2026-09-13T23:00:00+09:00',
    }, { status: 201 }),
    Response.json({
      identityVerificationId: 'iv_01', status: 'VERIFIED', linkable: false, linkCandidate: null,
      linkExpiresAt: '2026-09-13T23:10:00+09:00',
    }),
  ]
}

function sentBody(fetchMock: ReturnType<typeof vi.fn>, call = 0) {
  const [url, init] = fetchMock.mock.calls[call]!
  return { url: url as string, init: init as RequestInit, body: JSON.parse((init as RequestInit).body as string) }
}

afterEach(() => {
  cleanup()
  setIdentityVerifier(browserIdentityVerifier)
  vi.unstubAllGlobals()
  queryClient.clear()
  useSession.getState().clear()
  useResetRequest.getState().remember('')
  window.history.replaceState(null, '', '/')
})

describe('/#login', () => {
  it('로그인 성공 → 세션 저장(유지 켬) → 가게 등록·선택으로 이동', async () => {
    const fetchMock = stubFetch(Response.json(session))
    const user = userEvent.setup()
    at('/#login')

    await user.type(screen.getByLabelText('이메일'), 'owner@example.com')
    await user.type(screen.getByLabelText('비밀번호'), 'Example!2026')
    await user.click(screen.getByRole('button', { name: /^로그인$/ }))

    await waitFor(() => expect(window.location.hash).toBe('#verify-login'))
    const { url, body } = sentBody(fetchMock)
    expect(url).toBe('/api/v1/auth/login')
    expect(body).toEqual({ email: 'owner@example.com', password: 'Example!2026' })
    expect(useSession.getState().accessToken).toBe('access-jwt')
    expect(localStorage.getItem(SESSION_STORAGE_KEY)).toContain('refresh-opaque')
  })

  it('"로그인 상태 유지"를 끄면 sessionStorage 에만 남고, 더블클릭해도 요청은 한 번이다', async () => {
    let resolveLogin!: (r: Response) => void
    const fetchMock = vi.fn().mockReturnValueOnce(new Promise<Response>((resolve) => { resolveLogin = resolve }))
    vi.stubGlobal('fetch', fetchMock)
    const user = userEvent.setup()
    at('/#login')

    await user.type(screen.getByLabelText('이메일'), 'owner@example.com')
    await user.type(screen.getByLabelText('비밀번호'), 'Example!2026')
    await user.click(screen.getByText('로그인 상태 유지'))
    await user.dblClick(screen.getByRole('button', { name: /^로그인$/ }))

    expect(screen.getByRole('button', { name: /로그인 중/ })).toBeDisabled()
    expect(fetchMock).toHaveBeenCalledTimes(1)

    resolveLogin(Response.json(session))
    await waitFor(() => expect(window.location.hash).toBe('#verify-login'))
    expect(sessionStorage.getItem(SESSION_STORAGE_KEY)).toContain('refresh-opaque')
    expect(localStorage.getItem(SESSION_STORAGE_KEY)).toBeNull()
  })

  it('401 은 서버 문구를 폼 아래에 그대로 보이고 화면을 떠나지 않는다', async () => {
    stubFetch(Response.json({ code: 'INVALID_CREDENTIALS', message: '이메일 또는 비밀번호가 올바르지 않습니다.', requestId: 'r' }, { status: 401 }))
    const user = userEvent.setup()
    at('/#login')

    await user.type(screen.getByLabelText('이메일'), 'owner@example.com')
    await user.type(screen.getByLabelText('비밀번호'), 'wrong')
    await user.click(screen.getByRole('button', { name: /^로그인$/ }))

    expect(await screen.findByRole('alert')).toHaveTextContent('이메일 또는 비밀번호가 올바르지 않습니다.')
    expect(window.location.hash).toBe('#login')
    expect(useSession.getState().accessToken).toBeNull()
  })
})

describe('/#signup', () => {
  it('동의·본인인증을 마쳐야 제출되고, 인증 식별자를 함께 보낸다', async () => {
    const fetchMock = stubFetch(
      Response.json({ email: 'new@example.com', available: true, reason: null }),
      // AUTH-15 시작 → AUTH-16 검증 (합칠 계정 없음)
      Response.json({
        identityVerificationId: 'iv_01', storeId: 'store-x', channelKey: 'channel-key-x',
        status: 'READY', expiresAt: '2026-09-13T23:00:00+09:00',
      }, { status: 201 }),
      Response.json({
        identityVerificationId: 'iv_01', status: 'VERIFIED', linkable: false, linkCandidate: null,
        linkExpiresAt: '2026-09-13T23:10:00+09:00',
      }),
      Response.json({ ...session, isNewUser: true }, { status: 201 }),
    )
    setIdentityVerifier(async () => ({ done: true }))
    const user = userEvent.setup()
    at('/#signup')

    const submit = screen.getByRole('button', { name: /가입하고 시작하기/ })
    expect(submit).toBeDisabled()

    await user.type(screen.getByLabelText('이메일'), 'new@example.com')
    await user.tab() // blur → AUTH-01
    expect(await screen.findByText('사용할 수 있는 이메일이에요.')).toBeInTheDocument()
    expect(screen.queryByLabelText('표시 이름')).not.toBeInTheDocument()
    await user.type(screen.getByLabelText('비밀번호'), 'Example!2026')
    await user.click(screen.getByText(/서비스 이용약관과 개인정보 처리방침에 동의해요/))
    // 동의만으로는 아직 열리지 않는다 — 본인인증이 가입의 선행 조건이다.
    expect(submit).toBeDisabled()

    await user.click(screen.getByRole('button', { name: '휴대폰 본인인증' }))
    expect(await screen.findByText('본인인증을 마쳤어요')).toBeInTheDocument()
    await waitFor(() => expect(submit).toBeEnabled())
    await user.click(submit)

    await waitFor(() => expect(window.location.hash).toBe('#guide'))
    const { url, init, body } = sentBody(fetchMock, 3)
    expect(url).toBe('/api/v1/auth/signup')
    expect(new Headers(init.headers).get('Idempotency-Key')).toMatch(/^[0-9a-f-]{36}$/)
    expect(body).toEqual({
      email: 'new@example.com', password: 'Example!2026', nickname: '사장님', termsAgreed: true,
      identityVerificationId: 'iv_01',
    })
    // 가입 직후는 항상 "유지" 다 — 온보딩이 이어진다.
    expect(localStorage.getItem(SESSION_STORAGE_KEY)).toContain('refresh-opaque')
  })

  it('그 CI 로 이미 가입한 계정이 있으면 가입을 막고 로그인·재설정으로 보낸다', async () => {
    const fetchMock = stubFetch(
      Response.json({
        identityVerificationId: 'iv_01', storeId: 'store-x', channelKey: 'channel-key-x',
        status: 'READY', expiresAt: '2026-09-13T23:00:00+09:00',
      }, { status: 201 }),
      Response.json({
        identityVerificationId: 'iv_01', status: 'VERIFIED', linkable: true,
        linkCandidate: { userId: 'usr_other', maskedEmail: 'own***@example.com', providers: ['LOCAL'] },
        linkExpiresAt: '2026-09-13T23:10:00+09:00',
      }),
    )
    setIdentityVerifier(async () => ({ done: true }))
    const user = userEvent.setup()
    at('/#signup')

    await user.click(screen.getByRole('button', { name: '휴대폰 본인인증' }))

    expect(await screen.findByText(/own\*\*\*@example\.com/)).toBeInTheDocument()
    // 인증은 됐지만 가입 버튼은 열리지 않는다 — 새 계정을 만들지 않는다.
    expect(screen.getByRole('button', { name: /가입하고 시작하기/ })).toBeDisabled()
    expect(fetchMock).toHaveBeenCalledTimes(2)

    await user.click(screen.getByRole('button', { name: '비밀번호 재설정' }))
    await waitFor(() => expect(window.location.hash).toBe('#reset'))
  })

  it('400 의 details 는 해당 입력 바로 아래에 놓이고 폼 아래 문구는 비어 있다', async () => {
    stubFetch(
      Response.json({ email: 'new@example.com', available: true, reason: null }),
      ...signupVerified(),
      Response.json({
        code: 'VALIDATION_ERROR', message: '입력값을 확인해 주세요.', requestId: 'r',
        details: [{ field: 'nickname', reason: '표시 이름은 1~20자여야 합니다.' }, { field: 'password', reason: '영문·숫자·특수문자 중 2종 이상' }],
      }, { status: 400 }),
    )
    setIdentityVerifier(async () => ({ done: true }))
    const user = userEvent.setup()
    at('/#signup')

    await user.type(screen.getByLabelText('이메일'), 'new@example.com')
    expect(screen.queryByLabelText('표시 이름')).not.toBeInTheDocument()
    await user.type(screen.getByLabelText('비밀번호'), 'aaaaaaaa')
    await user.click(screen.getByText(/서비스 이용약관과 개인정보 처리방침에 동의해요/))
    await user.click(screen.getByRole('button', { name: '휴대폰 본인인증' }))
    await screen.findByText('본인인증을 마쳤어요')
    await user.click(screen.getByRole('button', { name: /가입하고 시작하기/ }))

    const nicknameError = await screen.findByText('표시 이름은 1~20자여야 합니다.')
    // 숨겨진 기본값에 대한 서버 오류도 폼에 남긴다.
    expect(nicknameError).toBeVisible()
    expect(screen.getByLabelText('비밀번호').closest('div')!.parentElement!.nextElementSibling)
      .toHaveTextContent('영문·숫자·특수문자 중 2종 이상')
    expect(screen.queryByText('입력값을 확인해 주세요.')).not.toBeInTheDocument()
  })

  it('409 는 이메일 아래에 표시한다', async () => {
    stubFetch(
      // 이메일 blur 의 중복 확인(AUTH-01)은 정상 호출이다.
      Response.json({ email: 'dup@example.com', available: false, reason: 'ALREADY_REGISTERED' }),
      ...signupVerified(),
      Response.json({ code: 'EMAIL_ALREADY_EXISTS', message: '이미 가입된 이메일입니다. 로그인하거나 계정을 연결해 주세요.', requestId: 'r' }, { status: 409 }),
    )
    setIdentityVerifier(async () => ({ done: true }))
    const user = userEvent.setup()
    at('/#signup')

    await user.type(screen.getByLabelText('이메일'), 'dup@example.com')
    expect(screen.queryByLabelText('표시 이름')).not.toBeInTheDocument()
    await user.type(screen.getByLabelText('비밀번호'), 'Example!2026')
    await user.click(screen.getByText(/서비스 이용약관과 개인정보 처리방침에 동의해요/))
    await user.click(screen.getByRole('button', { name: '휴대폰 본인인증' }))
    await screen.findByText('본인인증을 마쳤어요')
    await user.click(screen.getByRole('button', { name: /가입하고 시작하기/ }))

    const duplicate = await screen.findByText(/이미 가입된 이메일입니다/)
    // 이메일 입력 바로 아래다 (Spec §오류 문구).
    expect(screen.getByLabelText('이메일').closest('div')!.parentElement!.nextElementSibling).toBe(duplicate)
    expect(window.location.hash).toBe('#signup')
  })
})

describe('비밀번호 재설정', () => {
  it('/#reset 에서 요청하면 202 뒤 "메일을 보냈어요" 로 가고 요청한 이메일을 보여준다', async () => {
    const fetchMock = stubFetch(Response.json({ accepted: true, message: '계정이 존재하면 재설정 안내를 발송했습니다.' }, { status: 202 }))
    const user = userEvent.setup()
    at('/#reset')

    await user.type(screen.getByLabelText('이메일'), 'owner@example.com')
    await user.click(screen.getByRole('button', { name: /비밀번호 재설정하기/ }))

    await waitFor(() => expect(window.location.hash).toBe('#reset-sent'))
    expect(await screen.findByText(/owner@example.com/)).toBeInTheDocument()
    expect(sentBody(fetchMock).url).toBe('/api/v1/auth/password-reset-requests')

    // "다시 보내기" 는 같은 이메일로 AUTH-13 을 다시 부른다 — 단계가 바뀌며 다시 마운트돼도.
    fetchMock.mockResolvedValueOnce(Response.json({ accepted: true, message: '계정이 존재하면 재설정 안내를 발송했습니다.' }, { status: 202 }))
    await user.click(screen.getByText('다시 보내기'))
    await waitFor(() => expect(fetchMock).toHaveBeenCalledTimes(2))
    expect(sentBody(fetchMock, 1)).toMatchObject({ url: '/api/v1/auth/password-reset-requests', body: { email: 'owner@example.com' } })
  })

  /* 메일 발송(S15P21A308-416) 전까지의 임시 경로 — 서버 테스트 모드가 Token 을 실어 준다 */
  it('응답에 resetToken 이 오면 메일 단계를 건너뛰고 그 토큰으로 재설정한다', async () => {
    const fetchMock = stubFetch(Response.json(
      { accepted: true, message: '계정이 존재하면 재설정 안내를 발송했습니다.', resetToken: 'prt_issued' },
      { status: 202 }))
    const user = userEvent.setup()
    at('/#reset')

    await user.type(screen.getByLabelText('이메일'), 'owner@example.com')
    await user.click(screen.getByRole('button', { name: /비밀번호 재설정하기/ }))

    await waitFor(() => expect(window.location.hash).toBe('#reset-new'))
    fetchMock.mockResolvedValueOnce(new Response(null, { status: 204 }))
    await user.type(screen.getByLabelText('새 비밀번호'), 'NewExample!2026')
    await user.type(screen.getByLabelText('새 비밀번호 확인'), 'NewExample!2026')
    await user.click(screen.getByRole('button', { name: /비밀번호 바꾸고 로그인/ }))

    await waitFor(() => expect(window.location.hash).toBe('#login'))
    expect(sentBody(fetchMock, 1)).toMatchObject({
      url: '/api/v1/auth/password-resets',
      body: { token: 'prt_issued', newPassword: 'NewExample!2026' },
    })
  })

  it('토큰이 URL 에 있으면 읽은 뒤 주소창에서 지우고, 204 뒤 로그인으로 간다', async () => {
    const fetchMock = stubFetch(new Response(null, { status: 204 }))
    const user = userEvent.setup()
    at('/?token=prt_abc#reset-new')

    // 일회용 토큰은 히스토리에 남지 않는다 (NFR-008).
    expect(window.location.search).toBe('')
    expect(window.location.hash).toBe('#reset-new')
    await user.type(screen.getByLabelText('새 비밀번호'), 'NewExample!2026')
    await user.type(screen.getByLabelText('새 비밀번호 확인'), 'NewExample!2026')
    await user.click(screen.getByRole('button', { name: /비밀번호 바꾸고 로그인/ }))

    await waitFor(() => expect(window.location.hash).toBe('#login'))
    const { url, body } = sentBody(fetchMock)
    expect(url).toBe('/api/v1/auth/password-resets')
    expect(body).toEqual({ token: 'prt_abc', newPassword: 'NewExample!2026' })
  })

  it('토큰이 없으면 제출할 수 없고 링크로 들어오라고 안내한다', async () => {
    const fetchMock = stubFetch()
    at('/#reset-new')

    expect(screen.getByRole('button', { name: /비밀번호 바꾸고 로그인/ })).toBeDisabled()
    expect(screen.getByText(/링크로 들어오면 바꿀 수 있어요/)).toBeInTheDocument()
    expect(fetchMock).not.toHaveBeenCalled()
  })

  it('만료된 토큰(410)은 서버 문구와 "다시 받기" 링크를 보여준다', async () => {
    stubFetch(Response.json({ code: 'RESET_TOKEN_EXPIRED', message: '재설정 링크가 만료되었습니다. 다시 요청해 주세요.', requestId: 'r' }, { status: 410 }))
    const user = userEvent.setup()
    at('/?token=prt_old#reset-new')

    await user.type(screen.getByLabelText('새 비밀번호'), 'NewExample!2026')
    await user.type(screen.getByLabelText('새 비밀번호 확인'), 'NewExample!2026')
    await user.click(screen.getByRole('button', { name: /비밀번호 바꾸고 로그인/ }))

    expect(await screen.findByRole('alert')).toHaveTextContent('재설정 링크가 만료되었습니다')
    expect(screen.getByText('재설정 링크 다시 받기')).toBeInTheDocument()
  })
})
