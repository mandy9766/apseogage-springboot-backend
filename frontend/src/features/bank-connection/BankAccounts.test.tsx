import { act, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { useSelectedBusiness } from '@/features/business'
import { BankAccounts } from './BankAccounts'
import { useSession } from '@/features/auth'

const account = { accountId: 'opaque-account', bankName: '사업장은행', accountNumberMasked: '110-***-89', accountType: 'CHECKING', balance: 1234, connected: false }
const av = 'av_01JAV8Q3M7XKPZ9WY2RTBCDEF0'
const ds = 'ds_01JAV8Q3M7XKPZ9WY2RTBCDEF0'
const job = 'job_01JAV8Q3M7XKPZ9WY2RTBCDEF0'
const fetcher = vi.fn()
const ok = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
/** 이미 연결된 계좌도 매번 소유 확인을 거친다. 그 두 요청의 응답. */
function ownership(url: string) {
  if (url.endsWith('/bank-account-verifications')) return ok({ verificationId: av, status: 'PENDING', challengeHint: '입금자명 확인', attemptsRemaining: 5, expiresAt: '2099-09-18T09:00:00Z' }, 201)
  if (url.endsWith('/verify')) return ok({ verificationId: av, status: 'VERIFIED', usableUntil: '2099-09-18T09:00:00Z' })
  return null
}
async function verifyConnected() {
  fireEvent.click(screen.getByRole('button', { name: '계좌 확인 시작' }))
  fireEvent.change(await screen.findByLabelText('인증번호'), { target: { value: '1234' } })
  fireEvent.click(screen.getByRole('button', { name: '확인하고 연결하기' }))
}
beforeEach(() => { useSelectedBusiness.getState().select('biz_one'); vi.stubGlobal('fetch', fetcher); fetcher.mockReset() })
afterEach(() => { vi.unstubAllGlobals(); vi.unstubAllEnvs(); useSelectedBusiness.getState().clear() })

it('uses explicitly enabled synthetic bank mode without a REAL fallback', async () => {
  vi.stubEnv('VITE_BANK_SEED_VERSION', '2.0.0')
  fetcher.mockImplementation(async (url: string, init?: RequestInit) => {
    if (url.includes('/bank-accounts?')) return ok({ accounts: [account] })
    if (url.endsWith('/data-sources') && init?.method !== 'POST') return ok({ sources: [] })
    if (url.endsWith('/bank-account-verifications')) return ok({ verificationId: av, status: 'PENDING', challengeHint: '시연용 확인', attemptsRemaining: 5, expiresAt: '2099-09-18T09:00:00Z' })
    if (url.endsWith('/verify')) return ok({ verificationId: av, status: 'VERIFIED', usableUntil: '2099-09-18T09:00:00Z' })
    if (url.endsWith('/data-sources')) return ok({ dataSourceId: ds, status: 'CONNECTED', nextAction: 'START_INITIAL_SYNC' })
    return ok({ jobId: job, status: 'QUEUED' })
  })
  render(<BankAccounts onDone={vi.fn()} />)
  fireEvent.click(await screen.findByRole('checkbox', { name: /사업장은행/ }))
  expect(fetcher.mock.calls.some(([url]) => url.endsWith('/bank-accounts?provider=MOCK'))).toBe(true)
  expect(screen.queryByText(/합성 시연 계좌|시연 인증번호/)).not.toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: /계좌 확인 시작/ }))
  fireEvent.change(await screen.findByLabelText('인증번호'), { target: { value: '1234' } })
  fireEvent.click(screen.getByRole('button', { name: '확인하고 연결하기' }))
  await waitFor(() => expect(fetcher.mock.calls.some(([url, init]) => url.endsWith('/data-sources') && init?.method === 'POST')).toBe(true))
  const body = JSON.parse(fetcher.mock.calls.find(([url, init]) => url.endsWith('/data-sources') && init?.method === 'POST')![1].body)
  expect(body).toMatchObject({ adapterMode: 'MOCK', provider: 'MOCK', seedVersion: '2.0.0' })
  expect(fetcher.mock.calls.some(([url, init]) => url.includes('SSAFY_FINANCE') || init?.body?.includes('REAL'))).toBe(false)
})

it('pins a requested reconnect target even when the provider account is not marked connected', async () => {
  fetcher.mockImplementation(async (url: string, init?: RequestInit) => {
    if (url.includes('/bank-accounts?')) return ok({ accounts: [account] })
    if (url.endsWith('/data-sources') && init?.method !== 'POST') return ok({ sources: [{ dataSourceId: ds, type: 'BANK_ACCOUNT', adapterMode: 'REAL', status: 'DISCONNECTED', accountNumberMasked: account.accountNumberMasked }] })
    if (url.endsWith('/bank-account-verifications')) return ok({ verificationId: av, status: 'PENDING', challengeHint: '입금자명 확인', attemptsRemaining: 5, expiresAt: '2099-09-18T09:00:00Z' })
    if (url.endsWith('/verify')) return ok({ verificationId: av, status: 'VERIFIED', usableUntil: '2099-09-18T09:00:00Z' })
    return ok({ dataSourceId: ds, status: 'CONNECTED', nextAction: 'START_INCREMENTAL_SYNC' })
  })
  render(<BankAccounts reconnectSourceId={ds} onDone={vi.fn()} />)
  fireEvent.click(await screen.findByRole('checkbox', { name: /사업장은행/ }))
  fireEvent.click(screen.getByRole('button', { name: /계좌 확인 시작/ }))
  fireEvent.change(await screen.findByLabelText('인증번호'), { target: { value: '1234' } })
  fireEvent.click(screen.getByRole('button', { name: '확인하고 연결하기' }))
  await waitFor(() => expect(fetcher.mock.calls.some(([url, init]) => (url as string).endsWith(`/data-sources/${ds}/reconnect`) && (init as RequestInit)?.method === "POST")).toBe(true))
  expect(fetcher.mock.calls.some(([url, init]) => url.endsWith('/data-sources') && init?.method === 'POST')).toBe(false)
})

it('does not turn a missing reconnect target into a new account connection', async () => {
  fetcher.mockImplementation(async (url: string) => url.includes('/bank-accounts?') ? ok({ accounts: [account] }) : ok({ sources: [] }))
  render(<BankAccounts reconnectSourceId={ds} onDone={vi.fn()} />)
  fireEvent.click(await screen.findByRole('checkbox', { name: /사업장은행/ }))
  expect(screen.getByRole('button', { name: /계좌 확인 시작/ })).toBeDisabled()
  expect(screen.getByText(/재연결할 기존 계좌를 확인할 수 없어요/)).toBeInTheDocument()
})

