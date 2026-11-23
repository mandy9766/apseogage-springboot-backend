import { cleanup, render, screen, waitFor } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { afterEach, expect, it, vi } from 'vitest'
import { TwinAiSummary } from '../TwinAiSummary'

const scope = { userId: 'usr_one', businessId: 'biz_one', storeId: 'str_one' }

function summary(month: string, headline: string, overrides: object = {}) {
  return {
    month,
    summaryStatus: 'VERIFIED',
    headline,
    body: [`${headline} 본문`],
    metrics: [],
    basis: {
      twinVersion: 18,
      asOf: '2026-09-16T12:00:00+09:00',
      sourceSyncedAt: '2026-09-16T12:00:00+09:00',
      stale: false,
    },
    coverage: { unclassifiedTransactionCount: 0, unmatchedSettlementCount: 0 },
    limitations: [],
    notice: '안내 문구',
    verification: { checkedFigures: 1, mismatchCount: 0 },
    ...overrides,
  }
}

function stub(read: (url: string) => Promise<Response>) {
  const fetcher = vi.fn((input: RequestInfo | URL) => read(String(input)))
  vi.stubGlobal('fetch', fetcher)
  return fetcher
}

function mount(ui: React.ReactElement) {
  const client = new QueryClient()
  const view = render(<QueryClientProvider client={client}>{ui}</QueryClientProvider>)
  return {
    ...view,
    rerender: (next: React.ReactElement) =>
      view.rerender(<QueryClientProvider client={client}>{next}</QueryClientProvider>),
  }
}

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
})

it('shows the verified headline and body of the selected month', async () => {
  const fetcher = stub(() =>
    Promise.resolve(Response.json(summary('2026-08', '8월은 돈이 남았어요.'))),
  )
  mount(<TwinAiSummary scope={scope} twinVersion={18} period="MONTH" month="2026-08" />)

  expect(await screen.findByText('8월은 돈이 남았어요.')).toBeVisible()
  expect(screen.getByText('8월은 돈이 남았어요. 본문')).toBeVisible()
  expect(String(fetcher.mock.calls[0]![0])).toContain(
    '/businesses/biz_one/stores/str_one/diagnostics/summary?month=2026-08&period=MONTH',
  )
})

it('asks for the year summary without a month', async () => {
  const fetcher = stub(() =>
    Promise.resolve(Response.json(summary('2026-09', '1년 동안 돈이 남았어요.'))),
  )
  mount(<TwinAiSummary scope={scope} twinVersion={18} period="YEAR" />)

  expect(await screen.findByText('1년 동안 돈이 남았어요.')).toBeVisible()
  expect(String(fetcher.mock.calls[0]![0])).toMatch(/diagnostics\/summary\?period=YEAR$/)
})

it('shows a fixed-height placeholder only while the first summary loads', async () => {
  let resolve!: (r: Response) => void
  stub(() => new Promise((r) => (resolve = r)))
  mount(<TwinAiSummary scope={scope} twinVersion={18} period="YEAR" />)

  const skeleton = await screen.findByRole('status', { name: 'AI 요약을 불러오고 있어요' })
  expect(skeleton).toHaveStyle({ minHeight: '72px' })
  resolve(Response.json(summary('2026-09', '1년 요약')))
  expect(await screen.findByText('1년 요약')).toBeVisible()
  expect(screen.queryByRole('status')).not.toBeInTheDocument()
})

it('keeps the previous month text while the next month loads, then swaps without a loading state', async () => {
  let resolveNext!: (r: Response) => void
  stub((url) =>
    url.includes('month=2026-08')
      ? Promise.resolve(Response.json(summary('2026-08', '8월 요약')))
      : new Promise((r) => (resolveNext = r)),
  )
  const view = mount(
    <TwinAiSummary scope={scope} twinVersion={18} period="MONTH" month="2026-08" />,
  )
  expect(await screen.findByText('8월 요약')).toBeVisible()

  view.rerender(<TwinAiSummary scope={scope} twinVersion={18} period="MONTH" month="2026-07" />)
  // 깜빡이지 않는다 — 스켈레톤·오류 대신 앞 달 문장이 흐리게 남는다.
  expect(screen.getByText('8월 요약')).toBeInTheDocument()
  expect(screen.queryByRole('status')).not.toBeInTheDocument()
  expect(screen.getByRole('region', { name: 'AI 월 요약' })).toHaveAttribute('aria-busy', 'true')

  resolveNext(Response.json(summary('2026-07', '7월 요약')))
  expect(await screen.findByText('7월 요약')).toBeVisible()
  expect(screen.queryByText('8월 요약')).not.toBeInTheDocument()
})

it('does not carry another store summary over as placeholder', async () => {
  stub((url) =>
    url.includes('str_one')
      ? Promise.resolve(Response.json(summary('2026-08', '첫 가게 요약')))
      : new Promise(() => {}),
  )
  const view = mount(
    <TwinAiSummary scope={scope} twinVersion={18} period="MONTH" month="2026-08" />,
  )
  expect(await screen.findByText('첫 가게 요약')).toBeVisible()

  view.rerender(
    <TwinAiSummary
      scope={{ ...scope, storeId: 'str_two' }}
      twinVersion={18}
      period="MONTH"
      month="2026-08"
    />,
  )
  await waitFor(() => expect(screen.queryByText('첫 가게 요약')).not.toBeInTheDocument())
})

it.each([
  ['UNAVAILABLE', { summaryStatus: 'UNAVAILABLE', headline: null, body: null }],
  ['DISCARDED', { summaryStatus: 'DISCARDED', headline: null, body: null }],
  ['another twin version', { basis: { ...summary('', '').basis, twinVersion: 17 } }],
])(
  'adds nothing when the summary is %s — the numbers are already on screen',
  async (_name, overrides) => {
    const fetcher = stub(() =>
      Promise.resolve(Response.json(summary('2026-08', '보이면 안 되는 문장', overrides))),
    )
    const { container } = mount(
      <TwinAiSummary scope={scope} twinVersion={18} period="MONTH" month="2026-08" />,
    )
    await waitFor(() => expect(fetcher).toHaveBeenCalled())
    await waitFor(() => expect(screen.queryByRole('status')).not.toBeInTheDocument())
    expect(container).toBeEmptyDOMElement()
    expect(screen.queryByText('안내 문구')).not.toBeInTheDocument()
  },
)

it('adds nothing and no error banner when the request fails', async () => {
  stub(() =>
    Promise.resolve(Response.json({ code: 'TWIN_NOT_READY', message: '없음' }, { status: 409 })),
  )
  const { container } = mount(<TwinAiSummary scope={scope} twinVersion={18} period="YEAR" />)

  await waitFor(() => expect(screen.queryByRole('status')).not.toBeInTheDocument())
  expect(container).toBeEmptyDOMElement()
  expect(screen.queryByRole('alert')).not.toBeInTheDocument()
})
