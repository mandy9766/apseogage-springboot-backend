import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { useSession } from '@/features/auth/session'
import { useSelectedBusiness } from '@/features/business'
import { TwinMonthDetail } from './TwinMonthDetail'
import { flowMonthHash, monthDetailHash, readFlowMonth, readMonthCursor } from './monthSelection'

const scope = { userId: 'usr_month', businessId: 'biz_month', storeId: 'str_month' }
const cursor = { scope, version: 18, month: '2026-08' }
const response = {
  twinVersion: 18,
  month: '2026-08',
  asOf: '2026-09-16T03:00:00Z',
  dataStatus: 'INCOMPLETE',
  summary: { cashIn: 9000, cashOut: 2000, netCashFlow: 7000, transactionCount: 9 },
  page: 1,
  size: 8,
  totalElements: 9,
  totalPages: 2,
  items: [
    {
      id: null,
      date: '2026-08-27',
      direction: 'IN',
      amount: 9000,
      category: null,
      displayName: null,
    },
  ],
}
const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status })
let requests: string[]
beforeEach(() => {
  useSession.setState({
    user: { userId: scope.userId, nickname: '사장님', email: null },
    accessToken: 'test',
  })
  useSelectedBusiness.setState({ businessId: scope.businessId })
  requests = []
  vi.stubGlobal(
    'fetch',
    vi.fn((url: string) => {
      requests.push(url)
      if (url === '/api/v1/businesses')
        return Promise.resolve(
          json({ content: [{ businessId: scope.businessId, primaryStoreId: scope.storeId }] }),
        )
      const page = Number(new URL(url, 'http://localhost').searchParams.get('page'))
      return Promise.resolve(
        json({
          ...response,
          page,
          ...(url.includes('direction=OUT')
            ? {
                totalElements: 1,
                totalPages: 1,
                items: [
                  {
                    ...response.items[0],
                    direction: 'OUT',
                    amount: 2000,
                    displayName: '김철수 상점',
                    category: 'FIXED_OPEX',
                  },
                ],
              }
            : {}),
        }),
      )
    }),
  )
})
afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
  useSession.setState({ user: null, accessToken: null })
})
function mount(selected = cursor) {
  return render(
    <QueryClientProvider
      client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}
    >
      <TwinMonthDetail cursor={selected} onBack={vi.fn()} />
    </QueryClientProvider>,
  )
}
it('retains a frozen cursor through reload and rejects malformed dates/versions', () => {
  expect(readMonthCursor(monthDetailHash(cursor))).toEqual(cursor)
  expect(readMonthCursor('#month-detail')).toBeUndefined()
  expect(readMonthCursor(monthDetailHash({ ...cursor, month: '2026-13' }))).toBeUndefined()
})
it('carries the money-flow month in the return address and ignores malformed months', () => {
  // 월 상세의 돌아가기가 늘 #first-flow 로만 가서 마지막 달이 열리던 문제 (S15P21A308-492).
  expect(flowMonthHash('2026-06')).toBe('#first-flow?month=2026-06')
  expect(flowMonthHash(undefined)).toBe('#first-flow')
  expect(flowMonthHash('2026-13')).toBe('#first-flow')
  expect(readFlowMonth('#first-flow?month=2026-06')).toBe('2026-06')
  expect(readFlowMonth('#first-flow')).toBeUndefined()
  expect(readFlowMonth('#first-flow?month=06')).toBeUndefined()
  expect(readFlowMonth('#month-detail?month=2026-06')).toBeUndefined()
})
it('renders four whole-month summaries, readonly missing names and filtered server paging', async () => {
  mount()
  expect(await screen.findByText('표시명 미제공')).toBeInTheDocument()
  expect(screen.getByText('7,000원')).toBeInTheDocument()
  expect(screen.getByText('9건')).toBeInTheDocument()
  // 요약 숫자 아래 자료 상태 안내 문단은 뺐다 (S15P21A308-492).
  expect(screen.queryByText(/불완전한 관측|합계는 필터와 관계없이/)).not.toBeInTheDocument()
  expect(screen.queryByRole('button', { name: '수정' })).not.toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: '다음 페이지' }))
  await waitFor(() =>
    expect(
      requests.some((r) => r.includes('/twins/18/months/2026-08?direction=ALL&page=2&size=8')),
    ).toBe(true),
  )
  fireEvent.click(screen.getByRole('button', { name: '나간 돈' }))
  expect(await screen.findByText('김철수 상점')).toBeInTheDocument()
  expect(screen.getByText('7,000원')).toBeInTheDocument()
  expect(requests.at(-1)).toContain('direction=OUT&page=1&size=8')
})
it('does not request a cursor from another business or substitute preview transactions', async () => {
  mount({ ...cursor, scope: { ...scope, businessId: 'biz_else' } })
  expect(await screen.findByText(/진단에서 월을 다시 선택/)).toBeInTheDocument()
  expect(requests.some((r) => r.includes('/months/'))).toBe(false)
  expect(screen.queryByText('신한카드 정산')).not.toBeInTheDocument()
})
it('renders retrieval error without old rows or sample values', async () => {
  const fetcher = vi.mocked(fetch).getMockImplementation()!
  vi.mocked(fetch).mockImplementation((url, init) =>
    String(url).includes('/months/')
      ? Promise.resolve(json({ code: 'UNAVAILABLE', message: '실패' }, 503))
      : fetcher(url, init),
  )
  mount()
  expect(await screen.findByRole('alert')).toHaveTextContent('불러오지 못했어요')
  expect(screen.queryByText('15,300,000원')).not.toBeInTheDocument()
  expect(screen.queryByText('7,000원')).not.toBeInTheDocument()
})

it('offers current settlement review separately from frozen transactions', async () => {
  mount()
  expect(
    await screen.findByRole('button', { name: '정산·입금 확인' }),
  ).toBeInTheDocument()
})

it('states the analysis date in words and drops the per-row analysis tag', async () => {
  mount()
  // asOf 2026-09-16T03:00Z 는 KST 9월 16일이다.
  expect(await screen.findByText('9월 16일 분석 기준')).toBeInTheDocument()
  expect(await screen.findByText('표시명 미제공')).toBeInTheDocument()
  expect(screen.queryByText(/분석 당시/)).not.toBeInTheDocument()
  expect(screen.queryByText(/대사/)).not.toBeInTheDocument()
})

it.each([
  ['SALES', '매출'],
  ['FIXED_OPEX', '고정비'],
  ['MATERIAL_COST', '식자재비'],
  ['UNKNOWN', '미분류'],
  ['RENT', '임대료'],
  ['NEW_CATEGORY', '분류 확인 필요'],
  [null, '분류 미제공'],
])('renders category %s as %s without exposing internal codes', async (category, label) => {
  const fetcher = vi.mocked(fetch).getMockImplementation()!
  vi.mocked(fetch).mockImplementation((url, init) =>
    String(url).includes('/months/')
      ? Promise.resolve(
          json({
            ...response,
            items: [{ ...response.items[0], category, displayName: '우리동네 식자재' }],
          }),
        )
      : fetcher(url, init),
  )
  mount()
  expect(await screen.findByText('우리동네 식자재')).toBeInTheDocument()
  expect(screen.getByText(label)).toBeInTheDocument()
  if (category) expect(screen.queryByText(category)).not.toBeInTheDocument()
})