it('does not create a new connection when the pinned reconnect target is CONNECTING', async () => {
  fetcher.mockImplementation(async (url: string) => url.includes('/bank-accounts?') ? ok({ accounts: [account] }) : ok({ sources: [{ dataSourceId: ds, type: 'BANK_ACCOUNT', adapterMode: 'REAL', status: 'CONNECTING' }] }))
  render(<BankAccounts reconnectSourceId={ds} onDone={vi.fn()} />)
  fireEvent.click(await screen.findByRole('checkbox', { name: /사업장은행/ }))
  expect(screen.getByRole('button', { name: /계좌 확인 시작/ })).toBeDisabled()
})

it('drops bank verification state when the authenticated user changes', async () => {
  const signIn = (userId: string) => useSession.getState().signIn({ accessToken: userId, refreshToken: 'refresh', user: { userId, nickname: '사장', email: null } }, false)
  signIn('first')
  fetcher.mockImplementation(async (url: string) => {
    if (url.includes('/bank-accounts?')) return ok({ accounts: [account] })
    if (url.endsWith('/data-sources')) return ok({ sources: [] })
    return ok({ verificationId: av, status: 'PENDING', challengeHint: '입금자명 확인', attemptsRemaining: 5, expiresAt: '2099-09-18T09:00:00Z' })
  })
  render(<BankAccounts onDone={vi.fn()} />)
  fireEvent.click(await screen.findByRole('checkbox', { name: /사업장은행/ }))
  fireEvent.click(screen.getByRole('button', { name: /계좌 확인 시작/ }))
  await screen.findByLabelText('인증번호')
  act(() => signIn('second'))
  await waitFor(() => expect(screen.queryByLabelText('인증번호')).not.toBeInTheDocument())
  act(() => useSession.getState().clear())
})

it('discards a late verification receipt after a batched business A to B to A switch', async () => {
  let resolve!: (value: Response) => void
  fetcher.mockImplementation(async (url: string) => {
    if (url.includes('/bank-accounts?')) return ok({ accounts: [account] })
    if (url.endsWith('/data-sources')) return ok({ sources: [] })
    return new Promise<Response>(r => { resolve = r })
  })
  render(<BankAccounts onDone={vi.fn()} />)
  fireEvent.click(await screen.findByRole('checkbox', { name: /사업장은행/ }))
  fireEvent.click(screen.getByRole('button', { name: /계좌 확인 시작/ }))
  await waitFor(() => expect(resolve).toBeTypeOf('function'))
  act(() => { useSelectedBusiness.getState().select('biz_two'); useSelectedBusiness.getState().select('biz_one') })
  await act(async () => resolve(ok({ verificationId: av, status: 'PENDING', challengeHint: 'old receipt', attemptsRemaining: 5, expiresAt: '2099-09-18T09:00:00Z' })))
  expect(screen.queryByLabelText('인증번호')).not.toBeInTheDocument()
  expect(await screen.findByRole('checkbox', { name: /사업장은행/ })).not.toBeChecked()
})

it('resumes a grouped bank job using only the selected account result', async () => {
  fetcher.mockImplementation(async (url: string) => {
    if (url.includes('/bank-accounts?')) return ok({ accounts: [{ ...account, connected: true }] })
    const verification = ownership(url)
    if (verification) return verification
    const existing = { dataSourceId: ds, type: 'BANK_ACCOUNT', adapterMode: 'REAL', status: 'CONNECTED', accountNumberMasked: account.accountNumberMasked }
    if (url.endsWith('/data-sources')) return ok({ sources: [existing] })
    if (url.endsWith(`/data-sources/${ds}`)) return ok({ ...existing, recentSyncJobs: [{ jobId: job, status: 'RUNNING' }] })
    return ok({ jobId: job, requestedJobId: job, status: 'RUNNING', partial: true, processedCount: 103, sources: [
      { dataSourceId: ds, status: 'SUCCEEDED', partial: false, processedCount: 3 },
      { dataSourceId: 'ds_other', status: 'RUNNING', partial: true, processedCount: 100 },
    ] })
  })
  const done = vi.fn(); render(<BankAccounts onDone={done} />)
  fireEvent.click(await screen.findByRole('checkbox', { name: /사업장은행/ }))
  await verifyConnected()
  await waitFor(() => expect(done).toHaveBeenCalled())
  expect(done.mock.calls[0]![0][0]).toMatchObject({ dataSourceId: ds, partial: false, processedCount: 3 })
})

it('uses the public account → ownership → connect → sync flow and never continues on mere acceptance', async () => {
  let finished = false
  fetcher.mockImplementation(async (url: string, init?: RequestInit) => {
    if (url.endsWith('/data-sources') && init?.method !== 'POST') return ok({ sources: [] })
    if (url.includes('/bank-accounts?')) return ok({ accounts: [account] })
    if (url.endsWith('/bank-account-verifications')) return ok({ verificationId: av, status: 'PENDING', challengeHint: '입금자명 숫자 4자리를 입력해 주세요.', attemptsRemaining: 5, expiresAt: '2099-09-18T09:00:00Z' }, 201)
    if (url.endsWith('/verify')) return ok({ verificationId: av, status: 'VERIFIED', usableUntil: '2099-09-18T09:00:00Z' })
    if (url.endsWith('/data-sources')) return ok({ dataSourceId: ds, status: 'CONNECTED', nextAction: 'START_INITIAL_SYNC' }, 201)
    if (url.endsWith('/sync-jobs')) return ok({ jobId: job, type: 'INITIAL_SYNC', status: 'QUEUED' }, 202)
    return ok({ jobId: job, requestedJobId: job, status: finished ? 'SUCCEEDED' : 'RUNNING', partial: true, processedCount: 3, sources: [{ dataSourceId: ds, status: finished ? 'SUCCEEDED' : 'RUNNING', partial: true, processedCount: 3 }] })
  })
  const next = vi.fn()
  render(<BankAccounts onDone={next} />)
  fireEvent.click(await screen.findByRole('checkbox', { name: /사업장은행/ }))
  fireEvent.click(screen.getByRole('button', { name: /계좌 확인 시작/ }))
  fireEvent.change(await screen.findByLabelText('인증번호'), { target: { value: '1234' } })
  fireEvent.click(screen.getByRole('button', { name: '확인하고 연결하기' }))
  await screen.findByText(/가져오고 있어요/)
  expect(next).not.toHaveBeenCalled()
  finished = true
  // 일부 기간만 확보된 결과는 자동으로 넘기지 않는다 — 부족 기간을 여기서만 말하기 때문이다.
  await screen.findByText(/일부 기간만/, {}, { timeout: 4000 })
  fireEvent.click(screen.getByRole('button', { name: '연결한 계좌로 계속하기' }))
  expect(next).toHaveBeenCalledOnce()
  const urls = fetcher.mock.calls.map(call => call[0] as string)
  expect(urls.every(url => url.startsWith('/api/v1/businesses/biz_one/'))).toBe(true)
  expect(JSON.parse(fetcher.mock.calls.find(call => (call[0] as string).endsWith('/data-sources') && call[1]?.method === 'POST')![1].body)).toMatchObject({ ownershipVerificationId: av, adapterMode: 'REAL', provider: 'SSAFY_FINANCE' })
})

