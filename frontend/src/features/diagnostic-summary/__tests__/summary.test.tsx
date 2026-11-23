import { act, cleanup, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { DiagnosticSummary } from '../DiagnosticSummary'
import { AppProviders } from '@/app/providers'
import { queryClient } from '@/app/providers/query-client'
import { useSession } from '@/features/auth'
import { useSelectedBusiness } from '@/features/business'
import type { components } from '@/shared/api'

type Summary = components['schemas']['AiDiagnosticsSummaryResponse']
const shops = [
  { businessId: 'biz_one', primaryStoreId: 'str_one', name: '첫 가게', role: 'OWNER' },
  { businessId: 'biz_two', primaryStoreId: 'str_two', name: '둘째 가게', role: 'OWNER' },
]
const summary: Summary = {
  month: '2026-08',
  summaryStatus: 'VERIFIED',
  headline: '서버가 확인한 진단',
  body: ['확정된 흐름을 확인했어요.'],
  metrics: [
    {
      code: 'NET_CASH',
      label: '확인된 순현금',
      value: 123456,
      unit: 'KRW',
      period: { from: '2026-08-01', to: '2026-08-31' },
    },
  ],
  basis: {
    twinVersion: 3,
    asOf: '2026-09-01T00:00:00+09:00',
    sourceSyncedAt: '2026-08-31T23:00:00+09:00',
    stale: false,
  },
  coverage: { unclassifiedTransactionCount: 2, unmatchedSettlementCount: 1 },
  limitations: ['일부 거래를 확인해 주세요.'],
  notice: null,
  verification: { checkedFigures: 1, mismatchCount: 0 },
}
function stub(read: (url: string) => Promise<Response>) {
  const fetcher = vi.fn((input: RequestInfo | URL, _init?: RequestInit) => {
    const url = String(input)
    if (url.endsWith('/businesses')) return Promise.resolve(Response.json({ content: shops }))
    if (url.includes('/diagnostics/summary')) return read(url)
    if (url.includes('/alerts'))
      return Promise.resolve(
        Response.json({ content: [], unreadCount: 0, page: { totalElements: 0 } }),
      )
    return Promise.resolve(Response.json({}))
  })
  vi.stubGlobal('fetch', fetcher)
  return fetcher
}
function show(month?: string) {
  window.history.replaceState(null, '', '/diagnosis')
  return render(
    <AppProviders>
      <DiagnosticSummary previewCharts={false} month={month} />
    </AppProviders>,
  )
}
beforeEach(() => {
  useSession.getState().signIn(
    {
      accessToken: 'summary-token',
      refreshToken: 'refresh',
      user: { userId: 'usr_one', email: null, nickname: '사장님' },
    },
    false,
  )
  useSelectedBusiness.getState().select('biz_one')
})
afterEach(() => {
  cleanup()
  queryClient.clear()
  useSession.getState().clear()
  vi.unstubAllGlobals()
  localStorage.clear()
  sessionStorage.clear()
  window.history.replaceState(null, '', '/')
})
describe('기존 한 줄 진단의 AI-15 연결', () => {
  it('선택한 월을 요청하고 다른 월의 응답을 표시하지 않는다', async () => {
    const fetcher = stub(async () => Response.json(summary))
    show('2026-07')
    expect(await screen.findByRole('button', { name: '진단 요약 다시 불러오기' })).toBeEnabled()
    expect(fetcher.mock.calls.some(([url]) => String(url).endsWith('/diagnostics/summary?month=2026-07'))).toBe(true)
    expect(screen.queryByText('서버가 확인한 진단')).not.toBeInTheDocument()
  })
  it('두 번째 목록 페이지의 사업장 선택을 유지하고 해당 매장 진단을 읽는다', async () => {
    useSelectedBusiness.getState().select('biz_two')
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input)
      if (url === '/api/v1/businesses') return Response.json({ content: [shops[0]], page: { number: 0, hasNext: true } })
      if (url === '/api/v1/businesses?page=1&size=20') return Response.json({ content: [shops[1]], page: { number: 1, hasNext: false } })
      if (url.includes('/biz_two/stores/str_two/diagnostics/summary')) return Response.json(summary)
      if (url.includes('/alerts')) return Response.json({ content: [], unreadCount: 0, page: { totalElements: 0 } })
      return Response.json({ code: 'RESOURCE_NOT_FOUND' }, { status: 404 })
    }))
    show()
    expect(await screen.findByText('서버가 확인한 진단')).toBeVisible()
    expect(useSelectedBusiness.getState().businessId).toBe('biz_two')
  })
  it('성공 뒤 재조회가 409면 이전 진단 문장·수치·근거를 숨기고 재시도를 제공한다', async () => {
    let unavailable = false
    stub(async () =>
      unavailable
        ? Response.json({ code: 'TWIN_NOT_READY', message: '준비 중' }, { status: 409 })
        : Response.json(summary),
    )
    show()
    expect(await screen.findByText('서버가 확인한 진단')).toBeVisible()
    unavailable = true
    await act(async () => {
      await queryClient.invalidateQueries({ queryKey: ['diagnostic-summary'] })
    })
    const retry = await screen.findByRole('button', { name: '진단 요약 다시 불러오기' })
    const region = screen.getByRole('region', { name: '한 줄 진단' })
    expect(region).toHaveTextContent('아직 진단에 필요한 가게 자료가 준비되지 않았어요.')
    expect(region).not.toHaveTextContent('확정된 흐름을 확인했어요.')
    expect(region).not.toHaveTextContent('123,456원')
    expect(region).not.toHaveTextContent('미분류 거래 2건')
    unavailable = false
    await userEvent.click(retry)
    expect(await screen.findByText('서버가 확인한 진단')).toBeVisible()
  })
  it('서비스가 null 문장 필드를 생략해도 확정 수치를 표시한다', async () => {
    const { headline: _headline, body: _body, notice: _notice, ...wire } = summary
    stub(async () => Response.json({ ...wire, summaryStatus: 'UNAVAILABLE' }))
    show()
    const metric = await screen.findByText('123,456원')
    expect(metric).not.toBeVisible()
    await userEvent.click(screen.getByText('진단에 사용한 자료와 기준'))
    expect(metric).toBeVisible()
    expect(screen.queryByText('서버가 확인한 진단')).not.toBeInTheDocument()
  })
  it('선택한 실제 매장과 인증으로 최신 확정 월을 조회한다', async () => {
    const fetcher = stub(async () => Response.json(summary))
    show()
    expect(await screen.findByText('서버가 확인한 진단')).toBeVisible()
    const region = screen.getByRole('region', { name: '한 줄 진단' })
    expect(region).toHaveTextContent('2026년 8월')
    expect(region).toHaveTextContent('미분류 거래 2건')
    expect(region).not.toHaveTextContent('매출은 1년째')
    const call = fetcher.mock.calls.find(([url]) => String(url).includes('/diagnostics/summary'))!
    expect(String(call[0])).toBe('/api/v1/businesses/biz_one/stores/str_one/diagnostics/summary')
    const init = (call as unknown as [unknown, RequestInit])[1]
    expect(new Headers(init?.headers).get('Authorization')).toBe('Bearer summary-token')
  })
  it.each(['DISCARDED', 'UNAVAILABLE'] as const)(
    '%s는 안내만 펼쳐 두고 9개 확정 수치를 기존 근거 구획에서 확인한다',
    async (status) => {
      stub(async () =>
        Response.json({
          ...summary,
          summaryStatus: status,
          notice: '설명을 제공하지 못했어요.',
          metrics: Array.from({ length: 9 }, (_, index) => ({
            ...summary.metrics[0]!,
            code: `METRIC_${index}`,
            label: `확정 지표 ${index + 1}`,
            value: 910001 + index,
          })),
        }),
      )
      show()
      const note = await screen.findByText('설명을 제공하지 못했어요.')
      expect(note).toBeVisible()
      expect(screen.queryByText('서버가 확인한 진단')).not.toBeInTheDocument()
      const region = screen.getByRole('region', { name: '한 줄 진단' })
      const disclosure = within(region).getByText('진단에 사용한 자료와 기준')
      expect(disclosure.closest('details')).not.toHaveAttribute('open')
      const firstMetric = within(region).getByText('910,001원')
      const lastMetric = within(region).getByText('910,009원')
      expect(firstMetric).not.toBeVisible()
      expect(lastMetric).not.toBeVisible()
      await userEvent.click(disclosure)
      expect(firstMetric).toBeVisible()
      expect(lastMetric).toBeVisible()
      expect(disclosure.closest('details')).toHaveTextContent('2026-08-01 ~ 2026-08-31')
      await userEvent.click(disclosure)
      expect(firstMetric).not.toBeVisible()
    },
  )
  it('실패 후 재시도하며 샘플 문장으로 대체하지 않는다', async () => {
    let fail = true
    stub(async () =>
      fail
        ? Response.json({ code: 'TWIN_NOT_READY', message: '준비 중' }, { status: 409 })
        : Response.json(summary),
    )
    show()
    const retry = await screen.findByRole('button', { name: '진단 요약 다시 불러오기' })
    expect(screen.queryByText('서버가 확인한 진단')).not.toBeInTheDocument()
    fail = false
    await userEvent.click(retry)
    expect(await screen.findByText('서버가 확인한 진단')).toBeVisible()
  })
  it('매장 변경 뒤 늦은 이전 응답을 표시하지 않는다', async () => {
    let resolve!: (response: Response) => void
    const fetcher = stub((url) =>
      url.includes('biz_one')
        ? new Promise((r) => {
            resolve = r
          })
        : Promise.resolve(Response.json({ ...summary, headline: '두 번째 가게 진단' })),
    )
    show()
    await waitFor(() =>
      expect(fetcher.mock.calls.some(([url]) => String(url).includes('str_one/diagnostics'))).toBe(
        true,
      ),
    )
    act(() => useSelectedBusiness.getState().select('biz_two'))
    expect(await screen.findByText('두 번째 가게 진단')).toBeVisible()
    await act(async () => resolve(Response.json(summary)))
    expect(screen.queryByText('서버가 확인한 진단')).not.toBeInTheDocument()
  })
})
