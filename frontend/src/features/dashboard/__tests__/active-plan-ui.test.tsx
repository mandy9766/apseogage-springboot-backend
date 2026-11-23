import { act, cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { AppProviders } from '@/app/providers'
import { queryClient } from '@/app/providers/query-client'
import { useSession } from '@/features/auth'
import { useSelectedBusiness } from '@/features/business'
import { ActivePlanDashboard } from '../ActivePlanDashboard'
import { page, report } from './active-plan.fixture'

beforeEach(() => {
  useSession.getState().signIn(
    {
      accessToken: 'test-token',
      refreshToken: 'test-refresh',
      user: { userId: 'usr_test', email: null, nickname: '사장님' },
    },
    false,
  )
  useSelectedBusiness.getState().select('biz_real')
})
afterEach(() => {
  cleanup()
  queryClient.clear()
  useSession.getState().clear()
  vi.unstubAllGlobals()
  localStorage.clear()
})
function stub(
  read: (url: string) => Promise<Response> = async (url) =>
    Response.json(url.includes('/scenarios?') ? page() : report()),
) {
  const fetcher = vi.fn((input: RequestInfo | URL) => {
    const url = String(input)
    if (url.endsWith('/businesses'))
      return Promise.resolve(
        Response.json({
          content: [
            {
              businessId: 'biz_real',
              primaryStoreId: 'str_real',
              name: '실제 가게',
              role: 'OWNER',
            },
            {
              businessId: 'biz_other',
              primaryStoreId: 'str_other',
              name: '다른 가게',
              role: 'OWNER',
            },
          ],
        }),
      )
    return read(url)
  })
  vi.stubGlobal('fetch', fetcher)
  return fetcher
}
const show = (onHistory = vi.fn()) =>
  render(
    <AppProviders>
      <ActivePlanDashboard onHistory={onHistory} />
    </AppProviders>,
  )
it('renders the actual plan, month-end risk, timeline and stale notice without fake money/completion', async () => {
  stub()
  const history = vi.fn()
  show(history)
  expect(await screen.findByText('실제 운영 계획')).toBeVisible()
  expect(screen.getByText(/새 자료가 있어요/)).toBeVisible()
  expect(screen.getByText('직원 채용')).toBeVisible()
  // 카드별 금액은 이 화면에 오지 않는다 — 없다는 말을 카드마다 달지 않는다.
  expect(screen.queryByText('카드별 금액 미제공')).not.toBeInTheDocument()
  expect(screen.getByText(/월중 자금 부족/)).toBeVisible()
  expect(screen.queryByText('실행 완료')).not.toBeInTheDocument()
  expect(screen.getByRole('img', { name: /비교 보기/ })).toBeVisible()
  await userEvent.click(screen.getByText('상세 수치와 데이터 기준'))
  expect(screen.getByText('기준월 순현금흐름')).toBeVisible()
  expect(screen.getByText('기준월 다음 3개월 누적 순현금')).toBeVisible()
  expect(screen.getByText('미제공')).toBeVisible()
  expect(screen.queryByText('이번 달 순현금흐름')).not.toBeInTheDocument()
  await userEvent.click(screen.getByRole('button', { name: '저장 계획 보기' }))
  expect(history).toHaveBeenCalledOnce()
})
it('shows limitations in plain words and drops the Twin version from the basis line', async () => {
  const raw = report()
  raw.dataBasis.limitations = [
    'AUTOMATIC_ESTIMATE_NOT_USER_APPROVAL',
    'CASH_RECONCILIATION_AND_COVERAGE_UNKNOWN',
    '부채 상환의 원금·이자 분리를 제공하지 않습니다. 필요하면 직접 전개하십시오.',
    '반복 현금흐름이 비어 있습니다 (OI-053)',
  ]
  stub(async (url) => Response.json(url.includes('/scenarios?') ? page() : raw))
  show()
  const line = await screen.findByText(
    '대출 상환액은 원금과 이자를 나누지 않고 한 번에 반영했어요. · 매달 반복되는 거래는 아직 따로 묶지 않았어요.',
  )
  expect(line).toBeVisible()
  expect(screen.queryByText(/AUTOMATIC_ESTIMATE_NOT_USER_APPROVAL/)).not.toBeInTheDocument()
  expect(screen.queryByText(/OI-053/)).not.toBeInTheDocument()
  expect(screen.getByText(/결과 · .*기준$/)).toBeVisible()
  expect(screen.queryByText(/기준 · Twin 버전/)).not.toBeInTheDocument()
})
it('distinguishes an empty active plan from failure', async () => {
  stub(async () => Response.json(page([])))
  show()
  expect(await screen.findByLabelText('시뮬레이션 사용 가이드')).toBeVisible()
  expect(screen.queryByText(/현재 적용한 계획이 없어요/)).not.toBeInTheDocument()
  expect(screen.queryByRole('alert')).not.toBeInTheDocument()
})
it('shows the five-part guide at the empty dashboard and starts preparation without repeating the intro', async () => {
  stub(async () => Response.json(page([])))
  const start = vi.fn()
  render(
    <AppProviders>
      <ActivePlanDashboard onGuideStart={start} canCreate />
    </AppProviders>,
  )
  expect(await screen.findByLabelText('시뮬레이션 사용 가이드')).toBeVisible()
  expect(screen.queryByText('A PLAN FOR YOUR NEXT CHAPTER')).not.toBeInTheDocument()
  for (let index = 0; index < 4; index++)
    fireEvent.click(screen.getByRole('button', { name: '다음 안내' }))
  expect(screen.getByRole('heading', { name: /결과를 확인하고/ })).toBeVisible()
  expect(start).not.toHaveBeenCalled()
  fireEvent.click(screen.getByRole('button', { name: /시뮬레이션 시작하기/ }))
  expect(start).toHaveBeenCalledOnce()
})
it('retries errors and never shows old data when a refetch loses access', async () => {
  let fail = true
  stub(async (url) =>
    fail
      ? Response.json({ code: 'SERVICE_UNAVAILABLE' }, { status: 503 })
      : Response.json(url.includes('/scenarios?') ? page() : report()),
  )
  show()
  expect(await screen.findByRole('alert')).toBeVisible()
  fail = false
  await userEvent.click(screen.getByRole('button', { name: '다시 불러오기' }))
  expect(await screen.findByText('실제 운영 계획')).toBeVisible()
  fail = true
  await act(async () => {
    await queryClient.invalidateQueries({ queryKey: ['active-plan-dashboard'] })
  })
  expect(await screen.findByRole('alert')).toBeVisible()
  expect(screen.queryByText('실제 운영 계획')).not.toBeInTheDocument()
})
it('clears the previous business immediately and ignores its late response', async () => {
  let finish!: (value: Response) => void
  const pending = new Promise<Response>((resolve) => {
    finish = resolve
  })
  const fetcher = stub(async (url) =>
    url.includes('biz_other') ? Response.json(page([])) : pending,
  )
  show()
  await waitFor(() =>
    expect(fetcher.mock.calls.some((call) => String(call[0]).includes('/scenarios?'))).toBe(true),
  )
  act(() => useSelectedBusiness.getState().select('biz_other'))
  expect(await screen.findByLabelText('시뮬레이션 사용 가이드')).toBeVisible()
  expect(screen.queryByText(/현재 적용한 계획이 없어요/)).not.toBeInTheDocument()
  await act(async () => {
    finish(Response.json(page()))
    await pending
  })
  expect(screen.queryByText('실제 운영 계획')).not.toBeInTheDocument()
})
it('does not retain another session plan after logout', async () => {
  stub()
  show()
  expect(await screen.findByText('실제 운영 계획')).toBeVisible()
  act(() => useSession.getState().clear())
  expect(await screen.findByText('로그인한 뒤 확인해 주세요.')).toBeVisible()
  expect(screen.queryByText('실제 운영 계획')).not.toBeInTheDocument()
})