it('keeps the same key after an uncertain start failure and does not substitute sample accounts', async () => {
  fetcher.mockResolvedValueOnce(ok({ accounts: [account] })).mockResolvedValueOnce(ok({ sources: [] })).mockRejectedValueOnce(new TypeError('network'))
    .mockResolvedValueOnce(ok({ verificationId: av, status: 'PENDING', challengeHint: '입금자명 확인', attemptsRemaining: 5, expiresAt: '2099-09-18T09:00:00Z' }, 200))
  render(<BankAccounts onDone={vi.fn()} />)
  fireEvent.click(await screen.findByRole('checkbox', { name: /사업장은행/ }))
  fireEvent.click(screen.getByRole('button', { name: /계좌 확인 시작/ }))
  await screen.findByRole('alert')
  fireEvent.click(screen.getByRole('button', { name: /계좌 확인 시작/ }))
  await screen.findByLabelText('인증번호')
  expect(new Headers(fetcher.mock.calls[2]![1].headers).get('Idempotency-Key')).toBe(new Headers(fetcher.mock.calls[3]![1].headers).get('Idempotency-Key'))
})

it('shows lookup failure and retry without demo fallback', async () => {
  fetcher.mockRejectedValueOnce(new TypeError('network')).mockResolvedValueOnce(ok({ sources: [] })).mockResolvedValueOnce(ok({ accounts: [] })).mockResolvedValueOnce(ok({ sources: [] }))
  render(<BankAccounts onDone={vi.fn()} />)
  await screen.findByRole('alert')
  expect(screen.queryByRole('checkbox')).toBeNull()
  fireEvent.click(screen.getByRole('button', { name: /실시간 계좌 정보 받아오기/ }))
  await screen.findByText('연결 가능한 계좌가 없어요.')
})

it('discards pending account responses when the selected business changes', async () => {
  let resolve!: (r: Response) => void
  fetcher.mockImplementationOnce(() => new Promise<Response>(r => { resolve = r })).mockResolvedValueOnce(ok({ sources: [] })).mockResolvedValueOnce(ok({ accounts: [] })).mockResolvedValueOnce(ok({ sources: [] }))
  render(<BankAccounts onDone={vi.fn()} />)
  await waitFor(() => expect(fetcher).toHaveBeenCalledTimes(2))
  act(() => useSelectedBusiness.getState().select('biz_two'))
  await screen.findByText('연결 가능한 계좌가 없어요.')
  await act(async () => resolve(ok({ accounts: [account] })))
  expect(screen.queryByRole('checkbox')).toBeNull()
  expect(fetcher.mock.calls[2]![0]).toContain('/biz_two/')
})

it('explicitly selects an unmasked legacy source, reverifies, and retries the same reconnect after response loss and remount', async () => {
  let reconnected = false
  fetcher.mockImplementation(async (url: string, init?: RequestInit) => {
    if (url.includes('/bank-accounts?')) return ok({ accounts: [{ ...account, connected: true }] })
    if (url.endsWith('/data-sources') && init?.method !== 'POST') return ok({ sources: [{ dataSourceId: ds, type: 'BANK_ACCOUNT', adapterMode: 'REAL', status: reconnected ? 'CONNECTED' : 'FAILED', accountNumberMasked: null, collectedTo: '2026-09-17' }] })
    if (url.endsWith('/bank-account-verifications')) return ok({ verificationId: av, status: 'PENDING', challengeHint: '입금자명 확인', attemptsRemaining: 5, expiresAt: '2099-09-18T09:00:00Z' }, 201)
    if (url.endsWith('/verify')) return ok({ verificationId: av, status: 'VERIFIED', usableUntil: '2099-09-18T09:00:00Z' })
    if (url.endsWith('/reconnect')) {
      if (!reconnected) { reconnected = true; throw new TypeError('response lost') }
      return ok({ dataSourceId: ds, status: 'CONNECTED', nextAction: 'START_INCREMENTAL_SYNC' })
    }
    if (url.endsWith('/sync-jobs')) return ok({ jobId: job, status: 'QUEUED' }, 202)
    return ok({ jobId: job, requestedJobId: job, status: 'RUNNING', partial: false, processedCount: 0, sources: [{ dataSourceId: ds, status: 'RUNNING', partial: false, processedCount: 0 }] })
  })
  const first = render(<BankAccounts onDone={vi.fn()} />)
  const checkbox = await screen.findByRole('checkbox', { name: /사업장은행/ })
  expect(checkbox).toBeEnabled()
  fireEvent.click(checkbox)
  expect(screen.getByRole('button', { name: /계좌 확인 시작/ })).toBeDisabled()
  fireEvent.change(screen.getByLabelText('이어갈 기존 계좌 연결'), { target: { value: ds } })
  fireEvent.click(screen.getByRole('button', { name: /계좌 확인 시작/ }))
  fireEvent.change(await screen.findByLabelText('인증번호'), { target: { value: '1234' } })
  fireEvent.click(screen.getByRole('button', { name: '확인하고 연결하기' }))
  await screen.findByRole('alert')
  first.unmount()
  render(<BankAccounts onDone={vi.fn()} />)
  await waitFor(() => expect(screen.getByRole('button', { name: '확인한 계좌 연결' })).toBeEnabled())
  fireEvent.click(screen.getByRole('button', { name: '확인한 계좌 연결' }))
  await screen.findByText(/가져오고 있어요/)
  const reconnects = fetcher.mock.calls.filter(c => (c[0] as string).endsWith('/reconnect'))
  expect(reconnects).toHaveLength(2)
  expect(new Headers(reconnects[0]![1].headers).get('Idempotency-Key')).toBe(new Headers(reconnects[1]![1].headers).get('Idempotency-Key'))
  expect(fetcher.mock.calls.some(c => (c[0] as string).endsWith('/data-sources') && c[1]?.method === 'POST')).toBe(false)
  expect(JSON.parse(fetcher.mock.calls.find(c => (c[0] as string).endsWith('/sync-jobs'))![1].body).syncType).toBe('INCREMENTAL')
})


it('횟수 초과를 연결 문제로 말하지 않는다', async () => {
  fetcher.mockImplementation(async (url: string) => {
    if (url.includes('/bank-accounts?')) return ok({ accounts: [account] })
    if (url.endsWith('/data-sources')) return ok({ sources: [] })
    return ok({ code: 'RATE_LIMITED', message: '요청이 많습니다.', details: [] }, 429)
  })
  render(<BankAccounts onDone={vi.fn()} />)
  fireEvent.click(await screen.findByRole('checkbox', { name: /사업장은행/ }))
  fireEvent.click(screen.getByRole('button', { name: '계좌 확인 시작' }))

  // 1원 입금을 만드는 시작에는 사업장 단위 횟수 상한이 있다. 연결을 확인하라고 하면 또 누른다.
  expect(await screen.findByText(/소유 확인을 너무 여러 번 시작했어요/)).toBeInTheDocument()
  expect(screen.queryByText(/연결 상태를 확인하고/)).not.toBeInTheDocument()
})

