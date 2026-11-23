import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { SettlementReview } from './SettlementReview'

const scope = { userId: 'usr_a', businessId: 'biz_a', storeId: 'str_a' }
const summary = { expectedTotal: 9700, depositedTotal: 9600, unmatchedCount: 1, averageLagDays: 3 }
const row = {
  settlementId: 'sch_one',
  platform: 'CARD',
  salesDate: '2026-09-01',
  grossSalesAmount: 10000,
  feeAmount: 0,
  deductionAmount: 300,
  expectedSettlementAmount: 9700,
  expectedSettlementDate: '2026-09-03',
  actualDepositAmount: 9600,
  actualDepositDate: '2026-09-04',
  settlementDiffAmount: -100,
  settlementLagDays: 3,
  reconciliationStatus: 'AMOUNT_MISMATCH',
  cashFlowStatus: 'EXPECTED',
}
const candidate = {
  eventId: 'cfe_deposit',
  amount: 9600,
  occurredAt: '2026-09-04T14:02:00+09:00',
  score: 0.75,
  lagDays: 3,
}
const unmatched = {
  reconciliationId: null,
  eventId: 'cfe_expected',
  status: 'UNMATCHED',
  side: 'EXPECTED',
  platform: 'CARD',
  amount: 9700,
  expectedAt: '2026-09-03',
  candidateMatches: [candidate],
}
const json = (value: unknown, status = 200) => new Response(JSON.stringify(value), { status })
let recon = [unmatched]
let requests: { url: string; init?: RequestInit }[]
let mutation: (init?: RequestInit) => Promise<Response>
beforeEach(() => {
  recon = [unmatched]
  requests = []
  mutation = async () => {
    recon = []
    return json(
      {
        reconciliationId: 'rcn_new',
        status: 'MATCHED',
        diffAmount: -100,
        lagDays: 3,
        twinRebuildRequired: true,
      },
      201,
    )
  }
  vi.stubGlobal(
    'fetch',
    vi.fn((url: string, init?: RequestInit) => {
      requests.push({ url, init })
      if (init?.method === 'POST' || init?.method === 'DELETE') return mutation(init)
      return Promise.resolve(
        json(url.includes('/settlements') ? { content: [row], summary } : { content: recon }),
      )
    }),
  )
})
afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
})
function mount(s = scope) {
  const client = new QueryClient({
    defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
  })
  const tree = (next = s) => (
    <QueryClientProvider client={client}>
      <SettlementReview scope={next} onBack={vi.fn()} onRebuild={vi.fn()} />
    </QueryClientProvider>
  )
  const view = render(tree())
  return { ...view, changeScope: (next: typeof scope) => view.rerender(tree(next)) }
}
async function openLink() {
  fireEvent.click(screen.getByRole('button', { name: '입금 연결 수정' }))
  fireEvent.click(await screen.findByRole('button', { name: '입금 후보 확인' }))
  fireEvent.click(screen.getByRole('radio'))
}
it('keeps sales, expected deposit, observed candidate and lag distinct', async () => {
  mount()
  expect(await screen.findByText('금액 차이 확인 필요')).toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: '정산 상세 보기' }))
  const details = screen.getByRole('dialog')
  expect(within(details).getByText('10,000원')).toBeInTheDocument()
  expect(within(details).getByText('9,700원')).toBeInTheDocument()
  expect(within(details).getByText('9,600원')).toBeInTheDocument()
  expect(within(details).getByText('-100원')).toBeInTheDocument()
  expect(within(details).getByText('3일')).toBeInTheDocument()
  expect(within(details).getByText(/실제 입금일 − 매출일/)).toBeInTheDocument()
})
it('shows missing deposit as unknown, not a zero cash receipt', async () => {
  vi.stubGlobal(
    'fetch',
    vi.fn().mockResolvedValue(
      json({
        content: [
          {
            ...row,
            actualDepositAmount: null,
            actualDepositDate: null,
            settlementDiffAmount: null,
            settlementLagDays: null,
            reconciliationStatus: 'PENDING',
          },
        ],
        summary: { ...summary, depositedTotal: 0, averageLagDays: null },
      }),
    ),
  )
  mount()
  fireEvent.click(await screen.findByRole('button', { name: '정산 상세 보기' }))
  expect(within(screen.getByRole('dialog')).getAllByText('확인 전').length).toBeGreaterThan(1)
})
it('returns keyboard focus to the detail trigger when the dialog closes', async () => {
  mount()
  const trigger = await screen.findByRole('button', { name: '정산 상세 보기' })
  trigger.focus()
  fireEvent.click(trigger)
  fireEvent.click(screen.getByRole('button', { name: '닫기' }))
  await waitFor(() => expect(trigger).toHaveFocus())
})
it('links exact events with reason then refreshes and marks Twin rebuild, never auto-runs it', async () => {
  mount()
  await screen.findByText('금액 차이 확인 필요')
  await openLink()
  fireEvent.change(screen.getByLabelText('연결 사유'), { target: { value: '입금 내역 확인' } })
  fireEvent.click(screen.getByRole('button', { name: '선택한 입금 연결' }))
  expect(await screen.findByText(/새 분석이 필요해요/)).toBeInTheDocument()
  const post = requests.find((r) => r.init?.method === 'POST')!
  expect(JSON.parse(String(post.init!.body))).toEqual({
    expectedEventId: 'cfe_expected',
    depositEventId: 'cfe_deposit',
    reason: '입금 내역 확인',
  })
  expect(new Headers(post.init!.headers).get('Idempotency-Key')).toMatch(/^[a-f0-9-]{36}$/)
  expect(
    requests.filter((r) => r.url.includes('/reconciliations') && !r.init?.method).length,
  ).toBeGreaterThanOrEqual(2)
  expect(requests.some((r) => r.url.endsWith('/twins'))).toBe(false)
})
it('reuses the same key and body after uncertain failure and blocks edits until retry', async () => {
  let tries = 0
  mutation = async () =>
    ++tries === 1
      ? Promise.reject(new TypeError('network'))
      : json(
          {
            reconciliationId: 'rcn_new',
            status: 'MATCHED',
            diffAmount: -100,
            lagDays: 3,
            twinRebuildRequired: true,
          },
          200,
        )
  mount()
  await screen.findByText('금액 차이 확인 필요')
  await openLink()
  fireEvent.click(screen.getByRole('button', { name: '선택한 입금 연결' }))
  expect(await screen.findByRole('alert')).toHaveTextContent('결과를 확인하지 못했어요')
  expect(screen.getByLabelText('연결 사유')).toBeDisabled()
  fireEvent.click(screen.getByRole('button', { name: '같은 요청 다시 확인' }))
  await screen.findByText(/새 분석이 필요해요/)
  const posts = requests.filter((r) => r.init?.method === 'POST')
  expect(posts).toHaveLength(2)
  expect(posts[0]!.init?.body).toEqual(posts[1]!.init?.body)
  expect(new Headers(posts[0]!.init?.headers).get('Idempotency-Key')).toEqual(
    new Headers(posts[1]!.init?.headers).get('Idempotency-Key'),
  )
})
it('requires reason on 422 without losing selection or inventing success', async () => {
  mutation = async () => json({ code: 'RECONCILIATION_AMOUNT_MISMATCH', message: '사유 필요' }, 422)
  mount()
  await screen.findByText('금액 차이 확인 필요')
  await openLink()
  fireEvent.click(screen.getByRole('button', { name: '선택한 입금 연결' }))
  expect(await screen.findByRole('alert')).toHaveTextContent('사유')
  expect(screen.getByRole('radio')).toBeChecked()
  expect(screen.getByLabelText('연결 사유')).not.toBeDisabled()
  expect(screen.queryByText(/새 분석이 필요해요/)).not.toBeInTheDocument()
})
it('provisional link offers unlink, not a fabricated candidate or confirmed match', async () => {
  recon = [
    {
      ...unmatched,
      reconciliationId: 'rcn_provisional',
      candidateMatches: [],
    } as unknown as typeof unmatched,
  ]
  mutation = async () => {
    recon = [unmatched]
    return new Response(null, { status: 204 })
  }
  mount()
  await screen.findByText('금액 차이 확인 필요')
  fireEvent.click(screen.getByRole('button', { name: '입금 연결 수정' }))
  fireEvent.click(await screen.findByRole('button', { name: '연결 해제' }))
  expect(screen.getByRole('dialog')).toHaveTextContent('미확정')
  fireEvent.click(screen.getByRole('button', { name: '해제 확인' }))
  expect(await screen.findByRole('button', { name: '입금 후보 확인' })).toBeInTheDocument()
  expect(requests.find((r) => r.init?.method === 'DELETE')?.url).toContain(
    '/reconciliations/rcn_provisional',
  )
})
it('switching business unmounts old dialog and cannot apply a late response to the new store', async () => {
  let resolve!: (r: Response) => void
  mutation = () =>
    new Promise((r) => {
      resolve = r
    })
  const v = mount()
  await screen.findByText('금액 차이 확인 필요')
  await openLink()
  fireEvent.click(screen.getByRole('button', { name: '선택한 입금 연결' }))
  await waitFor(() => expect(requests.some((r) => r.init?.method === 'POST')).toBe(true))
  v.changeScope({ ...scope, businessId: 'biz_other', storeId: 'str_other' })
  await act(async () =>
    resolve(
      json({
        reconciliationId: 'rcn_new',
        status: 'MATCHED',
        diffAmount: -100,
        lagDays: 3,
        twinRebuildRequired: true,
      }),
    ),
  )
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  expect(screen.queryByText(/새 분석이 필요해요/)).not.toBeInTheDocument()
})
it('recovers a lost unlink response followed by not-found without claiming a second deletion', async () => {
  recon = [
    {
      ...unmatched,
      reconciliationId: 'rcn_provisional',
      candidateMatches: [],
    } as unknown as typeof unmatched,
  ]
  let tries = 0
  mutation = async () => {
    recon = [unmatched]
    if (++tries === 1) throw new TypeError('lost response')
    return json({ code: 'RECONCILIATION_NOT_FOUND', message: '대사 없음' }, 404)
  }
  mount()
  await screen.findByText('금액 차이 확인 필요')
  fireEvent.click(screen.getByRole('button', { name: '입금 연결 수정' }))
  fireEvent.click(await screen.findByRole('button', { name: '연결 해제' }))
  fireEvent.click(screen.getByRole('button', { name: '해제 확인' }))
  fireEvent.click(await screen.findByRole('button', { name: '같은 요청 다시 확인' }))
  await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
  expect(await screen.findByRole('button', { name: '입금 후보 확인' })).toBeInTheDocument()
  expect(screen.getByText(/연결이 이미 없거나 변경됐어요/)).toBeInTheDocument()
  expect(screen.getByRole('button', { name: '새 분석 확인하기' })).toBeInTheDocument()
  expect(screen.queryByText('연결을 해제했어요. 새 분석이 필요해요.')).not.toBeInTheDocument()
})
it('read errors show retry without sample rows', async () => {
  vi.stubGlobal(
    'fetch',
    vi.fn().mockResolvedValue(json({ code: 'SERVICE_UNAVAILABLE', message: '조회 불가' }, 503)),
  )
  mount()
  expect(await screen.findByRole('alert')).toHaveTextContent('조회')
  expect(screen.queryByRole('button', { name: '정산 상세 보기' })).not.toBeInTheDocument()
})
it('shows settlements in plain words without internal ids or reconciliation jargon', async () => {
  recon = [{ ...unmatched, eventId: 'cfe_done', status: 'MATCHED', candidateMatches: [] }, unmatched]
  mount()
  expect(await screen.findByText('금액 차이 확인 필요')).toBeInTheDocument()
  expect(screen.getByText('POS 매출 → 정산 예정')).toBeInTheDocument()
  expect(screen.getByText('카드·배달 매출이 언제 통장에 들어오는지 확인해요.')).toBeInTheDocument()
  expect(
    screen.getByText('합계는 조회 기간 전체 기준이에요. 정산 시차는 매출일부터 입금일까지 걸린 날이에요.'),
  ).toBeInTheDocument()
  for (const hidden of [/sch_/, /원장/, /Twin/, /현재 제공 범위/, /가용 현금/, /대사/])
    expect(screen.queryByText(hidden)).not.toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: '입금 연결 수정' }))
  const pick = await screen.findByRole('button', { name: '입금 후보 확인' })
  const table = within(screen.getByRole('table'))
  expect(table.getByText('입금 확인됨')).toBeInTheDocument()
  expect(table.getByText('입금 확인 전')).toBeInTheDocument()
  expect(screen.queryByText(/cfe_/)).not.toBeInTheDocument()
  expect(screen.queryByText(/대사/)).not.toBeInTheDocument()
  fireEvent.click(pick)
  expect(within(screen.getByRole('dialog')).queryByText(/cfe_/)).not.toBeInTheDocument()
})