it('기다리는 동안 서비스 설명이 돈다', async () => {
  fetcher.mockImplementation(async (url: string) => {
    if (url.includes('/bank-accounts?')) return ok({ accounts: [account] })
    if (url.endsWith('/data-sources')) return ok({ sources: [] })
    return new Promise<Response>(() => {})
  })
  render(<BankAccounts onDone={vi.fn()} />)
  fireEvent.click(await screen.findByRole('checkbox', { name: /사업장은행/ }))
  fireEvent.click(screen.getByRole('button', { name: '계좌 확인 시작' }))
  expect(await screen.findByText('연결한 금융기관에서 거래내역을 가져와 저장해요.')).toBeInTheDocument()

})

it('keeps a single progress surface when account collection hands over to cards', async () => {
  fetcher.mockImplementation(async (url: string) => {
    if (url.includes('/bank-accounts?')) return ok({ accounts: [account] })
    if (url.endsWith('/data-sources')) return ok({ sources: [] })
    return new Promise<Response>(() => {})
  })
  const onDone = vi.fn()
  const view = render(<BankAccounts onDone={onDone} />)
  fireEvent.click(await screen.findByRole('checkbox', { name: /사업장은행/ }))
  fireEvent.click(screen.getByRole('button', { name: '계좌 확인 시작' }))
  const surface = (await screen.findByText('계좌 정보를 확인하고 있어요')).closest('[role="status"]')
  view.rerender(<BankAccounts onDone={onDone} collectingCards />)
  expect(screen.getByText('카드 거래를 가져오고 있어요').closest('[role="status"]')).toBe(surface)
  expect(screen.queryByText('계좌 정보를 확인하고 있어요')).not.toBeInTheDocument()
})

it('기다리는 동안 세 구간 중 지금 어디인지 보여준다', async () => {
  fetcher.mockImplementation(async (url: string) => {
    if (url.includes('/bank-accounts?')) return ok({ accounts: [account] })
    if (url.endsWith('/data-sources')) return ok({ sources: [] })
    return new Promise<Response>(() => {})   // 확인이 끝나지 않게 붙들어 둔다
  })
  render(<BankAccounts onDone={vi.fn()} />)
  fireEvent.click(await screen.findByRole('checkbox', { name: /사업장은행/ }))
  fireEvent.click(screen.getByRole('button', { name: '계좌 확인 시작' }))

  // 스피너만 도는 대신 어느 구간인지 읽을 수 있어야 한다.
  expect(await screen.findByText('계좌 정보를 확인하고 있어요')).toBeInTheDocument()
  expect(screen.getByText('계좌 확인')).toBeInTheDocument()
  expect(screen.getByText('거래내역')).toBeInTheDocument()
  expect(screen.getByText('카드')).toBeInTheDocument()
})

it('fills the code on focus when the server read it from the deposit', async () => {
  fetcher.mockImplementation(async (url: string) => {
    if (url.includes('/bank-accounts?')) return ok({ accounts: [account] })
    if (url.endsWith('/data-sources')) return ok({ sources: [] })
    if (url.endsWith('/bank-account-verifications')) return ok({ verificationId: av, status: 'PENDING', challengeHint: '입금자명 확인', challengeCode: '1234', attemptsRemaining: 5, expiresAt: '2099-09-18T09:00:00Z' }, 201)
    return ok({})
  })
  render(<BankAccounts onDone={vi.fn()} />)
  fireEvent.click(await screen.findByRole('checkbox', { name: /사업장은행/ }))
  fireEvent.click(screen.getByRole('button', { name: '계좌 확인 시작' }))
  const input = await screen.findByLabelText('인증번호')
  // 한 글자씩 찍히는 중이라도 누르면 곧바로 다 채워진다.
  fireEvent.change(input, { target: { value: '' } })
  fireEvent.focus(input)
  await waitFor(() => expect(input).toHaveValue('1234'))
})

it('fills the fixed demo code on focus for a mock connection even though the server sends no code', async () => {
  fetcher.mockImplementation(async (url: string) => {
    if (url.includes('/bank-accounts?')) return ok({ accounts: [account], provider: 'MOCK', adapterMode: 'MOCK', seedVersion: '2.2.20260928' })
    if (url.endsWith('/data-sources')) return ok({ sources: [] })
    if (url.endsWith('/bank-account-verifications')) return ok({ verificationId: av, status: 'PENDING', challengeHint: '입금자명 확인', attemptsRemaining: 5, expiresAt: '2099-09-18T09:00:00Z' }, 201)
    return ok({})
  })
  render(<BankAccounts onDone={vi.fn()} />)
  fireEvent.click(await screen.findByRole('checkbox', { name: /사업장은행/ }))
  fireEvent.click(screen.getByRole('button', { name: '계좌 확인 시작' }))
  const input = await screen.findByLabelText('인증번호')
  expect(screen.getByText('거래내역에서 1원 입금을 찾아 뒀어요. 아래 칸을 누르면 인증번호를 채워 드려요.')).toBeInTheDocument()
  fireEvent.focus(input)
  await waitFor(() => expect(input).toHaveValue('1234'))
})

it('does not invent a code for a real connection when the server could not read one', async () => {
  fetcher.mockImplementation(async (url: string) => {
    if (url.includes('/bank-accounts?')) return ok({ accounts: [account] })
    if (url.endsWith('/data-sources')) return ok({ sources: [] })
    if (url.endsWith('/bank-account-verifications')) return ok({ verificationId: av, status: 'PENDING', challengeHint: '입금자명 확인', attemptsRemaining: 5, expiresAt: '2099-09-18T09:00:00Z' }, 201)
    return ok({})
  })
  render(<BankAccounts onDone={vi.fn()} />)
  fireEvent.click(await screen.findByRole('checkbox', { name: /사업장은행/ }))
  fireEvent.click(screen.getByRole('button', { name: '계좌 확인 시작' }))
  const input = await screen.findByLabelText('인증번호')
  expect(screen.getByText('입금자명 확인')).toBeInTheDocument()
  fireEvent.focus(input)
  expect(input).toHaveValue('')
})

it('re-verifies a connected account every time, and never reconnects', async () => {
  fetcher.mockImplementation(async (url: string) => {
    if (url.includes('/bank-accounts?')) return ok({ accounts: [{ ...account, connected: true }] })
    const source = { dataSourceId: ds, type: 'BANK_ACCOUNT', adapterMode: 'REAL', status: 'CONNECTED', accountNumberMasked: account.accountNumberMasked }
    if (url.endsWith('/data-sources')) return ok({ sources: [source] })
    if (url.endsWith('/bank-account-verifications')) return ok({ verificationId: av, status: 'PENDING', challengeHint: '입금자명 확인', attemptsRemaining: 5, expiresAt: '2099-09-18T09:00:00Z' }, 201)
    return ok({})
  })
  render(<BankAccounts onDone={vi.fn()} />)
  fireEvent.click(await screen.findByRole('checkbox', { name: /사업장은행/ }))
  // 이미 연결된 계좌도 곧장 수집으로 가지 않고 소유 확인으로 간다.
  expect(screen.queryByRole('button', { name: '등록된 계좌 수집 상태 확인' })).not.toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: '계좌 확인 시작' }))
  expect(await screen.findByLabelText('인증번호')).toBeInTheDocument()
  // 확인은 하되 연결을 새로 만들거나 덮어쓰지는 않는다 — 그랬다면 409 가 난다.
  const posted = fetcher.mock.calls.filter(c => c[1]?.method === 'POST').map(c => String(c[0]))
  expect(posted.some(u => u.endsWith('/bank-account-verifications'))).toBe(true)
  expect(posted.some(u => u.endsWith('/data-sources') || u.endsWith('/reconnect'))).toBe(false)
})

it('resumes an accepted existing job after re-verifying, without reconnecting or another sync intake', async () => {
  fetcher.mockImplementation(async (url: string) => {
    if (url.includes('/bank-accounts?')) return ok({ accounts: [{ ...account, connected: true }] })
    const verification = ownership(url)
    if (verification) return verification
    const source = { dataSourceId: ds, type: 'BANK_ACCOUNT', adapterMode: 'REAL', status: 'CONNECTED', accountNumberMasked: account.accountNumberMasked }
    if (url.endsWith('/data-sources')) return ok({ sources: [source] })
    if (url.endsWith('/' + ds)) return ok({ ...source, recentSyncJobs: [{ jobId: job, status: 'QUEUED' }] })
    return ok({ jobId: job, requestedJobId: job, status: 'SUCCEEDED', partial: false, processedCount: 4, sources: [{ dataSourceId: ds, status: 'SUCCEEDED', partial: false, processedCount: 4 }] })
  })
  const done = vi.fn(); render(<BankAccounts onDone={done} />)
  fireEvent.click(await screen.findByRole('checkbox', { name: /사업장은행/ }))
  await verifyConnected()
  await waitFor(() => expect(done).toHaveBeenCalled())
  const posted = fetcher.mock.calls.filter(c => c[1]?.method === 'POST').map(c => String(c[0]))
  expect(posted.filter(u => !u.endsWith('/bank-account-verifications') && !u.endsWith('/verify'))).toEqual([])
})

it('allows correcting an explicitly wrong source after a definitive rejection without another deposit', async () => {
  const other = 'ds_01JAV8Q3M7XKPZ9WY2RTBCDEF1'
  fetcher.mockImplementation(async (url: string) => {
    if (url.includes('/bank-accounts?')) return ok({ accounts: [{ ...account, connected: true }] })
    if (url.endsWith('/data-sources')) return ok({ sources: [ds, other].map(dataSourceId => ({ dataSourceId, type: 'BANK_ACCOUNT', adapterMode: 'REAL', status: 'FAILED', accountNumberMasked: null })) })
    if (url.endsWith('/bank-account-verifications')) return ok({ verificationId: av, status: 'PENDING', challengeHint: '입금자명 확인', attemptsRemaining: 5, expiresAt: '2099-09-18T09:00:00Z' }, 201)
    if (url.endsWith('/verify')) return ok({ verificationId: av, status: 'VERIFIED', usableUntil: '2099-09-18T09:00:00Z' })
    if (url.endsWith(`/${ds}/reconnect`)) return ok({ code: 'BANK_ACCOUNT_NOT_VERIFIED', message: 'wrong source', requestId: 'req' }, 422)
    return ok({ dataSourceId: other, status: 'CONNECTED', nextAction: 'START_INCREMENTAL_SYNC' })
  })
  render(<BankAccounts onDone={vi.fn()} />)
  fireEvent.click(await screen.findByRole('checkbox', { name: /사업장은행/ }))
  fireEvent.change(screen.getByLabelText('이어갈 기존 계좌 연결'), { target: { value: ds } })
  fireEvent.click(screen.getByRole('button', { name: /계좌 확인 시작/ }))
  fireEvent.change(await screen.findByLabelText('인증번호'), { target: { value: '1234' } })
  fireEvent.click(screen.getByRole('button', { name: '확인하고 연결하기' }))
  await screen.findByRole('alert')
  expect(screen.getByLabelText('이어갈 기존 계좌 연결')).toBeEnabled()
  fireEvent.change(screen.getByLabelText('이어갈 기존 계좌 연결'), { target: { value: other } })
  fireEvent.click(screen.getByRole('button', { name: '확인한 계좌 연결' }))
  await waitFor(() => expect(fetcher.mock.calls.filter(c => (c[0] as string).endsWith("/reconnect"))).toHaveLength(2))
  expect(fetcher.mock.calls.filter(c => (c[0] as string).endsWith('/bank-account-verifications'))).toHaveLength(1)
  const reconnects = fetcher.mock.calls.filter(c => (c[0] as string).endsWith('/reconnect'))
  expect(new Headers(reconnects[0]![1].headers).get('Idempotency-Key')).not.toBe(new Headers(reconnects[1]![1].headers).get('Idempotency-Key'))
  expect(JSON.parse(reconnects[1]![1].body).ownershipVerificationId).toBe(av)
})

it('이미 연결된 계좌는 확인을 마치면 수집까지 바로 잇는다 — "다시 시도" 화면을 거치지 않는다', async () => {
  const source = { dataSourceId: ds, type: 'BANK_ACCOUNT', adapterMode: 'REAL', status: 'CONNECTED', accountNumberMasked: account.accountNumberMasked, collectedTo: '2026-09-20' }
  fetcher.mockImplementation(async (url: string) => {
    if (url.includes('/bank-accounts?')) return ok({ accounts: [{ ...account, connected: true }] })
    const verification = ownership(url)
    if (verification) return verification
    if (url.endsWith('/data-sources')) return ok({ sources: [source] })
    // 돌고 있는 Job 이 없다 — 예전에는 여기서 멈추고 사용자가 버튼을 한 번 더 눌러야 했다.
    if (url.endsWith('/' + ds)) return ok({ ...source, recentSyncJobs: [] })
    if (url.endsWith('/sync-jobs')) return ok({ jobId: job, status: 'QUEUED' })
    return ok({ jobId: job, requestedJobId: job, status: 'SUCCEEDED', partial: false, processedCount: 4, sources: [{ dataSourceId: ds, status: 'SUCCEEDED', partial: false, processedCount: 4 }] })
  })
  const done = vi.fn(); render(<BankAccounts onDone={done} />)
  fireEvent.click(await screen.findByRole('checkbox', { name: /사업장은행/ }))
  await verifyConnected()

  await waitFor(() => expect(done).toHaveBeenCalled())
  expect(screen.queryByRole('button', { name: /수집 다시 시도/ })).not.toBeInTheDocument()
  expect(screen.queryByText(/아직 가져오지 못했어요/)).not.toBeInTheDocument()
})

/** 계좌 n개. 인증·연결 ID 를 계좌마다 달리 줘서 어느 계좌가 어느 확인을 썼는지 가린다. */
function sequentialAccounts(n: number, extra: Record<string, unknown> = {}, challengeCode?: string) {
  const list = Array.from({ length: n }, (_, i) => ({ ...account, accountId: `opaque-${i + 1}`, accountNumberMasked: `110-***-9${i + 1}` }))
  const started: string[] = []
  const loanPosts: RequestInit[] = []
  fetcher.mockImplementation(async (url: string, init?: RequestInit) => {
    if (url.includes('/bank-accounts?')) return ok({ accounts: list, ...extra })
    if (url.endsWith('/data-sources') && init?.method !== 'POST') return ok({ sources: [] })
    if (url.endsWith('/bank-account-verifications')) {
      started.push(JSON.parse(String(init?.body)).accountId)
      return ok({ verificationId: av.slice(0, -1) + started.length, status: 'PENDING', challengeHint: '입금자명 확인', challengeCode, attemptsRemaining: 5, expiresAt: '2099-09-18T09:00:00Z' }, 201)
    }
    if (url.endsWith('/verify')) return ok({ verificationId: url.split('/').at(-2), status: 'VERIFIED', usableUntil: '2099-09-18T09:00:00Z' })
    if (url.endsWith('/data-sources')) {
      const body = JSON.parse(String(init?.body))
      if (body.type === 'LOAN') { loanPosts.push(init!); return ok({ dataSourceId: ds.slice(0, -1) + 'L', status: 'CONNECTED', nextAction: 'START_INITIAL_SYNC' }, 201) }
      return ok({ dataSourceId: ds.slice(0, -1) + body.ownershipVerificationId.at(-1), status: 'CONNECTED', nextAction: 'START_INITIAL_SYNC' }, 201)
    }
    return ok({})
  })
  return { list, started, loanPosts }
}
async function verifyInOrder(n: number) {
  for (let i = 1; i <= n; i++) {
    if (n > 1) expect(await screen.findByText(`${n}개 중 ${i}번째`)).toBeInTheDocument()
    fireEvent.change(await screen.findByLabelText('인증번호'), { target: { value: '1234' } })
    fireEvent.click(screen.getByRole('button', { name: '확인하고 연결하기' }))
  }
}

it.each([2, 3])('고른 계좌 %i개를 차례로 확인·연결하고 모두 끝나면 한 번에 넘긴다', async n => {
  const { list, started } = sequentialAccounts(n)
  const done = vi.fn(); render(<BankAccounts deferCollection onDone={done} />)
  for (const a of list) fireEvent.click(await screen.findByRole('checkbox', { name: new RegExp(a.accountNumberMasked.replace(/\*/g, '\\*')) }))
  // 첫 계좌만 버튼으로 시작한다. 나머지는 앞 계좌가 끝나는 대로 이어진다.
  fireEvent.click(screen.getByRole('button', { name: /계좌 확인 시작/ }))
  await verifyInOrder(n)

  await waitFor(() => expect(done).toHaveBeenCalledOnce())
  expect(done.mock.calls[0]![0].map((a: { accountId: string }) => a.accountId)).toEqual(list.map(a => a.accountId))
  // 1원은 고른 계좌 수만큼, 계좌마다 한 번씩 나간다.
  expect(started).toEqual(list.map(a => a.accountId))
  const connects = fetcher.mock.calls.filter(([url, init]) => url.endsWith('/data-sources') && init?.method === 'POST')
  expect(connects.map(([, init]) => JSON.parse(init.body).ownershipVerificationId)).toEqual(list.map((_, i) => av.slice(0, -1) + (i + 1)))
  expect(new Set(connects.map(([, init]) => new Headers(init.headers).get('Idempotency-Key'))).size).toBe(n)
})

it.each([2, 3])('첫 계좌만 직접 확인하면 나머지(계좌 %i개 중)는 서버가 읽어 준 코드로 자동 확인한다', async n => {
  const { list, started } = sequentialAccounts(n, {}, '4821')
  const done = vi.fn(); render(<BankAccounts deferCollection onDone={done} />)
  for (const a of list) fireEvent.click(await screen.findByRole('checkbox', { name: new RegExp(a.accountNumberMasked.replace(/\*/g, '\\*')) }))
  fireEvent.click(screen.getByRole('button', { name: /계좌 확인 시작/ }))
  fireEvent.change(await screen.findByLabelText('인증번호'), { target: { value: '4821' } })
  fireEvent.click(screen.getByRole('button', { name: '확인하고 연결하기' }))

  await waitFor(() => expect(done).toHaveBeenCalledOnce())
  // 서버는 계좌마다 1원 확인을 그대로 거친다 — 화면이 입력을 대신했을 뿐이다.
  expect(started).toEqual(list.map(a => a.accountId))
  const verifies = fetcher.mock.calls.filter(([url]) => (url as string).endsWith('/verify'))
  expect(verifies.map(([url]) => (url as string).split('/').at(-2))).toEqual(list.map((_, i) => av.slice(0, -1) + (i + 1)))
  expect(verifies.every(([, init]) => JSON.parse(init.body).verificationCode === '4821')).toBe(true)
})

it.each([2, 3])('시연 연결은 코드를 못 받아도 첫 계좌에서 통과한 번호로 나머지(계좌 %i개 중)를 자동 확인한다', async n => {
  const { list, started } = sequentialAccounts(n, { provider: 'MOCK', adapterMode: 'MOCK', seedVersion: '2.2.20260927' })
  const done = vi.fn(); render(<BankAccounts deferCollection onDone={done} />)
  for (const a of list) fireEvent.click(await screen.findByRole('checkbox', { name: new RegExp(a.accountNumberMasked.replace(/\*/g, '\\*')) }))
  fireEvent.click(screen.getByRole('button', { name: /계좌 확인 시작/ }))
  fireEvent.change(await screen.findByLabelText('인증번호'), { target: { value: '1234' } })
  fireEvent.click(screen.getByRole('button', { name: '확인하고 연결하기' }))

  await waitFor(() => expect(done).toHaveBeenCalledOnce())
  expect(started).toEqual(list.map(a => a.accountId))
  const verifies = fetcher.mock.calls.filter(([url]) => (url as string).endsWith('/verify'))
  expect(verifies).toHaveLength(n)
  expect(verifies.every(([, init]) => JSON.parse(init.body).verificationCode === '1234')).toBe(true)
})

it('첫 계좌 확인 전에는 코드가 와도 자동으로 확인하지 않는다', async () => {
  sequentialAccounts(2, {}, '4821')
  render(<BankAccounts deferCollection onDone={vi.fn()} />)
  fireEvent.click(await screen.findByRole('checkbox', { name: /110-\*\*\*-91/ }))
  fireEvent.click(screen.getByRole('checkbox', { name: /110-\*\*\*-92/ }))
  fireEvent.click(screen.getByRole('button', { name: /계좌 확인 시작/ }))
  expect(await screen.findByLabelText('인증번호')).toBeInTheDocument()
  expect(fetcher.mock.calls.some(([url]) => (url as string).endsWith('/verify'))).toBe(false)
})

const seed = { provider: 'MOCK', adapterMode: 'MOCK', seedVersion: '2.2.20260925' }
it('계좌가 끝나면 대출 묶음을 보여 주고, 고르면 DS-02 LOAN 으로 한 번 연결한 뒤 넘긴다', async () => {
  const { loanPosts } = sequentialAccounts(1, { ...seed, loanAccounts: [
    { loanId: 'loan-1', productName: '시설자금대출', outstandingBalance: 30000000, connected: false },
    { loanId: 'loan-2', productName: '운전자금대출', outstandingBalance: 5000000, connected: false },
  ] })
  const done = vi.fn(); render(<BankAccounts deferCollection onDone={done} />)
  fireEvent.click(await screen.findByRole('checkbox', { name: /110-\*\*\*-91/ }))
  fireEvent.click(screen.getByRole('button', { name: /계좌 확인 시작/ }))
  await verifyInOrder(1)

  expect(await screen.findByText('대출도 함께 연결할까요?')).toBeInTheDocument()
  expect(screen.getByText('시설자금대출')).toBeInTheDocument()
  expect(screen.getByText('잔액 30,000,000원')).toBeInTheDocument()
  expect(done).not.toHaveBeenCalled()
  fireEvent.click(screen.getByRole('checkbox', { name: '대출 2건 함께 연결' }))
  fireEvent.click(screen.getByRole('button', { name: '대출 연결하고 계속하기' }))

  await waitFor(() => expect(done).toHaveBeenCalledOnce())
  expect(loanPosts).toHaveLength(1)
  expect(JSON.parse(String(loanPosts[0]!.body))).toEqual({ type: 'LOAN', provider: 'MOCK', adapterMode: 'MOCK', seedVersion: '2.2.20260925' })
  expect(new Headers(loanPosts[0]!.headers).get('Idempotency-Key')).toMatch(/^[0-9a-f-]{36}$/)
})

it('대출을 고르지 않으면 연결하지 않고 넘긴다', async () => {
  const { loanPosts } = sequentialAccounts(1, { ...seed, loanAccounts: [{ loanId: 'loan-1', productName: '시설자금대출', outstandingBalance: 30000000, connected: false }] })
  const done = vi.fn(); render(<BankAccounts deferCollection onDone={done} />)
  fireEvent.click(await screen.findByRole('checkbox', { name: /110-\*\*\*-91/ }))
  fireEvent.click(screen.getByRole('button', { name: /계좌 확인 시작/ }))
  await verifyInOrder(1)
  fireEvent.click(await screen.findByRole('button', { name: '대출 없이 계속하기' }))
  await waitFor(() => expect(done).toHaveBeenCalledOnce())
  expect(loanPosts).toHaveLength(0)
})

it('이미 연결된 대출도 매번 묻고, 켜진 채로 계속하면 다시 연결하지 않는다', async () => {
  const { loanPosts } = sequentialAccounts(1, { ...seed, loanAccounts: [{ loanId: 'loan-1', productName: '시설자금대출', outstandingBalance: 30000000, connected: true }] })
  const done = vi.fn(); render(<BankAccounts deferCollection onDone={done} />)
  fireEvent.click(await screen.findByRole('checkbox', { name: /110-\*\*\*-91/ }))
  fireEvent.click(screen.getByRole('button', { name: /계좌 확인 시작/ }))
  await verifyInOrder(1)
  expect(await screen.findByText('대출도 함께 연결할까요?')).toBeInTheDocument()
  expect(screen.getByRole('checkbox', { name: '대출 1건 함께 연결' })).toBeChecked()
  expect(done).not.toHaveBeenCalled()
  fireEvent.click(screen.getByRole('button', { name: '대출 포함해서 계속하기' }))
  await waitFor(() => expect(done).toHaveBeenCalledOnce())
  expect(loanPosts).toHaveLength(0)
})

it('수집이 오래 걸려도 기다리는 화면에 나가는 버튼을 두지 않는다', async () => {
  vi.useFakeTimers()
  fetcher.mockImplementation(async (url: string, init?: RequestInit) => {
    if (url.includes('/bank-accounts?')) return ok({ accounts: [account] })
    const verification = ownership(url)
    if (verification) return verification
    if (url.endsWith('/data-sources') && init?.method !== 'POST') return ok({ sources: [] })
    if (url.endsWith('/data-sources')) return ok({ dataSourceId: ds, status: 'CONNECTED', nextAction: 'START_INITIAL_SYNC' }, 201)
    if (url.endsWith('/sync-jobs')) return ok({ jobId: job, type: 'INITIAL_SYNC', status: 'QUEUED' }, 202)
    return ok({ jobId: job, requestedJobId: job, status: 'RUNNING', partial: false, processedCount: 0, sources: [{ dataSourceId: ds, status: 'RUNNING', partial: false, processedCount: 0 }] })
  })
  const done = vi.fn()
  try {
    render(<BankAccounts onDone={done} />)
    await act(async () => { await vi.advanceTimersByTimeAsync(0) })
    fireEvent.click(screen.getByRole('checkbox', { name: /사업장은행/ }))
    fireEvent.click(screen.getByRole('button', { name: '계좌 확인 시작' }))
    await act(async () => { await vi.advanceTimersByTimeAsync(0) })
    fireEvent.change(screen.getByLabelText('인증번호'), { target: { value: '1234' } })
    fireEvent.click(screen.getByRole('button', { name: '확인하고 연결하기' }))
    await act(async () => { await vi.advanceTimersByTimeAsync(0) })
    expect(screen.getByText('계좌 거래를 가져오고 있어요')).toBeInTheDocument()

    await act(async () => { await vi.advanceTimersByTimeAsync(15_000) })
    expect(screen.getByText('계좌 거래를 가져오고 있어요')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '나중에 확인할게요' })).not.toBeInTheDocument()
    expect(screen.queryByText(/수집은 계속돼요/)).not.toBeInTheDocument()
    expect(done).not.toHaveBeenCalled()
  } finally { vi.useRealTimers() }
})

it('서버가 적요에서 읽어 준 인증번호를 자동으로 채운다 (S15P21A308-473)', async () => {
  fetcher.mockImplementation(async (url: string) => {
    if (url.includes('/bank-accounts?')) return ok({ accounts: [account] })
    if (url.endsWith('/data-sources')) return ok({ sources: [] })
    return ok({ verificationId: av, status: 'PENDING', challengeHint: '입금자명 확인', challengeCode: '4821', attemptsRemaining: 5, expiresAt: '2099-09-18T09:00:00Z' }, 201)
  })
  render(<BankAccounts onDone={vi.fn()} />)
  fireEvent.click(await screen.findByRole('checkbox', { name: /사업장은행/ }))
  fireEvent.click(screen.getByRole('button', { name: /계좌 확인 시작/ }))

  // 묻기 전에는 비워 둔다. 칸을 눌러야 API 로 받은 값이 들어간다.
  const input = await screen.findByLabelText('인증번호')
  expect(input).toHaveValue('')
  fireEvent.focus(input)
  await waitFor(() => expect(input).toHaveValue('4821'))
  expect(screen.getByRole('button', { name: '확인하고 연결하기' })).toBeEnabled()
  // 채워 뒀는데 "찾아서 입력하세요" 라고 말하지 않는다.
  expect(screen.queryByText('입금자명 확인')).not.toBeInTheDocument()
})

it('인증번호를 못 받으면 빈칸으로 두고 직접 입력하게 한다', async () => {
  fetcher.mockImplementation(async (url: string) => {
    if (url.includes('/bank-accounts?')) return ok({ accounts: [account] })
    if (url.endsWith('/data-sources')) return ok({ sources: [] })
    return ok({ verificationId: av, status: 'PENDING', challengeHint: '입금자명 확인', challengeCode: null, attemptsRemaining: 5, expiresAt: '2099-09-18T09:00:00Z' }, 201)
  })
  render(<BankAccounts onDone={vi.fn()} />)
  fireEvent.click(await screen.findByRole('checkbox', { name: /사업장은행/ }))
  fireEvent.click(screen.getByRole('button', { name: /계좌 확인 시작/ }))

  expect(await screen.findByLabelText('인증번호')).toHaveValue('')
  expect(screen.getByText('입금자명 확인')).toBeInTheDocument()
})

it('defers onboarding collection until final analysis after verifying and connecting', async () => {
  const finished = false
  fetcher.mockImplementation(async (url: string, init?: RequestInit) => {
    if (url.endsWith('/data-sources') && init?.method !== 'POST') return ok({ sources: [] })
    if (url.includes('/bank-accounts?')) return ok({ accounts: [account] })
    if (url.endsWith('/bank-account-verifications')) return ok({ verificationId: av, status: 'PENDING', challengeHint: '입금자명 숫자 4자리를 입력해 주세요.', attemptsRemaining: 5, expiresAt: '2099-09-18T09:00:00Z' }, 201)
    if (url.endsWith('/verify')) return ok({ verificationId: av, status: 'VERIFIED', usableUntil: '2099-09-18T09:00:00Z' })
    if (url.endsWith('/data-sources')) return ok({ dataSourceId: ds, status: 'CONNECTED', nextAction: 'START_INITIAL_SYNC' }, 201)
    if (url.endsWith('/sync-jobs')) return ok({ jobId: job, type: 'INITIAL_SYNC', status: 'QUEUED' }, 202)
    return ok({ jobId: job, requestedJobId: job, status: finished ? 'SUCCEEDED' : 'RUNNING', partial: true, processedCount: 3, sources: [{ dataSourceId: ds, status: finished ? 'SUCCEEDED' : 'RUNNING', partial: true, processedCount: 3 }] })
  })
  const next = vi.fn()
  render(<BankAccounts deferCollection onDone={next} />)
  fireEvent.click(await screen.findByRole('checkbox', { name: /사업장은행/ }))
  fireEvent.click(screen.getByRole('button', { name: /계좌 확인 시작/ }))
  fireEvent.change(await screen.findByLabelText('인증번호'), { target: { value: '1234' } })
  fireEvent.click(screen.getByRole('button', { name: '확인하고 연결하기' }))
  await waitFor(() => expect(next).toHaveBeenCalledOnce())
  expect(fetcher.mock.calls.some(([url])=>String(url).includes('/sync-jobs'))).toBe(false)
  const urls = fetcher.mock.calls.map(call => call[0] as string)
  expect(urls.every(url => url.startsWith('/api/v1/businesses/biz_one/'))).toBe(true)
  expect(JSON.parse(fetcher.mock.calls.find(call => (call[0] as string).endsWith('/data-sources') && call[1]?.method === 'POST')![1].body)).toMatchObject({ ownershipVerificationId: av, adapterMode: 'REAL', provider: 'SSAFY_FINANCE' })
})

it('uses server-selected demo routing for the authorized business', async () => {
  fetcher.mockImplementation(async (url: string, init?: RequestInit) => {
    if (url.includes('/bank-accounts?')) return ok({ accounts: [account], provider: 'MOCK', adapterMode: 'MOCK', seedVersion: '2.2.20260925' })
    if (url.endsWith('/data-sources') && init?.method !== 'POST') return ok({ sources: [] })
    if (url.endsWith('/bank-account-verifications')) return ok({ verificationId: av, status: 'PENDING', challengeHint: '시연용 확인', attemptsRemaining: 5, expiresAt: '2099-09-18T09:00:00Z' })
    if (url.endsWith('/verify')) return ok({ verificationId: av, status: 'VERIFIED', usableUntil: '2099-09-18T09:00:00Z' })
    if (url.endsWith('/data-sources')) return ok({ dataSourceId: ds, status: 'CONNECTED', nextAction: 'START_INITIAL_SYNC' })
    return ok({ jobId: job, status: 'QUEUED' })
  })
  render(<BankAccounts onDone={vi.fn()} />)
  fireEvent.click(await screen.findByRole('checkbox', { name: /사업장은행/ }))
  expect(fetcher.mock.calls.some(([url]) => url.endsWith('/bank-accounts?provider=SSAFY_FINANCE'))).toBe(true)
  expect(screen.queryByText(/합성 시연 계좌|시연 인증번호/)).not.toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: /계좌 확인 시작/ }))
  fireEvent.change(await screen.findByLabelText('인증번호'), { target: { value: '1234' } })
  fireEvent.click(screen.getByRole('button', { name: '확인하고 연결하기' }))
  await waitFor(() => expect(fetcher.mock.calls.some(([url, init]) => url.endsWith('/data-sources') && init?.method === 'POST')).toBe(true))
  const body = JSON.parse(fetcher.mock.calls.find(([url, init]) => url.endsWith('/data-sources') && init?.method === 'POST')![1].body)
  expect(body).toMatchObject({ adapterMode: 'MOCK', provider: 'MOCK', seedVersion: '2.2.20260925' })
  expect(fetcher.mock.calls.some(([, init]) => init?.body?.includes('REAL'))).toBe(false)
})
